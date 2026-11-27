package dev.airflix.nativeapp

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal object HlsVideoDownload {
    suspend fun transfer(
        record: NativeDownloadRecord,
        checkpoint: (NativeDownloadRecord) -> Unit,
    ): NativeDownloadRecord {
        val playlist = loadVodPlaylist(record.url, record.headers)
        val extension = if (playlist.segments.any { it.initialization != null }) "mp4" else "ts"
        val file = File(record.localPath).let { File(it.parentFile, it.nameWithoutExtension + "." + extension) }
        val signature = playlist.signature
        val resume = signature == record.validator && record.segment in 0..playlist.segments.size &&
            file.isFile && file.length() >= record.downloadedBytes
        var current = record.copy(
            localPath = file.absolutePath,
            downloadedBytes = if (resume) record.downloadedBytes else 0,
            segment = if (resume) record.segment else 0,
            validator = signature,
            totalSegments = playlist.segments.size,
        )
        checkpoint(current)
        val keys = mutableMapOf<String, ByteArray>()
        fun read(resource: HlsResource, sequence: Long): ByteArray {
            val data = fetchBytes(resource.url, record.headers, resource.byteRange)
            val key = resource.key ?: return data
            val keyBytes = keys.getOrPut(key.url) {
                fetchBytes(key.url, record.headers, maxBytes = 16).also { require(it.size == 16) { "Invalid HLS key length." } }
            }
            return decryptAes128(data, keyBytes, key.iv ?: sequenceIv(sequence))
        }

        RandomAccessFile(file, "rw").use { output ->
            output.setLength(current.downloadedBytes)
            output.seek(current.downloadedBytes)
            for (index in current.segment until playlist.segments.size) {
                currentCoroutineContext().ensureActive()
                val segment = playlist.segments[index]
                val sequence = playlist.mediaSequence + index
                val initialization = segment.initialization
                if (initialization != null && initialization != playlist.segments.getOrNull(index - 1)?.initialization) {
                    output.write(read(initialization, sequence))
                }
                output.write(read(segment.resource, sequence))
                currentCoroutineContext().ensureActive()
                current = current.copy(downloadedBytes = output.filePointer, segment = index + 1)
                checkpoint(current)
            }
        }
        return current.copy(totalBytes = current.downloadedBytes)
    }
    private fun loadVodPlaylist(address: String, headers: Map<String, String>): HlsPlaylist {
        var playlistUrl = address
        repeat(3) {
            val playlist = fetchText(playlistUrl, headers)
            val master = parseMasterPlaylist(playlist, playlistUrl)
            if (master != null) {
                playlistUrl = master
                return@repeat
            }
            return parseMediaPlaylist(playlist, playlistUrl)
        }
        error("HLS playlist nesting is too deep.")
    }

    private fun parseMasterPlaylist(text: String, baseUrl: String): String? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        var best: Pair<Long, String>? = null
        var bandwidth = -1L
        for (line in lines) {
            if (line.startsWith("#EXT-X-STREAM-INF:", true)) {
                bandwidth = Regex("(?:^|,)\\s*BANDWIDTH=(\\d+)", RegexOption.IGNORE_CASE)
                    .find(line.substringAfter(':'))?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
            } else if (!line.startsWith('#') && bandwidth >= 0L) {
                if (best == null || bandwidth > best.first) best = bandwidth to resolve(baseUrl, line)
                bandwidth = -1L
            }
        }
        return best?.second
    }

    private fun parseMediaPlaylist(text: String, baseUrl: String): HlsPlaylist {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        require(lines.firstOrNull()?.startsWith("#EXTM3U", true) == true) { "Invalid HLS playlist." }
        require(lines.any { it.equals("#EXT-X-ENDLIST", true) } || lines.any { it.equals("#EXT-X-PLAYLIST-TYPE:VOD", true) }) {
            "Only completed HLS VOD playlists can be downloaded."
        }
        var mediaSequence = 0L
        var currentKey: HlsKey? = null
        var pendingRange: HlsByteRange? = null
        var initialization: HlsResource? = null
        val segments = mutableListOf<HlsSegment>()
        var previousRangeUrl: String? = null
        var previousRange: HlsByteRange? = null
        for (line in lines) {
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:", true) -> mediaSequence = line.substringAfter(':').toLongOrNull() ?: 0L
                line.startsWith("#EXT-X-KEY:", true) -> currentKey = parseKey(line.substringAfter(':'), baseUrl)
                line.startsWith("#EXT-X-MAP:", true) -> {
                    val attrs = parseAttributes(line.substringAfter(':'))
                    val mapUrl = attrs["URI"] ?: error("Missing HLS init segment.")
                    initialization = HlsResource(resolve(baseUrl, mapUrl), attrs["BYTERANGE"]?.let(::parseByteRange), currentKey)
                }
                line.startsWith("#EXT-X-BYTERANGE:", true) -> pendingRange = parseByteRange(line.substringAfter(':'))
                !line.startsWith('#') -> {
                    val segmentUrl = resolve(baseUrl, line)
                    val range = pendingRange?.let { value ->
                        val implicitOffset = if (previousRangeUrl == segmentUrl) previousRange?.let { it.offset?.plus(it.length) } else null
                        value.copy(offset = value.offset ?: implicitOffset ?: error("Missing HLS byte-range offset."))
                    }
                    segments.add(HlsSegment(HlsResource(segmentUrl, range, currentKey), initialization))
                    if (range != null) {
                        previousRangeUrl = segmentUrl
                        previousRange = range
                    } else {
                        previousRangeUrl = null
                        previousRange = null
                    }
                    pendingRange = null
                }
            }
        }
        require(segments.isNotEmpty()) { "The HLS playlist contains no media segments." }
        val signature = MessageDigest.getInstance("SHA-256").digest((baseUrl + text).toByteArray())
            .joinToString("") { "%02x".format(it) }
        return HlsPlaylist(mediaSequence, signature, segments)
    }

    private fun parseKey(value: String, baseUrl: String): HlsKey? {
        val attrs = parseAttributes(value)
        val method = attrs["METHOD"]?.uppercase() ?: return null
        if (method == "NONE") return null
        require(method == "AES-128") { "This HLS playlist uses unsupported encryption ($method)." }
        val keyUri = attrs["URI"] ?: error("The HLS encryption key URL is missing.")
        val iv = attrs["IV"]?.let(::parseIv)
        return HlsKey(resolve(baseUrl, keyUri), iv)
    }

    private fun parseAttributes(value: String): Map<String, String> {
        val matches = Regex("([A-Za-z0-9-]+)=((?:\"[^\"]*\")|[^,]*)").findAll(value)
        return matches.associate { match ->
            match.groupValues[1].uppercase() to match.groupValues[2].trim().removeSurrounding("\"")
        }
    }

    private fun parseIv(value: String): ByteArray {
        val hex = value.removePrefix("0x").removePrefix("0X").padStart(32, '0')
        require(hex.length <= 32 && hex.matches(Regex("[0-9a-fA-F]+"))) { "Invalid HLS initialization vector." }
        val padded = hex.padStart(32, '0')
        return ByteArray(16) { index -> padded.substring(index * 2, index * 2 + 2).toInt(16).toByte() }
    }

    private fun parseByteRange(value: String): HlsByteRange {
        val parts = value.trim().split('@', limit = 2)
        val length = parts[0].toLongOrNull()?.takeIf { it > 0L } ?: error("Invalid HLS byte range.")
        return HlsByteRange(length, parts.getOrNull(1)?.toLongOrNull())
    }

    private fun resolve(base: String, value: String): String = URL(URL(base), value).toString()

    private fun fetchText(address: String, headers: Map<String, String>): String =
        fetchBytes(address, headers, maxBytes = MAX_PLAYLIST_BYTES).toString(Charsets.UTF_8)

    private fun fetchBytes(
        address: String,
        headers: Map<String, String>,
        byteRange: HlsByteRange? = null,
        maxBytes: Int = MAX_SEGMENT_BYTES,
    ): ByteArray {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", USER_AGENT)
            headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
            byteRange?.let {
                val offset = it.offset ?: 0L
                require(offset >= 0L && it.length > 0L && offset <= Long.MAX_VALUE - it.length) { "Invalid HLS byte range." }
                val end = offset + it.length - 1L
                connection.setRequestProperty("Range", "bytes=$offset-$end")
            }
            val status = connection.responseCode
            require(status in 200..299) { "HLS request failed with HTTP $status." }
            val output = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= maxBytes) { "HLS resource is too large." }
                    output.write(buffer, 0, count)
                }
            }
            val result = output.toByteArray()
            if (byteRange != null && status == HttpURLConnection.HTTP_OK) {
                val fromLong = byteRange.offset ?: 0L
                require(fromLong < result.size && byteRange.length <= Int.MAX_VALUE) { "HLS server ignored a byte-range request." }
                val from = fromLong.toInt()
                val to = minOf(result.size, from + byteRange.length.toInt())
                require(from in 0 until result.size && to > from) { "HLS server ignored a byte-range request." }
                return result.copyOfRange(from, to)
            }
            if (byteRange != null) require(result.size.toLong() <= byteRange.length) { "HLS byte range response exceeded its requested length." }
            return result
        } finally {
            connection.disconnect()
        }
    }

    private fun decryptAes128(encrypted: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        require(encrypted.isNotEmpty() && encrypted.size % 16 == 0) { "Invalid encrypted HLS segment size." }
        return Cipher.getInstance("AES/CBC/PKCS5Padding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            doFinal(encrypted)
        }
    }

    private fun sequenceIv(sequence: Long): ByteArray = ByteArray(16).also { bytes ->
        var value = sequence
        for (index in 15 downTo 8) {
            bytes[index] = value.toByte()
            value = value ushr 8
        }
    }

    private data class HlsPlaylist(val mediaSequence: Long, val signature: String, val segments: List<HlsSegment>)
    private data class HlsSegment(val resource: HlsResource, val initialization: HlsResource?)
    private data class HlsResource(val url: String, val byteRange: HlsByteRange?, val key: HlsKey?)
    private data class HlsKey(val url: String, val iv: ByteArray?)
    private data class HlsByteRange(val length: Long, val offset: Long?)

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 45_000
    private const val MAX_PLAYLIST_BYTES = 4 * 1024 * 1024
    private const val MAX_SEGMENT_BYTES = 64 * 1024 * 1024
    private const val USER_AGENT = "AirFlix/Android"
}
