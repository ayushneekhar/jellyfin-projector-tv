package com.neekhar.jellyfinprojectortv.player

import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayGroupState
import com.neekhar.jellyfinprojectortv.ui.player.PlayerSubtitleTrack
import com.neekhar.jellyfinprojectortv.ui.player.planSubtitleTrackRefresh
import com.neekhar.jellyfinprojectortv.ui.player.resolveReloadPlayWhenReady
import com.neekhar.jellyfinprojectortv.ui.player.resolveSubtitleReloadAutoPlay
import com.neekhar.jellyfinprojectortv.ui.player.selectSidecarSubtitleTracks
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
    ) = PlayerSubtitleTrack(
        id = "sub:$index",
        streamIndex = index,
        label = label,
        language = lang,
        codec = if (isText) "subrip" else "pgssub",
        deliveryUri = if (isText) "http://jf/sub/$index.vtt" else "",
        isExternal = isExternal,
        isDefault = false,
        isForced = false,
        isTextSubtitle = isText,
        isBitmapSubtitle = !isText,
    )

    private fun attached(tracks: List<PlayerSubtitleTrack>, isHls: Boolean = false, selected: String? = null) =
        selectSidecarSubtitleTracks(tracks, isHls, selected).associateBy { it.id }

    // ---------------------------------------------------------------- sidecar attachment

    @Test
    fun sidecars_skipBitmapTracks_andHlsOnlyAttachesExternalOrSelected() {
        val tracks = listOf(track(2), track(3, isText = false), track(4, isExternal = true))
        assertEquals(listOf("sub:2", "sub:4"), selectSidecarSubtitleTracks(tracks, false, null).map { it.id })
        assertEquals(listOf("sub:4"), selectSidecarSubtitleTracks(tracks, true, null).map { it.id })
        assertEquals(listOf("sub:2", "sub:4"), selectSidecarSubtitleTracks(tracks, true, "sub:2").map { it.id })
    }

    // ---------------------------------------------------------------- selection reload

    @Test
    fun selectingNewlyDiscoveredExternalTrack_requiresReload() {
        val original = listOf(track(2), track(3, label = "French", lang = "fre", isExternal = true))
        val newTrack = track(4, label = "English - External", isExternal = true)
        assertTrue(subtitleSelectionNeedsPlayerReload(newTrack, attached(original)))
    }

    @Test
    fun selectingAlreadyAttachedTrack_doesNotReload() {
        val original = listOf(track(2), track(3, label = "French", lang = "fre", isExternal = true))
        val att = attached(original)
        assertFalse(subtitleSelectionNeedsPlayerReload(original[0], att))
        assertFalse(subtitleSelectionNeedsPlayerReload(original[1], att))
        assertFalse(subtitleSelectionNeedsPlayerReload(null, att))
    }

    @Test
    fun selectionReload_skippedBeforePlayerPrepared_andForBitmapTracks() {
        assertFalse(subtitleSelectionNeedsPlayerReload(track(5, isExternal = true), null))
        assertFalse(subtitleSelectionNeedsPlayerReload(track(5, isExternal = true, isText = false), emptyMap()))
    }

    @Test
    fun selectingExternalTrackWhoseIndexWasReusedByAnotherFile_requiresReload() {
        val att = attached(listOf(track(3, label = "French", lang = "fre", isExternal = true)))
        val reindexed = track(3, label = "English", lang = "eng", isExternal = true)
        assertTrue(subtitleSelectionNeedsPlayerReload(reindexed, att))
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
        // and then selecting the new one requires a reload
        assertTrue(subtitleSelectionNeedsPlayerReload(after[2], attached(before)))
    }

    @Test
    fun drawerRefresh_subtitlesOff_staysOff() {
        val before = listOf(track(2))
        val after = before + track(3, isExternal = true)
        val plan = planSubtitleTrackRefresh(before, after, null, attached(before))!!
        assertNull(plan.selectedSubtitleId)
        assertFalse(plan.reloadRequired)
    }

    @Test
    fun drawerRefresh_selectedExternalReindexed_followsFileAndReloads() {
        // French external was sub:3; Jellyfin inserts the new English file at 3 and moves French to 4
        val before = listOf(track(2), track(3, label = "French", lang = "fre", isExternal = true))
        val after = listOf(
            track(2),
            track(3, label = "English", lang = "eng", isExternal = true),
            track(4, label = "French", lang = "fre", isExternal = true),
        )
        val plan = planSubtitleTrackRefresh(before, after, "sub:3", attached(before))!!
        assertEquals("sub:4", plan.selectedSubtitleId)
        assertTrue(plan.reloadRequired)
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
