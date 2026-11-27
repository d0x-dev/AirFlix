package dev.airflix.nativeapp

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import kotlinx.coroutines.cancel
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger

internal data class ProviderExecutionResult(
    val value: Any?,
    val state: Map<String, Any?>,
)

internal data class ProviderChallenge(
    val owner: String,
    val url: String,
    val title: String,
    val description: String,
    val waitForCookie: String?,
    val userAgent: String,
    val completion: CompletableDeferred<Map<String, Any?>>,
)

/** Runs provider modules in the isolated Web Worker runtime used by the Node app. */
internal class ProviderRuntime {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ready = CompletableDeferred<Unit>()
    private val pending = mutableMapOf<String, CompletableDeferred<ProviderExecutionResult>>()
    private val owners = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val requestCounts = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()
    private val keyValueLock = Any()
    private val challengeLock = Mutex()
    private var webView: WebView? = null
    private var appContext: Context? = null
    private var urlsCache: JSONObject? = null
    private var legacyUrlsCache: JSONObject? = null
    val activeChallenge = MutableStateFlow<ProviderChallenge?>(null)

    fun createWebView(context: Context): WebView = WebView(context).apply {
        appContext = context.applicationContext
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = false
        settings.allowFileAccess = false
        settings.blockNetworkLoads = true
        settings.allowContentAccess = false
        settings.javaScriptCanOpenWindowsAutomatically = false
        addJavascriptInterface(this@ProviderRuntime, "Airflix")
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val resource = when (request.url.toString()) {
                    SANDBOX + "provider-sandbox.html" -> "text/html" to "provider-sandbox.html"
                    SANDBOX + "provider-runtime.js" -> "application/javascript" to "provider-runtime.js"
                    else -> return WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), null)
                }
                val policy = "default-src 'none'; script-src 'self' 'unsafe-inline' 'unsafe-eval' blob:; worker-src blob:; connect-src 'none'; frame-src 'none'; base-uri 'none'; form-action 'none'"
                return WebResourceResponse(resource.first, "utf-8", 200, "OK", mapOf("Content-Security-Policy" to policy), context.assets.open(resource.second))
            }
        }
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        webView = this
        loadUrl(SANDBOX + "provider-sandbox.html")
    }

    suspend fun invoke(
        moduleCode: String,
        providerValue: String,
        exportName: String? = null,
        args: Map<String, Any?> = emptyMap(),
        state: Map<String, Any?> = emptyMap(),
        sessionKey: String = providerValue,
    ): ProviderExecutionResult {
        withTimeoutOrNull(15_000) { ready.await() } ?: error("Provider engine did not become ready.")
        require(moduleCode.length <= 2_000_000) { "Provider module exceeds 2 MB." }
        val token = UUID.randomUUID().toString()
        owners[token] = sessionKey
        requestCounts[token] = AtomicInteger()
        val result = CompletableDeferred<ProviderExecutionResult>()
        synchronized(pending) { pending[token] = result }

        val frame = JSONObject()
            .put("type", "invoke")
            .put("token", token)
            .put("moduleCode", moduleCode)
            .put("exportName", exportName ?: JSONObject.NULL)
            .put("args", toJsonObject(args))
            .put("state", toJsonObject(state))
            .put("timeoutMs", 120_000)
        return try {
            withContext(Dispatchers.Default) { send(frame) }
            withTimeoutOrNull(125_000) { result.await() } ?: error("Provider response timed out.")
        } finally {
            if (!result.isCompleted) {
                send(JSONObject().put("type", "cancel").put("token", token))
            }
            synchronized(pending) { pending.remove(token) }
            owners.remove(token)
            requestCounts.remove(token)
        }
    }

    @JavascriptInterface
    fun postMessage(raw: String) {
        if (raw.length > 8 * 1024 * 1024) return
        scope.launch {
            val frame = try {
                JSONObject(raw)
            } catch (_: Exception) {
                return@launch
            }
            when (frame.optString("type")) {
                "ready" -> ready.complete(Unit)
                "result" -> handleResult(frame)
                "rpc" -> handleRpc(frame)
            }
        }
    }

    private suspend fun handleResult(frame: JSONObject) {
        val token = frame.optString("token")
        val deferred = synchronized(pending) { pending[token] } ?: return
        val error = frame.optString("error")
        if (error.isNotBlank() && error != "null") {
            deferred.completeExceptionally(IllegalStateException(error))
            return
        }
        val saved = frame.optJSONObject("state")
        if (saved != null && saved.toString().toByteArray().size > 256_000) {
            deferred.completeExceptionally(IllegalStateException("Provider state exceeds 256 KB."))
            return
        }
        val state = saved?.let(::toMap).orEmpty()
        deferred.complete(ProviderExecutionResult(jsonValue(frame.opt("result")), state))
    }

    private suspend fun handleRpc(frame: JSONObject) {
        val token = frame.optString("token")
        val owner = owners[token] ?: return
        val requests = requestCounts[token] ?: return
        val id = frame.optInt("id")
        val operation = frame.optString("operation")
        val args = frame.optJSONObject("args") ?: JSONObject()
        try {
            require(requests.incrementAndGet() <= 256) { "Provider request limit reached." }
            val result = when (operation) {
                "fetch" -> ProviderHttp.fetch(args, owner)
                "getBaseUrl" -> getBaseUrl(args.optString("providerValue"))
                "crypto" -> crypto(args)
                "openWebView" -> openWebView(args, owner)
                "getCookies" -> ProviderHttp.cookieMap(owner, args.getString("url"))
                "kvStore" -> providerKeyValueStore(owner, args)
                else -> error("Unsupported provider operation: $operation")
            }
            send(JSONObject().put("type", "rpc-result").put("token", token).put("id", id).put("result", wrapJson(result)))
        } catch (failure: Exception) {
            send(JSONObject().put("type", "rpc-result").put("token", token).put("id", id).put("error", failure.localizedMessage ?: "Provider request failed"))
        }
    }

    private fun providerKeyValueStore(owner: String, args: JSONObject): Any? = synchronized(keyValueLock) {
        val storeName = "provider-kv-${sha256(owner).take(32)}"
        val preferences = (appContext ?: error("Provider runtime is not initialized."))
            .getSharedPreferences(storeName, Context.MODE_PRIVATE)
        val action = args.optString("action")
        val key = args.optString("key")
        require(key.length in 1..512 && !key.startsWith("__")) { "Invalid provider key-value key." }
        val valueKey = "value:$key"
        when (action) {
            "get" -> preferences.getString(valueKey, null)?.let { encoded ->
                JSONObject(encoded).let { jsonValue(it.opt("value")) }
            }
            "set" -> {
                val encoded = JSONObject().put("value", args.opt("value")).toString()
                require(encoded.toByteArray(Charsets.UTF_8).size <= 256_000) { "Provider key-value item exceeds 256 KB." }
                require(preferences.all.keys.count { it.startsWith("value:") } < MAX_PROVIDER_KV_ITEMS || preferences.contains(valueKey)) {
                    "Provider key-value store is full."
                }
                check(preferences.edit().putString(valueKey, encoded).commit()) { "Could not save provider state." }
                true
            }
            "delete" -> preferences.edit().remove(valueKey).commit()
            "keys" -> preferences.all.keys.filter { it.startsWith("value:") }.map { it.removePrefix("value:") }
            "clear" -> {
                check(preferences.edit().clear().commit()) { "Could not clear provider state." }
                true
            }
            else -> error("Unsupported provider key-value operation.")
        }
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private suspend fun getBaseUrl(providerValue: String): String {
        val urls = urlsCache ?: fetchJsonObject(URLS_ENDPOINT).also { urlsCache = it }
        val current = urls.keys().asSequence()
            .firstOrNull { it.equals(providerValue, ignoreCase = true) }
            ?.let { urls.optJSONObject(it)?.optString("url") }
            .orEmpty()
        if (current.isNotBlank()) return current
        val legacy = legacyUrlsCache ?: fetchJsonObject(LEGACY_URLS_ENDPOINT).also { legacyUrlsCache = it }
        return legacy.keys().asSequence()
            .firstOrNull { it.equals(providerValue, ignoreCase = true) }
            ?.let { legacy.optJSONObject(it)?.optString("url") }
            .orEmpty()
    }

    private suspend fun crypto(args: JSONObject): Any = withContext(Dispatchers.Default) {
        when (args.optString("method")) {
            "digestStringAsync" -> {
                val name = when (args.optString("algorithm", "SHA-256").uppercase()) {
                    "MD5" -> "MD5"
                    "SHA-1", "SHA1" -> "SHA-1"
                    "SHA-256", "SHA256" -> "SHA-256"
                    "SHA-384", "SHA384" -> "SHA-384"
                    "SHA-512", "SHA512" -> "SHA-512"
                    else -> error("Unsupported digest algorithm.")
                }
                val bytes = MessageDigest.getInstance(name).digest(args.optString("data").toByteArray(Charsets.UTF_8))
                if (args.optJSONObject("options")?.optString("encoding") == "base64") {
                    Base64.encodeToString(bytes, Base64.NO_WRAP)
                } else {
                    bytes.joinToString("") { byte -> "%02x".format(byte) }
                }
            }
            "getRandomBytesAsync" -> {
                val count = args.optInt("byteCount")
                require(count in 1..1024) { "byteCount must be between 1 and 1024." }
                val bytes = ByteArray(count)
                SecureRandom().nextBytes(bytes)
                Base64.encodeToString(bytes, Base64.NO_WRAP)
            }
            else -> error("Unsupported provider crypto operation.")
        }
    }

    private suspend fun openWebView(args: JSONObject, owner: String): Map<String, Any?> = challengeLock.withLock {
        val url = ProviderHttp.url(args.getString("url"))
        require(url.isHttps && ProviderHttp.isPublicDestination(url.toString())) { "Provider challenge must use a public HTTPS URL." }
        val options = args.optJSONObject("options") ?: JSONObject()
        val waitForCookie = options.optString("waitForCookie").takeIf { it.isNotBlank() && it != "null" }
        require(waitForCookie == null || waitForCookie.matches(Regex("[A-Za-z0-9_-]{1,128}"))) { "Invalid verification cookie name." }
        val existingCookies = ProviderHttp.cookieHeader(owner, url.toString())
        if (!options.optBoolean("force") && waitForCookie != null && existingCookies.split(';').any {
                it.substringBefore('=').trim() == waitForCookie && it.substringAfter('=', "").isNotBlank()
            }) {
            return@withLock mapOf(
                "data" to "",
                "cookies" to existingCookies,
                "cookie" to existingCookies,
                "userAgent" to MOBILE_USER_AGENT,
                "url" to url.toString(),
            )
        }
        if (options.optBoolean("force") && waitForCookie != null) ProviderHttp.removeCookie(owner, url.toString(), waitForCookie)
        val title = options.optString("title", "Provider verification").take(120)
        val description = options.optString("description", "Complete verification, then continue.").take(500)
        val headers = options.optJSONObject("headers") ?: JSONObject()
        val userAgent = headers.keys().asSequence().firstOrNull { it.equals("user-agent", true) }
            ?.let { headers.optString(it).take(256) }?.takeIf { it.isNotBlank() } ?: MOBILE_USER_AGENT
        val request = ProviderChallenge(
            owner = owner,
            url = url.toString(),
            title = title.ifBlank { url.host },
            description = description,
            waitForCookie = waitForCookie,
            userAgent = userAgent,
            completion = CompletableDeferred(),
        )
        activeChallenge.value = request
        try {
            withTimeout(120_000L) { request.completion.await() }
        } catch (timeout: TimeoutCancellationException) {
            throw IllegalStateException("Provider verification timed out.")
        } finally {
            if (activeChallenge.value === request) activeChallenge.value = null
        }
    }

    fun completeChallenge(value: Map<String, Any?>) {
        val request = activeChallenge.value ?: return
        val url = value["url"]?.toString()?.takeIf { it.isNotBlank() } ?: request.url
        val cookies = value["cookies"]?.toString().orEmpty()
        runCatching { ProviderHttp.importCookies(request.owner, url, cookies) }
        request.completion.complete(value)
    }

    fun cancelChallenge() {
        activeChallenge.value?.completion?.cancel()
        activeChallenge.value = null
    }

    private fun send(frame: JSONObject) {
        val encoded = Base64.encodeToString(frame.toString().toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val script = "window.__sandboxReceive('$encoded');true;"
        mainHandler.post {
            webView?.evaluateJavascript(script, null)
        }
    }

    fun destroy() {
        scope.cancel()
        mainHandler.post {
            webView?.removeJavascriptInterface("Airflix")
            webView?.stopLoading()
            webView?.destroy()
            webView = null
        }
        synchronized(pending) {
            pending.values.forEach { it.cancel() }
            pending.clear()
        }
        cancelChallenge()
    }

    private suspend fun fetchJsonObject(address: String): JSONObject = withContext(Dispatchers.IO) {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            require(connection.responseCode in 200..299) { "Provider configuration request failed (HTTP ${connection.responseCode})." }
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    private fun jsonValue(value: Any?): Any? = when (value) {
        JSONObject.NULL -> null
        is JSONObject -> toMap(value)
        is JSONArray -> (0 until value.length()).map { jsonValue(value.opt(it)) }
        else -> value
    }

    private fun toMap(value: JSONObject): Map<String, Any?> = buildMap {
        val keys = value.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            put(key, jsonValue(value.opt(key)))
        }
    }

    private fun toJsonObject(value: Map<String, Any?>): JSONObject = JSONObject().apply {
        value.forEach { (key, item) -> put(key, wrapJson(item)) }
    }

    private fun wrapJson(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().apply {
            value.forEach { (key, item) -> put(key.toString(), wrapJson(item)) }
        }
        is Iterable<*> -> JSONArray().apply { value.forEach { put(wrapJson(it)) } }
        is Array<*> -> JSONArray().apply { value.forEach { put(wrapJson(it)) } }
        else -> value
    }

    companion object {
        private const val SANDBOX = "https://provider-sandbox.invalid/"
        private const val URLS_ENDPOINT = "https://raw.githubusercontent.com/Zenda-Cross/vega-providers/refs/heads/main/urls.json"
        private const val LEGACY_URLS_ENDPOINT = "https://raw.githubusercontent.com/d0x-dev/airflix-providers/refs/heads/main/urls.json"
        private const val MAX_PROVIDER_KV_ITEMS = 2048
        private const val MOBILE_USER_AGENT = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}

