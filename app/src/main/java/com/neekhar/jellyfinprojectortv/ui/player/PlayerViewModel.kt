package com.neekhar.jellyfinprojectortv.ui.player

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neekhar.jellyfinprojectortv.core.storage.AudioBoostMode
import com.neekhar.jellyfinprojectortv.core.storage.PlayerPreferences
import com.neekhar.jellyfinprojectortv.core.storage.SessionStore
import com.neekhar.jellyfinprojectortv.core.storage.SubtitleBgStyle
import com.neekhar.jellyfinprojectortv.core.storage.SubtitlePreferenceMode
import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfPlaybackProgressRequest
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfPlaybackStartRequest
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfPlaybackStopRequest
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfResult
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaChapter
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaSegment
import com.neekhar.jellyfinprojectortv.data.jellyfin.RemoteSubtitleResult
import com.neekhar.jellyfinprojectortv.data.jellyfin.TrickplayInfo
import com.neekhar.jellyfinprojectortv.data.subsync.PcApiSubsyncClient
import com.neekhar.jellyfinprojectortv.data.subsync.SubsyncResult
import com.neekhar.jellyfinprojectortv.data.syncplay.DeviceAudioState
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayGroupState
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayManager
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayPlayerCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

enum class PlayerDrawer {
    NONE,
    AUDIO_SUBTITLES,
    SUBTITLE_STYLE,
    SUBTITLE_SEARCH,
    CHAPTERS,
    SETTINGS,
    SYNCPLAY,
}

enum class PlayerBackAction {
    RETURN_TO_AUDIO_SUBTITLES,
    CLOSE_DRAWER,
    CANCEL_PENDING_SEEK,
    HIDE_CONTROLS,
    EXIT_PLAYER,
}

/**
 * Deterministic 1-click Back resolution for the player:
 * - Sub-drawers (Timing & Style / Search Subtitles) return to Audio & Subtitles in 1 click.
 * - Any top-level drawer/overlay closes in 1 click.
 * - Pending scrub cancels in 1 click.
 * - Visible HUD while actively playing hides in 1 click (next click exits).
 * - Hidden HUD (even if Skip Intro or Next Episode is shown), paused, loading, or error exits in 1 click.
 */
internal fun resolvePlayerBackAction(
    activeDrawer: PlayerDrawer,
    hasPendingSeek: Boolean,
    controlsVisible: Boolean,
    isPlaying: Boolean,
    hasError: Boolean,
): PlayerBackAction = when {
    activeDrawer == PlayerDrawer.SUBTITLE_SEARCH ||
        activeDrawer == PlayerDrawer.SUBTITLE_STYLE -> PlayerBackAction.RETURN_TO_AUDIO_SUBTITLES
    activeDrawer != PlayerDrawer.NONE -> PlayerBackAction.CLOSE_DRAWER
    hasPendingSeek -> PlayerBackAction.CANCEL_PENDING_SEEK
    controlsVisible && isPlaying && !hasError -> PlayerBackAction.HIDE_CONTROLS
    else -> PlayerBackAction.EXIT_PLAYER
}

/**
 * Returns true when it is safe to send a Jellyfin `"VolumeChange"` progress report.
 * Works both while actively playing AND while paused (does not skip when `isPaused == true`),
 * while guarding against loading, ended, or already-stopped playback sessions.
 */
internal fun canReportVolumeChange(
    loading: Boolean,
    hasItem: Boolean,
    playSessionId: String,
    stopReportedForSessionId: String,
    isEnded: Boolean,
): Boolean = !loading &&
    hasItem &&
    playSessionId.isNotBlank() &&
    stopReportedForSessionId != playSessionId &&
    !isEnded

internal enum class PeriodicProgressAction {
    NONE,
    REPORT_PLAYING,
    REPORT_PAUSED_HEARTBEAT,
}

internal const val PLAYING_PROGRESS_INTERVAL_MS: Long = 10_000L
internal const val PAUSED_PROGRESS_INTERVAL_MS: Long = 30_000L

/**
 * Returns true when the player has an active, started, non-ended, non-stopped Jellyfin playback
 * session whose position can be safely persisted (both while playing and while paused).
 */
internal fun canReportActivePlaybackSession(
    loading: Boolean,
    hasItem: Boolean,
    hasError: Boolean,
    playSessionId: String,
    stopReportedForSessionId: String,
    isEnded: Boolean,
    canPersistPosition: Boolean,
    startedReported: Boolean,
): Boolean = !loading &&
    hasItem &&
    !hasError &&
    !isEnded &&
    playSessionId.isNotBlank() &&
    stopReportedForSessionId != playSessionId &&
    canPersistPosition &&
    startedReported

/**
 * Decides whether a periodic `/Sessions/Playing/Progress` report should be emitted on the
 * current scheduler tick. Keeps Jellyfin's `/Sessions` `NowPlayingItem` alive while paused
 * by sending `"timeupdate"` heartbeats with `isPaused = true` every [pausedIntervalMs]
 * (well below Jellyfin's ~5-minute inactive playback cleanup window).
 */
internal fun resolvePeriodicProgressAction(
    loading: Boolean,
    hasItem: Boolean,
    hasError: Boolean,
    playSessionId: String,
    stopReportedForSessionId: String,
    isEnded: Boolean,
    isPlaying: Boolean,
    canPersistPosition: Boolean,
    startedReported: Boolean,
    elapsedSinceLastReportMs: Long,
    playingIntervalMs: Long = PLAYING_PROGRESS_INTERVAL_MS,
    pausedIntervalMs: Long = PAUSED_PROGRESS_INTERVAL_MS,
): PeriodicProgressAction {
    if (loading || !hasItem || hasError || isEnded) return PeriodicProgressAction.NONE
    if (playSessionId.isBlank() || stopReportedForSessionId == playSessionId) return PeriodicProgressAction.NONE
    if (!canPersistPosition) return PeriodicProgressAction.NONE

    return if (isPlaying) {
        if (elapsedSinceLastReportMs >= playingIntervalMs) {
            PeriodicProgressAction.REPORT_PLAYING
        } else {
            PeriodicProgressAction.NONE
        }
    } else {
        if (startedReported && elapsedSinceLastReportMs >= pausedIntervalMs) {
            PeriodicProgressAction.REPORT_PAUSED_HEARTBEAT
        } else {
            PeriodicProgressAction.NONE
        }
    }
}

internal class VolumeChangeDebouncer(
    private val scope: CoroutineScope,
    private val debounceMs: Long = VOLUME_CHANGE_DEBOUNCE_MS,
    private val onReport: (DeviceAudioState) -> Unit,
) {
    @Volatile
    var lastVolumeLevel: Int? = null
        private set

    @Volatile
    var lastIsMuted: Boolean = false
        private set

    private var reportJob: Job? = null

    @Synchronized
    fun onAudioState(
        volumeLevel: Int?,
        isMuted: Boolean,
        forceReport: Boolean = false,
    ) {
        val clamped = volumeLevel?.coerceIn(0, 100)
        val prevLevel = lastVolumeLevel
        val prevMuted = lastIsMuted
        lastVolumeLevel = clamped
        lastIsMuted = isMuted

        if (clamped == null) return

        val wasSeeded = prevLevel != null
        val changed = !wasSeeded || prevLevel != clamped || prevMuted != isMuted
        if (!forceReport && (!wasSeeded || !changed)) return

        val snapshot = DeviceAudioState(volumeLevel = clamped, isMuted = isMuted)
        reportJob?.cancel()
        reportJob = scope.launch {
            delay(debounceMs)
            onReport(snapshot)
        }
    }

    @Synchronized
    fun cancelPending() {
        reportJob?.cancel()
        reportJob = null
    }

    companion object {
        const val VOLUME_CHANGE_DEBOUNCE_MS: Long = 120L
    }
}

enum class AspectMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    ZOOM("Zoom"),
    ;

    fun next(): AspectMode = when (this) {
        FIT -> FILL
        FILL -> ZOOM
        ZOOM -> FIT
    }
}

data class PlayerAudioTrack(
    val streamIndex: Int,
    val label: String,
    val language: String,
    val codec: String,
    val isDefault: Boolean,
)

data class PlayerSubtitleTrack(
    val id: String,
    val streamIndex: Int,
    val label: String,
    val language: String,
    val codec: String,
    val deliveryUri: String,
    val isExternal: Boolean,
    val isDefault: Boolean,
    val isForced: Boolean,
    val isTextSubtitle: Boolean,
    val isBitmapSubtitle: Boolean = false,
)

private val ISO639_CANONICAL_MAP = mapOf(
    "en" to "eng", "eng" to "eng", "english" to "eng",
    "hi" to "hin", "hin" to "hin", "hindi" to "hin",
    "ja" to "jpn", "jpn" to "jpn", "japanese" to "jpn",
    "ko" to "kor", "kor" to "kor", "korean" to "kor",
    "es" to "spa", "spa" to "spa", "spanish" to "spa",
    "fr" to "fre", "fra" to "fre", "fre" to "fre", "french" to "fre",
    "de" to "deu", "ger" to "deu", "deu" to "deu", "german" to "deu",
    "pt" to "por", "por" to "por", "portuguese" to "por",
    "it" to "ita", "ita" to "ita", "italian" to "ita",
    "zh" to "zho", "chi" to "zho", "zho" to "zho", "chinese" to "zho",
    "ar" to "ara", "ara" to "ara", "arabic" to "ara",
    "ru" to "rus", "rus" to "rus", "russian" to "rus",
    "nl" to "nld", "dut" to "nld", "nld" to "nld", "dutch" to "nld",
    "pl" to "pol", "pol" to "pol", "polish" to "pol",
    "tr" to "tur", "tur" to "tur", "turkish" to "tur",
    "sv" to "swe", "swe" to "swe", "swedish" to "swe",
    "da" to "dan", "dan" to "dan", "danish" to "dan",
    "fi" to "fin", "fin" to "fin", "finnish" to "fin",
    "no" to "nor", "nob" to "nor", "nno" to "nor", "nor" to "nor", "norwegian" to "nor",
    "cs" to "ces", "cze" to "ces", "ces" to "ces", "czech" to "ces",
    "el" to "ell", "gre" to "ell", "ell" to "ell", "greek" to "ell",
    "ro" to "ron", "rum" to "ron", "ron" to "ron", "romanian" to "ron",
    "sk" to "slk", "slo" to "slk", "slk" to "slk", "slovak" to "slk",
    "ta" to "tam", "tam" to "tam", "tamil" to "tam",
    "te" to "tel", "tel" to "tel", "telugu" to "tel",
    "ml" to "mal", "mal" to "mal", "malayalam" to "mal",
    "mr" to "mar", "mar" to "mar", "marathi" to "mar",
    "bn" to "ben", "ben" to "ben", "bengali" to "ben",
    "th" to "tha", "tha" to "tha", "thai" to "tha",
    "vi" to "vie", "vie" to "vie", "vietnamese" to "vie",
    "id" to "ind", "ind" to "ind", "indonesian" to "ind",
)

private val UNTAGGED_SUBTITLE_LANGS = setOf("", "und", "unknown", "unk", "zxx", "mul")
private val SUPPORTED_REMOTE_SUB_LANGS = setOf("eng", "hin", "jpn", "kor", "spa", "fre")

internal fun normalizeSubtitleLanguage(raw: String?): String {
    val clean = raw?.trim()?.lowercase(Locale.US).orEmpty()
    if (clean.isEmpty()) return ""
    val primary = clean.substringBefore('-').substringBefore('_').trim()
    if (primary in UNTAGGED_SUBTITLE_LANGS) return ""
    ISO639_CANONICAL_MAP[primary]?.let { return it }
    if (primary.length == 2) {
        val iso3 = runCatching { Locale(primary).isO3Language.lowercase(Locale.US) }.getOrNull().orEmpty()
        if (iso3.isNotBlank()) return ISO639_CANONICAL_MAP[iso3] ?: iso3
    }
    return primary
}

internal fun subtitleLanguagesMatch(a: String?, b: String?): Boolean {
    val na = normalizeSubtitleLanguage(a)
    val nb = normalizeSubtitleLanguage(b)
    if (na.isEmpty() || nb.isEmpty()) return false
    return na == nb
}

internal fun preferredRemoteSubSearchLang(
    preferredSubtitleLanguage: String,
    fallback: String = "eng",
): String {
    val norm = normalizeSubtitleLanguage(preferredSubtitleLanguage)
    return if (norm in SUPPORTED_REMOTE_SUB_LANGS) norm else fallback
}

/**
 * Resolves which subtitle track (if any) should be active when loading a media item or switching
 * video versions. Honors explicit remote-control stream indices first, then the user's persisted
 * subtitle on/off + preferred language settings, falling back to Jellyfin's default flag only when
 * the user hasn't set an explicit preference.
 */
internal fun resolveInitialSubtitleTrackId(
    subtitleTracks: List<PlayerSubtitleTrack>,
    prefs: PlayerPreferences,
    preferredSubtitleStreamIndex: Int? = null,
): String? {
    if (preferredSubtitleStreamIndex != null) {
        if (preferredSubtitleStreamIndex < 0) return null
        val explicit = subtitleTracks.firstOrNull { it.streamIndex == preferredSubtitleStreamIndex }
        if (explicit != null) return explicit.id
    }

    if (subtitleTracks.isEmpty()) return null

    return when (prefs.subtitlePreferenceMode) {
        SubtitlePreferenceMode.OFF -> null

        SubtitlePreferenceMode.DEFAULT -> {
            subtitleTracks.firstOrNull { it.isDefault }?.id
        }

        SubtitlePreferenceMode.ON -> {
            val prefLang = normalizeSubtitleLanguage(prefs.preferredSubtitleLanguage)
            if (prefLang.isNotEmpty()) {
                val langMatches = subtitleTracks.filter { track ->
                    subtitleLanguagesMatch(track.language, prefLang)
                }
                if (langMatches.isNotEmpty()) {
                    pickBestSubtitleTrack(langMatches, preferForced = prefs.preferredSubtitleForced)?.id
                } else {
                    val untagged = subtitleTracks.filter { normalizeSubtitleLanguage(it.language).isEmpty() }
                    pickBestSubtitleTrack(
                        untagged.filter { it.isExternal || it.isDefault },
                        preferForced = prefs.preferredSubtitleForced,
                    )?.id ?: subtitleTracks.firstOrNull { it.isDefault }?.id
                }
            } else {
                pickBestSubtitleTrack(subtitleTracks, preferForced = prefs.preferredSubtitleForced)?.id
            }
        }
    }
}

private fun pickBestSubtitleTrack(
    candidates: List<PlayerSubtitleTrack>,
    preferForced: Boolean,
): PlayerSubtitleTrack? {
    if (candidates.isEmpty()) return null
    return candidates
        .withIndex()
        .sortedWith(
            compareByDescending<IndexedValue<PlayerSubtitleTrack>> { it.value.isForced == preferForced }
                .thenByDescending { it.value.isDefault }
                .thenByDescending { it.value.isTextSubtitle }
                .thenByDescending { it.value.isExternal }
                .thenBy { it.index },
        )
        .first()
        .value
}

/**
 * Compares refreshed PlaybackInfo subtitle tracks against the previous track list to detect
 * a newly downloaded external subtitle stream.
 *
 * Returns null if no newly indexed or updated subtitle stream has appeared yet (so callers can
 * continue polling Jellyfin's PlaybackInfo endpoint).
 */
internal fun detectNewlyAddedSubtitleTrack(
    previousTracks: List<PlayerSubtitleTrack>,
    updatedTracks: List<PlayerSubtitleTrack>,
    preferredLanguage: String? = null,
): PlayerSubtitleTrack? {
    if (updatedTracks.isEmpty()) return null
    val prevByIndex = previousTracks.associateBy { it.streamIndex }

    // 1. Brand-new stream index not present before the download
    val brandNew = updatedTracks.filter { it.streamIndex !in prevByIndex }
    if (brandNew.isNotEmpty()) {
        return pickBestDownloadedSubtitleCandidate(brandNew, preferredLanguage)
    }

    // 2. Existing index whose sidecar metadata/delivery URI changed (e.g. replaced external sub)
    val changedExternal = updatedTracks.filter { track ->
        val old = prevByIndex[track.streamIndex]
        track.isExternal && (
            old == null ||
                !old.isExternal ||
                old.deliveryUri != track.deliveryUri ||
                old.label != track.label ||
                !subtitleLanguagesMatch(old.language, track.language)
        )
    }
    if (changedExternal.isNotEmpty()) {
        return pickBestDownloadedSubtitleCandidate(changedExternal, preferredLanguage)
    }

    return null
}

/**
 * Selects the subtitle track to auto-enable after polling PlaybackInfo finishes:
 * prefers a freshly detected stream, otherwise falls back to the best matching external track
 * in the refreshed list (e.g. if Jellyfin overwrote an existing sidecar file at the same index).
 */
internal fun resolveDownloadedSubtitleTrack(
    previousTracks: List<PlayerSubtitleTrack>,
    updatedTracks: List<PlayerSubtitleTrack>,
    preferredLanguage: String? = null,
): PlayerSubtitleTrack? {
    detectNewlyAddedSubtitleTrack(previousTracks, updatedTracks, preferredLanguage)?.let { return it }
    val externals = updatedTracks.filter { it.isExternal }
    if (externals.isEmpty()) return null
    return pickBestDownloadedSubtitleCandidate(externals, preferredLanguage)
}

/**
 * Text subtitle tracks that PlayerScreen attaches to the ExoPlayer MediaItem as VTT sidecars.
 * Embedded bitmap tracks (PGS/VobSub) decode natively and are never attached; HLS only gets
 * external tracks plus the currently selected one.
 */
internal fun selectSidecarSubtitleTracks(
    subtitleTracks: List<PlayerSubtitleTrack>,
    isHls: Boolean,
    selectedSubtitleId: String?,
): List<PlayerSubtitleTrack> =
    subtitleTracks
        .filter { it.isTextSubtitle && it.deliveryUri.isNotBlank() }
        .filter { !isHls || it.isExternal || it.id == selectedSubtitleId }

/** True when two track entries describe the same subtitle file/stream (ids are just `sub:<index>`). */
internal fun subtitleTrackIdentityMatches(a: PlayerSubtitleTrack, b: PlayerSubtitleTrack): Boolean =
    a.id == b.id &&
        a.streamIndex == b.streamIndex &&
        a.deliveryUri == b.deliveryUri &&
        a.label == b.label &&
        a.codec == b.codec &&
        a.isExternal == b.isExternal &&
        a.isForced == b.isForced &&
        subtitleLanguagesMatch(a.language, b.language)

/**
 * Whether selecting [track] requires re-preparing ExoPlayer so the sidecar actually gets attached.
 *
 * [attachedSidecars] is the set of sidecars (by id) on the MediaItem ExoPlayer is currently playing,
 * or null if nothing has been prepared yet. A newly discovered external text track (downloaded from
 * PC Control / Jellyfin Web after playback started) is missing from that map, and an external track
 * whose stream index got reused by a different file no longer matches its attached entry.
 */
internal fun subtitleSelectionNeedsPlayerReload(
    track: PlayerSubtitleTrack?,
    attachedSidecars: Map<String, PlayerSubtitleTrack>?,
): Boolean {
    if (track == null || attachedSidecars == null) return false
    if (!track.isExternal || !track.isTextSubtitle || track.deliveryUri.isBlank()) return false
    val attached = attachedSidecars[track.id] ?: return true
    return !subtitleTrackIdentityMatches(attached, track)
}

/**
 * Autoplay flag for in-place stream reloads that only re-attach subtitles.
 * Playback resumes if it was playing locally or the SyncPlay group is playing; an explicitly paused
 * SyncPlay group stays paused.
 */
internal fun resolveSubtitleReloadAutoPlay(
    localIsPlaying: Boolean,
    syncPlayJoined: Boolean,
    syncPlayGroupState: SyncPlayGroupState,
): Boolean {
    if (!syncPlayJoined) return localIsPlaying
    return when (syncPlayGroupState) {
        SyncPlayGroupState.PLAYING -> true
        SyncPlayGroupState.PAUSED -> false
        SyncPlayGroupState.WAITING, SyncPlayGroupState.IDLE -> localIsPlaying
    }
}

/**
 * playWhenReady to apply when PlayerScreen hands ExoPlayer a new MediaItem.
 * Outside SyncPlay an in-place reload (same play session) keeps ExoPlayer's own play/pause state.
 * Inside SyncPlay, or on a fresh load, the ViewModel's [autoPlayOnLoad] decides: for subtitle
 * reloads it is true while the group is playing, so the projector doesn't get stuck paused.
 */
internal fun resolveReloadPlayWhenReady(
    isInPlaceReload: Boolean,
    syncPlayJoined: Boolean,
    exoPlayWhenReady: Boolean,
    autoPlayOnLoad: Boolean,
): Boolean = if (isInPlaceReload && !syncPlayJoined) exoPlayWhenReady else autoPlayOnLoad

internal data class SubtitleTrackRefreshPlan(
    val tracks: List<PlayerSubtitleTrack>,
    val selectedSubtitleId: String?,
    val reloadRequired: Boolean,
)

/**
 * Decides how to apply a background PlaybackInfo refresh (Subtitles drawer opened).
 * Returns null when no new subtitle tracks appeared, so the UI state is left untouched.
 * Keeps the current selection pointed at the same subtitle file even if Jellyfin re-indexed it,
 * and only requests a player reload when the selected sidecar no longer matches what ExoPlayer has.
 */
internal fun planSubtitleTrackRefresh(
    previousTracks: List<PlayerSubtitleTrack>,
    updatedTracks: List<PlayerSubtitleTrack>,
    selectedSubtitleId: String?,
    attachedSidecars: Map<String, PlayerSubtitleTrack>?,
): SubtitleTrackRefreshPlan? {
    if (detectNewlyAddedSubtitleTrack(previousTracks, updatedTracks) == null) return null
    val prevSelected = previousTracks.firstOrNull { it.id == selectedSubtitleId }
    val newSelectedId = if (prevSelected == null) {
        selectedSubtitleId?.takeIf { id -> updatedTracks.any { it.id == id } }
    } else {
        val sameSlot = updatedTracks.firstOrNull { it.id == prevSelected.id }
        if (sameSlot != null && subtitleTrackIdentityMatches(sameSlot, prevSelected)) {
            sameSlot.id
        } else {
            val moved = updatedTracks.firstOrNull {
                it.id != prevSelected.id &&
                    it.isExternal == prevSelected.isExternal &&
                    it.label == prevSelected.label &&
                    it.codec == prevSelected.codec &&
                    it.isForced == prevSelected.isForced &&
                    subtitleLanguagesMatch(it.language, prevSelected.language)
            }
            (moved ?: sameSlot)?.id
        }
    }
    val newSelected = updatedTracks.firstOrNull { it.id == newSelectedId }
    return SubtitleTrackRefreshPlan(
        tracks = updatedTracks,
        selectedSubtitleId = newSelectedId,
        reloadRequired = subtitleSelectionNeedsPlayerReload(newSelected, attachedSidecars),
    )
}

private fun pickBestDownloadedSubtitleCandidate(
    candidates: List<PlayerSubtitleTrack>,
    preferredLanguage: String?,
): PlayerSubtitleTrack {
    val normPref = normalizeSubtitleLanguage(preferredLanguage)
    return candidates
        .withIndex()
        .sortedWith(
            compareByDescending<IndexedValue<PlayerSubtitleTrack>> { it.value.isExternal }
                .thenByDescending { it.value.isTextSubtitle }
                .thenByDescending {
                    normPref.isNotEmpty() && subtitleLanguagesMatch(it.value.language, normPref)
                }
                .thenByDescending { it.value.streamIndex }
                .thenByDescending { it.index },
        )
        .first()
        .value
}

data class PlayerUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val item: MediaItem? = null,
    val playSessionId: String = "",
    val streamUrl: String? = null,
    val isHls: Boolean = false,
    val streamVersion: Int = 0,
    val autoPlayOnLoad: Boolean = true,
    val startPositionMs: Long = 0L,
    val currentPositionMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val isEnded: Boolean = false,
    val playbackRate: Float = 1.0f,
    val aspectMode: AspectMode = AspectMode.FIT,
    val audioTracks: List<PlayerAudioTrack> = emptyList(),
    val selectedAudioIndex: Int? = null,
    val subtitleTracks: List<PlayerSubtitleTrack> = emptyList(),
    val selectedSubtitleId: String? = null,
    val subtitleOffsetMs: Long = 0L,
    val activeSubtitleCues: List<WebVttCue> = emptyList(),
    val subtitleCacheBust: Long = 0L,
    val shiftedSubtitleUri: String? = null,
    val shiftedSubtitleTrackId: String? = null,
    val applyingSubtitleOffset: Boolean = false,
    val subtitleSyncServerConfigured: Boolean = false,
    val subtitleCanWriteFile: Boolean = false,
    val subtitleHasBackup: Boolean = false,
    val subtitleAutoSyncBusy: Boolean = false,
    val subtitleSaveBusy: Boolean = false,
    val subtitleRestoreBusy: Boolean = false,
    val subtitleSyncStatusMessage: String? = null,
    val subtitleSyncError: String? = null,
    val playerPrefs: PlayerPreferences = PlayerPreferences(),
    val segments: List<MediaSegment> = emptyList(),
    val dismissedSegmentStarts: Set<Long> = emptySet(),
    val chapters: List<MediaChapter> = emptyList(),
    val trickplay: TrickplayInfo? = null,
    val remoteSubSearchLang: String = "eng",
    val remoteSubSearching: Boolean = false,
    val remoteSubResults: List<RemoteSubtitleResult> = emptyList(),
    val remoteSubError: String? = null,
    val downloadingRemoteSubId: String? = null,
    val previousEpisode: MediaItem? = null,
    val nextEpisode: MediaItem? = null,
    val nextEpisodeDismissed: Boolean = false,
    val nextEpisodeCountdownSec: Int? = null,
    val controlsVisible: Boolean = true,
    val activeDrawer: PlayerDrawer = PlayerDrawer.NONE,
    val toastMessage: String? = null,
) {
    val activeSegment: MediaSegment?
        get() {
            val pos = currentPositionMs
            return segments.firstOrNull { seg ->
                seg.startMs !in dismissedSegmentStarts &&
                    pos >= seg.startMs &&
                    pos < (seg.endMs - 500L)
            }
        }

    val activeChapterIndex: Int
        get() {
            if (chapters.isEmpty()) return -1
            val pos = currentPositionMs
            var idx = -1
            for (i in chapters.indices) {
                if (chapters[i].startMs <= pos + 500L) {
                    idx = i
                } else {
                    break
                }
            }
            return idx
        }

    fun chapterTitleAt(positionMs: Long): String? {
        if (chapters.isEmpty()) return null
        var title: String? = null
        for (ch in chapters) {
            if (ch.startMs <= positionMs + 500L) {
                title = ch.name
            } else {
                break
            }
        }
        return title
    }

    val selectedSubtitleTrack: PlayerSubtitleTrack?
        get() = subtitleTracks.firstOrNull { it.id == selectedSubtitleId }

    val showNextEpisodeCard: Boolean
        get() {
            if (nextEpisode == null || nextEpisodeDismissed) return false
            if (isEnded) return true
            val dur = durationMs
            return dur > 60_000L && currentPositionMs > 0L && (dur - currentPositionMs) <= 20_000L
        }
}

class PlayerViewModel(
    private val jellyfinApi: JellyfinApiClient,
    val syncPlayManager: SyncPlayManager,
    private val sessionStore: SessionStore,
    private val cacheDir: File,
    initialItemId: String,
    initialStartPositionMs: Long,
    initialAutoPlay: Boolean,
    initialMediaSourceId: String? = null,
    initialAudioStreamIndex: Int? = null,
    initialSubtitleStreamIndex: Int? = null,
    private val pcApiSubsyncClient: PcApiSubsyncClient? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PlayerUiState(
            playerPrefs = sessionStore.cachedPlayerPrefs,
            remoteSubSearchLang = preferredRemoteSubSearchLang(
                preferredSubtitleLanguage = sessionStore.cachedPlayerPrefs.preferredSubtitleLanguage,
            ),
            subtitleSyncServerConfigured = pcApiSubsyncClient?.isConfigured == true,
        ),
    )
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var progressJob: Job? = null
    private var nextEpCountdownJob: Job? = null
    private var toastJob: Job? = null
    private var subOffsetJob: Job? = null
    private var subStatusProbeJob: Job? = null
    private var subAutoSyncJob: Job? = null
    private var subSaveJob: Job? = null
    private var subRestoreJob: Job? = null
    private var subtitleTracksRefreshJob: Job? = null

    /** Sidecars (by track id) attached to the MediaItem ExoPlayer is currently playing; reported by PlayerScreen. */
    private var attachedSidecarSubtitles: Map<String, PlayerSubtitleTrack>? = null
    private val pendingPrefsWrites = AtomicInteger(0)

    private var startedReported = false
    private var hlsFallbackAttempted = false
    private var pendingInitialSeekMs = 0L
    private var hasStartedOrSeeked = false
    private var stopReportedForSessionId: String = ""

    @Volatile
    private var lastProgressReportMonoMs: Long = 0L

    private val volumeDebouncer = VolumeChangeDebouncer(
        scope = viewModelScope,
        onReport = { audio -> sendVolumeChangeNow(audio) },
    )

    // Raw VTT & parsed cue caches keyed by "<itemId>:<mediaSourceId>:<streamIndex>" for zero-reload subtitle sync
    private val rawVttCache = mutableMapOf<String, String>()
    private val parsedVttCuesCache = mutableMapOf<String, List<WebVttCue>>()

    companion object {
        private val reportingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private const val PROGRESS_TICK_MS = 5_000L
        private fun nowMonoMs(): Long = System.nanoTime() / 1_000_000L
        private val IMAGE_SUBTITLE_CODECS = setOf(
            "pgssub",
            "hdmv_pgs_subtitle",
            "dvdsub",
            "dvd_subtitle",
            "vobsub",
            "dvbsub",
            "dvb_subtitle",
        )
        private val TEXT_SUBTITLE_CODECS = setOf(
            "subrip",
            "srt",
            "webvtt",
            "vtt",
            "ass",
            "ssa",
            "mov_text",
            "tx3g",
            "text",
        )
    }

    init {
        viewModelScope.launch {
            sessionStore.playerPrefsFlow.collect { prefs ->
                if (pendingPrefsWrites.get() == 0) {
                    _uiState.update { cur ->
                        cur.copy(
                            playerPrefs = prefs,
                            remoteSubSearchLang = preferredRemoteSubSearchLang(
                                preferredSubtitleLanguage = prefs.preferredSubtitleLanguage,
                                fallback = cur.remoteSubSearchLang,
                            ),
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            syncPlayManager.commands.collect { cmd ->
                when (cmd) {
                    is SyncPlayPlayerCommand.SwitchItem -> {
                        loadItem(
                            itemId = cmd.jellyfinItemId,
                            overrideStartMs = cmd.startPositionMs,
                            autoPlayOnLoad = cmd.autoPlay,
                            preferredMediaSourceId = cmd.mediaSourceId,
                            preferredAudioStreamIndex = cmd.audioStreamIndex,
                            preferredSubtitleStreamIndex = cmd.subtitleStreamIndex,
                        )
                    }
                    is SyncPlayPlayerCommand.RemoteSetAudioStream -> {
                        selectAudioTrack(cmd.streamIndex, closeAfter = false)
                    }
                    is SyncPlayPlayerCommand.RemoteSetSubtitleStream -> {
                        handleRemoteSubtitleSelection(cmd.streamIndex)
                    }
                    is SyncPlayPlayerCommand.RemoteSetPlaybackRate -> {
                        setPlaybackRate(cmd.rate)
                    }
                    else -> Unit
                }
            }
        }
        viewModelScope.launch {
            syncPlayManager.toasts.collect { msg ->
                showToast(msg)
            }
        }
        viewModelScope.launch {
            syncPlayManager.deviceAudioChanges.collect { audio ->
                onDeviceAudioStateChanged(
                    volumeLevel = audio.volumeLevel,
                    isMuted = audio.isMuted,
                    forceReport = true,
                )
            }
        }
        viewModelScope.launch {
            syncPlayManager.wsReconnected.collect {
                reReportPlaybackStateOnReconnect()
            }
        }
        loadItem(
            itemId = initialItemId,
            overrideStartMs = initialStartPositionMs.takeIf { it >= 0L },
            autoPlayOnLoad = initialAutoPlay,
            preferredMediaSourceId = initialMediaSourceId,
            preferredAudioStreamIndex = initialAudioStreamIndex,
            preferredSubtitleStreamIndex = initialSubtitleStreamIndex,
        )
    }

    fun updateDeviceAudioState(volumeLevel: Int?, isMuted: Boolean) {
        volumeDebouncer.onAudioState(
            volumeLevel = volumeLevel,
            isMuted = isMuted,
            forceReport = false,
        )
    }

    fun onDeviceAudioStateChanged(
        volumeLevel: Int,
        isMuted: Boolean,
        forceReport: Boolean = false,
    ) {
        volumeDebouncer.onAudioState(
            volumeLevel = volumeLevel,
            isMuted = isMuted,
            forceReport = forceReport,
        )
    }

    fun loadItem(
        itemId: String,
        overrideStartMs: Long? = null,
        autoPlayOnLoad: Boolean = true,
        preferredMediaSourceId: String? = null,
        preferredAudioStreamIndex: Int? = null,
        preferredSubtitleStreamIndex: Int? = null,
    ) {
        reportStopSync()
        loadJob?.cancel()
        progressJob?.cancel()
        nextEpCountdownJob?.cancel()
        subOffsetJob?.cancel()
        subStatusProbeJob?.cancel()
        subAutoSyncJob?.cancel()
        subSaveJob?.cancel()
        subRestoreJob?.cancel()
        volumeDebouncer.cancelPending()

        startedReported = false
        hlsFallbackAttempted = false
        pendingInitialSeekMs = 0L
        hasStartedOrSeeked = false
        stopReportedForSessionId = ""
        lastProgressReportMonoMs = 0L
        rawVttCache.clear()
        parsedVttCuesCache.clear()

        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    loading = true,
                    error = null,
                    isEnded = false,
                    segments = emptyList(),
                    dismissedSegmentStarts = emptySet(),
                    chapters = emptyList(),
                    trickplay = null,
                    subtitleOffsetMs = 0L,
                    activeSubtitleCues = emptyList(),
                    subtitleCacheBust = 0L,
                    shiftedSubtitleUri = null,
                    shiftedSubtitleTrackId = null,
                    applyingSubtitleOffset = false,
                    subtitleSyncServerConfigured = pcApiSubsyncClient?.isConfigured == true,
                    subtitleCanWriteFile = false,
                    subtitleHasBackup = false,
                    subtitleAutoSyncBusy = false,
                    subtitleSaveBusy = false,
                    subtitleRestoreBusy = false,
                    subtitleSyncStatusMessage = null,
                    subtitleSyncError = null,
                    remoteSubResults = emptyList(),
                    remoteSubError = null,
                    previousEpisode = null,
                    nextEpisode = null,
                    nextEpisodeDismissed = false,
                    nextEpisodeCountdownSec = null,
                    activeDrawer = PlayerDrawer.NONE,
                )
            }

            val persistedPrefs = runCatching { sessionStore.loadPlayerPrefs() }
                .getOrDefault(_uiState.value.playerPrefs)
            if (pendingPrefsWrites.get() == 0) {
                _uiState.update { cur ->
                    cur.copy(
                        playerPrefs = persistedPrefs,
                        remoteSubSearchLang = preferredRemoteSubSearchLang(
                            preferredSubtitleLanguage = persistedPrefs.preferredSubtitleLanguage,
                            fallback = cur.remoteSubSearchLang,
                        ),
                    )
                }
            }

            when (val res = jellyfinApi.getItem(itemId)) {
                is JfResult.Err -> {
                    _uiState.update { it.copy(loading = false, error = res.message) }
                }
                is JfResult.Ok -> {
                    val item = res.data.withMediaSource(preferredMediaSourceId)
                    val playSessionId = UUID.randomUUID().toString().replace("-", "")
                    val startMs = overrideStartMs?.coerceAtLeast(0L)
                        ?: if (item.played) 0L else Formatters.ticksToMs(item.playbackPositionTicks)
                    val durationMs = Formatters.ticksToMs(item.runtimeTicks)

                    val audioTracks = buildAudioTracks(item)
                    val selectedAudio = preferredAudioStreamIndex?.takeIf { idx ->
                        audioTracks.any { it.streamIndex == idx }
                    } ?: audioTracks.firstOrNull { it.isDefault }?.streamIndex
                        ?: audioTracks.firstOrNull()?.streamIndex

                    val activePrefs = _uiState.value.playerPrefs
                    val subtitleTracks = buildSubtitleTracks(item)
                    val selectedSubId = resolveInitialSubtitleTrackId(
                        subtitleTracks = subtitleTracks,
                        prefs = activePrefs,
                        preferredSubtitleStreamIndex = preferredSubtitleStreamIndex,
                    )

                    val directUrl = jellyfinApi.directPlayUrl(item.id, item.mediaSourceId)
                    pendingInitialSeekMs = startMs
                    syncPlayManager.setPlayerActive(true, item.id)

                    _uiState.update { cur ->
                        cur.copy(
                            loading = false,
                            error = null,
                            item = item,
                            playSessionId = playSessionId,
                            streamUrl = directUrl,
                            isHls = false,
                            streamVersion = cur.streamVersion + 1,
                            autoPlayOnLoad = autoPlayOnLoad,
                            startPositionMs = startMs,
                            currentPositionMs = startMs,
                            durationMs = durationMs,
                            audioTracks = audioTracks,
                            selectedAudioIndex = selectedAudio,
                            subtitleTracks = subtitleTracks,
                            selectedSubtitleId = selectedSubId,
                            chapters = item.chapters,
                            trickplay = item.trickplay,
                            isBuffering = true,
                        )
                    }

                    startPeriodicProgressReporting()
                    fetchMediaSegments(item.id)
                    if (item.isEpisode && !item.seriesId.isNullOrBlank()) {
                        fetchAdjacentEpisodes(item)
                    }
                }
            }
        }
    }

    private fun buildAudioTracks(item: MediaItem): List<PlayerAudioTrack> =
        item.audioStreams.map { s ->
            PlayerAudioTrack(
                streamIndex = s.index,
                label = s.label,
                language = s.language,
                codec = s.codec,
                isDefault = s.isDefault,
            )
        }

    private fun buildSubtitleTracks(item: MediaItem): List<PlayerSubtitleTrack> =
        item.subtitleStreams.map { s ->
            val codecLower = s.codec.trim().lowercase(Locale.US)
            val isBitmap = codecLower in IMAGE_SUBTITLE_CODECS ||
                (!s.isTextSubtitle && !s.isExternal && codecLower !in TEXT_SUBTITLE_CODECS && codecLower.isNotEmpty())
            val isText = !isBitmap
            val baseLabel = s.label
            val decoratedLabel = if (isBitmap && !baseLabel.contains("PGS", ignoreCase = true) &&
                !baseLabel.contains("VOB", ignoreCase = true) && !baseLabel.contains("DVD", ignoreCase = true)
            ) {
                val tag = when {
                    codecLower.contains("pgs") -> "PGS"
                    codecLower.contains("vob") || codecLower.contains("dvd") -> "VobSub"
                    codecLower.contains("dvb") -> "DVB"
                    else -> codecLower.uppercase(Locale.US)
                }
                "$baseLabel · $tag"
            } else {
                baseLabel
            }
            PlayerSubtitleTrack(
                id = "sub:${s.index}",
                streamIndex = s.index,
                label = decoratedLabel,
                language = s.language,
                codec = s.codec,
                deliveryUri = if (isText) jellyfinApi.subtitleVttUrl(item.id, item.mediaSourceId, s) else "",
                isExternal = s.isExternal,
                isDefault = s.isDefault,
                isForced = s.isForced,
                isTextSubtitle = isText,
                isBitmapSubtitle = isBitmap,
            )
        }

    private fun fetchMediaSegments(itemId: String) {
        viewModelScope.launch {
            val segments = runCatching { jellyfinApi.getMediaSegments(itemId) }.getOrDefault(emptyList())
            if (_uiState.value.item?.id == itemId && segments.isNotEmpty()) {
                _uiState.update { it.copy(segments = segments) }
            }
        }
    }

    private fun fetchAdjacentEpisodes(currentEp: MediaItem) {
        val seriesId = currentEp.seriesId ?: return
        viewModelScope.launch {
            val res = jellyfinApi.getEpisodes(seriesId)
            val allEps = (res as? JfResult.Ok)?.data.orEmpty()
            if (allEps.isEmpty()) return@launch
            val sorted = allEps.sortedWith(
                compareBy<MediaItem>(
                    { if ((it.parentIndexNumber ?: 1) == 0) 1 else 0 },
                    { it.parentIndexNumber ?: 9999 },
                    { it.indexNumber ?: 9999 },
                ),
            )
            val idx = sorted.indexOfFirst { it.id.equals(currentEp.id, ignoreCase = true) }
            val prev = if (idx > 0) sorted[idx - 1] else null
            val next = if (idx >= 0 && idx + 1 < sorted.size) sorted[idx + 1] else null
            _uiState.update { it.copy(previousEpisode = prev, nextEpisode = next) }
        }
    }

    // ------------------------------------------------------------------ Stream / Version / Mode Controls

    fun selectMediaSource(mediaSourceId: String) {
        val st = _uiState.value
        val curItem = st.item ?: return
        if (curItem.mediaSourceId.equals(mediaSourceId, ignoreCase = true)) {
            closeDrawer()
            return
        }
        val switched = curItem.withMediaSource(mediaSourceId)
        val oldSession = st.playSessionId
        val wasHls = st.isHls
        val newSessionId = UUID.randomUUID().toString().replace("-", "")
        val audioTracks = buildAudioTracks(switched)
        val defaultAudio = audioTracks.firstOrNull { it.isDefault }?.streamIndex
            ?: audioTracks.firstOrNull()?.streamIndex
        val subtitleTracks = buildSubtitleTracks(switched)
        val defaultSub = resolveInitialSubtitleTrackId(
            subtitleTracks = subtitleTracks,
            prefs = st.playerPrefs,
        )
        val directUrl = jellyfinApi.directPlayUrl(switched.id, switched.mediaSourceId)

        if (wasHls) {
            reportingScope.launch { runCatching { jellyfinApi.stopActiveEncodings(oldSession) } }
        }
        hlsFallbackAttempted = false
        rawVttCache.clear()
        parsedVttCuesCache.clear()
        val chosenSource = switched.mediaSources.firstOrNull { it.id == switched.mediaSourceId }
        showToast("Version: ${chosenSource?.label ?: switched.mediaSourceId}")

        _uiState.update { cur ->
            cur.copy(
                item = switched,
                playSessionId = newSessionId,
                streamUrl = directUrl,
                isHls = false,
                streamVersion = cur.streamVersion + 1,
                startPositionMs = cur.currentPositionMs.coerceAtLeast(0L),
                autoPlayOnLoad = if (syncPlayManager.state.value.joined) false else cur.isPlaying,
                audioTracks = audioTracks,
                selectedAudioIndex = defaultAudio,
                subtitleTracks = subtitleTracks,
                selectedSubtitleId = defaultSub,
                subtitleOffsetMs = 0L,
                activeSubtitleCues = emptyList(),
                shiftedSubtitleUri = null,
                shiftedSubtitleTrackId = null,
                subtitleHasBackup = false,
                subtitleSyncStatusMessage = null,
                subtitleSyncError = null,
                isBuffering = true,
                activeDrawer = PlayerDrawer.NONE,
                error = null,
            )
        }
    }

    fun switchToHlsFallback(reason: String = "Switching to transcoded stream…") {
        val st = _uiState.value
        val item = st.item ?: return
        if (st.isHls) return
        hlsFallbackAttempted = true
        val newSessionId = UUID.randomUUID().toString().replace("-", "")
        val hlsUrl = jellyfinApi.hlsFallbackUrl(
            itemId = item.id,
            mediaSourceId = item.mediaSourceId,
            playSessionId = newSessionId,
            audioStreamIndex = st.selectedAudioIndex,
        )
        showToast(reason)
        _uiState.update { cur ->
            cur.copy(
                playSessionId = newSessionId,
                streamUrl = hlsUrl,
                isHls = true,
                streamVersion = cur.streamVersion + 1,
                startPositionMs = cur.currentPositionMs.coerceAtLeast(0L),
                autoPlayOnLoad = !syncPlayManager.state.value.joined,
                isBuffering = true,
                error = null,
            )
        }
    }

    fun switchToDirectPlay() {
        val st = _uiState.value
        val item = st.item ?: return
        if (!st.isHls) return
        val oldSession = st.playSessionId
        hlsFallbackAttempted = false
        val newSessionId = UUID.randomUUID().toString().replace("-", "")
        val directUrl = jellyfinApi.directPlayUrl(item.id, item.mediaSourceId)
        reportingScope.launch { runCatching { jellyfinApi.stopActiveEncodings(oldSession) } }
        showToast("Switching to Direct Play…")
        _uiState.update { cur ->
            cur.copy(
                playSessionId = newSessionId,
                streamUrl = directUrl,
                isHls = false,
                streamVersion = cur.streamVersion + 1,
                startPositionMs = cur.currentPositionMs.coerceAtLeast(0L),
                autoPlayOnLoad = !syncPlayManager.state.value.joined,
                isBuffering = true,
                error = null,
            )
        }
    }

    fun setAspectMode(mode: AspectMode) {
        if (_uiState.value.aspectMode == mode) return
        _uiState.update { it.copy(aspectMode = mode) }
        showToast("Aspect: ${mode.label}")
    }

    fun cycleAspectMode() {
        val next = _uiState.value.aspectMode.next()
        _uiState.update { it.copy(aspectMode = next) }
        showToast("Aspect: ${next.label}")
    }

    fun setPlaybackRate(rate: Float) {
        val clamped = rate.coerceIn(0.5f, 2.0f)
        _uiState.update { it.copy(playbackRate = clamped) }
        val fmt = if (clamped == clamped.toInt().toFloat()) "${clamped.toInt()}x" else "${clamped}x"
        showToast("Speed $fmt")
        sendProgressNow(eventName = "timeupdate", isPaused = !_uiState.value.isPlaying)
    }

    // ------------------------------------------------------------------ Audio Track, Boost & Delay

    fun selectAudioTrack(streamIndex: Int, closeAfter: Boolean = true) {
        val st = _uiState.value
        val item = st.item ?: return
        if (st.selectedAudioIndex == streamIndex) {
            if (closeAfter) closeDrawer()
            return
        }
        if (st.isHls) {
            val oldSession = st.playSessionId
            val newSessionId = UUID.randomUUID().toString().replace("-", "")
            val hlsUrl = jellyfinApi.hlsFallbackUrl(
                itemId = item.id,
                mediaSourceId = item.mediaSourceId,
                playSessionId = newSessionId,
                audioStreamIndex = streamIndex,
            )
            reportingScope.launch { runCatching { jellyfinApi.stopActiveEncodings(oldSession) } }
            _uiState.update { cur ->
                cur.copy(
                    playSessionId = newSessionId,
                    selectedAudioIndex = streamIndex,
                    streamUrl = hlsUrl,
                    streamVersion = cur.streamVersion + 1,
                    startPositionMs = cur.currentPositionMs.coerceAtLeast(0L),
                    isBuffering = true,
                    activeDrawer = if (closeAfter) PlayerDrawer.NONE else cur.activeDrawer,
                )
            }
        } else {
            _uiState.update { cur ->
                cur.copy(
                    selectedAudioIndex = streamIndex,
                    activeDrawer = if (closeAfter) PlayerDrawer.NONE else cur.activeDrawer,
                )
            }
        }
        showToast("Audio track updated")
        sendProgressNow(eventName = "timeupdate", isPaused = !_uiState.value.isPlaying)
    }

    private fun persistPlayerPrefsUpdate(
        transform: (PlayerPreferences) -> PlayerPreferences,
    ) {
        _uiState.update { cur ->
            val next = SessionStore.sanitizePlayerPreferences(transform(cur.playerPrefs))
            cur.copy(
                playerPrefs = next,
                remoteSubSearchLang = preferredRemoteSubSearchLang(
                    preferredSubtitleLanguage = next.preferredSubtitleLanguage,
                    fallback = cur.remoteSubSearchLang,
                ),
            )
        }
        pendingPrefsWrites.incrementAndGet()
        reportingScope.launch {
            withContext(NonCancellable) {
                try {
                    val saved = runCatching { sessionStore.updatePlayerPrefs(transform) }.getOrNull()
                    if (saved != null && pendingPrefsWrites.get() == 1) {
                        _uiState.update { cur ->
                            cur.copy(
                                playerPrefs = saved,
                                remoteSubSearchLang = preferredRemoteSubSearchLang(
                                    preferredSubtitleLanguage = saved.preferredSubtitleLanguage,
                                    fallback = cur.remoteSubSearchLang,
                                ),
                            )
                        }
                    }
                } finally {
                    pendingPrefsWrites.decrementAndGet()
                }
            }
        }
    }

    fun setAudioBoostMode(mode: AudioBoostMode) {
        persistPlayerPrefsUpdate { it.copy(audioBoostMode = mode) }
        showToast("Audio boost: ${mode.label}")
    }

    fun adjustAudioDelay(deltaMs: Long) {
        val cur = _uiState.value.playerPrefs.audioDelayMs
        val next = (cur + deltaMs).coerceIn(-500L, 500L)
        if (next == cur) return
        persistPlayerPrefsUpdate { it.copy(audioDelayMs = next) }
        val sign = if (next > 0) "+" else ""
        showToast("Audio delay: ${sign}${next} ms")
    }

    fun resetAudioDelay() {
        persistPlayerPrefsUpdate { it.copy(audioDelayMs = 0L) }
        showToast("Audio delay reset")
    }

    // ------------------------------------------------------------------ Subtitles, Styling, Offset & Remote Search

    fun selectSubtitleTrack(
        subtitleId: String?,
        closeAfter: Boolean = true,
        persistPreference: Boolean = true,
    ) {
        subOffsetJob?.cancel()
        subStatusProbeJob?.cancel()
        val chosenTrack = subtitleId?.let { id ->
            _uiState.value.subtitleTracks.firstOrNull { it.id == id }
        }
        // A track discovered after ExoPlayer prepared the MediaItem has no sidecar attached yet:
        // re-prepare in place so ExoPlayer actually loads and renders it.
        val needsReload = subtitleSelectionNeedsPlayerReload(chosenTrack, attachedSidecarSubtitles)
        if (needsReload) {
            rawVttCache.clear()
            parsedVttCuesCache.clear()
        }
        _uiState.update { cur ->
            val trackChanged = cur.selectedSubtitleId != subtitleId
            cur.copy(
                selectedSubtitleId = subtitleId,
                subtitleOffsetMs = if (trackChanged) 0L else cur.subtitleOffsetMs,
                activeSubtitleCues = if (trackChanged) emptyList() else cur.activeSubtitleCues,
                shiftedSubtitleUri = if (trackChanged) null else cur.shiftedSubtitleUri,
                shiftedSubtitleTrackId = if (trackChanged) null else cur.shiftedSubtitleTrackId,
                subtitleHasBackup = if (trackChanged) false else cur.subtitleHasBackup,
                subtitleCanWriteFile = if (trackChanged) (chosenTrack?.isExternal == true) else cur.subtitleCanWriteFile,
                subtitleSyncStatusMessage = if (trackChanged) null else cur.subtitleSyncStatusMessage,
                subtitleSyncError = if (trackChanged) null else cur.subtitleSyncError,
                activeDrawer = if (closeAfter) PlayerDrawer.NONE else cur.activeDrawer,
                subtitleCacheBust = if (needsReload) System.currentTimeMillis() else cur.subtitleCacheBust,
                streamVersion = if (needsReload) cur.streamVersion + 1 else cur.streamVersion,
                startPositionMs = if (needsReload) cur.currentPositionMs.coerceAtLeast(0L) else cur.startPositionMs,
                autoPlayOnLoad = if (needsReload) subtitleReloadAutoPlay(cur) else cur.autoPlayOnLoad,
            )
        }
        if (persistPreference) {
            if (subtitleId == null) {
                persistPlayerPrefsUpdate { cur ->
                    cur.copy(subtitlePreferenceMode = SubtitlePreferenceMode.OFF)
                }
            } else {
                val normLang = normalizeSubtitleLanguage(chosenTrack?.language)
                val forced = chosenTrack?.isForced ?: false
                persistPlayerPrefsUpdate { cur ->
                    cur.copy(
                        subtitlePreferenceMode = SubtitlePreferenceMode.ON,
                        preferredSubtitleLanguage = normLang.ifBlank { cur.preferredSubtitleLanguage },
                        preferredSubtitleForced = forced,
                    )
                }
            }
        }
        showToast(if (subtitleId == null) "Subtitles off" else "Subtitles updated")
        sendProgressNow(eventName = "timeupdate", isPaused = !_uiState.value.isPlaying)
    }

    private fun subtitleReloadAutoPlay(cur: PlayerUiState): Boolean {
        val sp = syncPlayManager.state.value
        return resolveSubtitleReloadAutoPlay(
            localIsPlaying = cur.isPlaying,
            syncPlayJoined = sp.joined,
            syncPlayGroupState = sp.groupState,
        )
    }

    /** Called by PlayerScreen every time it hands a new MediaItem (with VTT sidecars) to ExoPlayer. */
    fun onSubtitleSidecarsAttached(sidecars: List<PlayerSubtitleTrack>) {
        attachedSidecarSubtitles = sidecars.associateBy { it.id }
    }

    /**
     * Picks up subtitles added outside the app (PC Control, Jellyfin Web) while this item is playing.
     * Only touches UI state when new tracks appeared; playback continues untouched unless the
     * currently selected sidecar was re-indexed by Jellyfin and must be re-attached.
     */
    private fun refreshSubtitleTracksInBackground() {
        val st = _uiState.value
        val item = st.item ?: return
        if (st.loading || st.downloadingRemoteSubId != null) return
        if (subtitleTracksRefreshJob?.isActive == true) return
        subtitleTracksRefreshJob = viewModelScope.launch {
            val refreshed = runCatching { fetchRefreshedMediaItem(item) }.getOrNull() ?: return@launch
            val cur0 = _uiState.value
            val curItem = cur0.item ?: return@launch
            if (curItem.id != item.id || curItem.mediaSourceId != item.mediaSourceId) return@launch
            if (cur0.downloadingRemoteSubId != null) return@launch
            val plan = planSubtitleTrackRefresh(
                previousTracks = cur0.subtitleTracks,
                updatedTracks = buildSubtitleTracks(refreshed),
                selectedSubtitleId = cur0.selectedSubtitleId,
                attachedSidecars = attachedSidecarSubtitles,
            ) ?: return@launch
            rawVttCache.clear()
            parsedVttCuesCache.clear()
            val selectionMoved = plan.selectedSubtitleId != cur0.selectedSubtitleId
            _uiState.update { cur ->
                cur.copy(
                    item = refreshed,
                    subtitleTracks = plan.tracks,
                    selectedSubtitleId = plan.selectedSubtitleId,
                    activeSubtitleCues = if (selectionMoved) emptyList() else cur.activeSubtitleCues,
                    shiftedSubtitleUri = if (selectionMoved) null else cur.shiftedSubtitleUri,
                    shiftedSubtitleTrackId = if (selectionMoved) null else cur.shiftedSubtitleTrackId,
                    subtitleCacheBust = if (plan.reloadRequired) System.currentTimeMillis() else cur.subtitleCacheBust,
                    streamVersion = if (plan.reloadRequired) cur.streamVersion + 1 else cur.streamVersion,
                    startPositionMs = if (plan.reloadRequired) cur.currentPositionMs.coerceAtLeast(0L) else cur.startPositionMs,
                    autoPlayOnLoad = if (plan.reloadRequired) subtitleReloadAutoPlay(cur) else cur.autoPlayOnLoad,
                )
            }
            val added = plan.tracks.size - cur0.subtitleTracks.size
            if (added > 0) showToast(if (added == 1) "New subtitle found" else "$added new subtitles found")
        }
    }

    private fun handleRemoteSubtitleSelection(streamIndex: Int) {
        if (streamIndex < 0) {
            selectSubtitleTrack(null, closeAfter = false)
            return
        }
        val existing = _uiState.value.subtitleTracks.firstOrNull { it.streamIndex == streamIndex }
        if (existing != null) {
            selectSubtitleTrack(existing.id, closeAfter = false)
            return
        }
        // Newly added subtitle from remote device — refresh PlaybackInfo (falling back to getItem) and reload
        val item = _uiState.value.item ?: return
        viewModelScope.launch {
            val refreshed = fetchRefreshedMediaItem(item) ?: return@launch
            val tracks = buildSubtitleTracks(refreshed)
            val target = tracks.firstOrNull { it.streamIndex == streamIndex } ?: return@launch
            rawVttCache.clear()
            parsedVttCuesCache.clear()
            _uiState.update { cur ->
                cur.copy(
                    item = refreshed,
                    subtitleTracks = tracks,
                    selectedSubtitleId = target.id,
                    subtitleOffsetMs = 0L,
                    activeSubtitleCues = emptyList(),
                    subtitleCacheBust = System.currentTimeMillis(),
                    streamVersion = cur.streamVersion + 1,
                    startPositionMs = cur.currentPositionMs.coerceAtLeast(0L),
                    autoPlayOnLoad = subtitleReloadAutoPlay(cur),
                )
            }
            showToast("Subtitles: ${target.label}")
        }
    }

    private suspend fun fetchRefreshedMediaItem(currentItem: MediaItem): MediaItem? {
        val pbRes = jellyfinApi.getPlaybackInfo(currentItem.id)
        if (pbRes is JfResult.Ok && pbRes.data.isNotEmpty()) {
            return currentItem.withRefreshedMediaSources(
                freshSources = pbRes.data,
                preferredSourceId = currentItem.mediaSourceId,
            )
        }
        return (jellyfinApi.getItem(currentItem.id) as? JfResult.Ok)?.data
            ?.withMediaSource(currentItem.mediaSourceId)
    }

    fun setSubtitleSizeScale(scale: Float) {
        persistPlayerPrefsUpdate { it.copy(subtitleSizeScale = scale.coerceIn(0.65f, 1.6f)) }
    }

    fun setSubtitleBgStyle(style: SubtitleBgStyle) {
        persistPlayerPrefsUpdate { it.copy(subtitleBgStyle = style) }
    }

    fun setSubtitleBottomMarginPct(pct: Int) {
        persistPlayerPrefsUpdate { it.copy(subtitleBottomMarginPct = pct.coerceIn(2, 24)) }
    }

    fun adjustSubtitleOffset(deltaMs: Long) {
        val st = _uiState.value
        val track = st.selectedSubtitleTrack
        if (track == null) {
            showToast("Select a subtitle track first")
            return
        }
        if (track.isBitmapSubtitle || track.deliveryUri.isBlank()) {
            showToast("Offset applies to text subtitles")
            return
        }
        val next = (st.subtitleOffsetMs + deltaMs).coerceIn(
            WebVttShifter.SUBTITLE_OFFSET_MIN_MS,
            WebVttShifter.SUBTITLE_OFFSET_MAX_MS,
        )
        if (next == st.subtitleOffsetMs) return
        applyInMemorySubtitleOffset(track, next)
    }

    fun resetSubtitleOffset() {
        val st = _uiState.value
        if (st.subtitleOffsetMs == 0L) return
        subOffsetJob?.cancel()
        _uiState.update {
            it.copy(
                subtitleOffsetMs = 0L,
                shiftedSubtitleUri = null,
                shiftedSubtitleTrackId = null,
                applyingSubtitleOffset = false,
                subtitleSyncError = null,
            )
        }
        showToast("Subtitle offset reset")
    }

    /**
     * Applies live subtitle offset in memory via parsed WebVTT cues — ZERO video stream reload
     * and instant (<1ms) response on subsequent coarse/fine nudges.
     */
    private fun applyInMemorySubtitleOffset(track: PlayerSubtitleTrack, targetOffsetMs: Long) {
        val st = _uiState.value
        val item = st.item ?: return
        if (targetOffsetMs == 0L) {
            resetSubtitleOffset()
            return
        }

        val cacheKey = "${item.id}:${item.mediaSourceId}:${track.streamIndex}:${st.subtitleCacheBust}"
        val cachedCues = parsedVttCuesCache[cacheKey]
        if (cachedCues != null) {
            subOffsetJob?.cancel()
            _uiState.update { cur ->
                cur.copy(
                    subtitleOffsetMs = targetOffsetMs,
                    activeSubtitleCues = cachedCues,
                    applyingSubtitleOffset = false,
                    subtitleSyncError = null,
                )
            }
            showToast("Subtitle sync ${WebVttShifter.formatOffsetLabel(targetOffsetMs)}")
            return
        }

        _uiState.update {
            it.copy(
                subtitleOffsetMs = targetOffsetMs,
                applyingSubtitleOffset = true,
                subtitleSyncError = null,
            )
        }
        subOffsetJob?.cancel()
        subOffsetJob = viewModelScope.launch {
            val effectiveUri = WebVttShifter.withCacheBustQueryParam(track.deliveryUri, _uiState.value.subtitleCacheBust)
            val rawVtt = rawVttCache[cacheKey] ?: when (val fetched = jellyfinApi.fetchSubtitleVttText(effectiveUri)) {
                is JfResult.Ok -> fetched.data.also { rawVttCache[cacheKey] = it }
                is JfResult.Err -> {
                    _uiState.update {
                        it.copy(
                            applyingSubtitleOffset = false,
                            subtitleSyncError = "Could not load subtitle for live sync",
                        )
                    }
                    showToast("Could not load subtitle for offset")
                    return@launch
                }
            }

            val parsedCues = withContext(Dispatchers.Default) {
                WebVttShifter.parseCues(rawVtt)
            }
            parsedVttCuesCache[cacheKey] = parsedCues
            if (_uiState.value.selectedSubtitleId != track.id) return@launch

            val finalOffsetMs = _uiState.value.subtitleOffsetMs
            _uiState.update { cur ->
                cur.copy(
                    activeSubtitleCues = parsedCues,
                    applyingSubtitleOffset = false,
                    subtitleSyncError = null,
                )
            }
            showToast("Subtitle sync ${WebVttShifter.formatOffsetLabel(finalOffsetMs)}")
        }
    }

    fun probeActiveSubtitleSyncStatus() {
        val client = pcApiSubsyncClient
        val st = _uiState.value
        val item = st.item
        val track = st.selectedSubtitleTrack
        val configured = client?.isConfigured == true
        _uiState.update {
            it.copy(
                subtitleSyncServerConfigured = configured,
                subtitleCanWriteFile = configured && track?.isExternal == true,
            )
        }
        if (!configured || client == null || item == null || track == null || track.isBitmapSubtitle) {
            return
        }
        subStatusProbeJob?.cancel()
        subStatusProbeJob = viewModelScope.launch {
            when (
                val res = client.probeSubtitleStatus(
                    itemId = item.id,
                    subtitleIndex = track.streamIndex,
                    positionMs = st.currentPositionMs.coerceAtLeast(0L),
                    mediaSourceId = item.mediaSourceId,
                )
            ) {
                is SubsyncResult.Ok -> {
                    if (_uiState.value.selectedSubtitleId == track.id && _uiState.value.item?.id == item.id) {
                        _uiState.update { cur ->
                            cur.copy(
                                subtitleCanWriteFile = res.data.canWrite,
                                subtitleHasBackup = res.data.hasBackup,
                            )
                        }
                    }
                }
                is SubsyncResult.Err -> {
                    // Keep optimistic local capability hint so user sees real error only if they invoke an action
                }
            }
        }
    }

    fun autoSyncActiveSubtitle() {
        val client = pcApiSubsyncClient
        val st = _uiState.value
        val item = st.item ?: return
        val track = st.selectedSubtitleTrack
        if (track == null) {
            showToast("Select a subtitle track first")
            return
        }
        if (client == null || !client.isConfigured) {
            _uiState.update { it.copy(subtitleSyncError = "Configure pc-api in Account to use Auto-Sync.") }
            showToast("Configure pc-api in Account first")
            return
        }
        if (!track.isExternal) {
            _uiState.update {
                it.copy(subtitleSyncError = "Auto-Sync requires an external subtitle (.srt/.vtt/.ass). Download one via Search Subtitles.")
            }
            return
        }
        if (st.subtitleAutoSyncBusy || st.subtitleSaveBusy || st.subtitleRestoreBusy) return

        subOffsetJob?.cancel()
        subAutoSyncJob?.cancel()
        _uiState.update {
            it.copy(
                subtitleAutoSyncBusy = true,
                subtitleSyncStatusMessage = null,
                subtitleSyncError = null,
            )
        }
        subAutoSyncJob = viewModelScope.launch {
            when (
                val res = client.autoSyncSubtitle(
                    itemId = item.id,
                    subtitleIndex = track.streamIndex,
                    mediaSourceId = item.mediaSourceId,
                )
            ) {
                is SubsyncResult.Ok -> {
                    val data = res.data
                    val offsetLabel = WebVttShifter.formatOffsetLabel(data.offsetMs)
                    val summary = "Synced $offsetLabel · Backup saved"
                    _uiState.update { cur ->
                        cur.copy(
                            subtitleAutoSyncBusy = false,
                            subtitleHasBackup = data.hasBackup,
                            subtitleSyncStatusMessage = summary,
                            subtitleSyncError = null,
                        )
                    }
                    showToast(summary)
                    reloadActiveSubtitleTrackInPlace(
                        preferredStreamIndex = data.subtitleIndex.takeIf { it >= 0 } ?: track.streamIndex,
                    )
                }
                is SubsyncResult.Err -> {
                    _uiState.update { cur ->
                        cur.copy(
                            subtitleAutoSyncBusy = false,
                            subtitleSyncError = res.message,
                        )
                    }
                    showToast("Auto-Sync failed")
                }
            }
        }
    }

    fun saveSubtitleOffsetToSrt() {
        val client = pcApiSubsyncClient
        val st = _uiState.value
        val item = st.item ?: return
        val track = st.selectedSubtitleTrack ?: return
        val offsetMs = st.subtitleOffsetMs
        if (offsetMs == 0L) return
        if (client == null || !client.isConfigured) {
            _uiState.update { it.copy(subtitleSyncError = "Configure pc-api in Account to Save to .srt.") }
            showToast("Configure pc-api in Account first")
            return
        }
        if (!track.isExternal) {
            _uiState.update { it.copy(subtitleSyncError = "Save to .srt requires an external subtitle file.") }
            return
        }
        if (st.subtitleAutoSyncBusy || st.subtitleSaveBusy || st.subtitleRestoreBusy) return

        subOffsetJob?.cancel()
        subSaveJob?.cancel()
        _uiState.update {
            it.copy(
                subtitleSaveBusy = true,
                subtitleSyncError = null,
            )
        }
        subSaveJob = viewModelScope.launch {
            when (
                val res = client.shiftSubtitleFile(
                    itemId = item.id,
                    subtitleIndex = track.streamIndex,
                    offsetMs = offsetMs,
                    mediaSourceId = item.mediaSourceId,
                )
            ) {
                is SubsyncResult.Ok -> {
                    val data = res.data
                    val summary = "Saved ${WebVttShifter.formatOffsetLabel(data.offsetMs)} to .srt"
                    _uiState.update { cur ->
                        cur.copy(
                            subtitleSaveBusy = false,
                            subtitleHasBackup = data.hasBackup,
                            subtitleSyncStatusMessage = summary,
                            subtitleSyncError = null,
                        )
                    }
                    showToast(summary)
                    reloadActiveSubtitleTrackInPlace(
                        preferredStreamIndex = data.subtitleIndex.takeIf { it >= 0 } ?: track.streamIndex,
                    )
                }
                is SubsyncResult.Err -> {
                    _uiState.update { cur ->
                        cur.copy(
                            subtitleSaveBusy = false,
                            subtitleSyncError = res.message,
                        )
                    }
                    showToast("Save to .srt failed")
                }
            }
        }
    }

    fun restoreSubtitleBackup() {
        val client = pcApiSubsyncClient
        val st = _uiState.value
        val item = st.item ?: return
        val track = st.selectedSubtitleTrack ?: return
        if (client == null || !client.isConfigured) {
            _uiState.update { it.copy(subtitleSyncError = "Configure pc-api in Account to Undo (.orig).") }
            return
        }
        if (st.subtitleAutoSyncBusy || st.subtitleSaveBusy || st.subtitleRestoreBusy) return

        subOffsetJob?.cancel()
        subRestoreJob?.cancel()
        _uiState.update {
            it.copy(
                subtitleRestoreBusy = true,
                subtitleSyncError = null,
            )
        }
        subRestoreJob = viewModelScope.launch {
            when (
                val res = client.restoreSubtitleFile(
                    itemId = item.id,
                    subtitleIndex = track.streamIndex,
                    mediaSourceId = item.mediaSourceId,
                )
            ) {
                is SubsyncResult.Ok -> {
                    val data = res.data
                    val summary = "Restored original subtitle (.orig)"
                    _uiState.update { cur ->
                        cur.copy(
                            subtitleRestoreBusy = false,
                            subtitleHasBackup = data.hasBackup,
                            subtitleSyncStatusMessage = summary,
                            subtitleSyncError = null,
                        )
                    }
                    showToast(summary)
                    reloadActiveSubtitleTrackInPlace(
                        preferredStreamIndex = data.subtitleIndex.takeIf { it >= 0 } ?: track.streamIndex,
                    )
                }
                is SubsyncResult.Err -> {
                    _uiState.update { cur ->
                        cur.copy(
                            subtitleRestoreBusy = false,
                            subtitleSyncError = res.message,
                        )
                    }
                    showToast("Restore failed")
                }
            }
        }
    }

    private suspend fun reloadActiveSubtitleTrackInPlace(preferredStreamIndex: Int) {
        val st = _uiState.value
        val currentItem = st.item ?: return
        val refreshed = fetchRefreshedMediaItem(currentItem) ?: currentItem
        val updatedTracks = buildSubtitleTracks(refreshed)
        val chosen = updatedTracks.firstOrNull { it.streamIndex == preferredStreamIndex }
            ?: updatedTracks.firstOrNull { it.id == st.selectedSubtitleId }
        rawVttCache.clear()
        parsedVttCuesCache.clear()
        val bust = System.currentTimeMillis()
        _uiState.update { cur ->
            cur.copy(
                item = refreshed,
                subtitleTracks = updatedTracks,
                selectedSubtitleId = chosen?.id ?: cur.selectedSubtitleId,
                subtitleOffsetMs = 0L,
                activeSubtitleCues = emptyList(),
                subtitleCacheBust = bust,
                shiftedSubtitleUri = null,
                shiftedSubtitleTrackId = null,
                applyingSubtitleOffset = false,
                streamVersion = cur.streamVersion + 1,
                startPositionMs = cur.currentPositionMs.coerceAtLeast(0L),
                autoPlayOnLoad = subtitleReloadAutoPlay(cur),
            )
        }
    }

    fun openRemoteSubtitleSearch(language: String = _uiState.value.remoteSubSearchLang) {
        _uiState.update {
            it.copy(
                activeDrawer = PlayerDrawer.SUBTITLE_SEARCH,
                controlsVisible = true,
                remoteSubSearchLang = language,
            )
        }
        searchRemoteSubtitles(language)
    }

    fun searchRemoteSubtitles(language: String) {
        val itemId = _uiState.value.item?.id ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    remoteSubSearchLang = language,
                    remoteSubSearching = true,
                    remoteSubError = null,
                )
            }
            when (val res = jellyfinApi.searchRemoteSubtitles(itemId, language)) {
                is JfResult.Ok -> {
                    _uiState.update {
                        it.copy(
                            remoteSubSearching = false,
                            remoteSubResults = res.data,
                            remoteSubError = if (res.data.isEmpty()) "No subtitles found for this language." else null,
                        )
                    }
                }
                is JfResult.Err -> {
                    _uiState.update {
                        it.copy(
                            remoteSubSearching = false,
                            remoteSubError = res.message,
                        )
                    }
                }
            }
        }
    }

    fun downloadAndApplyRemoteSubtitle(result: RemoteSubtitleResult) {
        val st = _uiState.value
        val item = st.item ?: return
        if (st.downloadingRemoteSubId != null) return
        val previousTracks = st.subtitleTracks
        val preferredLang = result.language.ifBlank { st.remoteSubSearchLang }

        viewModelScope.launch {
            _uiState.update { it.copy(downloadingRemoteSubId = result.id, remoteSubError = null) }
            when (val dl = jellyfinApi.downloadRemoteSubtitle(item.id, result.id)) {
                is JfResult.Err -> {
                    _uiState.update {
                        it.copy(downloadingRemoteSubId = null, remoteSubError = dl.message)
                    }
                    showToast("Subtitle download failed")
                }
                is JfResult.Ok -> {
                    showToast("Subtitle downloaded — loading…")
                    var refreshedItem: MediaItem? = null
                    var detectedTrack: PlayerSubtitleTrack? = null
                    val pollDelaysMs = longArrayOf(700L, 800L, 900L, 1_000L, 1_000L)

                    for (delayMs in pollDelaysMs) {
                        delay(delayMs)
                        val got = fetchRefreshedMediaItem(item)
                        if (got != null) {
                            refreshedItem = got
                            val updatedTracks = buildSubtitleTracks(got)
                            val added = detectNewlyAddedSubtitleTrack(
                                previousTracks = previousTracks,
                                updatedTracks = updatedTracks,
                                preferredLanguage = preferredLang,
                            )
                            if (added != null) {
                                detectedTrack = added
                                break
                            }
                        }
                    }

                    // If the user switched items while polling, abort cleanly
                    if (_uiState.value.item?.id != item.id) {
                        _uiState.update { it.copy(downloadingRemoteSubId = null) }
                        return@launch
                    }

                    val finalItem = refreshedItem ?: item
                    val finalTracks = buildSubtitleTracks(finalItem)
                    val chosen = detectedTrack ?: resolveDownloadedSubtitleTrack(
                        previousTracks = previousTracks,
                        updatedTracks = finalTracks,
                        preferredLanguage = preferredLang,
                    )

                    subOffsetJob?.cancel()
                    rawVttCache.clear()
                    parsedVttCuesCache.clear()

                    val shouldReloadPlayer = chosen != null || finalTracks != previousTracks
                    _uiState.update { cur ->
                        cur.copy(
                            item = finalItem,
                            subtitleTracks = finalTracks,
                            selectedSubtitleId = chosen?.id ?: cur.selectedSubtitleId,
                            subtitleOffsetMs = if (chosen != null) 0L else cur.subtitleOffsetMs,
                            activeSubtitleCues = if (chosen != null) emptyList() else cur.activeSubtitleCues,
                            subtitleCacheBust = if (shouldReloadPlayer) System.currentTimeMillis() else cur.subtitleCacheBust,
                            shiftedSubtitleUri = if (chosen != null) null else cur.shiftedSubtitleUri,
                            shiftedSubtitleTrackId = if (chosen != null) null else cur.shiftedSubtitleTrackId,
                            subtitleHasBackup = if (chosen != null) false else cur.subtitleHasBackup,
                            subtitleSyncStatusMessage = if (chosen != null) null else cur.subtitleSyncStatusMessage,
                            subtitleSyncError = if (chosen != null) null else cur.subtitleSyncError,
                            downloadingRemoteSubId = null,
                            activeDrawer = PlayerDrawer.NONE,
                            streamVersion = if (shouldReloadPlayer) cur.streamVersion + 1 else cur.streamVersion,
                            startPositionMs = cur.currentPositionMs.coerceAtLeast(0L),
                            autoPlayOnLoad = subtitleReloadAutoPlay(cur),
                        )
                    }

                    if (chosen != null) {
                        val normLang = normalizeSubtitleLanguage(chosen.language)
                            .ifBlank { normalizeSubtitleLanguage(preferredLang) }
                        persistPlayerPrefsUpdate { cur ->
                            cur.copy(
                                subtitlePreferenceMode = SubtitlePreferenceMode.ON,
                                preferredSubtitleLanguage = normLang.ifBlank { cur.preferredSubtitleLanguage },
                                preferredSubtitleForced = chosen.isForced,
                            )
                        }
                        sendProgressNow(eventName = "timeupdate", isPaused = !_uiState.value.isPlaying)
                        showToast("Subtitle downloaded & enabled")
                    } else {
                        showToast("Subtitle downloaded — check Audio & Subtitles")
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ Segments, Drawers & Episodes

    fun dismissSegment(startMs: Long) {
        _uiState.update { it.copy(dismissedSegmentStarts = it.dismissedSegmentStarts + startMs) }
    }

    fun setControlsVisible(visible: Boolean) {
        _uiState.update { it.copy(controlsVisible = visible) }
    }

    fun openDrawer(drawer: PlayerDrawer) {
        _uiState.update { it.copy(activeDrawer = drawer, controlsVisible = true) }
        if (drawer == PlayerDrawer.AUDIO_SUBTITLES) {
            refreshSubtitleTracksInBackground()
        }
        if (drawer == PlayerDrawer.SUBTITLE_STYLE) {
            probeActiveSubtitleSyncStatus()
        }
    }

    fun closeDrawer() {
        _uiState.update { it.copy(activeDrawer = PlayerDrawer.NONE) }
    }

    fun dismissNextEpisode() {
        nextEpCountdownJob?.cancel()
        _uiState.update { it.copy(nextEpisodeDismissed = true, nextEpisodeCountdownSec = null) }
    }

    fun playNextEpisodeNow() {
        val next = _uiState.value.nextEpisode ?: return
        nextEpCountdownJob?.cancel()
        if (syncPlayManager.state.value.joined) {
            syncPlayManager.queueItemInGroup(next.id, 0L)
        } else {
            loadItem(next.id, overrideStartMs = 0L, autoPlayOnLoad = true)
        }
    }

    fun playPreviousEpisodeNow() {
        val prev = _uiState.value.previousEpisode ?: return
        nextEpCountdownJob?.cancel()
        if (syncPlayManager.state.value.joined) {
            syncPlayManager.queueItemInGroup(prev.id, 0L)
        } else {
            loadItem(prev.id, overrideStartMs = 0L, autoPlayOnLoad = true)
        }
    }

    // ------------------------------------------------------------------ Playback Progress & Reporting

    fun onUserSeek(positionMs: Long) {
        val safe = positionMs.coerceAtLeast(0L)
        hasStartedOrSeeked = true
        pendingInitialSeekMs = 0L
        _uiState.update { it.copy(currentPositionMs = safe) }
        sendProgressNow(eventName = "timeupdate", isPaused = !_uiState.value.isPlaying)
    }

    fun onPlayerError(message: String) {
        val st = _uiState.value
        if (!st.isHls && !hlsFallbackAttempted) {
            switchToHlsFallback("Direct Play unsupported — switching to HLS…")
            return
        }
        _uiState.update {
            it.copy(
                isBuffering = false,
                error = message.ifBlank { "Playback error occurred." },
            )
        }
    }

    fun onDirectPlayAudioUnsupported() {
        val st = _uiState.value
        if (!st.isHls && !hlsFallbackAttempted) {
            switchToHlsFallback("Audio codec unsupported — switching to HLS…")
        }
    }

    fun onPlaybackProgress(
        positionMs: Long,
        bufferedMs: Long,
        durationMs: Long,
        isPlaying: Boolean,
        isBuffering: Boolean,
        isEnded: Boolean,
    ) {
        val prev = _uiState.value
        val safeDur = if (durationMs > 0L) durationMs else prev.durationMs
        val rawPos = positionMs.coerceAtLeast(0L)

        // Guard against 0:00 overwrite before initial resume seek settles
        val waitingForInitialSeek = pendingInitialSeekMs > 0L && !hasStartedOrSeeked
        val effectivePos = if (waitingForInitialSeek && rawPos < 1_000L && !isEnded) {
            prev.currentPositionMs.coerceAtLeast(pendingInitialSeekMs)
        } else {
            if (isPlaying && (pendingInitialSeekMs <= 0L || rawPos >= 1_000L)) {
                hasStartedOrSeeked = true
                pendingInitialSeekMs = 0L
            }
            rawPos
        }

        _uiState.update { cur ->
            cur.copy(
                currentPositionMs = effectivePos,
                bufferedPositionMs = bufferedMs.coerceAtLeast(effectivePos),
                durationMs = safeDur,
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                isEnded = isEnded,
            )
        }

        val updated = _uiState.value
        if (isPlaying && !isEnded &&
            updated.playSessionId.isNotBlank() &&
            stopReportedForSessionId == updated.playSessionId
        ) {
            stopReportedForSessionId = ""
            startedReported = false
        }

        val justReportedStart = if (!startedReported && isPlaying && canPersistPosition(updated)) {
            startedReported = true
            sendStartNow(updated)
            true
        } else {
            false
        }

        if (prev.isPlaying && !isPlaying && !isEnded && canPersistPosition(updated)) {
            sendProgressNow(eventName = "pause", isPaused = true)
        } else if (!justReportedStart && !prev.isPlaying && isPlaying && startedReported && canPersistPosition(updated)) {
            sendProgressNow(eventName = "unpause", isPaused = false)
        }

        if (isEnded && !prev.isEnded) {
            hasStartedOrSeeked = true
            reportStopSync(explicitPositionMs = safeDur.takeIf { it > 0L } ?: effectivePos)
            if (updated.nextEpisode != null && !updated.nextEpisodeDismissed) {
                startNextEpisodeCountdown()
            }
        }
    }

    private fun startNextEpisodeCountdown() {
        nextEpCountdownJob?.cancel()
        nextEpCountdownJob = viewModelScope.launch {
            for (sec in 10 downTo 1) {
                _uiState.update { it.copy(nextEpisodeCountdownSec = sec) }
                delay(1_000L)
                if (_uiState.value.nextEpisodeDismissed) return@launch
            }
            playNextEpisodeNow()
        }
    }

    private fun startPeriodicProgressReporting() {
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            while (true) {
                delay(PROGRESS_TICK_MS)
                val st = _uiState.value
                val now = nowMonoMs()
                val elapsed = if (lastProgressReportMonoMs > 0L) {
                    (now - lastProgressReportMonoMs).coerceAtLeast(0L)
                } else {
                    Long.MAX_VALUE
                }
                when (
                    resolvePeriodicProgressAction(
                        loading = st.loading,
                        hasItem = st.item != null,
                        hasError = !st.error.isNullOrBlank(),
                        playSessionId = st.playSessionId,
                        stopReportedForSessionId = stopReportedForSessionId,
                        isEnded = st.isEnded,
                        isPlaying = st.isPlaying,
                        canPersistPosition = canPersistPosition(st),
                        startedReported = startedReported,
                        elapsedSinceLastReportMs = elapsed,
                    )
                ) {
                    PeriodicProgressAction.REPORT_PLAYING -> {
                        sendProgressNow(eventName = "timeupdate", isPaused = false)
                    }
                    PeriodicProgressAction.REPORT_PAUSED_HEARTBEAT -> {
                        sendProgressNow(eventName = "timeupdate", isPaused = true)
                    }
                    PeriodicProgressAction.NONE -> Unit
                }
            }
        }
    }

    private fun reReportPlaybackStateOnReconnect() {
        val st = _uiState.value
        val item = st.item ?: return
        if (!canReportActivePlaybackSession(
                loading = st.loading,
                hasItem = true,
                hasError = !st.error.isNullOrBlank(),
                playSessionId = st.playSessionId,
                stopReportedForSessionId = stopReportedForSessionId,
                isEnded = st.isEnded,
                canPersistPosition = canPersistPosition(st),
                startedReported = startedReported,
            )
        ) {
            return
        }
        val isPaused = !st.isPlaying
        val startReq = buildPlaybackStartRequest(st, item, isPaused = isPaused)
        val progressReq = buildPlaybackProgressRequest(st, item, eventName = "timeupdate", isPaused = isPaused)
        lastProgressReportMonoMs = nowMonoMs()
        reportingScope.launch {
            withContext(NonCancellable) {
                runCatching { jellyfinApi.reportPlaybackStart(startReq) }
                runCatching { jellyfinApi.reportPlaybackProgress(progressReq) }
            }
        }
    }

    private fun canPersistPosition(st: PlayerUiState): Boolean {
        if (st.item == null || st.playSessionId.isBlank()) return false
        if (pendingInitialSeekMs > 0L && !hasStartedOrSeeked) return false
        if (st.currentPositionMs <= 0L && !hasStartedOrSeeked && !st.isEnded) return false
        return true
    }

    private fun buildPlaybackStartRequest(
        st: PlayerUiState,
        item: MediaItem,
        isPaused: Boolean = !st.isPlaying,
    ): JfPlaybackStartRequest = JfPlaybackStartRequest(
        itemId = item.id,
        mediaSourceId = item.mediaSourceId,
        playSessionId = st.playSessionId,
        positionTicks = Formatters.msToTicks(st.currentPositionMs),
        isPaused = isPaused,
        isMuted = volumeDebouncer.lastIsMuted,
        volumeLevel = volumeDebouncer.lastVolumeLevel,
        playbackRate = st.playbackRate.toDouble(),
        playMethod = if (st.isHls) "Transcode" else "DirectPlay",
        audioStreamIndex = st.selectedAudioIndex,
        subtitleStreamIndex = st.subtitleTracks.firstOrNull { it.id == st.selectedSubtitleId }?.streamIndex,
    )

    private fun buildPlaybackProgressRequest(
        st: PlayerUiState,
        item: MediaItem,
        eventName: String,
        isPaused: Boolean,
        isMuted: Boolean = volumeDebouncer.lastIsMuted,
        volumeLevel: Int? = volumeDebouncer.lastVolumeLevel,
    ): JfPlaybackProgressRequest = JfPlaybackProgressRequest(
        itemId = item.id,
        mediaSourceId = item.mediaSourceId,
        playSessionId = st.playSessionId,
        positionTicks = Formatters.msToTicks(st.currentPositionMs),
        isPaused = isPaused,
        isMuted = isMuted,
        volumeLevel = volumeLevel,
        playbackRate = st.playbackRate.toDouble(),
        playMethod = if (st.isHls) "Transcode" else "DirectPlay",
        eventName = eventName,
        audioStreamIndex = st.selectedAudioIndex,
        subtitleStreamIndex = st.subtitleTracks.firstOrNull { it.id == st.selectedSubtitleId }?.streamIndex,
    )

    private fun sendStartNow(st: PlayerUiState) {
        val item = st.item ?: return
        val req = buildPlaybackStartRequest(st, item)
        lastProgressReportMonoMs = nowMonoMs()
        reportingScope.launch {
            withContext(NonCancellable) {
                runCatching { jellyfinApi.reportPlaybackStart(req) }
            }
        }
    }

    private fun sendProgressNow(eventName: String, isPaused: Boolean) {
        val st = _uiState.value
        val item = st.item ?: return
        if (!canPersistPosition(st)) return
        val req = buildPlaybackProgressRequest(st, item, eventName = eventName, isPaused = isPaused)
        lastProgressReportMonoMs = nowMonoMs()
        reportingScope.launch {
            withContext(NonCancellable) {
                runCatching { jellyfinApi.reportPlaybackProgress(req) }
            }
        }
    }

    private fun sendVolumeChangeNow(audio: DeviceAudioState) {
        val st = _uiState.value
        val item = st.item ?: return
        if (!canReportVolumeChange(
                loading = st.loading,
                hasItem = true,
                playSessionId = st.playSessionId,
                stopReportedForSessionId = stopReportedForSessionId,
                isEnded = st.isEnded,
            )
        ) {
            return
        }
        val req = buildPlaybackProgressRequest(
            st = st,
            item = item,
            eventName = "VolumeChange",
            isPaused = !st.isPlaying,
            isMuted = audio.isMuted,
            volumeLevel = audio.volumeLevel,
        )
        lastProgressReportMonoMs = nowMonoMs()
        reportingScope.launch {
            withContext(NonCancellable) {
                runCatching { jellyfinApi.reportPlaybackProgress(req) }
            }
        }
    }

    fun reportStopSync(explicitPositionMs: Long? = null) {
        val st = _uiState.value
        val item = st.item ?: return
        if (st.playSessionId.isBlank() || stopReportedForSessionId == st.playSessionId) return
        if (!startedReported && !hasStartedOrSeeked && explicitPositionMs == null) return
        stopReportedForSessionId = st.playSessionId
        volumeDebouncer.cancelPending()
        val posMs = (explicitPositionMs ?: st.currentPositionMs).coerceAtLeast(0L)
        val stopReq = JfPlaybackStopRequest(
            itemId = item.id,
            mediaSourceId = item.mediaSourceId,
            playSessionId = st.playSessionId,
            positionTicks = Formatters.msToTicks(posMs),
        )
        val wasHls = st.isHls
        val sessionId = st.playSessionId
        reportingScope.launch {
            withContext(NonCancellable) {
                runCatching { jellyfinApi.reportPlaybackStopped(stopReq) }
                if (wasHls) {
                    runCatching { jellyfinApi.stopActiveEncodings(sessionId) }
                }
            }
        }
    }

    fun showToast(message: String) {
        toastJob?.cancel()
        _uiState.update { it.copy(toastMessage = message) }
        toastJob = viewModelScope.launch {
            delay(2_600L)
            _uiState.update { it.copy(toastMessage = null) }
        }
    }

    override fun onCleared() {
        subOffsetJob?.cancel()
        subStatusProbeJob?.cancel()
        subAutoSyncJob?.cancel()
        subSaveJob?.cancel()
        subRestoreJob?.cancel()
        volumeDebouncer.cancelPending()
        reportStopSync()
        syncPlayManager.setPlayerActive(false)
        super.onCleared()
    }
}
