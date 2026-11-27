package dev.airflix.nativeapp.ui.screens

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.airflix.nativeapp.*
import fi.iki.elonen.NanoHTTPD
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WatchPlaybackTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun until(label: String, timeoutMs: Long = 20_000, predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (predicate()) return
            SystemClock.sleep(80)
        }
        val labels =
            nodes(instrumentation.uiAutomation.rootInActiveWindow)
                .mapNotNull { it.text ?: it.contentDescription }
                .take(45)
                .joinToString()
        fail("Timed out waiting for $label. Visible UI: $labels")
    }

    private fun nodes(node: AccessibilityNodeInfo?): Sequence<AccessibilityNodeInfo> = sequence {
        if (node != null) {
            yield(node)
            for (i in 0 until node.childCount) yieldAll(nodes(node.getChild(i)))
        }
    }

    private fun click(label: String, scrollToRow: Boolean = false) {
        until(label) {
            val root = instrumentation.uiAutomation.rootInActiveWindow ?: return@until false
            val confirmation =
                nodes(root).firstOrNull {
                    it.text?.toString()?.equals("Got it", true) == true && it.isClickable
                }
            if (root.packageName?.toString() == "com.android.systemui" && confirmation != null) {
                confirmation.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                return@until false
            }
            val node =
                nodes(root).lastOrNull {
                    it.isVisibleToUser &&
                        (it.text?.lines()?.any { line -> line.trim() == label } == true ||
                            it.contentDescription?.toString() == label)
                }
            if (node == null) {
                if (scrollToRow) {
                    nodes(root).lastOrNull { it.isScrollable }
                        ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                }
                return@until false
            }
            generateSequence(node) { it.parent }
                .firstOrNull { it.isClickable && it.isEnabled }
                ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
    }

    private fun player(view: View): Player? {
        if (view is PlayerView) return view.player
        if (view is ViewGroup)
            for (i in 0 until view.childCount) player(view.getChildAt(i))?.let {
                return it
            }
        return null
    }

    @Test
    fun localPlaybackStartsAtTheSavedPosition() {
        val app = instrumentation.targetContext
        val clip = File.createTempFile("continue-watching", ".mp4", app.cacheDir)
        val address = android.net.Uri.fromFile(clip).toString()
        val progress = PlaybackProgress(app)
        val wasEnabled = progress.snapshot().enabled
        try {
            if (!wasEnabled) progress.setEnabled(true)
            instrumentation.context.assets.open("transport.mp4").use { input ->
                clip.outputStream().use(input::copyTo)
            }
            progress.save(address, 15_000L, 50_000L, ResumeMedia.Local("Resume test", "", address))
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        WatchPlayerHost { NativePlayerDialog(Source("Resume test", address), {}) }
                    }
                }
                var firstPosition: Long? = null
                until("resumed local video") {
                    scenario.onActivity { activity ->
                        val engine = player(activity.window.decorView)
                        if (engine?.playbackState == Player.STATE_READY) firstPosition = engine.currentPosition
                    }
                    firstPosition != null
                }
                assertTrue("Initial position was $firstPosition", firstPosition!! in 15_000L..25_000L)
            }
        } finally {
            progress.remove(address)
            if (!wasEnabled) progress.setEnabled(false)
            clip.delete()
        }
    }

    @Test
    fun surroundAudioUsesFfmpegAndReachesTheAudioOutput() {
        val clip = File.createTempFile("watch-surround", ".mp4", instrumentation.targetContext.cacheDir)
        try {
            instrumentation.context.assets.open("surround-eac3.mp4").use { input ->
                clip.outputStream().use(input::copyTo)
            }
            val decoder = AtomicReference<String>()
            val audioPlaying = CountDownLatch(1)
            val listener = object : AnalyticsListener {
                override fun onAudioDecoderInitialized(
                    eventTime: AnalyticsListener.EventTime,
                    decoderName: String,
                    initializedTimestampMs: Long,
                    initializationDurationMs: Long,
                ) {
                    decoder.set(decoderName)
                }

                override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) {
                    audioPlaying.countDown()
                }
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        NativeStreamPlayer(
                            url = android.net.Uri.fromFile(clip).toString(),
                            modifier = Modifier.fillMaxSize(),
                            onPlayerReady = { (it as? ExoPlayer)?.addAnalyticsListener(listener) },
                        )
                    }
                }
                assertTrue("E-AC-3 audio advances through the audio output", audioPlaying.await(15, TimeUnit.SECONDS))
                assertTrue("Expected FFmpeg audio decoder, got ${decoder.get()}", decoder.get()?.contains("ffmpeg", true) == true)
                scenario.onActivity { activity ->
                    val tracks = player(activity.window.decorView)?.currentTracks?.groups.orEmpty()
                    assertTrue(tracks.any { group ->
                        group.type == C.TRACK_TYPE_AUDIO && (0 until group.length).any { index ->
                            val format = group.getTrackFormat(index)
                            group.isTrackSelected(index) && format.sampleMimeType == MimeTypes.AUDIO_E_AC3 && format.channelCount == 6
                        }
                    })
                }
            }
        } finally {
            clip.delete()
        }
    }

    @Test
    fun playerDownloadShowsTransferNotificationAndPlaysFromDownloadsTab() {
        val app = instrumentation.targetContext
        if (android.os.Build.VERSION.SDK_INT >= 33)
            instrumentation.uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        val bytes = instrumentation.context.assets.open("transport.mp4").use { it.readBytes() } +
            java.nio.ByteBuffer.allocate(1024 * 1024).apply {
                putInt(capacity())
                put("free".toByteArray())
            }.array()
        val release = java.util.concurrent.CountDownLatch(1)
        val server = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response {
                if (session.headers["x-download-token"] != "allowed")
                    return newFixedLengthResponse(Response.Status.FORBIDDEN, "text/plain", "Missing header")
                val stream = object : java.io.ByteArrayInputStream(bytes) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (session.headers["user-agent"] == NativeDownloadRepository.USER_AGENT && pos >= 640 * 1024)
                            release.await(60, java.util.concurrent.TimeUnit.SECONDS)
                        return super.read(b, off, len)
                    }
                }
                return newFixedLengthResponse(Response.Status.OK, "video/mp4", stream, bytes.size.toLong())
            }
        }
        server.start()
        val source = Source("Test server", "http://127.0.0.1:${server.listeningPort}/video.mp4",
            headers = mapOf("X-Download-Token" to "allowed"), mediaTitle = "Download test episode")
        val downloads = NativeDownloadRepository(app)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent { WatchPlayerHost { NativePlayerDialog(source, {}) } }
                }
                click("Download")
                click("Test server")
                until("player byte progress") {
                    nodes(instrumentation.uiAutomation.rootInActiveWindow).any { it.text?.contains("Downloading ·") == true && it.text?.contains("MB /") == true }
                }
                val manager = app.getSystemService(android.app.NotificationManager::class.java)
                until("system notification with progress and size") {
                    manager.activeNotifications.any {
                        val extras = it.notification.extras
                        extras.getString(android.app.Notification.EXTRA_TITLE) == source.mediaTitle &&
                            extras.getInt(android.app.Notification.EXTRA_PROGRESS) in 1..99 &&
                            extras.getInt(android.app.Notification.EXTRA_PROGRESS_MAX) == 100 &&
                            extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString().contains("MB /")
                    }
                }
                scenario.onActivity { activity -> activity.setContent { AirFlixApp() } }
                click("Downloads")
                until("active transfer card") {
                    nodes(instrumentation.uiAutomation.rootInActiveWindow).any { it.text?.contains("Downloading ·") == true }
                }
                release.countDown()
                until("downloaded file") { downloads.list().any { it.url == source.url && it.status == NativeDownloadStatus.COMPLETED } }
                val file = File(downloads.list().first { it.url == source.url }.localPath)
                assertArrayEquals(bytes, file.readBytes())
                server.stop()
                click("Play")
                until("decoded from Downloads tab") {
                    var ready = false
                    scenario.onActivity {
                        ready = player(it.window.decorView)?.let { player ->
                            player.isPlaying && player.currentPosition > 0 && player.currentMediaItem?.localConfiguration?.uri?.path == file.absolutePath
                        } == true
                    }
                    ready
                }
            }
        } finally {
            release.countDown()
            server.stop()
            downloads.list().filter { it.url == source.url }.forEach { downloads.remove(it.id) }
        }
    }

    @Test
    fun videoAndTitleFollowAHeldFingerAndAmbientTracksDecodedFrames() {
        val app = instrumentation.targetContext
        val clip = File.createTempFile("watch-motion", ".mp4", app.cacheDir)
        try {
            instrumentation.context.assets.open("ambient-cuts.mp4").use { input ->
                clip.outputStream().use(input::copyTo)
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        WatchPlayerHost {
                            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Magenta))
                            NativePlayerDialog(Source("Gesture test", android.net.Uri.fromFile(clip).toString()), {})
                        }
                    }
                }
                fun videoBounds(): android.graphics.Rect {
                    val bounds = android.graphics.Rect()
                    scenario.onActivity { activity ->
                        fun locate(view: View) {
                            if (view is PlayerView) view.getGlobalVisibleRect(bounds)
                            else if (view is ViewGroup) for (i in 0 until view.childCount) locate(view.getChildAt(i))
                        }
                        locate(activity.window.decorView)
                    }
                    return bounds
                }
                until("decoded clip") {
                    var ready = false
                    scenario.onActivity { ready = player(it.window.decorView)?.videoSize?.width == 160 }
                    ready
                }
                scenario.onActivity { player(it.window.decorView)?.pause() }
                val base = videoBounds()
                assertTrue("Status bar is visible above the player", base.top > 0)
                val screenshot = instrumentation.uiAutomation.takeScreenshot()
                assertEquals("Status bar covers underlying artwork", android.graphics.Color.BLACK,
                    screenshot.getPixel(base.width() / 3, base.top / 2))
                screenshot.recycle()
                val x = base.centerX()
                val distance = base.width() / 3
                fun holdAndReverse(y: Int, verify: (android.graphics.Rect) -> Unit) {
                    val start = SystemClock.uptimeMillis()
                    fun send(action: Int, offset: Int) {
                        val e = android.view.MotionEvent.obtain(start, SystemClock.uptimeMillis(), action,
                            x.toFloat(), (y + offset).toFloat(), 0)
                        e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                        try { instrumentation.uiAutomation.injectInputEvent(e, true) } finally { e.recycle() }
                    }
                    send(android.view.MotionEvent.ACTION_DOWN, 0)
                    for (step in 1..8) send(android.view.MotionEvent.ACTION_MOVE, distance * step / 8)
                    SystemClock.sleep(150)
                    val held = videoBounds()
                    verify(held)
                    SystemClock.sleep(320)
                    assertEquals("Player stays under a stationary finger", held, videoBounds())
                    for (step in 7 downTo 0) send(android.view.MotionEvent.ACTION_MOVE, distance * step / 8)
                    send(android.view.MotionEvent.ACTION_UP, 0)
                    until("reversed to initial position") { videoBounds() == base }
                }
                holdAndReverse(base.top + base.height() / 3) { held ->
                    assertTrue("Video followed drag: $base to $held", held.top > base.top + distance / 2 && held.width() < base.width())
                }
                holdAndReverse(base.bottom + 25) { held ->
                    assertTrue("Portrait video followed title: $base to $held", held.centerY() > base.centerY() + distance / 4)
                }
                fun assertGlow(time: Long, red: Boolean) {
                    scenario.onActivity { player(it.window.decorView)?.seekTo(time) }
                    until("ambient color after seeking to $time") {
                        val screenshot = instrumentation.uiAutomation.takeScreenshot() ?: return@until false
                        val c = screenshot.getPixel(base.right - 56, base.bottom + 44)
                        screenshot.recycle()
                        val difference = android.graphics.Color.red(c) - android.graphics.Color.blue(c)
                        if (red) difference > 45 else difference < -45
                    }
                }
                assertGlow(500, true)
                assertGlow(3500, false)
            }
        } finally {
            clip.delete()
        }
    }

    @Test
    fun episodeTapFailsOverPlaysAndSwitchesInFullscreen() {
        val assets = instrumentation.context.assets
        val app = instrumentation.targetContext
        val sandbox =
            object : ContextWrapper(app) {
                override fun getApplicationContext(): Context = this

                override fun getAssets() = assets

                override fun getFilesDir() = File(app.cacheDir, "watch-playback-test")

                override fun getSharedPreferences(name: String, mode: Int) =
                    app.getSharedPreferences("test-$name", mode)
            }
        val bytes = assets.open("transport.mp4").use { it.readBytes() }
        val requests = ConcurrentLinkedQueue<String>()
        val firstRequestAt = ConcurrentHashMap<String, Long>()
        val server =
            object : NanoHTTPD("127.0.0.1", 0) {
                override fun serve(session: IHTTPSession): Response {
                    requests.add(session.uri)
                    firstRequestAt.putIfAbsent(session.uri, SystemClock.elapsedRealtime())
                    if (session.uri.endsWith("/slow.mp4")) {
                        // Keep the HTTP connection alive without sending enough data to start playback.
                        val slow = object : java.io.InputStream() {
                            private var offset = 0
                            override fun read(): Int {
                                Thread.sleep(1_000)
                                return if (offset < bytes.size) bytes[offset++].toInt() and 255 else -1
                            }
                            override fun read(buffer: ByteArray, off: Int, len: Int): Int {
                                if (len == 0) return 0
                                val next = read()
                                if (next < 0) return -1
                                buffer[off] = next.toByte()
                                return 1
                            }
                        }
                        return newFixedLengthResponse(Response.Status.OK, "video/mp4", slow, bytes.size.toLong())
                    }

                    if (
                        !session.uri.endsWith("/video.mp4") ||
                            session.headers["x-playback-test"] != "episode"
                    )
                        return newFixedLengthResponse(
                            Response.Status.NOT_FOUND,
                            "text/plain",
                            "Unavailable",
                        )
                    return newFixedLengthResponse(
                        Response.Status.OK,
                        "video/mp4",
                        bytes.inputStream(),
                        bytes.size.toLong(),
                    )
                }
            }
        server.start()
        try {
            val repository = NativeProviderRepository(sandbox)
            val provider = runBlocking { repository.installBundledAirflix() }
            val item =
                ProviderContentRef(
                    provider,
                    mapOf(
                        "title" to "Playback test series",
                        "link" to "http://127.0.0.1:${server.listeningPort}",
                    ),
                )
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val runtime = ProviderRuntime()
                    val manager = NativeProviderManager(sandbox, repository, runtime)
                    activity.setContent {
                        DisposableEffect(runtime) { onDispose { runtime.destroy() } }
                        WatchPlayerHost {
                            Box {
                                ProviderContentScreen(item, manager, false, {}, {}, {})
                                AndroidView(
                                    factory = { runtime.createWebView(it) },
                                    modifier = Modifier.size(1.dp),
                                )
                            }
                        }
                    }
                }
                fun waitPlayer(label: String, condition: (Player) -> Boolean) =
                    until(label, timeoutMs = 55_000) {
                        var matched = false
                        scenario.onActivity { activity ->
                            matched = player(activity.window.decorView)?.let(condition) == true
                        }
                        matched
                    }
                until("first group loads its episodes automatically") {
                    val root = instrumentation.uiAutomation.rootInActiveWindow ?: return@until false
                    if (nodes(root).any { it.text?.lines()?.contains("Episode 1") == true }) true
                    else {
                        nodes(root).firstOrNull { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                        false
                    }
                }
                click("Season one")
                click("Movie version")
                until("movie card") {
                    nodes(instrumentation.uiAutomation.rootInActiveWindow).any { it.text?.contains("Feature cut") == true }
                }
                click("Movie version")
                click("Season one")
                click("Episode 1", scrollToRow = true)
                waitPlayer("first episode decoding") {
                    it.isPlaying && it.currentPosition > 100 && it.videoSize.width == 160
                }
                val fallbackDelay = firstRequestAt.getValue("/episode-1/video.mp4") -
                    firstRequestAt.getValue("/episode-1/slow.mp4")
                assertTrue("Backup request after ${fallbackDelay}ms", fallbackDelay in 27_000..35_000)
                click("Pause")
                waitPlayer("paused transport") { !it.playWhenReady }
                click("Playback speed")
                click("1.5×")
                waitPlayer("speed selection") { it.playbackParameters.speed == 1.5f }
                click("Playback speed")
                click("1.0×")
                click("Fullscreen")
                until("landscape window") {
                    var landscape = false
                    scenario.onActivity {
                        landscape =
                            it.resources.configuration.orientation ==
                                Configuration.ORIENTATION_LANDSCAPE
                    }
                    landscape
                }
                click("Next")
                waitPlayer("second episode decoding") {
                    it.isPlaying &&
                        it.currentPosition > 100 &&
                        it.currentMediaItem?.localConfiguration?.uri?.path == "/episode-2/video.mp4"
                }
                click("Exit fullscreen")
                until("portrait after exiting fullscreen") {
                    var portrait = false
                    scenario.onActivity { portrait = it.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
                    portrait
                }
                click("Episode 1", scrollToRow = true)
                waitPlayer("episode list selection") {
                    it.isPlaying &&
                        it.currentMediaItem?.localConfiguration?.uri?.path == "/episode-1/video.mp4"
                }
                assertTrue(
                    requests.containsAll(
                        listOf(
                            "/episode-1/slow.mp4",
                            "/episode-1/video.mp4",
                            "/episode-2/offline.mp4",
                            "/episode-2/video.mp4",
                        )
                    )
                )
                instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                until("player released") {
                    var closed = false
                    scenario.onActivity {
                        closed = player(it.window.decorView) == null &&
                            it.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
                    }
                    closed
                }
                val downloads = NativeDownloadRepository(app)
                val address = "http://127.0.0.1:${server.listeningPort}/episode-2/video.mp4"
                try {
                    click("Download Episode 2", scrollToRow = true)
                    click("${provider.displayName} · Backup")
                    until("download complete") {
                        downloads.list().any { it.url == address && it.status == NativeDownloadStatus.COMPLETED }
                    }
                    val file = File(downloads.list().first { it.url == address }.localPath)
                    assertArrayEquals(bytes, file.readBytes())
                    server.stop()
                    scenario.onActivity { activity ->
                        activity.setContent { WatchPlayerHost { NativeDownloadsScreen() } }
                    }
                    click("Play")
                    waitPlayer("offline file playback") {
                        it.isPlaying && it.currentPosition > 0 && it.currentMediaItem?.localConfiguration?.uri?.path == file.absolutePath
                    }
                } finally {
                    downloads.list().filter { it.url == address }.forEach { downloads.remove(it.id) }
                }
            }
        } finally {
            server.stop()
        }
    }
}
