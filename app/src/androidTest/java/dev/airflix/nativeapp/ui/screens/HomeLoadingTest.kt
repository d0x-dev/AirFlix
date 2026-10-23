package dev.airflix.nativeapp.ui.screens

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.airflix.nativeapp.MainActivity
import dev.airflix.nativeapp.NativeProviderManager
import dev.airflix.nativeapp.NativeProviderRepository
import dev.airflix.nativeapp.ProviderRuntime
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeLoadingTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun coverStaysVisibleAsCatalogAndArtworkLoad() {
        val app = instrumentation.targetContext
        val sandbox = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getAssets() = instrumentation.context.assets
            override fun getFilesDir() = File(app.cacheDir, "home-loading-test")
            override fun getSharedPreferences(name: String, mode: Int) =
                app.getSharedPreferences("home-loading-test-$name", mode)
        }
        sandbox.getSharedPreferences("provider-home-cache", Context.MODE_PRIVATE).edit().clear().commit()
        val repository = NativeProviderRepository(sandbox)
        val provider = runBlocking { repository.installBundledAirflix() }
        val posts = sandbox.filesDir.walkTopDown().first { it.name == "posts.js" && it.parentFile?.name == provider.value }
        val releaseArtwork = CountDownLatch(1)
        val artwork = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).let { bitmap ->
            bitmap.eraseColor(Color.RED)
            ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                .toByteArray().also { bitmap.recycle() }
        }
        val server = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response {
                releaseArtwork.await(15, TimeUnit.SECONDS)
                return newFixedLengthResponse(Response.Status.OK, "image/png", artwork.inputStream(), artwork.size.toLong())
            }
        }
        server.start()
        try {
            posts.writeText("""
                exports.getPosts = async () => {
                    await new Promise(resolve => setTimeout(resolve, 4000));
                    return [{title: 'Featured movie', link: 'featured', image: 'http://127.0.0.1:${server.listeningPort}/cover.png'}];
                };
            """.trimIndent())
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val runtime = ProviderRuntime()
                    val manager = NativeProviderManager(sandbox, repository, runtime)
                    activity.setContent {
                        DisposableEffect(runtime) { onDispose { runtime.destroy() } }
                        AirFlixTheme(amoled = true) {
                            Box {
                                CompositionLocalProvider(LocalContext provides sandbox) {
                                    ProviderHomeScreen(manager, provider, 0, {}, {}, {})
                                }
                                AndroidView(factory = { runtime.createWebView(it) }, modifier = Modifier.size(1.dp))
                            }
                        }
                    }
                }
                val bounds = Rect()
                val density = app.resources.displayMetrics.density
                waitForLabel("Test catalog").getBoundsInScreen(bounds)
                assertTrue("The catalog starts below the cover", bounds.top >= (410 * density).toInt())
                val coverY = bounds.top - (340 * density).toInt()
                assertPlaceholder(coverY)
                waitForLabel("Watch now")
                assertPlaceholder(coverY)
                releaseArtwork.countDown()
                val deadline = SystemClock.elapsedRealtime() + 10_000
                while (SystemClock.elapsedRealtime() < deadline) {
                    val pixel = coverPixel(coverY)
                    if (Color.red(pixel) > 180 && Color.green(pixel) < 20) return
                    SystemClock.sleep(80)
                }
                error("The loaded cover never replaced the placeholder")
            }
        } finally {
            releaseArtwork.countDown()
            server.stop()
        }
    }

    private fun assertPlaceholder(y: Int) {
        assertTrue("The cover shows a visible placeholder", Color.red(coverPixel(y)) in 30..75)
    }

    private fun coverPixel(y: Int): Int {
        val screenshot = instrumentation.uiAutomation.takeScreenshot()
        return try {
            screenshot.getPixel(screenshot.width / 2, y)
        } finally {
            screenshot.recycle()
        }
    }

    private fun waitForLabel(label: String): AccessibilityNodeInfo {
        val deadline = SystemClock.elapsedRealtime() + 15_000
        while (SystemClock.elapsedRealtime() < deadline) {
            findLabel(instrumentation.uiAutomation.rootInActiveWindow, label)?.let { return it }
            SystemClock.sleep(80)
        }
        error("Missing Home label: $label")
    }

    private fun findLabel(node: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
        if (node == null || !node.isVisibleToUser) return null
        if (node.text?.toString() == label) return node
        for (index in 0 until node.childCount) {
            findLabel(node.getChild(index), label)?.let { return it }
        }
        return null
    }
}
