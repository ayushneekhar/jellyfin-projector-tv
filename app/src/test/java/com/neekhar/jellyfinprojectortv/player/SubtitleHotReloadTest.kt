package com.neekhar.jellyfinprojectortv.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayGroupState
import com.neekhar.jellyfinprojectortv.ui.player.EmbeddedSubtitleCandidate
import com.neekhar.jellyfinprojectortv.ui.player.PlayerSubtitleTrack
import com.neekhar.jellyfinprojectortv.ui.player.applyAudioDelayUs
import com.neekhar.jellyfinprojectortv.ui.player.matchEmbeddedSubtitleTrackIndex
import com.neekhar.jellyfinprojectortv.ui.player.planSubtitleTrackRefresh
import com.neekhar.jellyfinprojectortv.ui.player.resolveDownloadedSubtitleResult
import com.neekhar.jellyfinprojectortv.ui.player.resolveReloadPlayWhenReady
import com.neekhar.jellyfinprojectortv.ui.player.resolveSubtitleReloadAutoPlay
import com.neekhar.jellyfinprojectortv.ui.player.resolveSubtitleServerFileOpsCapability
import com.neekhar.jellyfinprojectortv.ui.player.selectSidecarSubtitleTracks
import com.neekhar.jellyfinprojectortv.ui.player.shouldUseInMemorySubtitleOverlay
import com.neekhar.jellyfinprojectortv.ui.player.subtitleSelectionNeedsPlayerReload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleHotReloadTest {

    private fun track(
        index: Int,
        label: String = "English",
        lang: String = "eng",
        isExternal: Boolean = false,
        isText: Boolean = true,
        isForced: Boolean = false,
    ) = PlayerSubtitleTrack(
        id = "sub:$index",
        streamIndex = index,
        label = label,
        language = lang,
        codec = if (isText) "subrip" else "pgssub",
        deliveryUri = if (isText) "http://jf/sub/$index.vtt" else "",
        isExternal = isExternal,
        isDefault = false,
        isForced = isForced,
        isTextSubtitle = isText,
        isBitmapSubtitle = !isText,
    )

    private fun attached(tracks: List<PlayerSubtitleTrack>, isHls: Boolean = false, selected: String? = null) =
        selectSidecarSubtitleTracks(tracks, isHls, selected).associateBy { it.id }

    // ---------------------------------------------------------------- TV-1 / TV-2 / TV-3: zero HTTP sidecars + in-memory overlay routing

    @Test
    fun sidecars_neverAttachHttpVttSidecars_avoidingConcurrentFfmpegExtractions() {
        val tracks = listOf(track(2), track(3, isText = false), track(4, isExternal = true))
        assertTrue(selectSidecarSubtitleTracks(tracks, isHls = false, selectedSubtitleId = null).isEmpty())
        assertTrue(selectSidecarSubtitleTracks(tracks, isHls = false, selectedSubtitleId = "sub:2").isEmpty())
        assertTrue(selectSidecarSubtitleTracks(tracks, isHls = true, selectedSubtitleId = "sub:2").isEmpty())
        assertTrue(selectSidecarSubtitleTracks(tracks, isHls = true, selectedSubtitleId = "sub:4").isEmpty())
    }

    @Test
    fun inMemoryOverlay_routesExternalHlsOffsetAndReloadedTracks_whileDirectPlayEmbeddedStaysNative() {
        val embText = track(2, isExternal = false, isText = true)
        val embBitmap = track(3, isExternal = false, isText = false)
        val extText = track(4, isExternal = true, isText = true)

        // Direct Play embedded text at 0ms offset -> native MatroskaExtractor (TV-1)
        assertFalse(shouldUseInMemorySubtitleOverlay(embText, isHls = false, subtitleOffsetMs = 0L))
        // Direct Play embedded text with non-zero offset or forced reload -> in-memory overlay
        assertTrue(shouldUseInMemorySubtitleOverlay(embText, isHls = false, subtitleOffsetMs = 500L))
        assertTrue(shouldUseInMemorySubtitleOverlay(embText, isHls = false, subtitleOffsetMs = 0L, forceInMemoryOverlay = true))
        // External text -> ALWAYS in-memory overlay in both Direct Play and HLS (TV-2 / X-4)
        assertTrue(shouldUseInMemorySubtitleOverlay(extText, isHls = false, subtitleOffsetMs = 0L))
        assertTrue(shouldUseInMemorySubtitleOverlay(extText, isHls = true, subtitleOffsetMs = 0L))
        // HLS embedded text -> in-memory overlay so ANY embedded text track works in HLS (TV-3)
        assertTrue(shouldUseInMemorySubtitleOverlay(embText, isHls = true, subtitleOffsetMs = 0L))
        // Bitmap or null -> never in-memory overlay
        assertFalse(shouldUseInMemorySubtitleOverlay(embBitmap, isHls = false, subtitleOffsetMs = 0L))
        assertFalse(shouldUseInMemorySubtitleOverlay(embBitmap, isHls = true, subtitleOffsetMs = 500L))
        assertFalse(shouldUseInMemorySubtitleOverlay(null, isHls = false, subtitleOffsetMs = 0L))
    }

    @Test
    fun selectingAnySubtitleTrack_neverRequiresExoPlayerMediaItemReload() {
        val original = listOf(track(2), track(3, label = "French", lang = "fre", isExternal = true))
        val newTrack = track(4, label = "English - External", isExternal = true)
        val att = attached(original)
        assertFalse(subtitleSelectionNeedsPlayerReload(newTrack, att))
        assertFalse(subtitleSelectionNeedsPlayerReload(original[0], att))
        assertFalse(subtitleSelectionNeedsPlayerReload(original[1], att))
        assertFalse(subtitleSelectionNeedsPlayerReload(null, att))
        assertFalse(subtitleSelectionNeedsPlayerReload(track(5, isExternal = true), null))
        assertFalse(subtitleSelectionNeedsPlayerReload(track(5, isExternal = true, isText = false), emptyMap()))
    }

    // ---------------------------------------------------------------- TV-1: embedded MKV track matching

    @Test
    fun matchEmbeddedSubtitleTrackIndex_matchesByOrdinalLanguageAndForcedFlag_andReturnsMinusOneWhenEmpty() {
        val engForced = track(2, label = "Signs & Songs", lang = "eng", isForced = true)
        val engFull = track(3, label = "English (Full)", lang = "eng", isForced = false)
        val spaFull = track(4, label = "Spanish", lang = "spa", isForced = false)
        val engPgs = track(5, label = "English PGS", lang = "eng", isText = false)
        val allTracks = listOf(engForced, engFull, spaFull, engPgs)

        // Before ExoPlayer tracks arrive, must return -1 (so TRACK_TYPE_TEXT stays disabled)
        assertEquals(-1, matchEmbeddedSubtitleTrackIndex(engFull, allTracks, emptyList()))

        val container = listOf(
            EmbeddedSubtitleCandidate(isBitmap = false, language = "en", label = "Signs & Songs", isForced = true),
            EmbeddedSubtitleCandidate(isBitmap = false, language = "en", label = "English (Full)", isForced = false),
            EmbeddedSubtitleCandidate(isBitmap = false, language = "es", label = "Spanish", isForced = false),
            EmbeddedSubtitleCandidate(isBitmap = true, language = "en", label = "", isForced = false),
        )
        assertEquals(0, matchEmbeddedSubtitleTrackIndex(engForced, allTracks, container))
        assertEquals(1, matchEmbeddedSubtitleTrackIndex(engFull, allTracks, container))
        assertEquals(2, matchEmbeddedSubtitleTrackIndex(spaFull, allTracks, container))
        assertEquals(3, matchEmbeddedSubtitleTrackIndex(engPgs, allTracks, container))

        // If container only has text tracks, bitmap track must NOT fall back to a text track
        val textOnlyContainer = container.take(3)
        assertEquals(-1, matchEmbeddedSubtitleTrackIndex(engPgs, allTracks, textOnlyContainer))
    }

    // ---------------------------------------------------------------- drawer refresh

    @Test
    fun drawerRefresh_noNewTracks_returnsNull() {
        val tracks = listOf(track(2), track(3, isExternal = true))
        assertNull(planSubtitleTrackRefresh(tracks, tracks, "sub:2", attached(tracks)))
    }

    @Test
    fun drawerRefresh_newExternalTrack_updatesListAndKeepsPlaybackUndisturbed() {
        val before = listOf(track(2), track(3, label = "French", lang = "fre", isExternal = true))
        val after = before + track(4, label = "English - External", isExternal = true)
        val plan = planSubtitleTrackRefresh(before, after, "sub:2", attached(before))
        assertNotNull(plan)
        assertEquals(after, plan!!.tracks)
        assertEquals("sub:2", plan.selectedSubtitleId)
        assertFalse(plan.reloadRequired)
        assertFalse(plan.cuesRefreshRequired)
    }

    @Test
    fun drawerRefresh_subtitlesOff_staysOff() {
        val before = listOf(track(2))
        val after = before + track(3, isExternal = true)
        val plan = planSubtitleTrackRefresh(before, after, null, attached(before))!!
        assertNull(plan.selectedSubtitleId)
        assertFalse(plan.reloadRequired)
        assertFalse(plan.cuesRefreshRequired)
    }

    @Test
    fun drawerRefresh_selectedExternalReindexed_followsFileAndRefreshesCuesWithoutPlayerReload() {
        // French external was sub:3; Jellyfin inserts the new English file at 3 and moves French to 4
        val before = listOf(track(2), track(3, label = "French", lang = "fre", isExternal = true))
        val after = listOf(
            track(2),
            track(3, label = "English", lang = "eng", isExternal = true),
            track(4, label = "French", lang = "fre", isExternal = true),
        )
        val plan = planSubtitleTrackRefresh(before, after, "sub:3", attached(before))!!
        assertEquals("sub:4", plan.selectedSubtitleId)
        assertFalse(plan.reloadRequired)
        assertTrue(plan.cuesRefreshRequired)
    }

    // ---------------------------------------------------------------- TV-4 / TV-6 / TV-10 pure logic

    @OptIn(UnstableApi::class)
    @Test
    fun applyAudioDelayUs_doesNotClampNegativeStartToZero_andPreservesSentinel() {
        assertEquals(AudioSink.CURRENT_POSITION_NOT_SET, applyAudioDelayUs(AudioSink.CURRENT_POSITION_NOT_SET, -500L))
        // At 100ms with -500ms BT delay, position advances smoothly (-400ms) instead of freezing at 0L
        assertEquals(-400_000L, applyAudioDelayUs(100_000L, -500L))
        assertEquals(0L, applyAudioDelayUs(500_000L, -500L))
        assertEquals(750_000L, applyAudioDelayUs(500_000L, 250L))
    }

    @Test
    fun resolveDownloadedSubtitleResult_distinguishesNewlyDetectedFromExistingFallback() {
        val before = listOf(
            track(2, label = "English (Embedded)", lang = "eng", isExternal = false),
            track(3, label = "English - External", lang = "eng", isExternal = true),
        )
        // Unchanged tracks -> fallback, NOT newly detected
        val fallbackRes = resolveDownloadedSubtitleResult(before, before, preferredLanguage = "eng")
        assertEquals("sub:3", fallbackRes.track?.id)
        assertFalse(fallbackRes.isNewlyDetected)

        // New external track at index 4 -> newly detected
        val after = before + track(4, label = "English - New", lang = "eng", isExternal = true)
        val newRes = resolveDownloadedSubtitleResult(before, after, preferredLanguage = "eng")
        assertEquals("sub:4", newRes.track?.id)
        assertTrue(newRes.isNewlyDetected)
    }

    @Test
    fun resolveSubtitleServerFileOpsCapability_respectsProbedFlagsWithoutExternalOverride() {
        // Before probe completes, external tracks are optimistically enabled
        val preProbe = resolveSubtitleServerFileOpsCapability(
            offsetEnabled = true,
            syncServerConfigured = true,
            capabilitiesProbed = false,
            canWriteFile = false,
            canShiftFile = false,
            canAutoSync = false,
            isExternalTrack = true,
        )
        assertTrue(preProbe.canRunAutoSync)
        assertTrue(preProbe.canRunSaveToSrt)

        // After probe completes with canWrite=false, external flag must NOT override server decision
        val probedReadOnly = resolveSubtitleServerFileOpsCapability(
            offsetEnabled = true,
            syncServerConfigured = true,
            capabilitiesProbed = true,
            canWriteFile = false,
            canShiftFile = false,
            canAutoSync = false,
            isExternalTrack = true,
        )
        assertFalse(probedReadOnly.canRunAutoSync)
        assertFalse(probedReadOnly.canRunSaveToSrt)

        // Separate canAutoSync vs canShiftFile flags respected independently
        val probedSplit = resolveSubtitleServerFileOpsCapability(
            offsetEnabled = true,
            syncServerConfigured = true,
            capabilitiesProbed = true,
            canWriteFile = true,
            canShiftFile = false,
            canAutoSync = true,
            isExternalTrack = true,
        )
        assertTrue(probedSplit.canRunAutoSync)
        assertFalse(probedSplit.canRunSaveToSrt)
    }

    // ---------------------------------------------------------------- autoplay on subtitle reload

    @Test
    fun subtitleReloadAutoPlay_withoutSyncPlay_preservesLocalState() {
        assertTrue(resolveSubtitleReloadAutoPlay(true, false, SyncPlayGroupState.IDLE))
        assertFalse(resolveSubtitleReloadAutoPlay(false, false, SyncPlayGroupState.IDLE))
    }

    @Test
    fun subtitleReloadAutoPlay_syncPlayPlaying_resumesEvenIfLocallyBuffering() {
        assertTrue(resolveSubtitleReloadAutoPlay(true, true, SyncPlayGroupState.PLAYING))
        assertTrue(resolveSubtitleReloadAutoPlay(false, true, SyncPlayGroupState.PLAYING))
    }

    @Test
    fun subtitleReloadAutoPlay_syncPlayPaused_staysPaused() {
        assertFalse(resolveSubtitleReloadAutoPlay(true, true, SyncPlayGroupState.PAUSED))
        assertFalse(resolveSubtitleReloadAutoPlay(false, true, SyncPlayGroupState.PAUSED))
    }

    @Test
    fun subtitleReloadAutoPlay_syncPlayWaitingOrIdle_followsLocalPlayback() {
        assertTrue(resolveSubtitleReloadAutoPlay(true, true, SyncPlayGroupState.WAITING))
        assertFalse(resolveSubtitleReloadAutoPlay(false, true, SyncPlayGroupState.IDLE))
    }

    @Test
    fun playerScreenReload_syncPlayInPlace_usesAutoPlayOnLoad() {
        assertTrue(resolveReloadPlayWhenReady(true, true, exoPlayWhenReady = false, autoPlayOnLoad = true))
        assertFalse(resolveReloadPlayWhenReady(true, true, exoPlayWhenReady = true, autoPlayOnLoad = false))
    }

    @Test
    fun playerScreenReload_localInPlace_keepsExoState_freshLoadUsesAutoPlay() {
        assertTrue(resolveReloadPlayWhenReady(true, false, exoPlayWhenReady = true, autoPlayOnLoad = false))
        assertFalse(resolveReloadPlayWhenReady(true, false, exoPlayWhenReady = false, autoPlayOnLoad = true))
        assertTrue(resolveReloadPlayWhenReady(false, false, exoPlayWhenReady = false, autoPlayOnLoad = true))
    }
}
