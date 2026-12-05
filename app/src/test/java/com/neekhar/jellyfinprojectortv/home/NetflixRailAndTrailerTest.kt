package com.neekhar.jellyfinprojectortv.home

import com.neekhar.jellyfinprojectortv.core.ui.calculateNetflixPivotScrollDistance
import com.neekhar.jellyfinprojectortv.core.ui.calculatePaddedBringIntoViewScrollDistance
import com.neekhar.jellyfinprojectortv.core.ui.computeNetflixRailCardState
import com.neekhar.jellyfinprojectortv.core.ui.computeTopBarVisualMetrics
import com.neekhar.jellyfinprojectortv.data.trailer.TrailerCandidate
import com.neekhar.jellyfinprojectortv.data.trailer.TrailerSource
import com.neekhar.jellyfinprojectortv.data.trailer.chooseTrailerCandidate
import com.neekhar.jellyfinprojectortv.data.trailer.extractYouTubeVideoId
import com.neekhar.jellyfinprojectortv.data.trailer.selectBestInnerTubeStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetflixRailAndTrailerTest {

    // ------------------------------------------------------------------ Pivot & Padded Scroll Math

    @Test
    fun `calculateNetflixPivotScrollDistance anchors focused card to leading pivot`() {
        // Already at 80px leading pivot
        assertEquals(
            0f,
            calculateNetflixPivotScrollDistance(
                offset = 80f,
                size = 568f,
                containerSize = 1920f,
                pivotOffsetPx = 80f,
            ),
            0.01f,
        )

        // Sub-pixel jitter within tolerance settles cleanly at 0
        assertEquals(
            0f,
            calculateNetflixPivotScrollDistance(
                offset = 80.3f,
                size = 568f,
                containerSize = 1920f,
                pivotOffsetPx = 80f,
            ),
            0.01f,
        )

        // Next card to the right scrolls forward so its left edge lands at 80px
        assertEquals(
            336f,
            calculateNetflixPivotScrollDistance(
                offset = 416f,
                size = 308f,
                containerSize = 1920f,
                pivotOffsetPx = 80f,
            ),
            0.01f,
        )

        // Previous card off to the left scrolls backward so its left edge lands at 80px
        assertEquals(
            -336f,
            calculateNetflixPivotScrollDistance(
                offset = -256f,
                size = 308f,
                containerSize = 1920f,
                pivotOffsetPx = 80f,
            ),
            0.01f,
        )

        // Degenerate zero container safely returns 0
        assertEquals(
            0f,
            calculateNetflixPivotScrollDistance(
                offset = 200f,
                size = 300f,
                containerSize = 0f,
                pivotOffsetPx = 80f,
            ),
            0.01f,
        )
    }

    @Test
    fun `calculatePaddedBringIntoViewScrollDistance preserves top and bottom clearance`() {
        // Comfortably inside safe band [48, 860] -> no scroll
        assertEquals(
            0f,
            calculatePaddedBringIntoViewScrollDistance(
                offset = 200f,
                size = 240f,
                containerSize = 940f,
                topClearancePx = 48f,
                bottomClearancePx = 80f,
            ),
            0.01f,
        )

        // Card too close to top bar (offset 10 < safeTop 48) -> scrolls up by -38
        assertEquals(
            -38f,
            calculatePaddedBringIntoViewScrollDistance(
                offset = 10f,
                size = 240f,
                containerSize = 940f,
                topClearancePx = 48f,
                bottomClearancePx = 80f,
            ),
            0.01f,
        )

        // Card clipped near bottom bezel (trailing 900 > safeBottom 860) -> scrolls down by +40
        assertEquals(
            40f,
            calculatePaddedBringIntoViewScrollDistance(
                offset = 660f,
                size = 240f,
                containerSize = 940f,
                topClearancePx = 48f,
                bottomClearancePx = 80f,
            ),
            0.01f,
        )
    }

    // ------------------------------------------------------------------ YouTube ID & Candidate Selection

    @Test
    fun `extractYouTubeVideoId handles all standard YouTube URL formats and rejects invalid input`() {
        assertEquals("Way9Dexny3w", extractYouTubeVideoId("https://www.youtube.com/watch?v=Way9Dexny3w"))
        assertEquals("Way9Dexny3w", extractYouTubeVideoId("https://youtube.com/watch?feature=youtu.be&v=Way9Dexny3w&t=12"))
        assertEquals("Way9Dexny3w", extractYouTubeVideoId("https://m.youtube.com/watch?v=Way9Dexny3w"))
        assertEquals("Way9Dexny3w", extractYouTubeVideoId("https://youtu.be/Way9Dexny3w?si=abc123"))
        assertEquals("Way9Dexny3w", extractYouTubeVideoId("https://www.youtube.com/embed/Way9Dexny3w"))
        assertEquals("Way9Dexny3w", extractYouTubeVideoId("https://www.youtube-nocookie.com/embed/Way9Dexny3w"))
        assertEquals("Way9Dexny3w", extractYouTubeVideoId("https://www.youtube.com/shorts/Way9Dexny3w"))
        assertEquals("Way9Dexny3w", extractYouTubeVideoId("Way9Dexny3w"))

        assertNull(extractYouTubeVideoId(null))
        assertNull(extractYouTubeVideoId(""))
        assertNull(extractYouTubeVideoId("https://vimeo.com/123456789"))
        assertNull(extractYouTubeVideoId("https://www.youtube.com/watch?v=tooShort"))
        assertNull(extractYouTubeVideoId("https://www.youtube.com/channel/UC1234567890"))
    }

    @Test
    fun `chooseTrailerCandidate prefers local Jellyfin trailer over direct remote and YouTube`() {
        val local = chooseTrailerCandidate(
            localTrailerUrl = "http://192.168.0.7:8096/Videos/t1/stream?Static=true&MediaSourceId=t1&api_key=abc",
            remoteTrailerUrls = listOf("https://www.youtube.com/watch?v=Way9Dexny3w"),
        )
        assertTrue(local is TrailerCandidate.Direct)
        assertTrue((local as TrailerCandidate.Direct).isLocal)

        val directRemote = chooseTrailerCandidate(
            localTrailerUrl = null,
            remoteTrailerUrls = listOf(
                "https://www.youtube.com/watch?v=Way9Dexny3w",
                "https://cdn.example.com/trailers/dune.mp4",
            ),
        )
        assertTrue(directRemote is TrailerCandidate.Direct)
        assertFalse((directRemote as TrailerCandidate.Direct).isLocal)
        assertEquals("https://cdn.example.com/trailers/dune.mp4", directRemote.url)

        val yt = chooseTrailerCandidate(
            localTrailerUrl = null,
            remoteTrailerUrls = listOf("https://youtu.be/Way9Dexny3w"),
        )
        assertTrue(yt is TrailerCandidate.YouTube)
        assertEquals("Way9Dexny3w", (yt as TrailerCandidate.YouTube).videoId)

        assertNull(chooseTrailerCandidate(null, listOf("https://example.com/not-a-video")))
    }

    @Test
    fun `selectBestInnerTubeStream prefers HLS and falls back cleanly to 720p MP4`() {
        val hlsJson = """
            {
              "playabilityStatus": { "status": "OK" },
              "streamingData": {
                "hlsManifestUrl": "https://manifest.googlevideo.com/api/manifest/hls_variant/id/123",
                "formats": [
                  { "itag": 18, "url": "https://r1.googlevideo.com/mp4_360", "mimeType": "video/mp4", "height": 360, "bitrate": 500000 }
                ]
              }
            }
        """.trimIndent()
        val hlsStream = selectBestInnerTubeStream(hlsJson, userAgent = "TestUA", videoId = "Way9Dexny3w")
        assertNotNull(hlsStream)
        assertTrue(hlsStream!!.isHls)
        assertEquals(TrailerSource.YOUTUBE_INNERTUBE, hlsStream.source)
        assertEquals("TestUA", hlsStream.userAgent)

        val progressiveJson = """
            {
              "playabilityStatus": { "status": "OK" },
              "streamingData": {
                "formats": [
                  { "itag": 18, "url": "https://r1.googlevideo.com/mp4_360", "mimeType": "video/mp4; codecs=\"avc1\"", "height": 360, "bitrate": 600000 },
                  { "itag": 22, "url": "https://r1.googlevideo.com/mp4_720", "mimeType": "video/mp4; codecs=\"avc1\"", "height": 720, "bitrate": 2400000 },
                  { "itag": 43, "url": "https://r1.googlevideo.com/webm_720", "mimeType": "video/webm", "height": 720, "bitrate": 2600000 }
                ]
              }
            }
        """.trimIndent()
        val mp4Stream = selectBestInnerTubeStream(progressiveJson, userAgent = "TestUA", videoId = "Way9Dexny3w")
        assertNotNull(mp4Stream)
        assertFalse(mp4Stream!!.isHls)
        assertEquals("https://r1.googlevideo.com/mp4_720", mp4Stream.url)

        val blockedJson = """
            {
              "playabilityStatus": { "status": "LOGIN_REQUIRED", "reason": "Sign in to confirm" },
              "streamingData": { "hlsManifestUrl": "https://ignored.example/playlist.m3u8" }
            }
        """.trimIndent()
        assertNull(selectBestInnerTubeStream(blockedJson, userAgent = "TestUA"))
        assertNull(selectBestInnerTubeStream("not json", userAgent = null))
    }

    // ------------------------------------------------------------------ Card & Top Bar State Logic

    @Test
    fun `computeNetflixRailCardState widens focused card without changing row height`() {
        val unfocused = computeNetflixRailCardState(isFocused = false, isTrailerPlaying = true)
        val focused = computeNetflixRailCardState(isFocused = true, isTrailerPlaying = false)
        val focusedWithTrailer = computeNetflixRailCardState(isFocused = true, isTrailerPlaying = true)

        assertTrue(focused.targetWidthDp > unfocused.targetWidthDp)
        assertEquals(unfocused.targetHeightDp, focused.targetHeightDp, 0.001f)
        assertFalse(unfocused.useWideBackdropArt)
        assertFalse(unfocused.showExpandedMetadata)
        assertFalse(unfocused.showTrailerLayer)

        assertTrue(focused.useWideBackdropArt)
        assertTrue(focused.showExpandedMetadata)
        assertFalse(focused.showTrailerLayer)
        assertTrue(focusedWithTrailer.showTrailerLayer)
    }

    @Test
    fun `computeTopBarVisualMetrics shrinks unfocused bar and expands cleanly on focus`() {
        val unfocused = computeTopBarVisualMetrics(hasFocus = false)
        val focused = computeTopBarVisualMetrics(hasFocus = true)

        assertTrue(focused.pillHeightDp > unfocused.pillHeightDp)
        assertTrue(focused.iconSizeDp > unfocused.iconSizeDp)
        assertTrue(focused.fontSizeSp > unfocused.fontSizeSp)
        assertTrue(focused.horizontalPaddingDp > unfocused.horizontalPaddingDp)
        assertTrue(focused.barAlpha > unfocused.barAlpha)
        assertEquals(1.0f, focused.barAlpha, 0.001f)
    }
}
