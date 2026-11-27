package dev.airflix.nativeapp.ui.screens

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.airflix.nativeapp.MainActivity
import dev.airflix.nativeapp.NativeProviderManager
import dev.airflix.nativeapp.NativeProviderRepository
import dev.airflix.nativeapp.ProviderContentRef
import dev.airflix.nativeapp.ProviderRuntime
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProviderDetailsErrorTest {
    @Test
    fun metadataFailurePlacesBackAndRetryBelowTheStatusBar() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val sandbox = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getAssets() = instrumentation.context.assets
            override fun getFilesDir() = File(app.cacheDir, "provider-details-error")
            override fun getSharedPreferences(name: String, mode: Int) =
                app.getSharedPreferences("provider-details-error-$name", mode)
        }
        val repository = NativeProviderRepository(sandbox)
        val provider = runBlocking { repository.installBundledAirflix() }
        sandbox.filesDir.walkTopDown().first { it.name == "meta.js" && it.parentFile?.name == provider.value }
            .writeText("exports.getMeta = () => { throw new Error('getMeta failed: no seasons available for this show'); };")
        val item = ProviderContentRef(provider, mapOf("title" to "Unavailable series", "link" to "unavailable"))

        fun waitFor(label: String): Rect {
            val deadline = SystemClock.elapsedRealtime() + 20_000
            while (SystemClock.elapsedRealtime() < deadline) {
                val root = instrumentation.uiAutomation.rootInActiveWindow
                val node = findLabel(root, label)
                if (node != null) return Rect().also(node::getBoundsInScreen)
                SystemClock.sleep(100)
            }
            error("Missing $label")
        }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val runtime = ProviderRuntime()
                val manager = NativeProviderManager(sandbox, repository, runtime)
                activity.setContent {
                    DisposableEffect(runtime) { onDispose { runtime.destroy() } }
                    AirFlixTheme(amoled = true) {
                        WatchPlayerHost {
                            Box {
                                ProviderContentScreen(item, manager, false, {}, {}, {})
                                AndroidView(factory = { runtime.createWebView(it) }, modifier = Modifier.size(1.dp))
                            }
                        }
                    }
                }
            }
            val error = waitFor("Couldn’t load title details")
            val header = waitFor("Unavailable series")
            val back = waitFor("Back")
            val retry = waitFor("Retry")
            var statusBarBottom = 0
            scenario.onActivity { activity ->
                statusBarBottom = ViewCompat.getRootWindowInsets(activity.window.decorView)
                    ?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
            }
            assertTrue(header.top >= statusBarBottom && back.top >= statusBarBottom)
            assertTrue("Retry appears under the error and page header", retry.top > error.bottom && error.top > header.bottom)
        }
    }

    private fun findLabel(node: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isVisibleToUser && (node.text?.toString() == label || node.contentDescription?.toString() == label)) return node
        for (index in 0 until node.childCount) findLabel(node.getChild(index), label)?.let { return it }
        return null
    }
}
