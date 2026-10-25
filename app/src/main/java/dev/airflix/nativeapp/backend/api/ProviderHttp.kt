package dev.airflix.nativeapp

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** Public-network transport with provider-isolated cookies and redirect validation. */
internal object ProviderHttp {
    private val permits = Semaphore(8)
    private val sessions = java.util.concurrent.ConcurrentHashMap<String, ProviderSession>()
    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                val addresses = Dns.SYSTEM.lookup(hostname)
                if (addresses.isEmpty() || addresses.any { !publicAddress(it) }) {
                    throw UnknownHostException("Provider host is not public.")
                }
                return addresses
            }
        })
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val excludedHeaders = setOf(
        "host", "cookie", "cookie2", "set-cookie", "set-cookie2", "connection",
        "content-length", "transfer-encoding", "proxy-authorization", "proxy-connection",
        "upgrade", "accept-encoding",
    )

    private class ProviderSession {
        private val cookies = mutableListOf<Cookie>()
        val client: OkHttpClient = baseClient.newBuilder().cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, received: List<Cookie>) {
                synchronized(cookies) {
                    for (cookie in received) {
                        cookies.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
                        if (cookie.expiresAt > System.currentTimeMillis() && cookie.matches(url)) cookies.add(cookie)
                    }
                    while (cookies.size > MAX_SESSION_COOKIES) cookies.removeAt(0)
                }
            }

            override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(cookies) {
                cookies.removeAll { it.expiresAt <= System.currentTimeMillis() }
                cookies.filter { it.matches(url) }
            }
        }).build()

        fun import(url: HttpUrl, header: String) = synchronized(cookies) {
            header.split(';').forEach { pair ->
                val separator = pair.indexOf('=')
                if (separator <= 0) return@forEach
                val name = pair.substring(0, separator).trim()
                val value = pair.substring(separator + 1).trim()
                if (!name.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) || value.any { it.code < 0x20 || it.code == 0x7f }) return@forEach
                val cookie = runCatching {
                    Cookie.Builder().name(name).value(value).hostOnlyDomain(url.host).path("/").build()
                }.getOrNull() ?: return@forEach
                cookies.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
                cookies.add(cookie)
            }
            while (cookies.size > MAX_SESSION_COOKIES) cookies.removeAt(0)
        }

        fun header(url: HttpUrl): String = synchronized(cookies) {
            cookies.removeAll { it.expiresAt <= System.currentTimeMillis() }
            cookies.filter { it.matches(url) }.joinToString("; ") { "${it.name}=${it.value}" }
        }

        fun cookieMap(url: HttpUrl): Map<String, String> = synchronized(cookies) {
            cookies.removeAll { it.expiresAt <= System.currentTimeMillis() }
            cookies.filter { it.matches(url) }.associate { it.name to it.value }
        }

        fun remove(url: HttpUrl, name: String) = synchronized(cookies) {
            cookies.removeAll { it.name == name && it.matches(url) }
        }
    }

    private fun session(owner: String): ProviderSession =
        sessions.getOrPut(owner) { ProviderSession() }

    fun url(address: String): HttpUrl {
        val parsed = address.toHttpUrl()
        require(parsed.username.isEmpty() && parsed.password.isEmpty()) { "URL credentials are not supported." }
        val host = parsed.host.removeSuffix(".")
        require(host.contains('.') || ':' in host) { "Provider host is not public." }
        require(listOf("localhost", "internal", "local", "home.arpa").none { host == it || host.endsWith(".$it") }) {
            "Provider host is not public."
        }
        if (':' in host || host.all { it.isDigit() || it == '.' }) {
            require(publicAddress(InetAddress.getByName(host))) { "Provider host is not public." }
        }
        return parsed
    }

    fun isPublicDestination(address: String): Boolean = runCatching {
        val parsed = url(address)
        Dns.SYSTEM.lookup(parsed.host).all(::publicAddress)
    }.getOrDefault(false)

    fun cookieHeader(owner: String, address: String): String =
        session(owner).header(url(address))

    fun cookieMap(owner: String, address: String): Map<String, String> =
        session(owner).cookieMap(url(address))

    fun importCookies(owner: String, address: String, cookieHeader: String) {
        session(owner).import(url(address), cookieHeader)
    }

    fun removeCookie(owner: String, address: String, name: String) {
        session(owner).remove(url(address), name)
    }

    private fun publicAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress) return false
        val bytes = address.address.map { it.toInt() and 255 }
        if (bytes.size == 16) {
            return bytes[0] in 0x20..0x3f &&
                !(bytes[0] == 0x20 && bytes[1] == 0x02) &&
                !(bytes[0] == 0x20 && bytes[1] == 0x01 && bytes[2] == 0x0d && bytes[3] == 0xb8)
        }
        val first = bytes[0]
        val second = bytes[1]
        val third = bytes[2]
        return first in 1..223 &&
            !(first == 100 && second in 64..127) &&
            !(first == 192 && second == 0 && third == 0) &&
            !(first == 192 && second == 0 && third == 2) &&
            !(first == 198 && second in 18..19) &&
            !(first == 198 && second == 51 && third == 100) &&
            !(first == 203 && second == 0 && third == 113)
    }

    suspend fun fetch(args: JSONObject, owner: String): JSONObject = permits.withPermit {
        withContext(Dispatchers.IO) {
            val init = args.optJSONObject("init") ?: JSONObject()
            var destination = url(args.getString("url"))
            var method = init.optString("method", "GET").uppercase()
            require(method in setOf("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")) {
                "Unsupported HTTP method."
            }
            val headers = okhttp3.Headers.Builder()
                .add("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36")
            val pairs = init.optJSONArray("headers") ?: JSONArray()
            for (index in 0 until pairs.length()) {
                val pair = pairs.optJSONArray(index) ?: continue
                if (pair.length() < 2) continue
                val key = pair.optString(0).trim()
                val value = pair.optString(1)
                require(key.isNotBlank() && !key.contains('\r') && !key.contains('\n') && !value.contains('\r') && !value.contains('\n')) {
                    "Invalid request header."
                }
                if (key.lowercase() !in excludedHeaders) headers.set(key, value)
            }
            val suppliedBody = init.optJSONObject("body")
            val bytes = when (suppliedBody?.optString("kind")) {
                "base64" -> Base64.decode(suppliedBody.optString("value"), Base64.DEFAULT)
                "text" -> suppliedBody.optString("value").toByteArray(Charsets.UTF_8)
                else -> ByteArray(0)
            }
            require(bytes.size <= MAX_REQUEST_BYTES) { "Provider request body exceeds 5 MB." }
            val contentType = headers["Content-Type"] ?: suppliedBody?.optString("contentType")
            val mediaType = contentType?.takeIf { it.isNotBlank() && it != "null" }?.toMediaTypeOrNull()

            for (hop in 0..MAX_REDIRECTS) {
                val body = bytes.toRequestBody(mediaType).takeIf {
                    method in setOf("POST", "PUT", "PATCH") || (bytes.isNotEmpty() && method == "DELETE")
                }
                val request = Request.Builder().url(destination).headers(headers.build()).method(method, body).build()
                session(owner).client.newCall(request).execute().use { response ->
                    val location = response.header("Location")
                    if (location != null && response.code in REDIRECT_CODES && init.optString("redirect") != "manual") {
                        require(hop < MAX_REDIRECTS) { "Too many provider redirects." }
                        val redirected = url(destination.resolve(location)?.toString() ?: error("Invalid redirect."))
                        if (redirected.host != destination.host || redirected.port != destination.port || redirected.scheme != destination.scheme) {
                            headers.removeAll("Authorization")
                            headers.removeAll("Referer")
                        }
                        if (method != "HEAD" && (response.code == 303 || (method == "POST" && response.code in 301..302))) {
                            method = "GET"
                        }
                        destination = redirected
                    } else {
                        val output = ByteArrayOutputStream()
                        response.body?.byteStream()?.use { stream ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val count = stream.read(buffer)
                                if (count < 0) break
                                require(output.size() + count <= MAX_RESPONSE_BYTES) { "Provider response exceeds 32 MB." }
                                output.write(buffer, 0, count)
                            }
                        }
                        val responseHeaders = JSONArray()
                        for ((key, value) in response.headers) {
                            if (key.lowercase() !in setOf("set-cookie", "set-cookie2")) {
                                responseHeaders.put(JSONArray().put(key).put(value))
                            }
                        }
                        return@withContext JSONObject()
                            .put("status", response.code)
                            .put("statusText", response.message)
                            .put("url", destination.toString())
                            .put("headers", responseHeaders)
                            .put("bodyBase64", Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP))
                    }
                }
            }
            error("Too many provider redirects.")
        }
    }

    private const val MAX_SESSION_COOKIES = 128
    private const val MAX_REQUEST_BYTES = 5 * 1024 * 1024
    private const val MAX_RESPONSE_BYTES = 32 * 1024 * 1024
    private const val MAX_REDIRECTS = 5
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
}
