package dev.airflix.nativeapp

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import android.os.Environment
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal enum class NativeDownloadKind { HTTP, HLS, TORRENT }
internal enum class NativeDownloadStatus { QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED, CANCELED }

internal data class NativeDownloadRecord(
    val id: String,
    val title: String,
    val url: String,
    val headers: Map<String, String>,
    val localPath: String,
    val kind: NativeDownloadKind,
    val status: NativeDownloadStatus,
    val createdAt: Long,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val segment: Int = 0,
    val totalSegments: Int = 0,
    val validator: String = "",
    val error: String = "",
    val workId: String = "",
    val torrentHash: String? = null,
    val artwork: String = "",
)

internal val NativeDownloadRecord.progressFraction: Float?
    get() = when {
        totalBytes > 0 -> (downloadedBytes.toDouble() / totalBytes).toFloat().coerceIn(0f, 1f)
        totalSegments > 0 -> (segment.toFloat() / totalSegments).coerceIn(0f, 1f)
        else -> null
    }

internal val NativeDownloadRecord.percent: Int?
    get() = progressFraction?.let { (100f * it).toInt() }

private fun megabytes(bytes: Long) = "%.2f MB".format(java.util.Locale.getDefault(), bytes / 1_000_000.0)

internal val NativeDownloadRecord.transferText: String
    get() {
        val progress = percent?.let { if (it == 0 && (progressFraction ?: 0f) > 0f) "<1%" else "$it%" }
        val size = megabytes(downloadedBytes) +
            if (totalBytes > 0) " / ${megabytes(totalBytes)}" else " · total unknown"
        return listOfNotNull(progress, size).joinToString(" · ")
    }

internal val NativeDownloadRecord.statusText: String
    get() = when (status) {
        NativeDownloadStatus.DOWNLOADING -> "Downloading · $transferText"
        NativeDownloadStatus.QUEUED -> if (error.isBlank()) "Queued" else "Waiting to retry · $error"
        NativeDownloadStatus.PAUSED -> "Paused · $transferText"
        NativeDownloadStatus.COMPLETED -> "Downloaded · ${megabytes(downloadedBytes)}"
        NativeDownloadStatus.FAILED -> "Failed · $error"
        NativeDownloadStatus.CANCELED -> "Canceled"
    }

/** Persistent resumable HTTP, HLS, and torrent download queue. */
internal class NativeDownloadRepository(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val workManager = WorkManager.getInstance(appContext)

    /** Enqueue a stream and preserve its original URL when playback resolved a torrent to loopback. */
    fun enqueue(title: String, source: Source, artwork: String = ""): NativeDownloadRecord {
        val originalUrl = source.originalUrl.ifBlank { source.url }
        val parsed = Uri.parse(originalUrl)
        val torrent = source.torrentHash != null || parsed.scheme.equals("magnet", true) ||
            parsed.path.orEmpty().endsWith(".torrent", true)
        val hls = source.type.equals("hls", true) || source.type.equals("m3u8", true) ||
            originalUrl.substringBefore('?').substringBefore('#').endsWith(".m3u8", true)
        val kind = when {
            torrent -> NativeDownloadKind.TORRENT
            hls -> NativeDownloadKind.HLS
            else -> NativeDownloadKind.HTTP
        }
        require(torrent || parsed.scheme == "http" || parsed.scheme == "https") {
            "Downloads need a direct HTTP(S) stream or torrent link."
        }
        val extension = when (kind) {
            NativeDownloadKind.HTTP -> extensionFor(originalUrl)
            NativeDownloadKind.HLS, NativeDownloadKind.TORRENT -> "mp4"
        }
        val record = synchronized(lock) {
            val records = readRecords()
            val current = records.firstOrNull { it.url == originalUrl && it.status in ACTIVE_STATUSES }
            if (current != null) {
                if (current.artwork.isNotBlank() || artwork.isBlank()) return current
                val enriched = current.copy(artwork = artwork)
                saveRecords(records.map { if (it.id == current.id) enriched else it })
                return enriched
            }
            NativeDownloadRecord(
                id = UUID.randomUUID().toString(),
                title = title,
                url = originalUrl,
                headers = source.headers.toMap(),
                localPath = outputFile(title, extension).absolutePath,
                kind = kind,
                status = NativeDownloadStatus.QUEUED,
                createdAt = System.currentTimeMillis(),
                torrentHash = source.torrentHash ?: magnetHash(originalUrl),
                artwork = artwork,
            ).also { saveRecords(records + it) }
        }
        enqueueWork(record.id)
        return record
    }

    fun queueHttp(title: String, url: String, headers: Map<String, String> = emptyMap()): NativeDownloadRecord =
        enqueue(title, Source(title, url, headers))

    fun list(): List<NativeDownloadRecord> =
        synchronized(lock) { readRecords().sortedByDescending { it.createdAt } }

    fun observe() = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_RECORDS) trySend(list())
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        trySend(list())
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate()

    fun pause(id: String): Boolean = changeStatus(id, NativeDownloadStatus.PAUSED)

    /** Requeue a paused or failed item while keeping its HTTP prefix or completed HLS segments. */
    fun resume(id: String): Boolean {
        val record = record(id) ?: return false
        if (record.status !in setOf(NativeDownloadStatus.PAUSED, NativeDownloadStatus.FAILED, NativeDownloadStatus.CANCELED)) return false
        update(record.copy(status = NativeDownloadStatus.QUEUED, error = "", workId = ""))
        enqueueWork(id)
        return true
    }

    fun cancel(id: String): Boolean = changeStatus(id, NativeDownloadStatus.CANCELED, "Download canceled")

    fun remove(id: String, deleteFile: Boolean = true): Boolean {
        val record = synchronized(lock) {
            val rows = readRecords()
            val found = rows.firstOrNull { it.id == id } ?: return false
            saveRecords(rows.filterNot { it.id == id })
            found
        }
        runCatching { workManager.cancelUniqueWork(workName(id)) }
        if (deleteFile) {
            File(record.localPath).delete()
            File(partialPath(record.localPath)).delete()
            File(record.localPath).parentFile?.listFiles()
                ?.filter { it.name.startsWith(File(record.localPath).nameWithoutExtension) && it.name.endsWith(".partial") }
                ?.forEach { it.delete() }
        }
        return true
    }

    internal fun record(id: String): NativeDownloadRecord? =
        synchronized(lock) { readRecords().firstOrNull { it.id == id } }

    internal suspend fun execute(id: String): NativeDownloadRecord {
        val initial = record(id) ?: error("Download was removed.")
        if (initial.status in setOf(NativeDownloadStatus.PAUSED, NativeDownloadStatus.CANCELED)) return initial
        update(initial.copy(status = NativeDownloadStatus.DOWNLOADING, error = ""))
        val current = when (initial.kind) {
            NativeDownloadKind.HTTP -> transferHttp(initial)
            NativeDownloadKind.HLS -> HlsVideoDownload.transfer(initial.copy(status = NativeDownloadStatus.DOWNLOADING), ::update)
            NativeDownloadKind.TORRENT -> transferTorrent(initial)
        }
        return current.copy(status = NativeDownloadStatus.COMPLETED, error = "").also(::update)
    }

    internal fun fail(id: String, message: String) {
        record(id)?.let { update(it.copy(status = NativeDownloadStatus.FAILED, error = message)) }
    }

    internal fun markRetry(id: String, message: String) {
        record(id)?.takeIf { it.status == NativeDownloadStatus.DOWNLOADING }?.let {
            update(it.copy(status = NativeDownloadStatus.QUEUED, error = message))
        }
    }

    private suspend fun transferHttp(record: NativeDownloadRecord): NativeDownloadRecord = withContext(Dispatchers.IO) {
        val finalFile = File(record.localPath)
        val partial = File(partialPath(record.localPath))
        check(partial.parentFile?.exists() == true || partial.parentFile?.mkdirs() == true) {
            "Could not create the download folder."
        }
        var offset = partial.length()
        val connection = URL(record.url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", USER_AGENT)
            record.headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            if (offset > 0) {
                connection.setRequestProperty("Range", "bytes=$offset-")
                record.validator.takeIf { it.isNotBlank() }?.let { connection.setRequestProperty("If-Range", it) }
            }
            val status = connection.responseCode
            require(status in 200..299) { "Download request failed with HTTP $status." }
            val validator = connection.getHeaderField("ETag")?.takeIf { it.isNotBlank() }
                ?: connection.getHeaderField("Last-Modified").orEmpty()
            val append = offset > 0 && status == HttpURLConnection.HTTP_PARTIAL
            if (append) {
                val start = connection.getHeaderField("Content-Range")
                    ?.substringAfter("bytes ")?.substringBefore('-')?.toLongOrNull()
                require(start == offset) { "The server returned an invalid resume range." }
            } else {
                offset = 0L
                partial.delete()
            }
            val responseLength = connection.contentLengthLong
            val total = if (append && responseLength >= 0L) offset + responseLength else responseLength
            var current = record.copy(status = NativeDownloadStatus.DOWNLOADING, downloadedBytes = offset, totalBytes = total, validator = validator)
            update(current)
            var checkpointAt = offset
            var checkpointTime = android.os.SystemClock.elapsedRealtime()
            FileOutputStream(partial, append).buffered().use { output ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (this@NativeDownloadRepository.record(record.id)?.status != NativeDownloadStatus.DOWNLOADING) {
                            throw CancellationException("Download paused or canceled.")
                        }
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        offset += count
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (offset - checkpointAt >= CHECKPOINT_BYTES || now - checkpointTime >= 750) {
                            checkpointTime = now
                            output.flush()
                            checkpointAt = offset
                            current = current.copy(downloadedBytes = offset, totalBytes = total)
                            update(current)
                        }
                    }
                }
            }
            check(total < 0 || offset == total) { "Download stopped before the full file arrived." }
            current = current.copy(
                downloadedBytes = offset,
                totalBytes = if (total > 0L) total else offset,
            )
            update(current)
            check(partial.renameTo(finalFile) || copyIntoFinal(partial, finalFile)) {
                "Could not save the completed download."
            }
            current.copy(localPath = finalFile.absolutePath)
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun transferTorrent(record: NativeDownloadRecord): NativeDownloadRecord = withContext(Dispatchers.IO) {
        val partial = File(partialPath(record.localPath))
        partial.parentFile?.mkdirs()
        NativeTorrentManager(appContext).download(
            magnetOrTorrentUrl = record.url,
            title = record.title,
            destination = partial,
            onProgress = { done, total ->
                val latest = record(record.id) ?: return@download
                update(latest.copy(downloadedBytes = done, totalBytes = total, status = NativeDownloadStatus.DOWNLOADING))
            },
        )
        check(partial.isFile && partial.length() > 0L) { "Torrent download did not produce a video file." }
        val finalFile = File(record.localPath)
        check(partial.renameTo(finalFile) || copyIntoFinal(partial, finalFile)) {
            "Could not save the completed torrent file."
        }
        record.copy(localPath = finalFile.absolutePath, downloadedBytes = finalFile.length(), totalBytes = finalFile.length())
    }

    private fun changeStatus(id: String, status: NativeDownloadStatus, error: String = ""): Boolean {
        val record = record(id) ?: return false
        if (record.status !in ACTIVE_STATUSES) return false
        update(record.copy(status = status, error = error))
        if (record.workId.isNotBlank()) {
            runCatching { workManager.cancelWorkById(UUID.fromString(record.workId)) }
        }
        return true
    }

    private fun enqueueWork(id: String) {
        val request = OneTimeWorkRequestBuilder<NativeDownloadWorker>()
            .setInputData(Data.Builder().putString(INPUT_ID, id).build())
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .addTag(WORK_TAG)
            .build()
        record(id)?.let { update(it.copy(workId = request.id.toString())) }
        workManager.enqueueUniqueWork(workName(id), ExistingWorkPolicy.REPLACE, request)
    }

    private fun outputFile(title: String, extension: String): File {
        val safe = title.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().take(70).ifBlank { "AirFlix" }
        val directory = appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: File(appContext.filesDir, "downloads")
        return File(directory, "${safe}_${System.currentTimeMillis()}.$extension")
    }

    private fun extensionFor(address: String): String {
        val extension = URL(address).path.substringAfterLast('/', "").substringAfterLast('.', "mp4")
        return extension.takeIf { it.matches(Regex("[A-Za-z0-9]{1,8}")) }?.lowercase() ?: "mp4"
    }

    private fun partialPath(path: String) = "$path.partial"
    private fun copyIntoFinal(source: File, destination: File): Boolean = runCatching {
        source.copyTo(destination, overwrite = true)
        source.delete()
    }.getOrDefault(false)

    private fun magnetHash(url: String): String? =
        Regex("btih:([A-Fa-f0-9]{40})", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)?.lowercase()

    private fun validateHttpUrl(address: String) {
        val url = URL(address)
        require(url.protocol == "https" || url.protocol == "http") { "Download links must use HTTP or HTTPS." }
        require(url.userInfo == null) { "Download URL credentials are not supported." }
    }

    private fun update(record: NativeDownloadRecord) = synchronized(lock) {
        val rows = readRecords().toMutableList()
        val index = rows.indexOfFirst { it.id == record.id }
        if (index < 0) return@synchronized
        rows[index] = record.copy(artwork = record.artwork.ifBlank { rows[index].artwork })
        saveRecords(rows)
    }

    private fun readRecords(): List<NativeDownloadRecord> {
        val raw = preferences.getString(KEY_RECORDS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val row = array.optJSONObject(index) ?: return@mapNotNull null
                NativeDownloadRecord(
                    id = row.getString("id"),
                    title = row.optString("title"),
                    url = row.optString("url"),
                    headers = row.optJSONObject("headers")?.let { objectValue ->
                        buildMap {
                            val keys = objectValue.keys()
                            while (keys.hasNext()) {
                                val key = keys.next()
                                put(key, objectValue.optString(key))
                            }
                        }
                    }.orEmpty(),
                    localPath = row.optString("localPath"),
                    kind = runCatching { NativeDownloadKind.valueOf(row.optString("kind")) }.getOrDefault(NativeDownloadKind.HTTP),
                    status = runCatching { NativeDownloadStatus.valueOf(row.optString("status")) }.getOrDefault(NativeDownloadStatus.FAILED),
                    createdAt = row.optLong("createdAt"),
                    downloadedBytes = row.optLong("downloadedBytes"),
                    totalBytes = row.optLong("totalBytes", -1L),
                    segment = row.optInt("segment"),
                    totalSegments = row.optInt("totalSegments"),
                    validator = row.optString("validator"),
                    error = row.optString("error"),
                    workId = row.optString("workId"),
                    torrentHash = row.optString("torrentHash").takeIf { it.isNotBlank() && it != "null" },
                    artwork = row.optString("artwork").takeUnless { it == "null" }.orEmpty(),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveRecords(records: List<NativeDownloadRecord>) {
        val array = JSONArray()
        records.forEach { record ->
            val headers = JSONObject().apply { record.headers.forEach { (name, value) -> put(name, value) } }
            array.put(JSONObject()
                .put("id", record.id)
                .put("title", record.title)
                .put("url", record.url)
                .put("headers", headers)
                .put("localPath", record.localPath)
                .put("kind", record.kind.name)
                .put("status", record.status.name)
                .put("createdAt", record.createdAt)
                .put("downloadedBytes", record.downloadedBytes)
                .put("totalBytes", record.totalBytes)
                .put("segment", record.segment)
                .put("totalSegments", record.totalSegments)
                .put("validator", record.validator)
                .put("error", record.error)
                .put("workId", record.workId)
                .put("artwork", record.artwork)
                .put("torrentHash", record.torrentHash ?: JSONObject.NULL))
        }
        check(preferences.edit().putString(KEY_RECORDS, array.toString()).commit()) {
            "Could not save download history."
        }
    }

    companion object {
        private val lock = Any()
        const val INPUT_ID = "downloadId"
        const val WORK_TAG = "airflix-download"
        const val PREFERENCES = "native-downloads"
        const val KEY_RECORDS = "records"
        const val CONNECT_TIMEOUT_MS = 20_000
        const val READ_TIMEOUT_MS = 45_000
        const val CHECKPOINT_BYTES = 512 * 1024L
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        private val ACTIVE_STATUSES = setOf(NativeDownloadStatus.QUEUED, NativeDownloadStatus.DOWNLOADING, NativeDownloadStatus.PAUSED)
        private fun workName(id: String) = "airflix-download-$id"
    }
}

