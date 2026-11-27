package dev.airflix.nativeapp

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import org.libtorrent4j.AlertListener
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.alerts.AddTorrentAlert
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.MetadataFailedAlert
import org.libtorrent4j.alerts.MetadataReceivedAlert
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.ConcurrentHashMap

internal data class NativeTorrentStream(
    val infoHash: String,
    val fileIndex: Int,
    val fileName: String,
    val title: String,
    val url: String,
    val saveDirectory: File,
)

/** Starts a libtorrent session and exposes selected files through HTTP range requests. */
internal class NativeTorrentManager(context: Context) {
    private val appContext = context.applicationContext
    private val rootDirectory = File(appContext.filesDir, "airflix-torrents")

    suspend fun open(
        magnetOrTorrentUrl: String,
        title: String = "",
        requestedFileIndex: Int? = null,
        metadataTimeoutSeconds: Long = 45,
    ): NativeTorrentStream = withContext(Dispatchers.IO) {
        require(magnetOrTorrentUrl.startsWith("magnet:", true) ||
            magnetOrTorrentUrl.startsWith("https://", true) ||
            magnetOrTorrentUrl.startsWith("http://", true)) {
            "The torrent source must be a magnet link or an HTTP(S) torrent URL."
        }
        require(metadataTimeoutSeconds in 10..120) { "The torrent metadata timeout is outside the supported range." }
        check(rootDirectory.exists() || rootDirectory.mkdirs()) { "Could not create the torrent cache directory." }

        val runtime = TorrentRuntime
        val session = runtime.ensureSession()
        val streamServer = runtime.ensureServer(session)
        val expectedHash = extractHexInfoHash(magnetOrTorrentUrl)
        val existing = expectedHash?.let { findHandle(session, it) }
        val handle = if (existing?.status()?.hasMetadata() == true) {
            existing
        } else {
            synchronized(runtime.lock) {
                waitForMetadata(session, magnetOrTorrentUrl, expectedHash, metadataTimeoutSeconds)
            }
        }

        val infoHash = handle.infoHash().toHex().lowercase()
        val torrentInfo = handle.torrentFile() ?: error("Torrent metadata is unavailable.")
        val files = torrentInfo.files()
        val fileIndex = requestedFileIndex ?: parseSelectionIndex(magnetOrTorrentUrl)
            ?: chooseVideoFile(files)
        require(fileIndex in 0 until files.numFiles()) { "The selected torrent file does not exist." }

        val fileName = files.filePath(fileIndex)
        require(isPlayableVideo(fileName)) { "The selected torrent file is not a supported video." }
        prioritizeFile(handle, torrentInfo.pieceLength().toLong(), files.fileOffset(fileIndex), fileIndex)

        val saveDirectory = runtime.saveDirectories[infoHash] ?: File(rootDirectory, infoHash)
        check(saveDirectory.exists() || saveDirectory.mkdirs()) { "Could not create the torrent download directory." }
        runtime.saveDirectories[infoHash] = saveDirectory
        streamServer.registerTorrent(infoHash, saveDirectory)

        NativeTorrentStream(
            infoHash = infoHash,
            fileIndex = fileIndex,
            fileName = fileName,
            title = title.ifBlank { File(fileName).nameWithoutExtension },
            url = "http://127.0.0.1:${streamServer.listeningPort}/stream/$infoHash/$fileIndex",
            saveDirectory = saveDirectory,
        )
    }

    suspend fun download(
        magnetOrTorrentUrl: String,
        title: String,
        destination: File,
        onProgress: (Long, Long) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val torrent = open(magnetOrTorrentUrl, title, metadataTimeoutSeconds = 90)
        val session = TorrentRuntime.session ?: error("Torrent session stopped.")
        val handle = findHandle(session, torrent.infoHash) ?: error("Torrent is no longer active.")
        val files = handle.torrentFile()?.files() ?: error("Torrent file list is unavailable.")
        val total = files.fileSize(torrent.fileIndex)
        val source = File(torrent.saveDirectory, torrent.fileName)
        while (source.length() < total) {
            val done = source.length().coerceAtMost(total)
            onProgress(done, total)
            check(handle.isValid) { "Torrent download was interrupted." }
            delay(500)
        }
        destination.parentFile?.let { check(it.exists() || it.mkdirs()) { "Could not create download directory." } }
        source.copyTo(destination, overwrite = true)
        onProgress(total, total)
    }

    suspend fun remove(infoHash: String, deleteFiles: Boolean = false) = withContext(Dispatchers.IO) {
        val runtime = TorrentRuntime
        val session = runtime.session ?: return@withContext
        val hash = infoHash.lowercase()
        val handle = findHandle(session, hash)
        if (handle != null) {
            runCatching { handle.pause() }
            runCatching { session.remove(handle) }
        }
        runtime.server?.unregisterTorrent(hash)
        val directory = runtime.saveDirectories.remove(hash)
        if (deleteFiles && directory != null) directory.deleteRecursively()
    }

    private fun waitForMetadata(
        session: SessionManager,
        magnetOrTorrentUrl: String,
        expectedHash: String?,
        timeoutSeconds: Long,
    ): TorrentHandle {
        val latch = CountDownLatch(1)
        val failed = AtomicReference<String?>(null)
        val foundHandle = AtomicReference<TorrentHandle?>(null)
        val listener = object : AlertListener {
            override fun types(): IntArray? = null

            override fun alert(alert: Alert<*>) {
                when (alert) {
                    is AddTorrentAlert -> {
                        if (alert.error().isError) {
                            failed.set(alert.error().toString())
                            latch.countDown()
                            return
                        }
                        val torrentHandle = alert.handle()
                        val hash = runCatching { torrentHandle.infoHash().toHex().lowercase() }.getOrNull()
                        if (expectedHash != null && hash != expectedHash) return
                        foundHandle.set(torrentHandle)
                        if (runCatching { torrentHandle.status().hasMetadata() }.getOrDefault(false)) latch.countDown()
                    }
                    is MetadataReceivedAlert -> {
                        val torrentHandle = alert.handle()
                        val hash = runCatching { torrentHandle.infoHash().toHex().lowercase() }.getOrNull()
                        if (expectedHash != null && hash != expectedHash) return
                        foundHandle.set(torrentHandle)
                        latch.countDown()
                    }
                    is MetadataFailedAlert -> {
                        val torrentHandle = alert.handle()
                        val hash = runCatching { torrentHandle.infoHash().toHex().lowercase() }.getOrNull()
                        if (expectedHash != null && hash != expectedHash) return
                        failed.set("Could not fetch torrent metadata.")
                        latch.countDown()
                    }
                }
            }
        }

        session.addListener(listener)
        var destination: File? = null
        try {
            val torrentDirectory = expectedHash?.let { TorrentRuntime.saveDirectories[it] }
                ?: File(rootDirectory, expectedHash ?: "pending-${System.nanoTime()}")
            destination = torrentDirectory
            check(torrentDirectory.exists() || torrentDirectory.mkdirs()) { "Could not create the torrent download directory." }
            if (expectedHash != null) TorrentRuntime.saveDirectories[expectedHash] = torrentDirectory
            session.download(magnetOrTorrentUrl, torrentDirectory, TorrentFlags.AUTO_MANAGED)

            val completed = latch.await(timeoutSeconds, TimeUnit.SECONDS)
            failed.get()?.let { error("Torrent metadata request failed: $it") }
            if (!completed) error("Timed out waiting for torrent metadata.")

            val handle = foundHandle.get()
                ?: expectedHash?.let { findHandle(session, it) }
                ?: error("Could not find the torrent after metadata was received.")
            check(handle.isValid && handle.status().hasMetadata()) { "Torrent metadata is no longer available." }
            val infoHash = handle.infoHash().toHex().lowercase()
            TorrentRuntime.saveDirectories[infoHash] = torrentDirectory
            return handle
        } catch (failure: InterruptedException) {
            Thread.currentThread().interrupt()
            foundHandle.get()?.let { handle ->
                runCatching { handle.pause() }
                runCatching { session.remove(handle) }
            }
            expectedHash?.let { TorrentRuntime.saveDirectories.remove(it) }
            destination?.deleteRecursively()
            throw IOException("Waiting for torrent metadata was interrupted.", failure)
        } catch (failure: Exception) {
            foundHandle.get()?.let { handle ->
                runCatching { handle.pause() }
                runCatching { session.remove(handle) }
            }
            expectedHash?.let { TorrentRuntime.saveDirectories.remove(it) }
            destination?.deleteRecursively()
            throw failure
        } finally {
            session.removeListener(listener)
        }
    }

    private fun prioritizeFile(handle: TorrentHandle, pieceLength: Long, fileOffset: Long, fileIndex: Int) {
        if (pieceLength <= 0L) return
        runCatching {
            handle.unsetFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
            val torrentInfo = handle.torrentFile() ?: return
            val fileStorage = torrentInfo.files()
            val priorities = Priority.array(Priority.IGNORE, fileStorage.numFiles())
            if (fileIndex in 0 until fileStorage.numFiles()) {
                priorities[fileIndex] = Priority.TOP_PRIORITY
                handle.prioritizeFiles(priorities)
            }
            val pieceIndex = (fileOffset / pieceLength).toInt()
            if (!handle.havePiece(pieceIndex)) {
                handle.piecePriority(pieceIndex, Priority.TOP_PRIORITY)
                handle.setPieceDeadline(pieceIndex, 1000)
            }
        }
    }

    private fun chooseVideoFile(files: org.libtorrent4j.FileStorage): Int {
        var bestIndex = -1
        var bestSize = -1L
        for (index in 0 until files.numFiles()) {
            val path = files.filePath(index)
            if (!isPlayableVideo(path)) continue
            val size = files.fileSize(index)
            if (size > bestSize) {
                bestIndex = index
                bestSize = size
            }
        }
        require(bestIndex >= 0) { "This torrent does not contain a supported video file." }
        return bestIndex
    }

    private fun findHandle(session: SessionManager, hash: String): TorrentHandle? =
        runCatching { session.find(Sha1Hash.parseHex(hash)) }.getOrNull()?.takeIf { it.isValid }

    private fun extractHexInfoHash(source: String): String? =
        Regex("btih:([a-fA-F0-9]{40})", RegexOption.IGNORE_CASE)
            .find(source)?.groupValues?.get(1)?.lowercase()

    private fun parseSelectionIndex(source: String): Int? {
        val query = source.substringAfter('?', "").substringBefore('#')
        return query.split('&').firstNotNullOfOrNull { part ->
            val pair = part.split('=', limit = 2)
            if (pair.size != 2 || pair[0] != "so") return@firstNotNullOfOrNull null
            URLDecoder.decode(pair[1], Charsets.UTF_8.name()).toIntOrNull()
        }?.takeIf { it >= 0 }
    }

    private fun isPlayableVideo(path: String): Boolean =
        File(path).extension.lowercase() in VIDEO_EXTENSIONS

    private fun TorrentRuntime.ensureSession(): SessionManager = synchronized(lock) {
        session?.takeIf { it.isRunning }?.let { return@synchronized it }
        val settings = SettingsPack().apply {
            setEnableDht(true)
            setEnableLsd(true)
            listenInterfaces("0.0.0.0:6881,0.0.0.0:6891")
            setDhtBootstrapNodes(
                "router.bittorrent.com:6881,dht.transmissionbt.com:6881,router.utorrent.com:6881,dht.aelitis.com:6881",
            )
        }
        SessionManager(false).also { manager ->
            manager.start(SessionParams(settings))
            session = manager
        }
    }

    private fun TorrentRuntime.ensureServer(session: SessionManager): TorrentStreamServer = synchronized(lock) {
        server?.let { return@synchronized it }
        TorrentStreamServer().also { streamServer ->
            streamServer.sessionManager = session
            streamServer.start()
            server = streamServer
        }
    }

    companion object {
        private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "avi", "webm", "mov", "m4v", "ts", "flv", "wmv")
    }
}

private object TorrentRuntime {
    val lock = Any()
    val saveDirectories = ConcurrentHashMap<String, File>()
    var session: SessionManager? = null
    var server: TorrentStreamServer? = null
}
