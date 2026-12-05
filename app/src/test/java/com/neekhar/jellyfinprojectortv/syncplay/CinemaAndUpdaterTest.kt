package com.neekhar.jellyfinprojectortv.syncplay

import com.neekhar.jellyfinprojectortv.core.ui.IdleStage
import com.neekhar.jellyfinprojectortv.core.ui.IdleTracker
import com.neekhar.jellyfinprojectortv.core.update.ApkUpdateLogic
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaSegmentType
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaSourceInfo
import com.neekhar.jellyfinprojectortv.data.jellyfin.TrickplayInfo
import com.neekhar.jellyfinprojectortv.data.syncplay.DeviceAudioState
import com.neekhar.jellyfinprojectortv.ui.player.PAUSED_PROGRESS_INTERVAL_MS
import com.neekhar.jellyfinprojectortv.ui.player.PLAYING_PROGRESS_INTERVAL_MS
import com.neekhar.jellyfinprojectortv.ui.player.PeriodicProgressAction
import com.neekhar.jellyfinprojectortv.ui.player.PlayerBackAction
import com.neekhar.jellyfinprojectortv.ui.player.PlayerDrawer
import com.neekhar.jellyfinprojectortv.ui.player.VolumeChangeDebouncer
import com.neekhar.jellyfinprojectortv.ui.player.WebVttShifter
import com.neekhar.jellyfinprojectortv.ui.player.canReportActivePlaybackSession
import com.neekhar.jellyfinprojectortv.ui.player.canReportVolumeChange
import com.neekhar.jellyfinprojectortv.ui.player.resolvePeriodicProgressAction
import com.neekhar.jellyfinprojectortv.ui.player.resolvePlayerBackAction
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaAndUpdaterTest {

    @Test
    fun `WebVttShifter shifts positive and negative cue timestamps accurately`() {
        val sample = """
            WEBVTT

            1
            00:00:01.000 --> 00:00:03.500 align:start
            Hello world

            2
            01:02.250 --> 01:05.000
            Second line
        """.trimIndent()

        val plus = WebVttShifter.shiftVtt(sample, 1_500L)
        assertTrue(plus.contains("00:00:02.500 --> 00:00:05.000 align:start"))
        assertTrue(plus.contains("00:01:03.750 --> 00:01:06.500"))

        val minus = WebVttShifter.shiftVtt(sample, -2_000L)
        assertTrue(minus.contains("00:00:00.000 --> 00:00:01.500 align:start"))
        assertTrue(minus.contains("00:01:00.250 --> 00:01:03.000"))
    }

    @Test
    fun `ApkUpdateLogic compares semver and parses GitHub release release-apk asset`() {
        assertTrue(ApkUpdateLogic.isNewerVersion("1.0.0", "1.1.0"))
        assertTrue(ApkUpdateLogic.isNewerVersion("1.1.0", "v1.1.1"))
        assertFalse(ApkUpdateLogic.isNewerVersion("1.1.0", "1.1.0"))
        assertFalse(ApkUpdateLogic.isNewerVersion("1.2.0", "1.1.9"))

        val body = """
            {
              "tag_name": "v1.1.0",
              "body": "Cinema parity + remote control receiver",
              "assets": [
                {
                  "name": "jellyfin-projector-tv-v1.1.0-debug.apk",
                  "browser_download_url": "https://github.com/ayushneekhar/jellyfin-projector-tv/releases/download/v1.1.0/jellyfin-projector-tv-v1.1.0-debug.apk",
                  "size": 12000000
                },
                {
                  "name": "jellyfin-projector-tv-v1.1.0-release.apk",
                  "browser_download_url": "https://github.com/ayushneekhar/jellyfin-projector-tv/releases/download/v1.1.0/jellyfin-projector-tv-v1.1.0-release.apk",
                  "size": 10485760
                },
                {
                  "name": "SHA256SUMS.txt",
                  "browser_download_url": "https://github.com/ayushneekhar/jellyfin-projector-tv/releases/download/v1.1.0/SHA256SUMS.txt",
                  "size": 256
                }
              ]
            }
        """.trimIndent()

        val parsed = ApkUpdateLogic.parseGithubReleaseJson(200, body).getOrThrow()
        assertEquals("1.1.0", parsed.versionName)
        assertEquals("jellyfin-projector-tv-v1.1.0-release.apk", parsed.assetName)
        assertEquals(10_485_760L, parsed.sizeBytes)
        assertNotNull(parsed.sha256SumsUrl)

        val validHash = "a".repeat(64)
        val sums = "$validHash  dist/jellyfin-projector-tv-v1.1.0-release.apk\n"
        assertEquals(validHash, ApkUpdateLogic.parseSha256FromSums(sums, parsed.assetName))
    }

    @Test
    fun `TrickplayInfo maps position to correct tile, row, and column`() {
        val info = TrickplayInfo(
            itemId = "item1",
            mediaSourceId = "ms1",
            width = 320,
            height = 180,
            tileWidth = 10,
            tileHeight = 10,
            thumbnailCount = 250,
            intervalMs = 10_000,
            tileUrlBuilder = { idx -> "http://jf/Videos/item1/Trickplay/320/$idx.jpg" },
        )
        val f0 = info.frameForPosition(0L)!!
        assertEquals(0, f0.tileIndex)
        assertEquals(0, f0.row)
        assertEquals(0, f0.col)

        // 125th thumbnail (1250s = 1_250_000ms) -> tile 1, inTile 25 -> row 2, col 5
        val f125 = info.frameForPosition(1_250_000L)!!
        assertEquals(1, f125.tileIndex)
        assertEquals(2, f125.row)
        assertEquals(5, f125.col)
        assertEquals("http://jf/Videos/item1/Trickplay/320/1.jpg", f125.tileUrl)
    }

    @Test
    fun `IdleTracker transitions at 5m ambient and 30m auto-sleep and pauses while playing`() {
        var now = 1_000L
        val tracker = IdleTracker(monoClockMs = { now })
        assertEquals(IdleStage.ACTIVE, tracker.evaluateNow(now))

        now += 4 * 60_000L
        assertEquals(IdleStage.ACTIVE, tracker.evaluateNow(now))

        now += 60_000L // 5m total
        assertEquals(IdleStage.AMBIENT, tracker.evaluateNow(now))

        now += 25 * 60_000L // 30m total
        assertEquals(IdleStage.AUTO_SLEEP, tracker.evaluateNow(now))

        tracker.recordUserActivity()
        assertEquals(IdleStage.ACTIVE, tracker.stage.value)

        tracker.setVideoActivelyPlaying(true)
        now += 60 * 60_000L // 1h of active video playback
        assertEquals(IdleStage.ACTIVE, tracker.evaluateNow(now))

        tracker.setVideoActivelyPlaying(false)
        now += 5 * 60_000L
        assertEquals(IdleStage.AMBIENT, tracker.evaluateNow(now))
    }

    @Test
    fun `MediaItem switches cleanly between multiple MediaSources and parses MediaSegments`() {
        val s4k = MediaSourceInfo(
            id = "ms-4k",
            name = "4K HDR",
            container = "mkv",
            sizeBytes = 20_000_000_000L,
            runtimeTicks = 72_000_000_000L,
            bitrate = 40_000_000L,
            videoCodec = "hevc",
            audioCodec = "truehd",
            width = 3840,
            height = 2160,
            streams = emptyList(),
        )
        val s1080 = MediaSourceInfo(
            id = "ms-1080",
            name = "1080p SDR",
            container = "mp4",
            sizeBytes = 4_000_000_000L,
            runtimeTicks = 72_000_000_000L,
            bitrate = 8_000_000L,
            videoCodec = "h264",
            audioCodec = "aac",
            width = 1920,
            height = 1080,
            streams = emptyList(),
        )
        val item = MediaItem(
            id = "movie1",
            name = "Dune",
            type = "Movie",
            overview = null,
            productionYear = 2021,
            communityRating = 8.1,
            officialRating = "PG-13",
            runtimeTicks = 72_000_000_000L,
            playbackPositionTicks = 0L,
            played = false,
            seriesId = null,
            seriesName = null,
            seasonId = null,
            seasonName = null,
            parentIndexNumber = null,
            indexNumber = null,
            posterUrl = null,
            backdropUrl = null,
            thumbUrl = null,
            mediaSourceId = "ms-4k",
            container = "mkv",
            videoCodec = "hevc",
            audioCodec = "truehd",
            width = 3840,
            height = 2160,
            genres = emptyList(),
            streams = emptyList(),
            mediaSources = listOf(s4k, s1080),
        )
        val switched = item.withMediaSource("ms-1080")
        assertEquals("ms-1080", switched.mediaSourceId)
        assertEquals(1920, switched.width)
        assertEquals("h264", switched.videoCodec)

        val api = JellyfinApiClient(OkHttpClient())
        val segs = api.parseMediaSegmentsJson(
            """{"Items":[{"Type":"Intro","StartTicks":300000000,"EndTicks":1200000000},{"Type":"Outro","StartTicks":30000000000,"EndTicks":32000000000}]}""",
        )
        assertEquals(2, segs.size)
        assertEquals(MediaSegmentType.INTRO, segs[0].type)
        assertEquals(30_000L, segs[0].startMs)
        assertEquals(120_000L, segs[0].endMs)
        assertEquals(MediaSegmentType.OUTRO, segs[1].type)
    }

    @Test
    fun `resolvePlayerBackAction closes popups and exits player in single click without traps`() {
        // Sub-drawers step back to Audio & Subtitles in 1 click
        assertEquals(
            PlayerBackAction.RETURN_TO_AUDIO_SUBTITLES,
            resolvePlayerBackAction(
                activeDrawer = PlayerDrawer.SUBTITLE_STYLE,
                hasPendingSeek = false,
                controlsVisible = true,
                isPlaying = true,
                hasError = false,
            ),
        )
        assertEquals(
            PlayerBackAction.RETURN_TO_AUDIO_SUBTITLES,
            resolvePlayerBackAction(
                activeDrawer = PlayerDrawer.SUBTITLE_SEARCH,
                hasPendingSeek = false,
                controlsVisible = true,
                isPlaying = true,
                hasError = false,
            ),
        )

        // Every top-level drawer closes in 1 click
        for (drawer in listOf(
            PlayerDrawer.AUDIO_SUBTITLES,
            PlayerDrawer.CHAPTERS,
            PlayerDrawer.SETTINGS,
            PlayerDrawer.SYNCPLAY,
        )) {
            assertEquals(
                PlayerBackAction.CLOSE_DRAWER,
                resolvePlayerBackAction(
                    activeDrawer = drawer,
                    hasPendingSeek = false,
                    controlsVisible = true,
                    isPlaying = true,
                    hasError = false,
                ),
            )
        }

        // Pending scrub cancels in 1 click
        assertEquals(
            PlayerBackAction.CANCEL_PENDING_SEEK,
            resolvePlayerBackAction(
                activeDrawer = PlayerDrawer.NONE,
                hasPendingSeek = true,
                controlsVisible = true,
                isPlaying = true,
                hasError = false,
            ),
        )

        // Visible HUD while playing hides in 1 click; next Back (HUD hidden) exits in 1 click
        assertEquals(
            PlayerBackAction.HIDE_CONTROLS,
            resolvePlayerBackAction(
                activeDrawer = PlayerDrawer.NONE,
                hasPendingSeek = false,
                controlsVisible = true,
                isPlaying = true,
                hasError = false,
            ),
        )
        assertEquals(
            PlayerBackAction.EXIT_PLAYER,
            resolvePlayerBackAction(
                activeDrawer = PlayerDrawer.NONE,
                hasPendingSeek = false,
                controlsVisible = false,
                isPlaying = true,
                hasError = false,
            ),
        )

        // Paused or error exits in 1 click even when HUD is visible
        assertEquals(
            PlayerBackAction.EXIT_PLAYER,
            resolvePlayerBackAction(
                activeDrawer = PlayerDrawer.NONE,
                hasPendingSeek = false,
                controlsVisible = true,
                isPlaying = false,
                hasError = false,
            ),
        )
        assertEquals(
            PlayerBackAction.EXIT_PLAYER,
            resolvePlayerBackAction(
                activeDrawer = PlayerDrawer.NONE,
                hasPendingSeek = false,
                controlsVisible = true,
                isPlaying = true,
                hasError = true,
            ),
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `VolumeChangeDebouncer seeds silently, coalesces rapid taps, and reports single changes within 120ms`() = runTest {
        val reported = mutableListOf<DeviceAudioState>()
        val debouncer = VolumeChangeDebouncer(
            scope = this,
            debounceMs = VolumeChangeDebouncer.VOLUME_CHANGE_DEBOUNCE_MS,
            onReport = { reported += it },
        )

        // Initial seed does not emit a spurious VolumeChange
        debouncer.onAudioState(volumeLevel = 40, isMuted = false, forceReport = false)
        assertEquals(40, debouncer.lastVolumeLevel)
        assertFalse(debouncer.lastIsMuted)
        advanceTimeBy(500L)
        runCurrent()
        assertTrue(reported.isEmpty())

        // Identical polling ticks do not emit
        debouncer.onAudioState(volumeLevel = 40, isMuted = false, forceReport = false)
        advanceTimeBy(500L)
        runCurrent()
        assertTrue(reported.isEmpty())

        // Rapid Vol+ taps coalesce into a single VolumeChange report with the final level
        for (lvl in listOf(47, 53, 60, 67, 73)) {
            debouncer.onAudioState(volumeLevel = lvl, isMuted = false, forceReport = true)
            advanceTimeBy(50L)
            runCurrent()
        }
        assertTrue(reported.isEmpty())

        // Follow-up OS broadcast with the same level must not reset the timer or duplicate the report
        debouncer.onAudioState(volumeLevel = 73, isMuted = false, forceReport = false)
        advanceTimeBy(70L) // 50ms + 70ms = 120ms since last tap
        runCurrent()
        assertEquals(listOf(DeviceAudioState(volumeLevel = 73, isMuted = false)), reported)

        // Mute toggle at same volumeLevel triggers a debounced report
        debouncer.onAudioState(volumeLevel = 73, isMuted = true, forceReport = false)
        advanceTimeBy(120L)
        runCurrent()
        assertEquals(
            listOf(
                DeviceAudioState(volumeLevel = 73, isMuted = false),
                DeviceAudioState(volumeLevel = 73, isMuted = true),
            ),
            reported,
        )

        // Remote command at clamped level (forceReport = true) still reports once
        debouncer.onAudioState(volumeLevel = 100, isMuted = false, forceReport = false)
        advanceTimeBy(120L)
        runCurrent()
        assertEquals(3, reported.size)
        debouncer.onAudioState(volumeLevel = 100, isMuted = false, forceReport = true)
        advanceTimeBy(120L)
        runCurrent()
        assertEquals(4, reported.size)
        assertEquals(DeviceAudioState(volumeLevel = 100, isMuted = false), reported.last())

        // cancelPending suppresses in-flight reports (e.g., on playback stop)
        debouncer.onAudioState(volumeLevel = 80, isMuted = false, forceReport = true)
        advanceTimeBy(60L)
        debouncer.cancelPending()
        advanceTimeBy(200L)
        runCurrent()
        assertEquals(4, reported.size)
    }

    @Test
    fun `canReportVolumeChange allows playing and paused sessions while guarding loading, ended, and stopped`() {
        assertTrue(
            canReportVolumeChange(
                loading = false,
                hasItem = true,
                playSessionId = "sess1",
                stopReportedForSessionId = "",
                isEnded = false,
            ),
        )
        assertFalse(
            canReportVolumeChange(
                loading = true,
                hasItem = true,
                playSessionId = "sess1",
                stopReportedForSessionId = "",
                isEnded = false,
            ),
        )
        assertFalse(
            canReportVolumeChange(
                loading = false,
                hasItem = false,
                playSessionId = "sess1",
                stopReportedForSessionId = "",
                isEnded = false,
            ),
        )
        assertFalse(
            canReportVolumeChange(
                loading = false,
                hasItem = true,
                playSessionId = "",
                stopReportedForSessionId = "",
                isEnded = false,
            ),
        )
        assertFalse(
            canReportVolumeChange(
                loading = false,
                hasItem = true,
                playSessionId = "sess1",
                stopReportedForSessionId = "sess1",
                isEnded = false,
            ),
        )
        assertFalse(
            canReportVolumeChange(
                loading = false,
                hasItem = true,
                playSessionId = "sess1",
                stopReportedForSessionId = "",
                isEnded = true,
            ),
        )
    }

    @Test
    fun `resolvePeriodicProgressAction sends playing progress every 10s and paused heartbeats every 30s`() {
        // Playing: waits until PLAYING_PROGRESS_INTERVAL_MS (10s)
        assertEquals(
            PeriodicProgressAction.NONE,
            resolvePeriodicProgressAction(
                loading = false,
                hasItem = true,
                hasError = false,
                playSessionId = "sess1",
                stopReportedForSessionId = "",
                isEnded = false,
                isPlaying = true,
                canPersistPosition = true,
                startedReported = true,
                elapsedSinceLastReportMs = PLAYING_PROGRESS_INTERVAL_MS - 1L,
            ),
        )
        assertEquals(
            PeriodicProgressAction.REPORT_PLAYING,
            resolvePeriodicProgressAction(
                loading = false,
                hasItem = true,
                hasError = false,
                playSessionId = "sess1",
                stopReportedForSessionId = "",
                isEnded = false,
                isPlaying = true,
                canPersistPosition = true,
                startedReported = true,
                elapsedSinceLastReportMs = PLAYING_PROGRESS_INTERVAL_MS,
            ),
        )

        // Paused: waits until PAUSED_PROGRESS_INTERVAL_MS (30s), then sends paused heartbeat
        assertEquals(
            PeriodicProgressAction.NONE,
            resolvePeriodicProgressAction(
                loading = false,
                hasItem = true,
                hasError = false,
                playSessionId = "sess1",
                stopReportedForSessionId = "",
                isEnded = false,
                isPlaying = false,
                canPersistPosition = true,
                startedReported = true,
                elapsedSinceLastReportMs = PAUSED_PROGRESS_INTERVAL_MS - 1L,
            ),
        )
        assertEquals(
            PeriodicProgressAction.REPORT_PAUSED_HEARTBEAT,
            resolvePeriodicProgressAction(
                loading = false,
                hasItem = true,
                hasError = false,
                playSessionId = "sess1",
                stopReportedForSessionId = "",
                isEnded = false,
                isPlaying = false,
                canPersistPosition = true,
                startedReported = true,
                elapsedSinceLastReportMs = PAUSED_PROGRESS_INTERVAL_MS,
            ),
        )

        // Paused before playback ever started (e.g. initial load/buffering) does not send heartbeat
        assertEquals(
            PeriodicProgressAction.NONE,
            resolvePeriodicProgressAction(
                loading = false,
                hasItem = true,
                hasError = false,
                playSessionId = "sess1",
                stopReportedForSessionId = "",
                isEnded = false,
                isPlaying = false,
                canPersistPosition = true,
                startedReported = false,
                elapsedSinceLastReportMs = PAUSED_PROGRESS_INTERVAL_MS * 2L,
            ),
        )

        // Guarded states never emit periodic progress or paused heartbeats
        val blockedCases = listOf(
            resolvePeriodicProgressAction(
                loading = true, hasItem = true, hasError = false, playSessionId = "sess1",
                stopReportedForSessionId = "", isEnded = false, isPlaying = false,
                canPersistPosition = true, startedReported = true, elapsedSinceLastReportMs = PAUSED_PROGRESS_INTERVAL_MS,
            ),
            resolvePeriodicProgressAction(
                loading = false, hasItem = false, hasError = false, playSessionId = "sess1",
                stopReportedForSessionId = "", isEnded = false, isPlaying = false,
                canPersistPosition = true, startedReported = true, elapsedSinceLastReportMs = PAUSED_PROGRESS_INTERVAL_MS,
            ),
            resolvePeriodicProgressAction(
                loading = false, hasItem = true, hasError = true, playSessionId = "sess1",
                stopReportedForSessionId = "", isEnded = false, isPlaying = false,
                canPersistPosition = true, startedReported = true, elapsedSinceLastReportMs = PAUSED_PROGRESS_INTERVAL_MS,
            ),
            resolvePeriodicProgressAction(
                loading = false, hasItem = true, hasError = false, playSessionId = "",
                stopReportedForSessionId = "", isEnded = false, isPlaying = false,
                canPersistPosition = true, startedReported = true, elapsedSinceLastReportMs = PAUSED_PROGRESS_INTERVAL_MS,
            ),
            resolvePeriodicProgressAction(
                loading = false, hasItem = true, hasError = false, playSessionId = "sess1",
                stopReportedForSessionId = "sess1", isEnded = false, isPlaying = false,
                canPersistPosition = true, startedReported = true, elapsedSinceLastReportMs = PAUSED_PROGRESS_INTERVAL_MS,
            ),
            resolvePeriodicProgressAction(
                loading = false, hasItem = true, hasError = false, playSessionId = "sess1",
                stopReportedForSessionId = "", isEnded = true, isPlaying = false,
                canPersistPosition = true, startedReported = true, elapsedSinceLastReportMs = PAUSED_PROGRESS_INTERVAL_MS,
            ),
            resolvePeriodicProgressAction(
                loading = false, hasItem = true, hasError = false, playSessionId = "sess1",
                stopReportedForSessionId = "", isEnded = false, isPlaying = false,
                canPersistPosition = false, startedReported = true, elapsedSinceLastReportMs = PAUSED_PROGRESS_INTERVAL_MS,
            ),
        )
        blockedCases.forEach { action ->
            assertEquals(PeriodicProgressAction.NONE, action)
        }
    }

    @Test
    fun `canReportActivePlaybackSession allows reconnect re-reporting only for active started sessions`() {
        assertTrue(
            canReportActivePlaybackSession(
                loading = false,
                hasItem = true,
                hasError = false,
                playSessionId = "sess1",
                stopReportedForSessionId = "",
                isEnded = false,
                canPersistPosition = true,
                startedReported = true,
            ),
        )
        assertFalse(
            canReportActivePlaybackSession(
                loading = false,
                hasItem = true,
                hasError = false,
                playSessionId = "sess1",
                stopReportedForSessionId = "",
                isEnded = false,
                canPersistPosition = true,
                startedReported = false,
            ),
        )
        assertFalse(
            canReportActivePlaybackSession(
                loading = false,
                hasItem = true,
                hasError = false,
                playSessionId = "sess1",
                stopReportedForSessionId = "sess1",
                isEnded = false,
                canPersistPosition = true,
                startedReported = true,
            ),
        )
        assertFalse(
            canReportActivePlaybackSession(
                loading = false,
                hasItem = true,
                hasError = true,
                playSessionId = "sess1",
                stopReportedForSessionId = "",
                isEnded = false,
                canPersistPosition = true,
                startedReported = true,
            ),
        )
        assertFalse(
            canReportActivePlaybackSession(
                loading = false,
                hasItem = true,
                hasError = false,
                playSessionId = "sess1",
                stopReportedForSessionId = "",
                isEnded = true,
                canPersistPosition = true,
                startedReported = true,
            ),
        )
    }
}
