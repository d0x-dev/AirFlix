package dev.airflix.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvPlaylistTest {
    @Test
    fun parsesCountriesLogosQuotedCommasAndStreamHeaders() {
        val streams = IptvRepository.parse(
            """
            #EXTM3U
            #EXTINF:-1 tvg-id="news.us@HD" tvg-logo="https://logo.example/news.png" group-title="United States","News, International"
            #EXTVLCOPT:http-user-agent=Airflix%20TV
            #EXTVLCOPT:http-referrer=https://guide.example/live/
            https://stream.example/live/master.m3u8?token=7
            """.trimIndent(),
        )
        assertEquals(1, streams.size)
        val channel = streams.single()
        assertEquals("News, International", channel.name)
        assertEquals("United States", channel.country)
        assertEquals("https://logo.example/news.png", channel.logo)
        assertEquals("Airflix%20TV", channel.headers["User-Agent"])
        assertEquals("https://guide.example/live/", channel.headers["Referer"])
        assertTrue(channel.hls)
    }

    @Test
    fun skipsMissingCountryNonHttpAndInvalidPlaylistRows() {
        val streams = IptvRepository.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="Brazil",Brazil News
            ftp://streams.example/brazil.m3u8
            #EXTINF:-1,Bare channel
            https://streams.example/no-country.m3u8
            #EXTINF:-1 group-title="Japan",Japan TV
            https://streams.example/japan
            """.trimIndent(),
        )
        assertEquals(1, streams.size)
        assertEquals("Japan", streams.single().country)
        assertEquals("Japan TV", streams.single().name)
        assertTrue(!streams.single().hls)
    }
}
