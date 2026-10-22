package dev.airflix.nativeapp.ui.screens

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AirFlixUpdatesTest {
    @Test
    fun newerReleaseUsesNumericVersionPartsAndKeepsReleaseNotes() {
        val release = JSONObject().put("tag_name", "v1.0.10").put("body", "Playback fixes")
        assertEquals(AirFlixRelease("v1.0.10", "Playback fixes"), newerAirFlixRelease("1.0.9", release))
    }

    @Test
    fun equalOrOlderReleasesAreSkipped() {
        assertNull(newerAirFlixRelease("1.0.1", JSONObject().put("tag_name", "1.0.0")))
        assertNull(newerAirFlixRelease("1.0.1", JSONObject().put("tag_name", "v1.0.1")))
    }

    @Test(expected = IOException::class)
    fun missingReleaseTagIsAnError() {
        newerAirFlixRelease("1.0.1", JSONObject().put("message", "Not Found"))
    }
}
