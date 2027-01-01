package com.neekhar.jellyfinprojectortv.home

import com.neekhar.jellyfinprojectortv.core.storage.StoredSession
import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.core.ui.calculateNetflixPivotScrollDistance
import com.neekhar.jellyfinprojectortv.core.ui.calculatePaddedBringIntoViewScrollDistance
import com.neekhar.jellyfinprojectortv.core.ui.computeNetflixRailCardState
import com.neekhar.jellyfinprojectortv.core.ui.computeRailFocusBoundary
import com.neekhar.jellyfinprojectortv.core.ui.computeTopBarVisualMetrics
import com.neekhar.jellyfinprojectortv.data.jellyfin.HomeFeed
import com.neekhar.jellyfinprojectortv.data.jellyfin.HomeRecommendationRow
import com.neekhar.jellyfinprojectortv.data.jellyfin.RawRecommendationCategory
import com.neekhar.jellyfinprojectortv.data.jellyfin.buildRecommendationRowTitle
import com.neekhar.jellyfinprojectortv.data.jellyfin.buildRecommendationRows
import com.neekhar.jellyfinprojectortv.data.jellyfin.selectTopRatedDiscoveryRow
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.LibraryView
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaStreamInfo
import com.neekhar.jellyfinprojectortv.data.trailer.MEDIA_PREVIEW_CLIP_DURATION_MS
import com.neekhar.jellyfinprojectortv.data.trailer.PreviewClipDelivery
import com.neekhar.jellyfinprojectortv.data.trailer.ResolvedTrailerStream
import com.neekhar.jellyfinprojectortv.data.trailer.YOUTUBE_MAX_REFRESH_ATTEMPTS
import com.neekhar.jellyfinprojectortv.data.trailer.YOUTUBE_PREVIEW_MAX_DURATION_MS
import com.neekhar.jellyfinprojectortv.data.trailer.YOUTUBE_RANGE_CHUNK_BYTES
import com.neekhar.jellyfinprojectortv.data.trailer.choosePreviewClipDelivery
import com.neekhar.jellyfinprojectortv.data.trailer.extractInnerTubePlayability
import com.neekhar.jellyfinprojectortv.data.trailer.isYouTubeMediaHost
import com.neekhar.jellyfinprojectortv.data.trailer.parseYouTubeContentLength
import com.neekhar.jellyfinprojectortv.data.trailer.planNextRangeChunk
import com.neekhar.jellyfinprojectortv.data.trailer.planYouTubeResume
import com.neekhar.jellyfinprojectortv.data.trailer.TrailerCandidate
import com.neekhar.jellyfinprojectortv.data.trailer.TrailerResolver
import com.neekhar.jellyfinprojectortv.data.trailer.TrailerSource
import com.neekhar.jellyfinprojectortv.data.trailer.chooseTrailerCandidate
import com.neekhar.jellyfinprojectortv.data.trailer.computePreviewClipStartMs
import com.neekhar.jellyfinprojectortv.data.trailer.extractYouTubeVideoId
import com.neekhar.jellyfinprojectortv.data.trailer.selectBestInnerTubeStream
import com.neekhar.jellyfinprojectortv.ui.home.FocusedHeroPresentation
import com.neekhar.jellyfinprojectortv.ui.home.HomeSectionKey
import com.neekhar.jellyfinprojectortv.ui.home.TRAILER_AUDIBLE_VOLUME
import com.neekhar.jellyfinprojectortv.ui.home.TRAILER_DEFAULT_MUTED
import com.neekhar.jellyfinprojectortv.ui.home.TRAILER_HOVER_DELAY_MS
import com.neekhar.jellyfinprojectortv.ui.home.buildHeroTechBadgePills
import com.neekhar.jellyfinprojectortv.ui.home.canRequestFocusSafely
import com.neekhar.jellyfinprojectortv.ui.home.computeHomeSectionOrder
import com.neekhar.jellyfinprojectortv.ui.home.resolveHomeInitialFocusSection
import com.neekhar.jellyfinprojectortv.ui.home.resolveHomeTopEntrySection
import com.neekhar.jellyfinprojectortv.ui.home.resolveInlineTrailerTarget
import com.neekhar.jellyfinprojectortv.ui.home.shouldAdvanceTrailerFallback
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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

    // ------------------------------------------------------------------ YouTube ID, InnerTube & Preview Clip Fallback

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
    fun `selectBestInnerTubeStream handles HLS, progressive MP4, and IOS adaptive H264 plus M4A audio`() {
        assertTrue(TrailerResolver.INNERTUBE_PLAYER_URL.startsWith("https://youtubei.googleapis.com/"))
        assertEquals(3_500L, TRAILER_HOVER_DELAY_MS)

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

        // IOS InnerTube adaptiveFormats (no muxed formats -> selects 720p avc1 + m4a audio)
        val adaptiveJson = """
            {
              "playabilityStatus": { "status": "OK" },
              "streamingData": {
                "adaptiveFormats": [
                  { "itag": 398, "url": "https://r1.googlevideo.com/av1_720", "mimeType": "video/mp4; codecs=\"av01.0.05M.08\"", "height": 720, "bitrate": 900000 },
                  { "itag": 136, "url": "https://r1.googlevideo.com/avc_720", "mimeType": "video/mp4; codecs=\"avc1.4D401F\"", "height": 720, "bitrate": 1400000 },
                  { "itag": 137, "url": "https://r1.googlevideo.com/avc_1080", "mimeType": "video/mp4; codecs=\"avc1.640028\"", "height": 1080, "bitrate": 3200000 },
                  { "itag": 140, "url": "https://r1.googlevideo.com/m4a_128", "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": 128000 }
                ]
              }
            }
        """.trimIndent()
        val adaptiveStream = selectBestInnerTubeStream(adaptiveJson, userAgent = "IosUA", videoId = "Way9Dexny3w")
        assertNotNull(adaptiveStream)
        assertEquals("https://r1.googlevideo.com/avc_720", adaptiveStream!!.url)
        assertEquals("https://r1.googlevideo.com/m4a_128", adaptiveStream.audioUrl)
        assertEquals(TrailerSource.YOUTUBE_INNERTUBE, adaptiveStream.source)

        val blockedJson = """
            {
              "playabilityStatus": { "status": "LOGIN_REQUIRED", "reason": "Sign in to confirm" },
              "streamingData": { "hlsManifestUrl": "https://ignored.example/playlist.m3u8" }
            }
        """.trimIndent()
        assertNull(selectBestInnerTubeStream(blockedJson, userAgent = "TestUA"))
        assertNull(selectBestInnerTubeStream("not json", userAgent = null))
    }

    @Test
    fun `computePreviewClipStartMs starts about 20 percent in and clamps safely`() {
        // Short 2-min video -> start at 0
        assertEquals(0L, computePreviewClipStartMs(Formatters.msToTicks(120_000L)))
        // 45-min episode -> 20% = 9 min
        assertEquals(540_000L, computePreviewClipStartMs(Formatters.msToTicks(45L * 60_000L)))
        // 3-hour movie -> 36 min clamped to 30 min cap
        assertEquals(1_800_000L, computePreviewClipStartMs(Formatters.msToTicks(180L * 60_000L)))
        // 10-min short -> 20% = 120s
        assertEquals(120_000L, computePreviewClipStartMs(Formatters.msToTicks(10L * 60_000L)))
        // 6-min short -> 20% = 72s, raised to 90s minimum
        assertEquals(90_000L, computePreviewClipStartMs(Formatters.msToTicks(6L * 60_000L)))
    }

    @Test
    fun `choosePreviewClipDelivery direct-plays hardware codecs and transcodes the rest`() {
        assertEquals(PreviewClipDelivery.DIRECT, choosePreviewClipDelivery("hevc", "mkv"))
        assertEquals(PreviewClipDelivery.DIRECT, choosePreviewClipDelivery("h264", "mov,mp4,m4a,3gp,3g2,mj2"))
        assertEquals(PreviewClipDelivery.DIRECT, choosePreviewClipDelivery(null, null))
        assertEquals(PreviewClipDelivery.HLS_TRANSCODE, choosePreviewClipDelivery("vc1", "mkv"))
        assertEquals(PreviewClipDelivery.HLS_TRANSCODE, choosePreviewClipDelivery("h264", "asf"))
    }

    @Test
    fun `TrailerResolver falls back to 25s Jellyfin media preview clip when no local or remote trailer exists`() = runBlocking {
        val okHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("[]".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val api = JellyfinApiClient(okHttp)
        api.updateSession(
            StoredSession(
                serverUrl = "http://192.168.0.7:8096",
                accessToken = "tok",
                userId = "u1",
                deviceId = "jptv-1",
            ),
        )
        val resolver = TrailerResolver(api, okHttp)
        val movie = sampleMediaItem(id = "mov99", name = "Dune: Part Two", runtimeMinutes = 166L)

        val resolved = resolver.resolveTrailer(movie)
        assertNotNull(resolved)
        assertEquals(TrailerSource.MEDIA_PREVIEW_CLIP, resolved!!.source)
        assertTrue(resolved.isClipFallback)
        assertFalse(resolved.isServerTranscode)
        assertTrue(resolved.url.contains("/Videos/mov99/stream?Static=true"))
        assertTrue(resolved.url.contains("ApiKey=tok"))
        // 166 min * 20% = 33.2 min, clamped to the 30 min cap
        assertEquals(1_800_000L, resolved.startPositionMs)
        assertEquals(MEDIA_PREVIEW_CLIP_DURATION_MS, resolved.maxDurationMs)

        // Direct clip fails in ExoPlayer -> server HLS transcode (H.264/AAC) with its own PlaySessionId
        val hls = resolver.resolveFallback(movie, resolved)
        assertNotNull(hls)
        assertTrue(hls!!.isHls)
        assertTrue(hls.isServerTranscode)
        assertTrue(hls.url.contains("/Videos/mov99/master.m3u8?"))
        assertTrue(hls.url.contains("ApiKey=tok"))
        assertTrue(hls.url.contains("PlaySessionId=${hls.playSessionId}"))
        assertEquals(1_800_000L, hls.startPositionMs)

        // The failure is remembered: the next hover goes straight to the HLS clip
        assertEquals(hls, resolver.resolveTrailer(movie))

        // HLS also fails -> nothing left, preview quietly keeps the backdrop
        assertNull(resolver.resolveFallback(movie, hls))
    }

    @Test
    fun `failed YouTube trailer falls back to the Jellyfin preview clip`() = runBlocking {
        val okHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("[]".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val api = JellyfinApiClient(okHttp)
        api.updateSession(
            StoredSession(
                serverUrl = "http://192.168.0.7:8096",
                accessToken = "tok",
                userId = "u1",
                deviceId = "jptv-1",
            ),
        )
        val resolver = TrailerResolver(api, okHttp)
        val movie = sampleMediaItem(id = "mov7", name = "Thunderbolts*", runtimeMinutes = 127L)
        val youtube = ResolvedTrailerStream(
            url = "https://rr2---sn-x.googlevideo.com/videoplayback?itag=136&clen=9910886",
            source = TrailerSource.YOUTUBE_INNERTUBE,
            videoId = "7rs_HhSA7XY",
        )

        val next = resolver.resolveFallback(movie, youtube)
        assertNotNull(next)
        assertEquals(TrailerSource.MEDIA_PREVIEW_CLIP, next!!.source)
        assertTrue(next.url.contains("/Videos/mov7/stream?Static=true"))
        assertEquals("mov7", next.itemId)
    }

    // ------------------------------------------------------------------ YouTube range chunking & resume

    @Test
    fun `YouTube byte ranges are bounded and resume plans respect attempts and duration`() {
        assertTrue(isYouTubeMediaHost("rr2---sn-5jucgv5qc5oq-cage7.googlevideo.com"))
        assertFalse(isYouTubeMediaHost("192.168.0.7"))
        assertFalse(isYouTubeMediaHost(null))

        assertEquals(9_910_886L, parseYouTubeContentLength("expire=1&itag=136&clen=9910886&dur=150.1"))
        assertNull(parseYouTubeContentLength("itag=136&dur=150.1"))
        assertNull(parseYouTubeContentLength(null))

        assertEquals(YOUTUBE_RANGE_CHUNK_BYTES, planNextRangeChunk(0L, 9_910_886L))
        assertEquals(10_886L, planNextRangeChunk(9_900_000L, 9_910_886L))
        assertEquals(0L, planNextRangeChunk(9_910_886L, 9_910_886L))

        val resume = planYouTubeResume(refreshAttempt = 0, resumeAtMs = 18_000L)
        assertNotNull(resume)
        assertEquals(18_000L, resume!!.startPositionMs)
        assertEquals(YOUTUBE_PREVIEW_MAX_DURATION_MS - 18_000L, resume.remainingMs)
        assertNull(planYouTubeResume(refreshAttempt = YOUTUBE_MAX_REFRESH_ATTEMPTS, resumeAtMs = 5_000L))
        assertNull(planYouTubeResume(refreshAttempt = 0, resumeAtMs = YOUTUBE_PREVIEW_MAX_DURATION_MS - 1_000L))
    }

    @Test
    fun `hover previews play with sound at a low volume by default`() {
        assertFalse(TRAILER_DEFAULT_MUTED)
        assertEquals(0.35f, TRAILER_AUDIBLE_VOLUME, 0.0001f)
    }

    @Test
    fun `resolveInlineTrailerTarget only targets the actively focused rail card`() {
        val item = sampleMediaItem(id = "cw1", name = "Dune")
        val hero = FocusedHeroPresentation(
            slotKey = "cw_cw1",
            item = item,
            badgeLabel = "Continue Watching",
        )

        // Focused top-rail card drives the Hero banner statically while playing the trailer inline in the card
        val active = resolveInlineTrailerTarget(
            trailersEnabled = true,
            homeContentHasFocus = true,
            focusedCardSlotKey = "cw_cw1",
            displayedHero = hero,
        )
        assertNotNull(active)
        assertEquals("cw_cw1", active!!.slotKey)
        assertEquals("cw1", active.item.id)

        // When focus leaves media rails (e.g. Top Bar, SyncPlay banner, Libraries), Hero stays static and trailer stops
        assertNull(
            resolveInlineTrailerTarget(
                trailersEnabled = true,
                homeContentHasFocus = true,
                focusedCardSlotKey = null,
                displayedHero = hero,
            ),
        )
        // Mid-debounce mismatch does not attach a stale target
        assertNull(
            resolveInlineTrailerTarget(
                trailersEnabled = true,
                homeContentHasFocus = true,
                focusedCardSlotKey = "ra_other",
                displayedHero = hero,
            ),
        )
        // Disabled setting or unfocused Home suppresses trailer playback
        assertNull(
            resolveInlineTrailerTarget(
                trailersEnabled = false,
                homeContentHasFocus = true,
                focusedCardSlotKey = "cw_cw1",
                displayedHero = hero,
            ),
        )
        assertNull(
            resolveInlineTrailerTarget(
                trailersEnabled = true,
                homeContentHasFocus = false,
                focusedCardSlotKey = "cw_cw1",
                displayedHero = hero,
            ),
        )
    }

    @Test
    fun `fallback policy and InnerTube playability diagnostics`() {
        val yt = ResolvedTrailerStream(url = "https://x.googlevideo.com/v", source = TrailerSource.YOUTUBE_INNERTUBE)
        val clip = ResolvedTrailerStream(url = "http://jf/Videos/1/stream", source = TrailerSource.MEDIA_PREVIEW_CLIP)
        assertTrue(shouldAdvanceTrailerFallback(yt, afterFirstFrame = false))
        assertFalse(shouldAdvanceTrailerFallback(yt, afterFirstFrame = true))
        assertTrue(shouldAdvanceTrailerFallback(clip, afterFirstFrame = true))

        assertEquals(
            "LOGIN_REQUIRED: Sign in to confirm you're not a bot",
            extractInnerTubePlayability(
                """{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Sign in to confirm you're not a bot"}}""",
            ),
        )
        assertEquals("OK", extractInnerTubePlayability("""{"playabilityStatus":{"status":"OK"}}"""))
        assertEquals("unparseable", extractInnerTubePlayability("not json"))
        assertFalse(yt.describe().contains("googlevideo"))
    }

    // ------------------------------------------------------------------ Zero-Layout-Thrash Card & Top Bar Logic

    @Test
    fun `computeNetflixRailCardState keeps landscape geometry constant and widens focused posters to 16x9`() {
        val landscapeUnfocused = computeNetflixRailCardState(isFocused = false, preferPoster = false)
        val landscapeFocused = computeNetflixRailCardState(isFocused = true, preferPoster = false, isExpanded = true)
        val landscapeFocusedPlaying = computeNetflixRailCardState(
            isFocused = true,
            isTrailerPlaying = true,
            preferPoster = false,
        )
        val posterUnfocused = computeNetflixRailCardState(isFocused = false, preferPoster = true)
        val posterFocusedDwelling = computeNetflixRailCardState(isFocused = true, preferPoster = true)
        val posterExpanded = computeNetflixRailCardState(isFocused = true, preferPoster = true, isExpanded = true)
        val posterExpandedPlaying = computeNetflixRailCardState(
            isFocused = true,
            isTrailerPlaying = true,
            preferPoster = true,
            isExpanded = true,
        )

        // Landscape cards never change size (pure GPU scale) and host trailers inline when focused
        assertEquals(landscapeUnfocused.targetWidthDp, landscapeFocused.targetWidthDp, 0.001f)
        assertEquals(landscapeUnfocused.targetHeightDp, landscapeFocused.targetHeightDp, 0.001f)
        assertTrue(landscapeFocused.scale > landscapeUnfocused.scale)
        assertTrue(landscapeFocused.borderWidthDp > landscapeUnfocused.borderWidthDp)
        assertTrue(landscapeUnfocused.useWideBackdropArt)
        assertFalse(landscapeFocused.showTrailerLayer)
        assertTrue(landscapeFocusedPlaying.showTrailerLayer)

        // Poster stays 2:3 while the focus dwell runs (no relayout during D-pad scrubbing)
        assertEquals(posterUnfocused.targetWidthDp, posterFocusedDwelling.targetWidthDp, 0.001f)
        assertTrue(posterFocusedDwelling.scale > posterUnfocused.scale)
        assertFalse(posterUnfocused.useWideBackdropArt)
        assertFalse(posterFocusedDwelling.useWideBackdropArt)

        // After the dwell it widens to 16:9 at the same height with wide backdrop art
        assertEquals(posterUnfocused.targetHeightDp, posterExpanded.targetHeightDp, 0.001f)
        assertEquals(16f / 9f, posterExpanded.targetWidthDp / posterExpanded.targetHeightDp, 0.001f)
        assertTrue(posterExpanded.useWideBackdropArt)
        assertFalse(posterExpanded.showTrailerLayer)
        assertTrue(posterExpandedPlaying.showTrailerLayer)

        // Unfocused cards never expand or show trailers, even if a stale expanded flag is passed
        val posterStale = computeNetflixRailCardState(isFocused = false, isTrailerPlaying = true, preferPoster = true, isExpanded = true)
        assertEquals(posterUnfocused.targetWidthDp, posterStale.targetWidthDp, 0.001f)
        assertFalse(posterStale.showTrailerLayer)
    }

    @Test
    fun `computeTopBarVisualMetrics keeps layout geometry constant and emphasizes via GPU alpha and scale`() {
        val unfocused = computeTopBarVisualMetrics(hasFocus = false)
        val focused = computeTopBarVisualMetrics(hasFocus = true)

        // Constant pill layout dimensions prevent full-screen relayout when moving to/from Top Bar
        assertEquals(unfocused.pillHeightDp, focused.pillHeightDp, 0.001f)
        assertEquals(unfocused.iconSizeDp, focused.iconSizeDp, 0.001f)
        assertEquals(unfocused.fontSizeSp, focused.fontSizeSp, 0.001f)
        assertEquals(unfocused.horizontalPaddingDp, focused.horizontalPaddingDp, 0.001f)

        assertTrue(focused.barAlpha > unfocused.barAlpha)
        assertEquals(1.0f, focused.barAlpha, 0.001f)
        assertTrue(focused.barScale > unfocused.barScale)
        assertEquals(1.0f, focused.barScale, 0.001f)
    }

    // ------------------------------------------------------------------ Netflix Hero Badges & Episode Labels

    @Test
    fun `formatCompactEpisodeLabel and buildHeroTechBadgePills format crisp Netflix metadata`() {
        assertEquals("S1 E4 · The Signal", Formatters.formatCompactEpisodeLabel(1, 4, "The Signal"))
        assertEquals("S2 E1", Formatters.formatCompactEpisodeLabel(2, 1, ""))
        assertEquals("E7 · Finale", Formatters.formatCompactEpisodeLabel(null, 7, "Finale"))

        val item = sampleMediaItem(
            id = "mov1",
            name = "Blade Runner 2049",
            streams = listOf(
                MediaStreamInfo(
                    index = 0,
                    type = "Video",
                    codec = "hevc",
                    language = "",
                    displayTitle = "4K HEVC Dolby Vision",
                    isDefault = true,
                    isForced = false,
                    isExternal = false,
                    isTextSubtitle = false,
                    deliveryUrl = null,
                    width = 3840,
                    height = 2160,
                    videoRange = "HDR",
                    videoRangeType = "DOVIWithHDR10",
                ),
                MediaStreamInfo(
                    index = 1,
                    type = "Audio",
                    codec = "eac3",
                    language = "eng",
                    displayTitle = "English 5.1",
                    isDefault = true,
                    isForced = false,
                    isExternal = false,
                    isTextSubtitle = false,
                    deliveryUrl = null,
                    channels = 6,
                    channelLayout = "5.1",
                ),
            ),
        )
        assertEquals(listOf("4K", "DV", "5.1"), buildHeroTechBadgePills(item))
    }

    // ------------------------------------------------------------------ Live Bugs #1 & #2: SyncPlay Reachability, Bottom Edge Clamping & Detached Focus Safety

    @Test
    fun `SyncPlay banner is top-entry section and directly reachable above first media rail`() {
        val feed = HomeFeed(
            continueWatching = listOf(sampleMediaItem(id = "cw1", name = "Severance")),
            recentlyAdded = listOf(sampleMediaItem(id = "ra1", name = "Dune")),
            libraries = listOf(
                LibraryView("lib1", "Movies", "movies", null),
                LibraryView("lib2", "Collections", "boxsets", null),
                LibraryView("lib3", "TV Shows", "tvshows", null),
            ),
        )

        // When joined or open SyncPlay groups exist, SYNCPLAY is section 0 (top entry from Top Bar)
        // while initial launch focus starts on CONTINUE_WATCHING (section 1) — 1 D-pad Up reaches Manage SyncPlay!
        val withSyncPlay = computeHomeSectionOrder(feed, hasSyncPlayBanner = true)
        assertEquals(
            listOf(
                HomeSectionKey.SYNCPLAY,
                HomeSectionKey.CONTINUE_WATCHING,
                HomeSectionKey.RECENTLY_ADDED,
                HomeSectionKey.LIBRARIES,
            ),
            withSyncPlay,
        )
        assertEquals(HomeSectionKey.SYNCPLAY, resolveHomeTopEntrySection(withSyncPlay))
        assertEquals(HomeSectionKey.CONTINUE_WATCHING, resolveHomeInitialFocusSection(withSyncPlay))
        assertEquals(HomeSectionKey.LIBRARIES, withSyncPlay.last())

        // Without SyncPlay banner, top entry & initial focus both target CONTINUE_WATCHING
        val withoutSyncPlay = computeHomeSectionOrder(feed, hasSyncPlayBanner = false)
        assertEquals(HomeSectionKey.CONTINUE_WATCHING, resolveHomeTopEntrySection(withoutSyncPlay))
        assertEquals(HomeSectionKey.CONTINUE_WATCHING, resolveHomeInitialFocusSection(withoutSyncPlay))
    }

    @Test
    fun `discovery rails follow Recently Added and precede Libraries`() {
        val feed = HomeFeed(
            recentlyAdded = listOf(sampleMediaItem(id = "ra1", name = "Dune")),
            suggested = listOf(sampleMediaItem(id = "sg1", name = "The Machinist")),
            recommendations = listOf(
                HomeRecommendationRow(
                    id = "SimilarToRecentlyPlayed_1",
                    title = "Because You Watched Real Steel",
                    items = listOf(sampleMediaItem(id = "rc1", name = "Heat")),
                ),
            ),
            topRated = listOf(sampleMediaItem(id = "tr1", name = "Coco")),
            libraries = listOf(LibraryView("lib1", "Movies", "movies", null)),
        )
        assertEquals(
            listOf(
                HomeSectionKey.RECENTLY_ADDED,
                HomeSectionKey.SUGGESTED,
                HomeSectionKey.RECOMMENDATIONS,
                HomeSectionKey.TOP_RATED,
                HomeSectionKey.LIBRARIES,
            ),
            computeHomeSectionOrder(feed, hasSyncPlayBanner = false),
        )
        assertEquals(listOf("ra1", "sg1", "rc1", "tr1"), feed.allMediaItems.map { it.id })

        // Discovery-only Home (fresh account): initial focus lands on the first discovery rail
        val discoveryOnly = HomeFeed(
            suggested = listOf(sampleMediaItem(id = "sg1", name = "The Machinist")),
            libraries = listOf(LibraryView("lib1", "Movies", "movies", null)),
        )
        assertEquals(
            HomeSectionKey.SUGGESTED,
            resolveHomeInitialFocusSection(computeHomeSectionOrder(discoveryOnly, hasSyncPlayBanner = false)),
        )
    }

    @Test
    fun `recommendation categories map to titled rows with Top Rated as the empty fallback`() {
        assertEquals("Because You Watched Real Steel", buildRecommendationRowTitle("SimilarToRecentlyPlayed", "Real Steel"))
        assertEquals("Because You Liked Coco", buildRecommendationRowTitle("SimilarToLikedItem", "Coco"))
        assertEquals("Starring Robert Pattinson", buildRecommendationRowTitle("HasActorFromRecentlyPlayed", "Robert Pattinson"))
        assertEquals("Directed by Denis Villeneuve", buildRecommendationRowTitle("HasDirectorFromRecentlyPlayed", "Denis Villeneuve"))
        assertEquals("Recommended For You", buildRecommendationRowTitle("SimilarToRecentlyPlayed", "  "))

        val heat = sampleMediaItem(id = "heat", name = "Heat")
        val rows = buildRecommendationRows(
            listOf(
                RawRecommendationCategory("SimilarToRecentlyPlayed", "Real Steel", "c1", listOf(heat, heat)),
                RawRecommendationCategory("SimilarToRecentlyPlayed", "Real Steel", "c2", listOf(heat)),
                RawRecommendationCategory("HasActorFromRecentlyPlayed", "Robert Pattinson", "c3", emptyList()),
            ),
        )
        assertEquals(1, rows.size)
        assertEquals("Because You Watched Real Steel", rows[0].title)
        assertEquals(listOf("heat"), rows[0].items.map { it.id })

        val coco = sampleMediaItem(id = "coco", name = "Coco")
        assertEquals(listOf("coco"), selectTopRatedDiscoveryRow(emptyList(), listOf(coco, coco)).map { it.id })
        assertTrue(selectTopRatedDiscoveryRow(rows, listOf(coco)).isEmpty())
    }

    @Test
    fun `bottom library row clamps trailing right and down edges and guards detached FocusRequester`() {
        // 3 bottom library options: Movies (0), Collections (1), TV Shows (2)
        val firstLib = computeRailFocusBoundary(index = 0, itemCount = 3, isBottomSection = true)
        assertTrue(firstLib.blockLeft)
        assertFalse(firstLib.blockRight)
        assertTrue(firstLib.blockDown)

        val middleLib = computeRailFocusBoundary(index = 1, itemCount = 3, isBottomSection = true)
        assertFalse(middleLib.blockLeft)
        assertFalse(middleLib.blockRight)
        assertTrue(middleLib.blockDown)

        // Last option ("TV Shows") blocks both Right and Down so focus NEVER jumps back to Home!
        val lastLib = computeRailFocusBoundary(index = 2, itemCount = 3, isBottomSection = true)
        assertFalse(lastLib.blockLeft)
        assertTrue(lastLib.blockRight)
        assertTrue(lastLib.blockDown)

        // Non-bottom rail still blocks left/right ends but allows Down to move to next shelf
        val middleRailLast = computeRailFocusBoundary(index = 4, itemCount = 5, isBottomSection = false)
        assertFalse(middleRailLast.blockLeft)
        assertTrue(middleRailLast.blockRight)
        assertFalse(middleRailLast.blockDown)

        // Pressing Down from Top Navigation Bar NEVER calls requestFocus() on a detached LazyColumn FocusRequester
        assertFalse(canRequestFocusSafely(isTargetAttached = false, hasContent = true))
        assertFalse(canRequestFocusSafely(isTargetAttached = true, hasContent = false))
        assertTrue(canRequestFocusSafely(isTargetAttached = true, hasContent = true))
    }

    private fun sampleMediaItem(
        id: String,
        name: String,
        runtimeMinutes: Long = 120L,
        streams: List<MediaStreamInfo> = emptyList(),
    ): MediaItem = MediaItem(
        id = id,
        name = name,
        type = "Movie",
        overview = "Sample overview",
        productionYear = 2024,
        communityRating = 8.4,
        officialRating = "PG-13",
        runtimeTicks = Formatters.msToTicks(runtimeMinutes * 60_000L),
        playbackPositionTicks = 0L,
        played = false,
        seriesId = null,
        seriesName = null,
        seasonId = null,
        seasonName = null,
        parentIndexNumber = null,
        indexNumber = null,
        posterUrl = "http://192.168.0.7:8096/Items/$id/Images/Primary?maxWidth=360",
        backdropUrl = "http://192.168.0.7:8096/Items/$id/Images/Backdrop?maxWidth=960",
        thumbUrl = null,
        logoUrl = null,
        mediaSourceId = id,
        container = "mkv",
        videoCodec = "hevc",
        audioCodec = "eac3",
        width = 3840,
        height = 2160,
        genres = listOf("Sci-Fi", "Drama"),
        streams = streams,
    )
}
