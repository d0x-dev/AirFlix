package dev.airflix.nativeapp

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackProgressTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val sandbox = object : ContextWrapper(app) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences("watch-progress-test-$name", mode)
    }
    private val media = ResumeMedia.Provider(
        ProviderContentRef(
            ProviderExtension("example", "Example", ProviderSource("test", "https://example.com"), "1"),
            mapOf("title" to "Example series", "link" to "show", "image" to "poster"),
        ),
        episodeTitle = "Episode 2", link = "episode-2", type = "series", group = "Season 1", directType = null,
    )

    @Test
    fun progressPersistsPlaybackIdentityAndRemovesFinishedTitles() {
        val progress = PlaybackProgress(sandbox)
        progress.setEnabled(false)
        progress.setEnabled(true)
        progress.save("episode-2", 8 * 60_000L, 45 * 60_000L, media)
        val reopened = PlaybackProgress(sandbox)
        val item = reopened.snapshot().items.single()
        assertEquals(media, item.media)
        assertEquals(8 * 60_000L, reopened.get(item.resumeKey)?.positionMs)
        reopened.save("episode-2", 45 * 60_000L, 45 * 60_000L, media)
        assertTrue(reopened.snapshot().items.isEmpty())
        assertNull(reopened.get("episode-2"))
    }

    @Test
    fun switchingOffClearsSavedDataAndStopsRecording() {
        val progress = PlaybackProgress(sandbox)
        progress.setEnabled(true)
        progress.save("episode-2", 10_000L, 60_000L, media)
        progress.setEnabled(false)
        progress.save("episode-2", 25_000L, 60_000L, media)
        val reopened = PlaybackProgress(sandbox)
        assertFalse(reopened.snapshot().enabled)
        assertTrue(reopened.snapshot().items.isEmpty())
        reopened.setEnabled(true)
        assertNull(reopened.get("episode-2"))
        assertTrue(reopened.snapshot().items.isEmpty())
    }
}
