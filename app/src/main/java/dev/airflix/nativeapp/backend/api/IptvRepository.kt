package dev.airflix.nativeapp

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal data class IptvChannel(
    val name: String,
    val url: String,
    val country: String,
    val logo: String,
    val headers: Map<String, String>,
) {
    val hls: Boolean
        get() = URI(url).path.orEmpty().endsWith(".m3u8", ignoreCase = true)
}

internal class IptvRepository(context: Context) {
    private val cacheFile = File(context.applicationContext.cacheDir, "iptv-org-country-index.m3u")
    private val metadata = context.applicationContext.getSharedPreferences("iptv-country-index", Context.MODE_PRIVATE)
    private var memory: List<IptvChannel>? = null

    suspend fun load(forceRefresh: Boolean = false): List<IptvChannel> = withContext(Dispatchers.IO) {
        val cached = memory ?: cacheFile.takeIf(File::isFile)?.let { file ->
            runCatching { parse(file.readText(Charsets.UTF_8)) }.getOrNull()
                ?.also { memory = it }
        }
        val fresh = cacheFile.isFile && System.currentTimeMillis() - metadata.getLong(CACHED_AT, 0L) < CACHE_TTL_MS
        if (!forceRefresh && cached != null && fresh) return@withContext cached
        try {
            val text = downloadPlaylist()
            val channels = parse(text)
            if (channels.isEmpty()) throw IOException("The IPTV directory did not contain any channels.")
            writeCache(text)
            metadata.edit().putLong(CACHED_AT, System.currentTimeMillis()).apply()
            memory = channels
            channels
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            cached ?: throw failure
        }
    }

    private suspend fun downloadPlaylist(): String {
        val request = Request.Builder()
            .url(PLAYLIST_URL)
            .header("Accept", "audio/x-mpegurl, application/vnd.apple.mpegurl, */*")
            .header("User-Agent", USER_AGENT)
            .build()
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWith(Result.failure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    continuation.resumeWith(runCatching {
                        response.use {
                            if (!it.isSuccessful) throw IOException("iptv-org returned HTTP ${it.code}.")
                            val body = it.body ?: throw IOException("iptv-org returned an empty channel directory.")
                            if (body.contentLength() > MAX_PLAYLIST_BYTES) throw IOException("The IPTV playlist is too large.")
                            body.byteStream().bufferedReader(Charsets.UTF_8).use { reader ->
                                val output = StringBuilder((body.contentLength().takeIf { it in 0..MAX_PLAYLIST_BYTES } ?: 2_000_000L).toInt())
                                val buffer = CharArray(32_768)
                                while (true) {
                                    val count = reader.read(buffer)
                                    if (count < 0) break
                                    if (output.length + count > MAX_PLAYLIST_BYTES) throw IOException("The IPTV playlist is too large.")
                                    output.append(buffer, 0, count)
                                }
                                output.toString()
                            }
                        }
                    })
                }
            })
        }
    }

    private fun writeCache(text: String) {
        cacheFile.parentFile?.mkdirs()
        val temporary = File.createTempFile("iptv-index-", ".m3u", cacheFile.parentFile)
        try {
            temporary.writeText(text, Charsets.UTF_8)
            if (!temporary.renameTo(cacheFile)) {
                cacheFile.writeText(text, Charsets.UTF_8)
                temporary.delete()
            }
        } finally {
            temporary.delete()
        }
    }

    internal companion object {
        const val PLAYLIST_URL = "https://iptv-org.github.io/iptv/index.country.m3u"
        private const val USER_AGENT = "AirFlix Android"
        private const val MAX_PLAYLIST_BYTES = 8 * 1024 * 1024
        private const val CACHE_TTL_MS = 6L * 60 * 60 * 1000
        private const val CACHED_AT = "cached_at"
        private val client = OkHttpClient.Builder().callTimeout(45, TimeUnit.SECONDS).build()

        fun parse(text: String): List<IptvChannel> {
            val streams = ArrayList<IptvChannel>()
            var attributes = emptyMap<String, String>()
            var name = ""
            var currentCountry = ""
            var headers = emptyMap<String, String>()
            for (line in text.lineSequence()) {
                val trimmed = line.trim().removePrefix("\uFEFF")
                when {
                    trimmed.startsWith("#EXTINF:", ignoreCase = true) -> {
                        val separator = firstUnquotedComma(trimmed)
                        if (separator < 0) {
                            attributes = emptyMap()
                            name = ""
                            continue
                        }
                        attributes = attributes(trimmed.substringAfter(':').substringBeforeFirstUnquotedComma())
                        name = unquote(trimmed.substring(separator + 1)).trim()
                        currentCountry = attributes["group-title"].orEmpty().ifBlank {
                            attributes["tvg-country"].orEmpty().split(',', ';').firstOrNull().orEmpty()
                        }
                        headers = mapOfNotNullHeaders(attributes)
                    }
                    trimmed.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                        val option = trimmed.substringAfter(':')
                        val separator = option.indexOf('=')
                        if (separator > 0) {
                            val key = option.substring(0, separator).lowercase()
                            val value = unquote(option.substring(separator + 1)).trim()
                            headers = headers + when (key) {
                                "http-user-agent" -> mapOf("User-Agent" to value)
                                "http-referrer", "http-referer" -> mapOf("Referer" to value)
                                else -> emptyMap()
                            }
                        }
                    }
                    trimmed.startsWith('#') || trimmed.isEmpty() -> Unit
                    else -> {
                        val address = runCatching { URI(trimmed) }.getOrNull()
                        if (name.isNotBlank() && currentCountry.isNotBlank() &&
                            address?.scheme in setOf("http", "https") && address?.host?.isNotBlank() == true &&
                            address.userInfo == null
                        ) {
                            streams.add(
                                IptvChannel(
                                    name = name,
                                    url = address.toASCIIString(),
                                    country = currentCountry,
                                    logo = attributes["tvg-logo"].orEmpty().takeIf { safeImageUrl(it) }.orEmpty(),
                                    headers = headers,
                                ),
                            )
                        }
                        attributes = emptyMap()
                        name = ""
                        headers = emptyMap()
                    }
                }
            }
            return streams.distinctBy { it.country to it.url }
        }

        private fun attributes(value: String): Map<String, String> {
            val result = linkedMapOf<String, String>()
            var cursor = 0
            while (cursor < value.length) {
                while (cursor < value.length && value[cursor].isWhitespace()) cursor++
                val keyStart = cursor
                while (cursor < value.length && !value[cursor].isWhitespace() && value[cursor] != '=') cursor++
                if (cursor == keyStart) {
                    cursor++
                    continue
                }
                val key = value.substring(keyStart, cursor).lowercase()
                while (cursor < value.length && value[cursor].isWhitespace()) cursor++
                if (cursor >= value.length || value[cursor] != '=') continue
                cursor++
                while (cursor < value.length && value[cursor].isWhitespace()) cursor++
                val item = if (cursor < value.length && value[cursor] == '"') {
                    cursor++
                    val start = cursor
                    while (cursor < value.length && value[cursor] != '"') cursor++
                    value.substring(start, cursor).also { if (cursor < value.length) cursor++ }
                } else {
                    val start = cursor
                    while (cursor < value.length && !value[cursor].isWhitespace()) cursor++
                    value.substring(start, cursor)
                }
                result[key] = item
            }
            return result
        }

        private fun String.substringBeforeFirstUnquotedComma(): String {
            val separator = firstUnquotedComma(this)
            return if (separator < 0) this else substring(0, separator)
        }

        private fun firstUnquotedComma(value: String): Int {
            var quoted = false
            for (index in value.indices) {
                when (value[index]) {
                    '"' -> quoted = !quoted
                    ',' -> if (!quoted) return index
                }
            }
            return -1
        }

        private fun unquote(value: String) = value.trim().removeSurrounding("\"")

        private fun safeImageUrl(value: String): Boolean {
            if (value.isBlank()) return false
            val address = runCatching { URI(value) }.getOrNull() ?: return false
            return address.scheme in setOf("https", "http") && !address.host.isNullOrBlank() && address.userInfo == null
        }

        private fun mapOfNotNullHeaders(attributes: Map<String, String>): Map<String, String> = buildMap {
            attributes["http-user-agent"]?.takeIf(String::isNotBlank)?.let { put("User-Agent", it) }
            attributes["http-referrer"]?.takeIf(String::isNotBlank)?.let { put("Referer", it) }
            attributes["http-referer"]?.takeIf(String::isNotBlank)?.let { put("Referer", it) }
        }
    }
}
