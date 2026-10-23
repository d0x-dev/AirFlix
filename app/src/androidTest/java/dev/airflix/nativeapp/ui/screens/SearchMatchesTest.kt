package dev.airflix.nativeapp.ui.screens

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.airflix.nativeapp.*
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchMatchesTest {
    @Test
    fun fastResultsAreSelectableWhileSlowSourceIsPending() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val sandbox = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getAssets() = instrumentation.context.assets
            override fun getFilesDir() = File(app.cacheDir, "progressive-search-test")
            override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences("progressive-search-test-$name", mode)
        }
        val prefs = sandbox.getSharedPreferences("provider-repository", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val repo = NativeProviderRepository(sandbox)
        val provider = runBlocking { repo.installBundledAirflix() }
        val modules = sandbox.filesDir.walkTopDown().first { it.name == "posts.js" && it.parentFile?.name == provider.value }.parentFile!!
        val slow = File(modules.parentFile, "slow")
        modules.copyRecursively(slow, overwrite = true)
        File(modules, "posts.js").writeText("""exports.getSearchPosts = ({searchQuery}) => [{title: 'Fast ' + searchQuery, link: 'fast'}];""")
        File(slow, "posts.js").writeText("""exports.getSearchPosts = async ({searchQuery}) => {
            await new Promise(resolve => setTimeout(resolve, 4500));
            return [{title: 'Slow ' + searchQuery, link: 'slow'}];
        };""")
        val original = JSONArray(prefs.getString("installedProviders", "[]")).getJSONObject(0)
        val delayed = JSONObject(original.toString()).put("value", "slow")
        prefs.edit().putString("installedProviders", JSONArray().put(delayed).put(original).toString()).commit()
        assertEquals(setOf("slow", provider.value), repo.installedProviders().map { it.value }.toSet())
        val term = mutableStateOf("first")
        val selected = AtomicReference<String>()
        fun nodes(node: AccessibilityNodeInfo?): Sequence<AccessibilityNodeInfo> = sequence {
            if (node != null) {
                yield(node)
                for (index in 0 until node.childCount) yieldAll(nodes(node.getChild(index)))
            }
        }
        fun screen() = nodes(instrumentation.uiAutomation.rootInActiveWindow).toList()
        fun waitFor(label: String): AccessibilityNodeInfo {
            val deadline = SystemClock.elapsedRealtime() + 15000
            do {
                screen().firstOrNull { it.text?.toString() == label }?.let { return it }
                SystemClock.sleep(60)
            } while (SystemClock.elapsedRealtime() < deadline)
            error("Missing $label. Visible: ${screen().mapNotNull { it.text }}")
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val runtime = ProviderRuntime()
                val manager = NativeProviderManager(sandbox, repo, runtime)
                activity.setContent {
                    DisposableEffect(runtime) { onDispose { runtime.destroy() } }
                    Box {
                        ProviderSearchResults(term.value, manager, onSelect = { selected.set(it.title) })
                        AndroidView(factory = { runtime.createWebView(it) }, modifier = Modifier.size(1.dp))
                    }
                }
            }
            val fast = waitFor("Fast first")
            assertTrue(screen().any { it.text?.toString() == "Searching 1 source…" })
            assertFalse(screen().any { it.text?.toString() == "Slow first" })
            generateSequence(fast) { it.parent }.first { it.isClickable }.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            instrumentation.waitForIdleSync()
            assertEquals("Fast first", selected.get())
            scenario.onActivity { term.value = "second" }
            waitFor("Fast second")
            waitFor("Slow second")
            val labels = screen().mapNotNull { it.text?.toString() }
            assertTrue(labels.indexOf("Fast second") < labels.indexOf("Slow second"))
            assertFalse(labels.any { it.endsWith("first") || it.startsWith("Searching ") })
        }
    }
}
