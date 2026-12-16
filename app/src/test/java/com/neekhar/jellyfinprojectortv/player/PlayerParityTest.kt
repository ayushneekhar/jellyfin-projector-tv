package com.neekhar.jellyfinprojectortv.player

import androidx.datastore.preferences.core.mutablePreferencesOf
import com.neekhar.jellyfinprojectortv.core.storage.PcApiConfig
import com.neekhar.jellyfinprojectortv.core.storage.PlayerPreferences
import com.neekhar.jellyfinprojectortv.core.storage.SessionStore
import com.neekhar.jellyfinprojectortv.core.storage.StoredSession
import com.neekhar.jellyfinprojectortv.core.storage.SubtitleEdgeStyle
import com.neekhar.jellyfinprojectortv.core.storage.SubtitleTextColor
import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfPlaybackStopRequest
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfResult
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfSessionCapabilitiesRequest
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaChapter
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaSegment
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaSegmentType
import com.neekhar.jellyfinprojectortv.data.jellyfin.QualityPreset
import com.neekhar.jellyfinprojectortv.data.jellyfin.RemoteSubtitleResult
import com.neekhar.jellyfinprojectortv.data.jellyfin.SubtitleReleaseMatcher
import com.neekhar.jellyfinprojectortv.data.subsync.PcApiSubsyncClient
import com.neekhar.jellyfinprojectortv.data.subsync.SubsyncResult
import com.neekhar.jellyfinprojectortv.ui.player.AspectMode
import com.neekhar.jellyfinprojectortv.ui.player.MEDIA3_ERR_IO_BAD_HTTP_STATUS
import com.neekhar.jellyfinprojectortv.ui.player.MEDIA3_ERR_IO_NETWORK_CONNECTION_FAILED
import com.neekhar.jellyfinprojectortv.ui.player.MEDIA3_ERR_IO_NETWORK_CONNECTION_TIMEOUT
import com.neekhar.jellyfinprojectortv.ui.player.MEDIA3_ERR_TIMEOUT
import com.neekhar.jellyfinprojectortv.ui.player.PlayerSubtitleTrack
import com.neekhar.jellyfinprojectortv.ui.player.SleepTimerPreset
import com.neekhar.jellyfinprojectortv.ui.player.USERDATA_PROGRESS_THROTTLE_MS
import com.neekhar.jellyfinprojectortv.ui.player.WebVttCue
import com.neekhar.jellyfinprojectortv.ui.player.computeHeardItNowOffsetMs
import com.neekhar.jellyfinprojectortv.ui.player.formatSleepTimerRemainingShort
import com.neekhar.jellyfinprojectortv.ui.player.isPlaybackConsideredComplete
import com.neekhar.jellyfinprojectortv.ui.player.isTransientPlaybackNetworkError
import com.neekhar.jellyfinprojectortv.ui.player.resolveNextChapterTargetMs
import com.neekhar.jellyfinprojectortv.ui.player.resolvePreviousChapterTargetMs
import com.neekhar.jellyfinprojectortv.ui.player.resolveSubtitleStreamIndexForSessionReport
import com.neekhar.jellyfinprojectortv.ui.player.selectNearbyLocalDialogueCues
import com.neekhar.jellyfinprojectortv.ui.player.shouldShowNextEpisodeOverlay
import com.neekhar.jellyfinprojectortv.ui.player.shouldWriteUserDataProgress
import com.neekhar.jellyfinprojectortv.ui.player.transientRetryDelayMs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

class PlayerParityTest {

    @Test
    fun `QualityPreset builds multi-tier HLS URLs with MaxWidth, AudioBitrate, and AudioStreamIndex`() {
        val api = JellyfinApiClient(OkHttpClient())
        api.updateSession(
            StoredSession(
                serverUrl = "http://192.168.0.7:8096",
                accessToken = "tok1",
                userId = "u1",
                deviceId = "jptv-1",
            ),
        )

        assertTrue(QualityPreset.ORIGINAL.isDirectPlay)
        assertFalse(QualityPreset.HLS_1080P.isDirectPlay)

        val hls720 = api.hlsUrlForPreset(
            itemId = "m1",
            mediaSourceId = "ms1",
            playSessionId = "ps1",
            preset = QualityPreset.HLS_720P,
            audioStreamIndex = 2,
        )
        assertTrue(hls720.contains("MaxWidth=1280"))
        assertTrue(hls720.contains("AudioBitrate=192000"))
        assertTrue(hls720.contains("VideoBitrate=3808000"))
        assertTrue(hls720.contains("AudioStreamIndex=2"))

        val hls480 = api.hlsUrlForPreset(
            itemId = "m1",
            mediaSourceId = "ms1",
            playSessionId = "ps2",
            preset = QualityPreset.HLS_480P,
            audioStreamIndex = null,
        )
        assertTrue(hls480.contains("MaxWidth=854"))
        assertTrue(hls480.contains("AudioBitrate=128000"))
        assertTrue(hls480.contains("VideoBitrate=1372000"))
        assertFalse(hls480.contains("AudioStreamIndex="))
    }

    @Test
    fun `isTransientPlaybackNetworkError distinguishes brief Wi-Fi drops from codec and 4xx errors`() {
        assertTrue(isTransientPlaybackNetworkError(MEDIA3_ERR_TIMEOUT))
        assertTrue(isTransientPlaybackNetworkError(MEDIA3_ERR_IO_NETWORK_CONNECTION_FAILED))
        assertTrue(isTransientPlaybackNetworkError(MEDIA3_ERR_IO_NETWORK_CONNECTION_TIMEOUT))
        assertTrue(isTransientPlaybackNetworkError(MEDIA3_ERR_IO_BAD_HTTP_STATUS, httpStatusCode = 502))
        assertTrue(isTransientPlaybackNetworkError(MEDIA3_ERR_IO_BAD_HTTP_STATUS, httpStatusCode = 503))
        assertTrue(isTransientPlaybackNetworkError(MEDIA3_ERR_IO_BAD_HTTP_STATUS, httpStatusCode = 408))

        // Hard 4xx HTTP errors and codec/decoder errors (4001/4003) should not be retried as Wi-Fi drops
        assertFalse(isTransientPlaybackNetworkError(MEDIA3_ERR_IO_BAD_HTTP_STATUS, httpStatusCode = 404))
        assertFalse(isTransientPlaybackNetworkError(MEDIA3_ERR_IO_BAD_HTTP_STATUS, httpStatusCode = 401))
        assertFalse(isTransientPlaybackNetworkError(4001))
        assertFalse(isTransientPlaybackNetworkError(4003))

        assertTrue(transientRetryDelayMs(1) < transientRetryDelayMs(2))
    }

    @Test
    fun `UserData completion threshold and progress throttling match Jellyfin resume rules`() {
        // 90% completion threshold
        assertFalse(isPlaybackConsideredComplete(positionMs = 89_000L, durationMs = 100_000L))
        assertTrue(isPlaybackConsideredComplete(positionMs = 90_000L, durationMs = 100_000L))
        assertTrue(isPlaybackConsideredComplete(positionMs = 99_500L, durationMs = 100_000L))
        assertFalse(isPlaybackConsideredComplete(positionMs = 0L, durationMs = 100_000L))
        assertFalse(isPlaybackConsideredComplete(positionMs = 50_000L, durationMs = 0L))

        // Pause and initial write always persist immediately
        assertTrue(shouldWriteUserDataProgress(1_000L, 0L, 10_000L, -1L, isPaused = false))
        assertTrue(shouldWriteUserDataProgress(2_000L, 1_500L, 10_500L, 10_000L, isPaused = true))

        // Within 15s and <5s movement is throttled
        assertFalse(
            shouldWriteUserDataProgress(
                nowMonoMs = 10_000L,
                lastWriteMonoMs = 5_000L,
                positionMs = 12_000L,
                lastWrittenPosMs = 10_000L,
                isPaused = false,
            ),
        )

        // >=15s elapsed writes
        assertTrue(
            shouldWriteUserDataProgress(
                nowMonoMs = 5_000L + USERDATA_PROGRESS_THROTTLE_MS,
                lastWriteMonoMs = 5_000L,
                positionMs = 12_000L,
                lastWrittenPosMs = 10_000L,
                isPaused = false,
            ),
        )

        // >=5s seek/jump writes immediately
        assertTrue(
            shouldWriteUserDataProgress(
                nowMonoMs = 6_000L,
                lastWriteMonoMs = 5_000L,
                positionMs = 20_000L,
                lastWrittenPosMs = 10_000L,
                isPaused = false,
            ),
        )
    }

    @Test
    fun `JellyfinApiClient prefetch cache serves hits within TTL, dedupes concurrent calls, and invalidates on updates`() =
        runBlocking {
            var nowMs = 1_000L
            val itemCalls = AtomicInteger(0)
            val segmentCalls = AtomicInteger(0)
            val userDataBodies = mutableListOf<String>()

            val okHttp = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    val path = req.url.encodedPath
                    when {
                        path.endsWith("/UserData") -> {
                            val buf = okio.Buffer()
                            req.body?.writeTo(buf)
                            userDataBodies.add(buf.readUtf8())
                            jsonResponse(chain, 200, "{}")
                        }
                        path.contains("/MediaSegments/") -> {
                            segmentCalls.incrementAndGet()
                            jsonResponse(
                                chain,
                                200,
                                """{"Items":[{"Type":"Intro","StartTicks":100000000,"EndTicks":450000000}]}""",
                            )
                        }
                        path.contains("/Items/item1") -> {
                            itemCalls.incrementAndGet()
                            jsonResponse(
                                chain,
                                200,
                                """{"Id":"item1","Name":"Dune","Type":"Movie","Path":"/media/Dune.2021.2160p.REMUX-FraMeSToR.mkv"}""",
                            )
                        }
                        path.contains("/Sessions/Playing/Stopped") -> jsonResponse(chain, 204, "")
                        else -> jsonResponse(chain, 404, "{}")
                    }
                }
                .build()

            val api = JellyfinApiClient(okHttp, monoClockMs = { nowMs })
            api.updateSession(
                StoredSession(
                    serverUrl = "http://192.168.0.7:8096",
                    accessToken = "tok",
                    userId = "u1",
                    deviceId = "jptv-1",
                ),
            )

            // Prefetch populates both item and segments caches in parallel
            api.prefetchPlaybackContext("item1")
            assertEquals(1, itemCalls.get())
            assertEquals(1, segmentCalls.get())

            // Subsequent cached reads hit memory with 0 network calls
            val cachedItem = api.getItem("item1", useCache = true) as JfResult.Ok
            assertEquals("/media/Dune.2021.2160p.REMUX-FraMeSToR.mkv", cachedItem.data.filePath)
            val cachedSegs = api.getMediaSegments("item1", useCache = true)
            assertEquals(1, cachedSegs.size)
            assertEquals(1, itemCalls.get())
            assertEquals(1, segmentCalls.get())

            // Advancing past 60s TTL forces a fresh fetch
            nowMs += JellyfinApiClient.PLAYBACK_CACHE_TTL_MS + 1L
            val concurrent = listOf(
                async { api.getItem("item1", useCache = true) },
                async { api.getItem("item1", useCache = true) },
            ).awaitAll()
            assertTrue(concurrent.all { it is JfResult.Ok })
            assertEquals(2, itemCalls.get())

            // updateUserData posts expected payload AND invalidates item cache
            val udRes = api.updateUserData("item1", played = false, positionTicks = 123_000_000L)
            assertTrue(udRes is JfResult.Ok)
            assertEquals(1, userDataBodies.size)
            assertTrue(userDataBodies[0].contains("\"Played\":false"))
            assertTrue(userDataBodies[0].contains("\"PlaybackPositionTicks\":123000000"))

            // Cache was invalidated so next cached read fetches fresh
            api.getItem("item1", useCache = true)
            assertEquals(3, itemCalls.get())

            // reportPlaybackStopped also invalidates item cache
            api.reportPlaybackStopped(JfPlaybackStopRequest("item1", "ms1", "ps1", 123_000_000L))
            api.getItem("item1", useCache = true)
            assertEquals(4, itemCalls.get())
        }

    @Test
    fun `shouldShowNextEpisodeOverlay triggers on OUTRO segment and final 20s, and honors sleep timer`() {
        val outro = listOf(MediaSegment(MediaSegmentType.OUTRO, startMs = 2_400_000L, endMs = 2_600_000L))

        // Mid-episode: hidden
        assertFalse(
            shouldShowNextEpisodeOverlay(
                hasNextEpisode = true,
                dismissed = false,
                isEnded = false,
                currentPositionMs = 1_200_000L,
                durationMs = 2_600_000L,
                segments = outro,
                sleepTimerPreset = SleepTimerPreset.OFF,
            ),
        )

        // Inside OUTRO segment (even with >20s remaining): visible!
        assertTrue(
            shouldShowNextEpisodeOverlay(
                hasNextEpisode = true,
                dismissed = false,
                isEnded = false,
                currentPositionMs = 2_450_000L,
                durationMs = 2_600_000L,
                segments = outro,
                sleepTimerPreset = SleepTimerPreset.OFF,
            ),
        )

        // Sleep timer END_OF_EPISODE suppresses Next Episode overlay
        assertFalse(
            shouldShowNextEpisodeOverlay(
                hasNextEpisode = true,
                dismissed = false,
                isEnded = true,
                currentPositionMs = 2_600_000L,
                durationMs = 2_600_000L,
                segments = outro,
                sleepTimerPreset = SleepTimerPreset.END_OF_EPISODE,
            ),
        )

        // Without segments, triggers within final 20 seconds
        assertTrue(
            shouldShowNextEpisodeOverlay(
                hasNextEpisode = true,
                dismissed = false,
                isEnded = false,
                currentPositionMs = 2_585_000L,
                durationMs = 2_600_000L,
                segments = emptyList(),
                sleepTimerPreset = SleepTimerPreset.OFF,
            ),
        )
    }

    @Test
    fun `Heard It Now offset calculation and nearby dialogue windowing work accurately`() {
        // Spoken at 10.5s, cue timestamped at 8.0s -> need +2500ms offset so subtitle shifts later to 10.5s
        assertEquals(2_500L, computeHeardItNowOffsetMs(currentPlaybackMs = 10_500L, cueStartMs = 8_000L))
        // Spoken at 8.0s, cue timestamped at 10.5s -> need -2500ms offset
        assertEquals(-2_500L, computeHeardItNowOffsetMs(currentPlaybackMs = 8_000L, cueStartMs = 10_500L))

        val cues = listOf(
            WebVttCue(startMs = 5_000L, endMs = 7_000L, text = "Too early"),
            WebVttCue(startMs = 50_000L, endMs = 52_000L, text = "Line one\nwith wrap"),
            WebVttCue(startMs = 58_000L, endMs = 60_000L, text = "Line two"),
            WebVttCue(startMs = 63_000L, endMs = 66_000L, text = "Line three"),
            WebVttCue(startMs = 120_000L, endMs = 122_000L, text = "Too late"),
        )
        val nearby = selectNearbyLocalDialogueCues(cues, positionMs = 60_000L, subtitleOffsetMs = 0L, windowMs = 20_000L)
        assertEquals(3, nearby.size)
        assertEquals("Line one with wrap", nearby[0].text)
        assertEquals(50_000L, nearby[0].startMs)
        assertEquals("Line two", nearby[1].text)
        assertEquals("Line three", nearby[2].text)
    }

    @Test
    fun `SubtitleReleaseMatcher ranks hash, exact release stem, group, source, HI, and rating accurately`() {
        val file = "/movies/Dune.Part.Two.2024.2160p.UHD.BluRay.REMUX.TrueHD-FraMeSToR.mkv"
        val tokens = SubtitleReleaseMatcher.parseReleaseTokens(file)
        assertEquals("2160p", tokens.resolution)
        assertEquals("remux", tokens.source)
        assertEquals("framestor", tokens.releaseGroup)

        val popularWrongRelease = RemoteSubtitleResult(
            id = "web",
            name = "Dune.Part.Two.2024.1080p.WEB-DL.DDP5.1-FLUX.srt",
            format = "srt",
            language = "eng",
            downloadCount = 50_000,
            communityRating = 9.5,
            isHashMatch = false,
            isHearingImpaired = false,
            providerName = "OpenSubtitles",
        )
        val matchingGroupRelease = RemoteSubtitleResult(
            id = "group",
            name = "Dune.Part.Two.2024.2160p.REMUX-FraMeSToR.en.srt",
            format = "srt",
            language = "eng",
            downloadCount = 200,
            communityRating = 8.0,
            isHashMatch = false,
            isHearingImpaired = false,
            providerName = "OpenSubtitles",
        )
        val hashMatched = RemoteSubtitleResult(
            id = "hash",
            name = "Dune.Part.Two.2024.2160p.UHD.BluRay.REMUX.TrueHD-FraMeSToR.eng.srt",
            format = "srt",
            language = "eng",
            downloadCount = 12,
            communityRating = 7.0,
            isHashMatch = true,
            isHearingImpaired = false,
            providerName = "OpenSubtitles",
        )

        val ranked = SubtitleReleaseMatcher.rankRemoteSubtitles(
            results = listOf(popularWrongRelease, matchingGroupRelease, hashMatched),
            playingFileName = file,
            preferHearingImpaired = false,
        )
        assertEquals(listOf("hash", "group", "web"), ranked.map { it.id })
        assertTrue(ranked[0].releaseMatchScore > ranked[1].releaseMatchScore)
        assertTrue(ranked[1].releaseMatchScore > ranked[2].releaseMatchScore)
    }

    @Test
    fun `Chapter navigation resolves next chapter and previous chapter with 3s restart threshold`() {
        val chapters = listOf(
            MediaChapter(0, "Opening", 0L, null),
            MediaChapter(1, "Act 1", 60_000L, null),
            MediaChapter(2, "Act 2", 180_000L, null),
        )

        assertEquals(60_000L, resolveNextChapterTargetMs(chapters, 10_000L))
        assertEquals(180_000L, resolveNextChapterTargetMs(chapters, 60_000L))
        assertNull(resolveNextChapterTargetMs(chapters, 200_000L))

        // Past 3s into chapter 1 -> restarts chapter 1 (60s)
        assertEquals(60_000L, resolvePreviousChapterTargetMs(chapters, 65_000L))
        // Within 3s of chapter 1 start -> jumps back to chapter 0 (0s)
        assertEquals(0L, resolvePreviousChapterTargetMs(chapters, 62_000L))
        // Within 3s of chapter 0 start -> returns null (allows fallback to previous episode)
        assertNull(resolvePreviousChapterTargetMs(chapters, 2_000L))
    }

    @Test
    fun `Formatters formatEndsAt respects playback rate and 12h or 24h mode, plus bitrate and downloads`() {
        val now = Instant.parse("2026-12-16T20:00:00Z").toEpochMilli()
        // 60 minutes left at 1.0x -> 21:00
        assertEquals(
            "Ends at 21:00",
            Formatters.formatEndsAt(
                positionMs = 0L,
                durationMs = 3_600_000L,
                nowEpochMs = now,
                is24Hour = true,
                zoneId = ZoneOffset.UTC,
                locale = Locale.US,
                playbackRate = 1.0f,
            ),
        )
        // 60 minutes left at 2.0x -> 30 minutes wall time -> 8:30 PM
        assertEquals(
            "Ends at 8:30 PM",
            Formatters.formatEndsAt(
                positionMs = 0L,
                durationMs = 3_600_000L,
                nowEpochMs = now,
                is24Hour = false,
                zoneId = ZoneOffset.UTC,
                locale = Locale.US,
                playbackRate = 2.0f,
            ),
        )
        assertEquals("24.5 Mbps", Formatters.formatBitrate(24_500_000L))
        assertEquals("384 kbps", Formatters.formatBitrate(384_000L))
        assertEquals("1.2k", Formatters.formatDownloadCount(1_240))
        assertEquals("450", Formatters.formatDownloadCount(450))
        assertEquals("15m", formatSleepTimerRemainingShort(15 * 60_000L))
        assertEquals("45s", formatSleepTimerRemainingShort(45_000L))
    }

    @Test
    fun `TV Remote interoperability advertises SetPlaybackRate, reports -1 when subs off, and cycles AspectMode`() {
        val caps = JfSessionCapabilitiesRequest()
        assertTrue(caps.supportedCommands.contains("SetPlaybackRate"))

        val tracks = listOf(
            PlayerSubtitleTrack(
                id = "sub:3",
                streamIndex = 3,
                label = "English",
                language = "eng",
                codec = "srt",
                deliveryUri = "http://jf/sub/3.vtt",
                isExternal = true,
                isDefault = false,
                isForced = false,
                isTextSubtitle = true,
            ),
        )
        assertEquals(-1, resolveSubtitleStreamIndexForSessionReport(tracks, selectedSubtitleId = null))
        assertEquals(3, resolveSubtitleStreamIndexForSessionReport(tracks, selectedSubtitleId = "sub:3"))

        assertEquals(AspectMode.FILL, AspectMode.FIT.next())
        assertEquals(AspectMode.ZOOM, AspectMode.FILL.next())
        assertEquals(AspectMode.RATIO_16_9, AspectMode.ZOOM.next())
        assertEquals(AspectMode.FIT, AspectMode.RATIO_16_9.next())
    }

    @Test
    fun `SessionStore persists SubtitleEdgeStyle and SubtitleTextColor and PcApiSubsyncClient parses cues`() =
        runBlocking {
            val prefs = PlayerPreferences(
                subtitleEdgeStyle = SubtitleEdgeStyle.DROP_SHADOW,
                subtitleTextColor = SubtitleTextColor.YELLOW,
            )
            val store = mutablePreferencesOf()
            SessionStore.writePlayerPreferences(store, prefs)
            val restored = SessionStore.readPlayerPreferences(store)
            assertEquals(SubtitleEdgeStyle.DROP_SHADOW, restored.subtitleEdgeStyle)
            assertEquals(SubtitleTextColor.YELLOW, restored.subtitleTextColor)

            // PcApiSubsyncClient parses `cues` array for Heard It Now
            val okHttp = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    jsonResponse(
                        chain,
                        200,
                        """{"ok":true,"itemId":"m1","subtitleIndex":3,"isExternal":true,"canWrite":true,"hasBackup":false,"cues":[{"startMs":12000,"endMs":14500,"text":"Hello world"}]}""",
                    )
                }
                .build()
            val subsync = PcApiSubsyncClient(okHttp)
            subsync.updateConfig(PcApiConfig(baseUrl = "https://api.example.com", apiToken = "tok"))
            val res = subsync.probeSubtitleStatus("m1", 3, positionMs = 13_000L)
            assertTrue(res is SubsyncResult.Ok)
            val data = (res as SubsyncResult.Ok).data
            assertEquals(1, data.cues.size)
            assertEquals(12_000L, data.cues[0].startMs)
            assertEquals("Hello world", data.cues[0].text)
        }

    private fun jsonResponse(
        chain: okhttp3.Interceptor.Chain,
        code: Int,
        body: String,
    ): Response = Response.Builder()
        .request(chain.request())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("OK")
        .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
        .build()
}
