package com.neekhar.jellyfinprojectortv.syncplay

import com.neekhar.jellyfinprojectortv.core.storage.SessionStore
import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinUrlAndFormatTest {

    @Test
    fun `builds Direct Play, HLS fallback, and Subtitle VTT URLs`() {
        val direct = JellyfinApiClient.buildDirectPlayUrl(
            serverUrl = "http://192.168.0.7:8096/",
            itemId = "item1",
            mediaSourceId = "ms1",
            accessToken = "tok1",
        )
        assertEquals(
            "http://192.168.0.7:8096/Videos/item1/stream?Static=true&MediaSourceId=ms1&api_key=tok1",
            direct,
        )

        val hls = JellyfinApiClient.buildHlsFallbackUrl(
            serverUrl = "http://192.168.0.7:8096",
            itemId = "item1",
            mediaSourceId = "ms1",
            playSessionId = "sess1",
            deviceId = "jptv-1",
            accessToken = "tok1",
            audioStreamIndex = 2,
        )
        assertTrue(hls.startsWith("http://192.168.0.7:8096/Videos/item1/master.m3u8?"))
        assertTrue(hls.contains("AudioStreamIndex=2"))
        assertTrue(hls.contains("PlaySessionId=sess1"))
        assertTrue(hls.contains("api_key=tok1"))

        val sub = JellyfinApiClient.buildSubtitleVttUrl(
            serverUrl = "http://192.168.0.7:8096",
            itemId = "item1",
            mediaSourceId = "ms1",
            streamIndex = 3,
            accessToken = "tok1",
        )
        assertEquals(
            "http://192.168.0.7:8096/Videos/item1/ms1/Subtitles/3/0/Stream.vtt?api_key=tok1",
            sub,
        )
    }

    @Test
    fun `normalizes server URLs and formats durations and resolutions`() {
        assertEquals("http://192.168.0.7:8096", SessionStore.normalizeServerUrl("192.168.0.7:8096/"))
        assertEquals("https://jf.local", SessionStore.normalizeServerUrl("https://jf.local///"))

        assertEquals(1_000L, Formatters.ticksToMs(10_000_000L))
        assertEquals(10_000_000L, Formatters.msToTicks(1_000L))
        assertEquals("1:05:09", Formatters.formatDurationMs(3_909_000L))
        assertEquals("4:30", Formatters.formatDurationMs(270_000L))
        assertEquals("1h 45m", Formatters.formatRuntimeShort(Formatters.msToTicks(105 * 60_000L)))
        assertEquals("S2 · E5", Formatters.formatEpisodeCode(2, 5))
        assertEquals("4K", Formatters.formatResolution(3840, 2160))
        assertEquals("1080p", Formatters.formatResolution(1920, 1080))
    }
}
