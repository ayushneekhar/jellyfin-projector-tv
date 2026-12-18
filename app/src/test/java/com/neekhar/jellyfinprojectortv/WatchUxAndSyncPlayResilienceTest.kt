package com.neekhar.jellyfinprojectortv

import com.neekhar.jellyfinprojectortv.core.storage.PcApiConfig
import com.neekhar.jellyfinprojectortv.core.storage.StoredSession
import com.neekhar.jellyfinprojectortv.data.jellyfin.HomeFeed
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.LibraryView
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.jellyfin.PlaybackStateSyncEvent
import com.neekhar.jellyfinprojectortv.data.jellyfin.PlaybackStateSyncPhase
import com.neekhar.jellyfinprojectortv.data.subsync.PcApiSubsyncClient
import com.neekhar.jellyfinprojectortv.data.subsync.SubsyncResult
import com.neekhar.jellyfinprojectortv.data.syncplay.JfGroupInfoDto
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayClient
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayConnectionStatus
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayGroupState
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayManager
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayWsMessage
import com.neekhar.jellyfinprojectortv.ui.detail.DetailUiState
import com.neekhar.jellyfinprojectortv.ui.detail.applyPlaybackSyncEvent
import com.neekhar.jellyfinprojectortv.ui.home.applyPlaybackSyncEventToHomeFeed
import com.neekhar.jellyfinprojectortv.ui.library.LibraryViewModel
import com.neekhar.jellyfinprojectortv.ui.library.rankDefaultLibraryCandidates
import com.neekhar.jellyfinprojectortv.ui.player.SleepTimerPreset
import com.neekhar.jellyfinprojectortv.ui.player.resolveStopReportTicks
import com.neekhar.jellyfinprojectortv.ui.player.shouldAutoCloseOnPlaybackEnded
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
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

class WatchUxAndSyncPlayResilienceTest {

    // ------------------------------------------------------------------ Bug 1A: Auto-close on End

    @Test
    fun `shouldAutoCloseOnPlaybackEnded closes for movies, last episode, dismissed next-up, and end-of-video sleep timer`() {
        // Movie or last episode (no nextEpisode) -> auto-close to Details
        assertTrue(
            shouldAutoCloseOnPlaybackEnded(
                hasNextEpisode = false,
                nextEpisodeDismissed = false,
                sleepTimerPreset = SleepTimerPreset.OFF,
            ),
        )
        // Episode with next episode active -> do NOT auto-close (auto-advance countdown runs)
        assertFalse(
            shouldAutoCloseOnPlaybackEnded(
                hasNextEpisode = true,
                nextEpisodeDismissed = false,
                sleepTimerPreset = SleepTimerPreset.OFF,
            ),
        )
        // Episode with dismissed Up Next -> auto-close to Details
        assertTrue(
            shouldAutoCloseOnPlaybackEnded(
                hasNextEpisode = true,
                nextEpisodeDismissed = true,
                sleepTimerPreset = SleepTimerPreset.OFF,
            ),
        )
        // Episode with END_OF_EPISODE sleep timer -> auto-close to Details
        assertTrue(
            shouldAutoCloseOnPlaybackEnded(
                hasNextEpisode = true,
                nextEpisodeDismissed = false,
                sleepTimerPreset = SleepTimerPreset.END_OF_EPISODE,
            ),
        )
    }

    @Test
    fun `resolveStopReportTicks reports full runTimeTicks on completion and exact ticks on Back`() {
        val twoHoursTicks = 72_000_000_000L // 120 min
        val twoHoursMs = 7_200_000L

        // Natural STATE_ENDED completion always sends full runTimeTicks + marks played (0 resume ticks)
        val completed = resolveStopReportTicks(
            positionMs = 7_195_000L,
            itemRuntimeTicks = twoHoursTicks,
            durationMs = twoHoursMs,
            completed = true,
        )
        assertEquals(twoHoursTicks, completed.stopPositionTicks)
        assertTrue(completed.isComplete)
        assertEquals(0L, completed.userDataPositionTicks)

        // Pressing Back mid-movie (42 min) reports exact 42 min position and not complete
        val midPosMs = 42L * 60_000L
        val midStop = resolveStopReportTicks(
            positionMs = midPosMs,
            itemRuntimeTicks = twoHoursTicks,
            durationMs = twoHoursMs,
            completed = false,
        )
        assertEquals(midPosMs * 10_000L, midStop.stopPositionTicks)
        assertFalse(midStop.isComplete)
        assertEquals(midPosMs * 10_000L, midStop.userDataPositionTicks)

        // Pressing Back during end credits (95%) marks played with 0 resume ticks while sending exact stop ticks
        val creditsPosMs = 114L * 60_000L
        val creditsStop = resolveStopReportTicks(
            positionMs = creditsPosMs,
            itemRuntimeTicks = twoHoursTicks,
            durationMs = twoHoursMs,
            completed = false,
        )
        assertEquals(creditsPosMs * 10_000L, creditsStop.stopPositionTicks)
        assertTrue(creditsStop.isComplete)
        assertEquals(0L, creditsStop.userDataPositionTicks)
    }

    // ------------------------------------------------------------------ Bug 1B: Instant Details & Home sync

    @Test
    fun `JellyfinApiClient pending playback state prevents stale 30-min progress from flashing while stop is in flight`() {
        val api = JellyfinApiClient(OkHttpClient())
        val staleMovie = sampleItem(
            id = "ff-1",
            name = "Fantastic Four",
            type = "Movie",
            playbackPositionTicks = 18_000_000_000L, // stale 30 min
            played = false,
        )

        assertFalse(api.hasPendingPlaybackSync())

        api.publishPlaybackState(
            PlaybackStateSyncEvent(
                itemId = "ff-1",
                played = true,
                playbackPositionTicks = 0L,
                phase = PlaybackStateSyncPhase.OPTIMISTIC,
                updatedAtMonoMs = 1_000L,
            ),
        )
        assertTrue(api.hasPendingPlaybackSync())

        // Even if a racing GET returns stale 30-min data before /Stopped finishes, overlay keeps it Played/0
        val patched = api.applyPendingPlaybackState(staleMovie)
        assertTrue(patched.played)
        assertEquals(0L, patched.playbackPositionTicks)

        // Once COMMITTED arrives, pending map clears
        api.publishPlaybackState(
            PlaybackStateSyncEvent(
                itemId = "ff-1",
                played = true,
                playbackPositionTicks = 0L,
                phase = PlaybackStateSyncPhase.COMMITTED,
                updatedAtMonoMs = 1_000L,
            ),
        )
        assertFalse(api.hasPendingPlaybackSync())
        assertEquals(18_000_000_000L, api.applyPendingPlaybackState(staleMovie).playbackPositionTicks)
    }

    @Test
    fun `applyPlaybackSyncEvent updates DetailUiState immediately for movies and series episodes`() {
        val movieStale = sampleItem(
            id = "ff-1",
            name = "Fantastic Four",
            type = "Movie",
            playbackPositionTicks = 18_000_000_000L, // 30m
            played = false,
        )
        val detailBefore = DetailUiState(loading = false, item = movieStale)

        // 1. Finishing movie immediately clears 30m progress -> Play / Watched
        val detailAfterFinish = applyPlaybackSyncEvent(
            detailBefore,
            PlaybackStateSyncEvent(
                itemId = "ff-1",
                played = true,
                playbackPositionTicks = 0L,
                phase = PlaybackStateSyncPhase.OPTIMISTIC,
            ),
        )
        assertTrue(detailAfterFinish.item!!.played)
        assertEquals(0L, detailAfterFinish.item!!.playbackPositionTicks)

        // 2. Pressing Back at 1h 12m updates resume timestamp immediately
        val exactTicks = 43_200_000_000L // 72m
        val detailAfterBack = applyPlaybackSyncEvent(
            detailBefore,
            PlaybackStateSyncEvent(
                itemId = "ff-1",
                played = false,
                playbackPositionTicks = exactTicks,
                phase = PlaybackStateSyncPhase.OPTIMISTIC,
            ),
        )
        assertFalse(detailAfterBack.item!!.played)
        assertEquals(exactTicks, detailAfterBack.item!!.playbackPositionTicks)

        // 3. Finishing Ep 1 on a Series Detail page advances primaryPlayable immediately to Ep 2
        val series = sampleItem(id = "ser-1", name = "Severance", type = "Series")
        val ep1 = sampleItem(
            id = "ep-1",
            name = "Pilot",
            type = "Episode",
            seriesId = "ser-1",
            playbackPositionTicks = 9_000_000_000L,
            played = false,
        )
        val ep2 = sampleItem(
            id = "ep-2",
            name = "Half Loop",
            type = "Episode",
            seriesId = "ser-1",
            playbackPositionTicks = 0L,
            played = false,
        )
        val seriesDetail = DetailUiState(
            loading = false,
            item = series,
            allSeriesEpisodes = listOf(ep1, ep2),
            episodes = listOf(ep1, ep2),
        )
        assertEquals("ep-1", seriesDetail.primaryPlayable?.id)

        val updatedSeriesDetail = applyPlaybackSyncEvent(
            seriesDetail,
            PlaybackStateSyncEvent(
                itemId = "ep-1",
                seriesId = "ser-1",
                played = true,
                playbackPositionTicks = 0L,
                phase = PlaybackStateSyncPhase.OPTIMISTIC,
            ),
        )
        assertEquals("ep-2", updatedSeriesDetail.primaryPlayable?.id)
    }

    @Test
    fun `applyPlaybackSyncEventToHomeFeed removes completed movies and updates resume timestamps immediately`() {
        val movie1 = sampleItem(
            id = "ff-1",
            name = "Fantastic Four",
            type = "Movie",
            playbackPositionTicks = 18_000_000_000L,
            played = false,
        )
        val movie2 = sampleItem(
            id = "dune-2",
            name = "Dune: Part Two",
            type = "Movie",
            playbackPositionTicks = 6_000_000_000L,
            played = false,
        )
        val feed = HomeFeed(
            continueWatching = listOf(movie2, movie1),
            recentlyAdded = listOf(movie1, movie2),
        )

        // Finishing Fantastic Four removes it from Continue Watching & marks played in Recently Added
        val afterComplete = applyPlaybackSyncEventToHomeFeed(
            feed,
            PlaybackStateSyncEvent(
                itemId = "ff-1",
                played = true,
                playbackPositionTicks = 0L,
                phase = PlaybackStateSyncPhase.OPTIMISTIC,
            ),
        )
        assertEquals(listOf("dune-2"), afterComplete.continueWatching.map { it.id })
        assertTrue(afterComplete.recentlyAdded.first { it.id == "ff-1" }.played)

        // Pressing Back at 55 min updates timestamp and promotes to front of Continue Watching
        val afterMidBack = applyPlaybackSyncEventToHomeFeed(
            feed,
            PlaybackStateSyncEvent(
                itemId = "ff-1",
                played = false,
                playbackPositionTicks = 33_000_000_000L,
                phase = PlaybackStateSyncPhase.OPTIMISTIC,
            ),
        )
        assertEquals(listOf("ff-1", "dune-2"), afterMidBack.continueWatching.map { it.id })
        assertEquals(33_000_000_000L, afterMidBack.continueWatching.first().playbackPositionTicks)
    }

    // ------------------------------------------------------------------ Bug 2: Library skips empty Collections

    @Test
    fun `rankDefaultLibraryCandidates prioritizes Movies and Shows ahead of Collections and empty libraries`() {
        val collections = LibraryView(id = "lib-col", name = "Collections", collectionType = "boxsets", thumbUrl = null)
        val movies = LibraryView(id = "lib-mov", name = "Movies", collectionType = "movies", thumbUrl = null)
        val shows = LibraryView(id = "lib-tv", name = "Shows", collectionType = "tvshows", thumbUrl = null)
        val homeVideos = LibraryView(id = "lib-hv", name = "Home Videos", collectionType = "homevideos", thumbUrl = null)

        val ranked = rankDefaultLibraryCandidates(listOf(collections, homeVideos, shows, movies))
        assertEquals(
            listOf("lib-mov", "lib-tv", "lib-hv", "lib-col"),
            ranked.map { it.id },
        )

        // When Movies is known empty (itemCount = 0) and Shows is populated (itemCount = 14), Shows wins
        val rankedWithCounts = rankDefaultLibraryCandidates(
            listOf(
                collections.copy(itemCount = 0),
                movies.copy(itemCount = 0),
                shows.copy(itemCount = 14),
            ),
        )
        assertEquals("lib-tv", rankedWithCounts.first().id)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `LibraryViewModel skips empty Collections and empty first library automatically while keeping all in switcher`() {
        val dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            runBlocking {
                val okHttp = OkHttpClient.Builder()
                    .addInterceptor { chain ->
                        val url = chain.request().url
                        val parentId = url.queryParameter("ParentId")
                        val body = when (parentId) {
                            "lib-col" -> """{"Items":[],"TotalRecordCount":0}"""
                            "lib-mov" -> """{"Items":[],"TotalRecordCount":0}"""
                            "lib-tv" -> """{"Items":[{"Id":"ser-1","Name":"Severance","Type":"Series"}],"TotalRecordCount":1}"""
                            else -> """{"Items":[],"TotalRecordCount":0}"""
                        }
                        jsonResponse(chain, 200, body)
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

                val libraries = listOf(
                    LibraryView(id = "lib-col", name = "Collections", collectionType = "boxsets", thumbUrl = null),
                    LibraryView(id = "lib-mov", name = "Movies", collectionType = "movies", thumbUrl = null),
                    LibraryView(id = "lib-tv", name = "Shows", collectionType = "tvshows", thumbUrl = null),
                )

                val vm = LibraryViewModel(api)
                vm.setLibraries(libraries)

                val settled = withTimeout(5_000L) {
                    vm.uiState.first { !it.loading }
                }
                // Automatically skipped empty Collections & empty Movies and landed on populated Shows!
                assertEquals("lib-tv", settled.selectedLibraryId)
                assertEquals(listOf("Severance"), settled.items.map { it.name })
                // All 3 libraries remain accessible in the switcher
                assertEquals(listOf("lib-col", "lib-mov", "lib-tv"), settled.libraries.map { it.id })

                // Explicit selection of Collections is still honored when user selects it manually
                vm.selectLibrary("lib-col")
                val manualCol = withTimeout(5_000L) {
                    vm.uiState.first { !it.loading && it.selectedLibraryId == "lib-col" }
                }
                assertTrue(manualCol.items.isEmpty())
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    // ------------------------------------------------------------------ Bug 3: SyncPlay flaky-network resilience

    @Test
    fun `SyncPlayManager auto-rejoin helpers guard intentionalLeave, backoff, buffering suppression, and silent rejoin`() {
        assertTrue(SyncPlayManager.shouldAutoRejoinOnDisconnect(intentionalLeave = false, desiredGroupId = "grp1", isSignedIn = true))
        assertFalse(SyncPlayManager.shouldAutoRejoinOnDisconnect(intentionalLeave = true, desiredGroupId = "grp1", isSignedIn = true))
        assertFalse(SyncPlayManager.shouldAutoRejoinOnDisconnect(intentionalLeave = false, desiredGroupId = null, isSignedIn = true))
        assertFalse(SyncPlayManager.shouldAutoRejoinOnDisconnect(intentionalLeave = false, desiredGroupId = "grp1", isSignedIn = false))

        // Exponential backoff capped at 15s
        assertEquals(1_000L, SyncPlayManager.rejoinBackoffDelayMs(0))
        assertEquals(2_000L, SyncPlayManager.rejoinBackoffDelayMs(1))
        assertEquals(4_000L, SyncPlayManager.rejoinBackoffDelayMs(2))
        assertEquals(8_000L, SyncPlayManager.rejoinBackoffDelayMs(3))
        assertEquals(15_000L, SyncPlayManager.rejoinBackoffDelayMs(4))
        assertEquals(15_000L, SyncPlayManager.rejoinBackoffDelayMs(12))

        // Never report Buffering while reconnecting or during silent rejoin
        assertFalse(
            SyncPlayManager.shouldReportLocalBuffering(
                joined = true,
                groupState = SyncPlayGroupState.PLAYING,
                connectionStatus = SyncPlayConnectionStatus.RECONNECTING,
                awaitingReadyAfterQueue = false,
                awaitingReadyAfterSeek = false,
                reportedBuffering = false,
                hasPlaylistItemId = true,
                isSilentRejoining = false,
            ),
        )
        assertFalse(
            SyncPlayManager.shouldReportLocalBuffering(
                joined = true,
                groupState = SyncPlayGroupState.PLAYING,
                connectionStatus = SyncPlayConnectionStatus.CONNECTED,
                awaitingReadyAfterQueue = false,
                awaitingReadyAfterSeek = false,
                reportedBuffering = false,
                hasPlaylistItemId = true,
                isSilentRejoining = true,
            ),
        )
        assertTrue(
            SyncPlayManager.shouldReportLocalBuffering(
                joined = true,
                groupState = SyncPlayGroupState.PLAYING,
                connectionStatus = SyncPlayConnectionStatus.CONNECTED,
                awaitingReadyAfterQueue = false,
                awaitingReadyAfterSeek = false,
                reportedBuffering = false,
                hasPlaylistItemId = true,
                isSilentRejoining = false,
            ),
        )

        // Suppress SeekAndPause on PlayQueue echo when silently rejoining the same playing item
        assertTrue(
            SyncPlayManager.shouldSuppressPlayQueuePauseOnSilentRejoin(
                isSilentRejoinGraceActive = true,
                playerActive = true,
                isSameItem = true,
                queueIsPlaying = true,
            ),
        )
        assertFalse(
            SyncPlayManager.shouldSuppressPlayQueuePauseOnSilentRejoin(
                isSilentRejoinGraceActive = true,
                playerActive = true,
                isSameItem = false,
                queueIsPlaying = true,
            ),
        )
        assertFalse(
            SyncPlayManager.shouldSuppressPlayQueuePauseOnSilentRejoin(
                isSilentRejoinGraceActive = false,
                playerActive = true,
                isSameItem = true,
                queueIsPlaying = true,
            ),
        )
    }

    @Test
    fun `SyncPlayManager preserves active room on unexpected NotInGroup and only drops on explicit leaveGroup`() = runTest {
        val okHttp = OkHttpClient.Builder()
            .addInterceptor { chain -> jsonResponse(chain, 503, "{}") }
            .build()
        val api = JellyfinApiClient(okHttp)
        api.updateSession(
            StoredSession(
                serverUrl = "http://localhost:8096",
                accessToken = "tok123",
                userId = "user-ayush",
                username = "ayush",
                deviceId = "dev-tv",
            ),
        )
        val client = SyncPlayClient(api, okHttp, backgroundScope)
        val manager = SyncPlayManager(backgroundScope, api, client)

        manager.handleWsMessage(
            SyncPlayWsMessage.GroupJoined(
                groupId = "grp1",
                group = JfGroupInfoDto(
                    groupId = "grp1",
                    groupName = "Watch Together",
                    state = "Playing",
                    participants = listOf("ayush", "amrita"),
                ),
            ),
        )
        assertFalse(manager.intentionalLeave)
        assertEquals("grp1", manager.activeDesiredGroupId)
        assertTrue(manager.state.value.joined)

        // Unexpected NotInGroup / GroupLeft from flaky network does NOT kick the user out!
        manager.handleWsMessage(SyncPlayWsMessage.NotInGroup("grp1"))
        assertFalse(manager.intentionalLeave)
        assertEquals("grp1", manager.activeDesiredGroupId)
        assertTrue(manager.state.value.joined)
        assertEquals(SyncPlayConnectionStatus.RECONNECTING, manager.state.value.connectionStatus)

        // Explicit user leave sets intentionalLeave and clears desired group
        manager.leaveGroup(disconnectSocket = true, showLeaveToast = false)
        assertTrue(manager.intentionalLeave)
        assertNull(manager.activeDesiredGroupId)
        assertFalse(manager.state.value.joined)
    }

    @Test
    fun `PcApiSubsyncClient testConnection hits pc-api health endpoint`() = runBlocking {
        var requestedPath: String? = null
        val okHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                requestedPath = chain.request().url.encodedPath
                jsonResponse(chain, 200, """{"ok":true}""")
            }
            .build()
        val client = PcApiSubsyncClient(okHttp)
        val res = client.testConnection(
            PcApiConfig(
                baseUrl = "https://api.neekhar.dev",
                apiToken = "tok123",
            ),
        )
        assertTrue(res is SubsyncResult.Ok)
        assertEquals("/pc/api/health", requestedPath)
    }

    private fun sampleItem(
        id: String,
        name: String,
        type: String,
        seriesId: String? = null,
        playbackPositionTicks: Long = 0L,
        played: Boolean = false,
    ): MediaItem = MediaItem(
        id = id,
        name = name,
        type = type,
        overview = null,
        productionYear = 2025,
        communityRating = 7.8,
        officialRating = "PG-13",
        runtimeTicks = 72_000_000_000L,
        playbackPositionTicks = playbackPositionTicks,
        played = played,
        seriesId = seriesId,
        seriesName = if (seriesId != null) "Severance" else null,
        seasonId = null,
        seasonName = null,
        parentIndexNumber = if (type == "Episode") 1 else null,
        indexNumber = if (type == "Episode") 1 else null,
        posterUrl = null,
        backdropUrl = "http://192.168.0.7:8096/Items/$id/Images/Backdrop",
        thumbUrl = null,
        mediaSourceId = id,
        container = "mkv",
        videoCodec = "hevc",
        audioCodec = "eac3",
        width = 1920,
        height = 1080,
        genres = emptyList(),
        streams = emptyList(),
    )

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
