package com.neekhar.jellyfinprojectortv.ui.player

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neekhar.jellyfinprojectortv.core.storage.AudioBoostMode
import com.neekhar.jellyfinprojectortv.core.storage.PlayerPreferences
import com.neekhar.jellyfinprojectortv.core.storage.SessionStore
import com.neekhar.jellyfinprojectortv.core.storage.SubtitleBgStyle
import com.neekhar.jellyfinprojectortv.core.storage.SubtitleEdgeStyle
import com.neekhar.jellyfinprojectortv.core.storage.SubtitlePreferenceMode
import com.neekhar.jellyfinprojectortv.core.storage.SubtitleTextColor
import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfPlaybackProgressRequest
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfPlaybackStartRequest
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfPlaybackStopRequest
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfResult
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaChapter
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaSegment
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaSegmentType
import com.neekhar.jellyfinprojectortv.data.jellyfin.PlaybackStateSyncEvent
import com.neekhar.jellyfinprojectortv.data.jellyfin.PlaybackStateSyncPhase
import com.neekhar.jellyfinprojectortv.data.jellyfin.QualityPreset
import com.neekhar.jellyfinprojectortv.data.jellyfin.RemoteSubtitleResult
import com.neekhar.jellyfinprojectortv.data.jellyfin.SubtitleReleaseMatcher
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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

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
    DISMISS_NEXT_EPISODE,
    EXIT_PLAYER,
}

/**
 * Deterministic 1-click Back resolution for the player:
 * - Sub-drawers (Timing & Style / Search Subtitles) return to Audio & Subtitles in 1 click.
 * - Any top-level drawer/overlay closes in 1 click.
 * - Pending scrub cancels in 1 click.
 * - Visible HUD while actively playing hides in 1 click (next click exits).
 * - Visible Next Episode prompt while HUD is hidden dismisses in 1 click (cancelling countdown
 *   and exiting if playback already ended, or returning to credits if still playing).
 * - Hidden HUD (even if Skip Intro is shown), paused, loading, or error exits in 1 click.
 */
internal fun resolvePlayerBackAction(
    activeDrawer: PlayerDrawer,
    hasPendingSeek: Boolean,
    controlsVisible: Boolean,
    isPlaying: Boolean,
    hasError: Boolean,
    showNextEpisodePrompt: Boolean = false,
): PlayerBackAction = when {
    activeDrawer == PlayerDrawer.SUBTITLE_SEARCH ||
        activeDrawer == PlayerDrawer.SUBTITLE_STYLE -> PlayerBackAction.RETURN_TO_AUDIO_SUBTITLES
    activeDrawer != PlayerDrawer.NONE -> PlayerBackAction.CLOSE_DRAWER
    hasPendingSeek -> PlayerBackAction.CANCEL_PENDING_SEEK
    controlsVisible && isPlaying && !hasError -> PlayerBackAction.HIDE_CONTROLS
    !controlsVisible && showNextEpisodePrompt && !hasError -> PlayerBackAction.DISMISS_NEXT_EPISODE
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
    RATIO_16_9("16:9"),
    ;

    fun next(): AspectMode = when (this) {
        FIT -> FILL
        FILL -> ZOOM
        ZOOM -> RATIO_16_9
        RATIO_16_9 -> FIT
    }
}

enum class SleepTimerPreset(val label: String, val durationMs: Long?) {
    OFF("Off", null),
    MIN_15("15 min", 15 * 60_000L),
    MIN_30("30 min", 30 * 60_000L),
    MIN_60("60 min", 60 * 60_000L),
    END_OF_EPISODE("End of video", null),
}

data class SubtitleDialogueCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

data class PlayerStatsSnapshot(
    val videoCodec: String? = null,
    val videoDecoder: String? = null,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val videoFps: Float = 0f,
    val videoBitrateBps: Long = 0L,
    val hdrLabel: String? = null,
    val audioCodec: String? = null,
    val audioDecoder: String? = null,
    val audioChannels: Int = 0,
    val audioSampleRateHz: Int = 0,
    val audioBitrateBps: Long = 0L,
    val droppedFrames: Long = 0L,
    val bufferedAheadMs: Long = 0L,
)

internal const val MAX_TRANSIENT_NETWORK_RETRIES: Int = 2
internal const val USERDATA_COMPLETE_FRACTION: Double = 0.90
internal const val USERDATA_PROGRESS_THROTTLE_MS: Long = 15_000L
internal const val USERDATA_POSITION_JUMP_MS: Long = 5_000L
internal const val CHAPTER_RESTART_THRESHOLD_MS: Long = 3_000L

// Media3 PlaybackException error codes (kept as integer constants so JVM tests need no Media3 runtime)
internal const val MEDIA3_ERR_TIMEOUT: Int = 1003
internal const val MEDIA3_ERR_IO_UNSPECIFIED: Int = 2000
internal const val MEDIA3_ERR_IO_NETWORK_CONNECTION_FAILED: Int = 2001
internal const val MEDIA3_ERR_IO_NETWORK_CONNECTION_TIMEOUT: Int = 2002
internal const val MEDIA3_ERR_IO_BAD_HTTP_STATUS: Int = 2004
internal const val MEDIA3_ERR_IO_READ_POSITION_OUT_OF_RANGE: Int = 2008

internal fun isTransientPlaybackNetworkError(
    errorCode: Int,
    httpStatusCode: Int? = null,
): Boolean = when (errorCode) {
    MEDIA3_ERR_TIMEOUT,
    MEDIA3_ERR_IO_UNSPECIFIED,
    MEDIA3_ERR_IO_NETWORK_CONNECTION_FAILED,
    MEDIA3_ERR_IO_NETWORK_CONNECTION_TIMEOUT,
    MEDIA3_ERR_IO_READ_POSITION_OUT_OF_RANGE,
    -> true
    MEDIA3_ERR_IO_BAD_HTTP_STATUS -> httpStatusCode in setOf(408, 429, 500, 502, 503, 504)
    else -> false
}

internal fun transientRetryDelayMs(attempt: Int): Long = when (attempt) {
    1 -> 1_200L
    2 -> 2_500L
    else -> 3_000L
}

internal fun isPlaybackConsideredComplete(positionMs: Long, durationMs: Long): Boolean {
    if (durationMs <= 0L || positionMs <= 0L) return false
    return (positionMs.toDouble() / durationMs.toDouble()) >= USERDATA_COMPLETE_FRACTION
}

internal fun shouldWriteUserDataProgress(
    nowMonoMs: Long,
    lastWriteMonoMs: Long,
    positionMs: Long,
    lastWrittenPosMs: Long,
    isPaused: Boolean,
): Boolean {
    if (isPaused || lastWriteMonoMs <= 0L) return true
    if ((nowMonoMs - lastWriteMonoMs) >= USERDATA_PROGRESS_THROTTLE_MS) return true
    if (abs(positionMs - lastWrittenPosMs) >= USERDATA_POSITION_JUMP_MS) return true
    return false
}

internal fun resolveSubtitleStreamIndexForSessionReport(
    tracks: List<PlayerSubtitleTrack>,
    selectedSubtitleId: String?,
): Int {
    if (selectedSubtitleId == null) return -1
    return tracks.firstOrNull { it.id == selectedSubtitleId }?.streamIndex ?: -1
}

internal fun computeHeardItNowOffsetMs(currentPlaybackMs: Long, cueStartMs: Long): Long =
    (currentPlaybackMs - cueStartMs).coerceIn(
        WebVttShifter.SUBTITLE_OFFSET_MIN_MS,
        WebVttShifter.SUBTITLE_OFFSET_MAX_MS,
    )

internal fun selectNearbyLocalDialogueCues(
    cues: List<WebVttCue>,
    positionMs: Long,
    subtitleOffsetMs: Long = 0L,
    windowMs: Long = 20_000L,
    maxCount: Int = 7,
): List<SubtitleDialogueCue> {
    if (cues.isEmpty() || maxCount <= 0) return emptyList()
    val safePos = positionMs.coerceAtLeast(0L)
    val shiftedCenter = (safePos - subtitleOffsetMs).coerceAtLeast(0L)
    val safeWindow = windowMs.coerceAtLeast(5_000L)

    val candidates = cues.mapNotNull { cue ->
        val clean = cue.text
            .replace("\r\n", " ")
            .replace('\n', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.isEmpty()) return@mapNotNull null
        val distPos = abs(cue.startMs - safePos)
        val distShifted = abs(cue.startMs - shiftedCenter)
        val minDist = minOf(distPos, distShifted)
        if (minDist <= safeWindow) {
            minDist to SubtitleDialogueCue(startMs = cue.startMs, endMs = cue.endMs, text = clean)
        } else {
            null
        }
    }

    return candidates
        .sortedBy { it.first }
        .take(maxCount)
        .map { it.second }
        .sortedBy { it.startMs }
}

internal fun resolveNextChapterTargetMs(
    chapters: List<MediaChapter>,
    positionMs: Long,
): Long? {
    if (chapters.size < 2) return null
    val safePos = positionMs.coerceAtLeast(0L)
    return chapters.firstOrNull { it.startMs > safePos + 500L }?.startMs
}

internal fun resolvePreviousChapterTargetMs(
    chapters: List<MediaChapter>,
    positionMs: Long,
    restartThresholdMs: Long = CHAPTER_RESTART_THRESHOLD_MS,
): Long? {
    if (chapters.size < 2) return null
    val safePos = positionMs.coerceAtLeast(0L)
    val activeIdx = chapters.indexOfLast { it.startMs <= safePos + 500L }
    if (activeIdx < 0) return null
    val activeStart = chapters[activeIdx].startMs
    return when {
        safePos - activeStart > restartThresholdMs -> activeStart
        activeIdx > 0 -> chapters[activeIdx - 1].startMs
        else -> null
    }
}

internal fun shouldShowNextEpisodeOverlay(
    hasNextEpisode: Boolean,
    dismissed: Boolean,
    isEnded: Boolean,
    currentPositionMs: Long,
    durationMs: Long,
    segments: List<MediaSegment>,
    sleepTimerPreset: SleepTimerPreset,
): Boolean {
    if (!hasNextEpisode || dismissed || sleepTimerPreset == SleepTimerPreset.END_OF_EPISODE) return false
    if (isEnded) return true
    val inOutro = segments.any { seg ->
        seg.type == MediaSegmentType.OUTRO &&
            currentPositionMs >= seg.startMs &&
            currentPositionMs < seg.endMs
    }
    if (inOutro) return true
    return durationMs > 60_000L && currentPositionMs > 0L && (durationMs - currentPositionMs) <= 20_000L
}

/**
 * Returns true when advancing to the next episode should explicitly mark the outgoing episode as
 * played on Jellyfin (even if 2-4 minutes of credits remain below Jellyfin's default 90% threshold):
 * - Always true when triggered from the end-of-episode / credits "Next Episode" prompt or auto-next.
 * - Also true if playback already ended, reached >= 90%, is inside an OUTRO segment, or is within
 *   the final 20 seconds of the episode.
 * - False when the user manually jumps to the next episode mid-way through playback.
 */
internal fun shouldMarkCurrentPlayedOnNextEpisode(
    fromEndOfEpisodePrompt: Boolean,
    isEnded: Boolean,
    currentPositionMs: Long,
    durationMs: Long,
    segments: List<MediaSegment>,
): Boolean {
    if (fromEndOfEpisodePrompt || isEnded) return true
    if (isPlaybackConsideredComplete(currentPositionMs, durationMs)) return true
    val inOutro = segments.any { seg ->
        seg.type == MediaSegmentType.OUTRO &&
            currentPositionMs >= seg.startMs &&
            currentPositionMs < seg.endMs
    }
    if (inOutro) return true
    return durationMs > 60_000L && currentPositionMs > 0L && (durationMs - currentPositionMs) <= 20_000L
}

/**
 * Returns true when skipping a media segment (specifically OUTRO / Credits) jumps to the end of
 * the episode so playback should immediately be marked played.
 */
internal fun doesSegmentSkipFinishPlayback(
    segment: MediaSegment,
    durationMs: Long,
): Boolean {
    if (segment.type != MediaSegmentType.OUTRO) return false
    if (durationMs <= 0L) return false
    return segment.endMs >= (durationMs - 3_000L)
}

internal fun formatNextEpisodeButtonLabel(countdownSec: Int?): String =
    if (countdownSec != null) "Next Episode (${countdownSec}s)" else "Next Episode"

data class PlayerAutoExitEvent(
    val itemId: String,
    val seriesId: String? = null,
    val completed: Boolean = true,
)

/**
 * Returns true when reaching STATE_ENDED should automatically close the player back to Details
 * (movies, last episode of a series, dismissed Up Next, or End-of-Video sleep timer).
 */
internal fun shouldAutoCloseOnPlaybackEnded(
    hasNextEpisode: Boolean,
    nextEpisodeDismissed: Boolean,
    sleepTimerPreset: SleepTimerPreset,
): Boolean = !hasNextEpisode || nextEpisodeDismissed || sleepTimerPreset == SleepTimerPreset.END_OF_EPISODE

internal data class StopReportResolution(
    val stopPositionTicks: Long,
    val isComplete: Boolean,
    val userDataPositionTicks: Long,
)

/**
 * Computes exact Jellyfin `/Sessions/Playing/Stopped` ticks and `UserData` watched/resume state.
 * - On natural completion (`completed == true`): reports full `itemRuntimeTicks` (falling back to
 *   player duration/position) and marks played with 0 resume ticks.
 * - On manual exit (`completed == false`): reports exact current position ticks and marks played
 *   only when playback reached the 90% completion threshold.
 */
internal fun resolveStopReportTicks(
    positionMs: Long,
    itemRuntimeTicks: Long?,
    durationMs: Long,
    completed: Boolean,
): StopReportResolution {
    val safePosMs = positionMs.coerceAtLeast(0L)
    if (completed) {
        val fullTicks = itemRuntimeTicks?.takeIf { it > 0L }
            ?: Formatters.msToTicks(durationMs.takeIf { it > 0L } ?: safePosMs)
        return StopReportResolution(
            stopPositionTicks = fullTicks,
            isComplete = true,
            userDataPositionTicks = 0L,
        )
    }
    val effectiveDurMs = durationMs.takeIf { it > 0L } ?: Formatters.ticksToMs(itemRuntimeTicks)
    val stopTicks = Formatters.msToTicks(safePosMs)
    val complete = isPlaybackConsideredComplete(safePosMs, effectiveDurMs)
    return StopReportResolution(
        stopPositionTicks = stopTicks,
        isComplete = complete,
        userDataPositionTicks = if (complete) 0L else stopTicks,
    )
}

internal fun formatSleepTimerRemainingShort(remainingMs: Long): String {
    val totalSec = (remainingMs.coerceAtLeast(0L) + 999L) / 1_000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return if (mins > 0L) "${mins}m" else "${secs}s"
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

internal data class DownloadedSubtitleResolution(
    val track: PlayerSubtitleTrack?,
    val isNewlyDetected: Boolean,
)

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
 * Resolves a downloaded remote subtitle while distinguishing a freshly detected stream from a
 * fallback to a pre-existing external track so the UI never misreports a fallback as newly enabled.
 */
internal fun resolveDownloadedSubtitleResult(
    previousTracks: List<PlayerSubtitleTrack>,
    updatedTracks: List<PlayerSubtitleTrack>,
    preferredLanguage: String? = null,
): DownloadedSubtitleResolution {
    detectNewlyAddedSubtitleTrack(previousTracks, updatedTracks, preferredLanguage)?.let {
        return DownloadedSubtitleResolution(track = it, isNewlyDetected = true)
    }
    val fallback = resolveDownloadedSubtitleTrack(previousTracks, updatedTracks, preferredLanguage)
    return DownloadedSubtitleResolution(track = fallback, isNewlyDetected = false)
}

/**
 * Determines whether the selected subtitle track should be rendered by the decoupled in-memory
 * [WebVttShifter] `SubtitleView` cue pipeline instead of ExoPlayer's internal text renderer:
 * - All external text subtitles (eliminates MediaItem reloads & Media3 SubtitleExtractor rewind drops)
 * - All text subtitles in HLS mode (allows switching to any embedded or external text track)
 * - Any text subtitle with a non-zero live timing offset or forced in-memory reload
 *
 * Direct Play embedded MKV text & bitmap tracks with 0ms offset decode natively via MatroskaExtractor.
 */
internal fun shouldUseInMemorySubtitleOverlay(
    track: PlayerSubtitleTrack?,
    isHls: Boolean,
    subtitleOffsetMs: Long,
    forceInMemoryOverlay: Boolean = false,
): Boolean {
    if (track == null || track.isBitmapSubtitle || !track.isTextSubtitle || track.deliveryUri.isBlank()) {
        return false
    }
    return track.isExternal || isHls || subtitleOffsetMs != 0L || forceInMemoryOverlay
}

internal data class EmbeddedSubtitleCandidate(
    val isBitmap: Boolean,
    val language: String,
    val label: String,
    val isForced: Boolean,
)

/**
 * Matches an embedded [PlayerSubtitleTrack] to its ExoPlayer container track index using
 * container ordinal + bitmap/text type + normalized language + forced flag + label.
 * Returns -1 if no matching container track is available yet (callers must keep TRACK_TYPE_TEXT
 * disabled rather than leaving it un-overridden).
 */
internal fun matchEmbeddedSubtitleTrackIndex(
    targetSub: PlayerSubtitleTrack,
    subtitleTracks: List<PlayerSubtitleTrack>,
    containerTracks: List<EmbeddedSubtitleCandidate>,
): Int {
    if (containerTracks.isEmpty() || targetSub.isExternal) return -1
    val embeddedTracks = subtitleTracks.filter { !it.isExternal }
    val embeddedOrdinal = embeddedTracks.indexOfFirst { it.id == targetSub.id }
    val targetLang = normalizeSubtitleLanguage(targetSub.language)

    fun langCompatible(c: EmbeddedSubtitleCandidate): Boolean {
        if (targetLang.isEmpty()) return true
        val cLang = normalizeSubtitleLanguage(c.language)
        return cLang.isEmpty() || cLang == targetLang
    }

    fun langExact(c: EmbeddedSubtitleCandidate): Boolean =
        targetLang.isNotEmpty() && subtitleLanguagesMatch(c.language, targetSub.language)

    // Pass 1: exact MKV container ordinal with matching type, compatible language, and forced flag
    if (embeddedOrdinal in containerTracks.indices) {
        val cand = containerTracks[embeddedOrdinal]
        if (cand.isBitmap == targetSub.isBitmapSubtitle &&
            langCompatible(cand) &&
            cand.isForced == targetSub.isForced
        ) {
            return embeddedOrdinal
        }
    }

    // Pass 2: same-type ordinal (handles containers where an unsupported codec track was skipped)
    val sameTypeTracks = embeddedTracks.filter { it.isBitmapSubtitle == targetSub.isBitmapSubtitle }
    val sameTypeOrdinal = sameTypeTracks.indexOfFirst { it.id == targetSub.id }
    val sameTypeIndices = containerTracks.indices.filter { containerTracks[it].isBitmap == targetSub.isBitmapSubtitle }
    if (sameTypeIndices.isEmpty()) return -1

    if (sameTypeOrdinal in sameTypeIndices.indices) {
        val idx = sameTypeIndices[sameTypeOrdinal]
        val cand = containerTracks[idx]
        if (langCompatible(cand) && cand.isForced == targetSub.isForced) {
            return idx
        }
    }

    val targetLabelClean = targetSub.label.trim()
    fun closestToOrdinal(indices: List<Int>): Int? {
        if (indices.isEmpty()) return null
        val ref = if (embeddedOrdinal >= 0) embeddedOrdinal else 0
        return indices.minByOrNull { kotlin.math.abs(it - ref) }
    }

    // Pass 3: exact language + forced + label
    if (targetLabelClean.isNotEmpty()) {
        val exactAll = sameTypeIndices.filter { i ->
            val c = containerTracks[i]
            langExact(c) && c.isForced == targetSub.isForced &&
                c.label.trim().equals(targetLabelClean, ignoreCase = true)
        }
        closestToOrdinal(exactAll)?.let { return it }
    }

    // Pass 4: exact language + forced flag
    val langForced = sameTypeIndices.filter { i ->
        val c = containerTracks[i]
        langExact(c) && c.isForced == targetSub.isForced
    }
    closestToOrdinal(langForced)?.let { return it }

    // Pass 5: exact language
    val langOnly = sameTypeIndices.filter { i -> langExact(containerTracks[i]) }
    closestToOrdinal(langOnly)?.let { return it }

    // Pass 6: same-type ordinal fallback (e.g. untagged container tracks)
    if (embeddedOrdinal in containerTracks.indices &&
        containerTracks[embeddedOrdinal].isBitmap == targetSub.isBitmapSubtitle
    ) {
        return embeddedOrdinal
    }
    if (sameTypeOrdinal in sameTypeIndices.indices) {
        return sameTypeIndices[sameTypeOrdinal]
    }
    return -1
}

/**
 * Text subtitle tracks attached to ExoPlayer's MediaItem as HTTP VTT sidecars.
 * Always empty: embedded MKV tracks decode natively via MatroskaExtractor in Direct Play
 * (avoiding concurrent Jellyfin ffmpeg extractions and preserving ASS styling), while all
 * external text tracks, HLS text tracks, and offset/reloaded tracks render via the decoupled
 * in-memory [WebVttShifter] cue overlay with zero ExoPlayer reloads.
 */
internal fun selectSidecarSubtitleTracks(
    subtitleTracks: List<PlayerSubtitleTrack>,
    isHls: Boolean,
    selectedSubtitleId: String?,
): List<PlayerSubtitleTrack> = emptyList()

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
 * Subtitle selection never requires re-preparing ExoPlayer's MediaItem: embedded tracks switch
 * natively via TrackSelectionParameters in Direct Play, and external/HLS/offset text tracks
 * render via the decoupled in-memory [WebVttShifter] cue overlay (so SyncPlay never buffers).
 */
internal fun subtitleSelectionNeedsPlayerReload(
    track: PlayerSubtitleTrack?,
    attachedSidecars: Map<String, PlayerSubtitleTrack>?,
): Boolean = false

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
    val cuesRefreshRequired: Boolean = false,
)

/**
 * Decides how to apply a background PlaybackInfo refresh (Subtitles drawer opened).
 * Returns null when no new subtitle tracks appeared, so the UI state is left untouched.
 * Keeps the current selection pointed at the same subtitle file even if Jellyfin re-indexed it,
 * and signals [cuesRefreshRequired] when in-memory cues should be refreshed without reloading ExoPlayer.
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
    val cuesRefresh = newSelected != null &&
        newSelected.isTextSubtitle &&
        (prevSelected == null || newSelected.id != prevSelected.id || !subtitleTrackIdentityMatches(newSelected, prevSelected))
    return SubtitleTrackRefreshPlan(
        tracks = updatedTracks,
        selectedSubtitleId = newSelectedId,
        reloadRequired = false,
        cuesRefreshRequired = cuesRefresh,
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
    val qualityPreset: QualityPreset = QualityPreset.ORIGINAL,
    val networkRetryAttempt: Int = 0,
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
    val sleepTimerPreset: SleepTimerPreset = SleepTimerPreset.OFF,
    val sleepTimerRemainingMs: Long? = null,
    val statsForNerdsVisible: Boolean = false,
    val statsSnapshot: PlayerStatsSnapshot = PlayerStatsSnapshot(),
    val audioTracks: List<PlayerAudioTrack> = emptyList(),
    val selectedAudioIndex: Int? = null,
    val subtitleTracks: List<PlayerSubtitleTrack> = emptyList(),
    val selectedSubtitleId: String? = null,
    val subtitleOffsetMs: Long = 0L,
    val activeSubtitleCues: List<WebVttCue> = emptyList(),
    val nearbySubtitleCues: List<SubtitleDialogueCue> = emptyList(),
    val loadingNearbyCues: Boolean = false,
    val forceInMemorySubtitleOverlay: Boolean = false,
    val subtitleCacheBust: Long = 0L,
    val shiftedSubtitleUri: String? = null,
    val shiftedSubtitleTrackId: String? = null,
    val applyingSubtitleOffset: Boolean = false,
    val subtitleSyncServerConfigured: Boolean = false,
    val subtitleCapabilitiesProbed: Boolean = false,
    val subtitleCanWriteFile: Boolean = false,
    val subtitleCanShiftFile: Boolean = false,
    val subtitleCanAutoSync: Boolean = false,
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
        get() = shouldShowNextEpisodeOverlay(
            hasNextEpisode = nextEpisode != null,
            dismissed = nextEpisodeDismissed,
            isEnded = isEnded,
            currentPositionMs = currentPositionMs,
            durationMs = durationMs,
            segments = segments,
            sleepTimerPreset = sleepTimerPreset,
        )

    val visibleSkipSegment: MediaSegment?
        get() = activeSegment?.takeUnless { seg ->
            seg.type == MediaSegmentType.OUTRO && showNextEpisodeCard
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
    private val onEvictIdleConnections: () -> Unit = {},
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

    private val _sleepTimerPauseEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val sleepTimerPauseEvents: SharedFlow<Unit> = _sleepTimerPauseEvents.asSharedFlow()

    private val _autoExitEvents = MutableSharedFlow<PlayerAutoExitEvent>(extraBufferCapacity = 2)
    val autoExitEvents: SharedFlow<PlayerAutoExitEvent> = _autoExitEvents.asSharedFlow()

    private var loadJob: Job? = null
    private var progressJob: Job? = null
    private var nextEpCountdownJob: Job? = null
    private var toastJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var networkRetryJob: Job? = null
    private var nearbyCuesFetchJob: Job? = null
    private var subCueFetchJob: Job? = null
    private var activeCueFetchKey: String? = null
    private var rollbackOffsetForActiveFetch: Long? = null
    private var showSyncToastForActiveFetch: Boolean = false
    private var subStatusProbeJob: Job? = null
    private var subAutoSyncJob: Job? = null
    private var subSaveJob: Job? = null
    private var subRestoreJob: Job? = null
    private var subtitleTracksRefreshJob: Job? = null
    private var remoteSubtitleJob: Job? = null
    private var remoteSubDownloadJob: Job? = null
    private var remoteSubSearchJob: Job? = null
    private var lastRemoteSubtitleVersion: String? = null
    private var lastSelectedSubtitleIdForToggle: String? = null
    private var networkRetryAttempts: Int = 0
    private var prefetchedNextEpisodeId: String? = null

    /** Sidecars (by track id) attached to the MediaItem ExoPlayer is currently playing; reported by PlayerScreen. */
    private var attachedSidecarSubtitles: Map<String, PlayerSubtitleTrack>? = null
    private val pendingPrefsWrites = AtomicInteger(0)

    private var startedReported = false
    private var hlsFallbackAttempted = false
    private var pendingInitialSeekMs = 0L
    private var hasStartedOrSeeked = false
    private var stopReportedForSessionId: String = ""
    private var autoExitEmittedForSessionId: String = ""

    @Volatile
    private var lastProgressReportMonoMs: Long = 0L

    @Volatile
    private var lastUserDataWriteMonoMs: Long = 0L

    @Volatile
    private var lastUserDataWritePosMs: Long = -1L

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
                        handleRemoteSubtitleSelection(
                            streamIndex = cmd.streamIndex,
                            reload = cmd.reload,
                            version = cmd.version,
                        )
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

    fun retryCurrentItem() {
        val st = _uiState.value
        val targetId = st.item?.id ?: return
        jellyfinApi.invalidateItemCache(targetId)
        loadItem(
            itemId = targetId,
            overrideStartMs = st.currentPositionMs.coerceAtLeast(0L),
            autoPlayOnLoad = true,
            preferredMediaSourceId = st.item.mediaSourceId,
            preferredAudioStreamIndex = st.selectedAudioIndex,
            preferredSubtitleStreamIndex = st.selectedSubtitleTrack?.streamIndex,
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
        networkRetryJob?.cancel()
        networkRetryJob = null
        nearbyCuesFetchJob?.cancel()
        nearbyCuesFetchJob = null
        cancelTrackScopedSubtitleJobs()
        remoteSubtitleJob?.cancel()
        remoteSubtitleJob = null
        subtitleTracksRefreshJob?.cancel()
        subtitleTracksRefreshJob = null
        remoteSubDownloadJob?.cancel()
        remoteSubDownloadJob = null
        remoteSubSearchJob?.cancel()
        remoteSubSearchJob = null
        volumeDebouncer.cancelPending()

        startedReported = false
        hlsFallbackAttempted = false
        networkRetryAttempts = 0
        prefetchedNextEpisodeId = null
        pendingInitialSeekMs = 0L
        hasStartedOrSeeked = false
        stopReportedForSessionId = ""
        autoExitEmittedForSessionId = ""
        lastProgressReportMonoMs = 0L
        lastUserDataWriteMonoMs = 0L
        lastUserDataWritePosMs = -1L
        lastRemoteSubtitleVersion = null
        lastSelectedSubtitleIdForToggle = null
        clearVttCaches()

        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    loading = true,
                    error = null,
                    isEnded = false,
                    qualityPreset = QualityPreset.ORIGINAL,
                    networkRetryAttempt = 0,
                    statsSnapshot = PlayerStatsSnapshot(),
                    segments = emptyList(),
                    dismissedSegmentStarts = emptySet(),
                    chapters = emptyList(),
                    trickplay = null,
                    subtitleOffsetMs = 0L,
                    activeSubtitleCues = emptyList(),
                    nearbySubtitleCues = emptyList(),
                    loadingNearbyCues = false,
                    forceInMemorySubtitleOverlay = false,
                    subtitleCacheBust = 0L,
                    shiftedSubtitleUri = null,
                    shiftedSubtitleTrackId = null,
                    applyingSubtitleOffset = false,
                    subtitleSyncServerConfigured = pcApiSubsyncClient?.isConfigured == true,
                    subtitleCapabilitiesProbed = false,
                    subtitleCanWriteFile = false,
                    subtitleCanShiftFile = false,
                    subtitleCanAutoSync = false,
                    subtitleHasBackup = false,
                    subtitleAutoSyncBusy = false,
                    subtitleSaveBusy = false,
                    subtitleRestoreBusy = false,
                    subtitleSyncStatusMessage = null,
                    subtitleSyncError = null,
                    remoteSubSearching = false,
                    remoteSubResults = emptyList(),
                    remoteSubError = null,
                    downloadingRemoteSubId = null,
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

            when (val res = jellyfinApi.getItem(itemId, useCache = true)) {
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
                    if (selectedSubId != null) {
                        lastSelectedSubtitleIdForToggle = selectedSubId
                    }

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
                            qualityPreset = QualityPreset.ORIGINAL,
                            networkRetryAttempt = 0,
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
                    syncInMemorySubtitlesIfNeeded()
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
            val segments = runCatching { jellyfinApi.getMediaSegments(itemId, useCache = true) }
                .getOrDefault(emptyList())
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
        networkRetryAttempts = 0
        networkRetryJob?.cancel()
        networkRetryJob = null
        cancelTrackScopedSubtitleJobs()
        remoteSubtitleJob?.cancel()
        remoteSubtitleJob = null
        lastRemoteSubtitleVersion = null
        clearVttCaches()
        val chosenSource = switched.mediaSources.firstOrNull { it.id == switched.mediaSourceId }
        showToast("Version: ${chosenSource?.label ?: switched.mediaSourceId}")

        _uiState.update { cur ->
            cur.copy(
                item = switched,
                playSessionId = newSessionId,
                streamUrl = directUrl,
                isHls = false,
                qualityPreset = QualityPreset.ORIGINAL,
                networkRetryAttempt = 0,
                streamVersion = cur.streamVersion + 1,
                startPositionMs = cur.currentPositionMs.coerceAtLeast(0L),
                autoPlayOnLoad = subtitleReloadAutoPlay(cur),
                audioTracks = audioTracks,
                selectedAudioIndex = defaultAudio,
                subtitleTracks = subtitleTracks,
                selectedSubtitleId = defaultSub,
                subtitleOffsetMs = 0L,
                activeSubtitleCues = emptyList(),
                nearbySubtitleCues = emptyList(),
                loadingNearbyCues = false,
                forceInMemorySubtitleOverlay = false,
                shiftedSubtitleUri = null,
                shiftedSubtitleTrackId = null,
                applyingSubtitleOffset = false,
                subtitleCapabilitiesProbed = false,
                subtitleCanWriteFile = false,
                subtitleCanShiftFile = false,
                subtitleCanAutoSync = false,
                subtitleHasBackup = false,
                subtitleAutoSyncBusy = false,
                subtitleSaveBusy = false,
                subtitleRestoreBusy = false,
                subtitleSyncStatusMessage = null,
                subtitleSyncError = null,
                isBuffering = true,
                activeDrawer = PlayerDrawer.NONE,
                error = null,
            )
        }
        syncInMemorySubtitlesIfNeeded()
    }

    fun selectQualityPreset(preset: QualityPreset) {
        val st = _uiState.value
        val item = st.item ?: return
        if (st.qualityPreset == preset && st.isHls == !preset.isDirectPlay) return
        if (preset.isDirectPlay) {
            switchToDirectPlay()
            return
        }
        val oldSession = st.playSessionId
        val wasHls = st.isHls
        hlsFallbackAttempted = true
        networkRetryAttempts = 0
        networkRetryJob?.cancel()
        networkRetryJob = null
        val newSessionId = UUID.randomUUID().toString().replace("-", "")
        val hlsUrl = jellyfinApi.hlsUrlForPreset(
            itemId = item.id,
            mediaSourceId = item.mediaSourceId,
            playSessionId = newSessionId,
            preset = preset,
            audioStreamIndex = st.selectedAudioIndex,
        )
        if (wasHls) {
            reportingScope.launch { runCatching { jellyfinApi.stopActiveEncodings(oldSession) } }
        }
        showToast("Quality: ${preset.label}")
        _uiState.update { cur ->
            cur.copy(
                playSessionId = newSessionId,
                streamUrl = hlsUrl,
                isHls = true,
                qualityPreset = preset,
                networkRetryAttempt = 0,
                streamVersion = cur.streamVersion + 1,
                startPositionMs = cur.currentPositionMs.coerceAtLeast(0L),
                autoPlayOnLoad = subtitleReloadAutoPlay(cur),
                isBuffering = true,
                error = null,
            )
        }
        syncInMemorySubtitlesIfNeeded()
    }

    fun switchToHlsFallback(
        reason: String = "Switching to transcoded stream…",
        preset: QualityPreset = QualityPreset.HLS_1080P,
    ) {
        val st = _uiState.value
        val item = st.item ?: return
        if (st.isHls) return
        val targetPreset = if (preset.isDirectPlay) QualityPreset.HLS_1080P else preset
        hlsFallbackAttempted = true
        networkRetryAttempts = 0
        networkRetryJob?.cancel()
        networkRetryJob = null
        val newSessionId = UUID.randomUUID().toString().replace("-", "")
        val hlsUrl = jellyfinApi.hlsUrlForPreset(
            itemId = item.id,
            mediaSourceId = item.mediaSourceId,
            playSessionId = newSessionId,
            preset = targetPreset,
            audioStreamIndex = st.selectedAudioIndex,
        )
        showToast(reason)
        _uiState.update { cur ->
            cur.copy(
                playSessionId = newSessionId,
                streamUrl = hlsUrl,
                isHls = true,
                qualityPreset = targetPreset,
                networkRetryAttempt = 0,
                streamVersion = cur.streamVersion + 1,
                startPositionMs = cur.currentPositionMs.coerceAtLeast(0L),
                autoPlayOnLoad = subtitleReloadAutoPlay(cur),
                isBuffering = true,
                error = null,
            )
        }
        syncInMemorySubtitlesIfNeeded()
    }

    fun switchToDirectPlay() {
        val st = _uiState.value
        val item = st.item ?: return
        if (!st.isHls && st.qualityPreset == QualityPreset.ORIGINAL) return
        val oldSession = st.playSessionId
        hlsFallbackAttempted = false
        networkRetryAttempts = 0
        networkRetryJob?.cancel()
        networkRetryJob = null
        val newSessionId = UUID.randomUUID().toString().replace("-", "")
        val directUrl = jellyfinApi.directPlayUrl(item.id, item.mediaSourceId)
        if (st.isHls) {
            reportingScope.launch { runCatching { jellyfinApi.stopActiveEncodings(oldSession) } }
        }
        showToast("Switching to Direct Play…")
        _uiState.update { cur ->
            cur.copy(
                playSessionId = newSessionId,
                streamUrl = directUrl,
                isHls = false,
                qualityPreset = QualityPreset.ORIGINAL,
                networkRetryAttempt = 0,
                streamVersion = cur.streamVersion + 1,
                startPositionMs = cur.currentPositionMs.coerceAtLeast(0L),
                autoPlayOnLoad = subtitleReloadAutoPlay(cur),
                isBuffering = true,
                error = null,
            )
        }
        syncInMemorySubtitlesIfNeeded()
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
        val clamped = rate.coerceIn(0.25f, 4.0f)
        _uiState.update { it.copy(playbackRate = clamped) }
        val fmt = if (clamped == clamped.toInt().toFloat()) {
            "${clamped.toInt()}x"
        } else {
            String.format(Locale.US, "%.2fx", clamped).replace(Regex("0+x$"), "x")
        }
        showToast("Speed $fmt")
        sendProgressNow(eventName = "timeupdate", isPaused = !_uiState.value.isPlaying)
    }

    fun setSleepTimer(preset: SleepTimerPreset) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        if (preset == SleepTimerPreset.OFF) {
            _uiState.update { it.copy(sleepTimerPreset = SleepTimerPreset.OFF, sleepTimerRemainingMs = null) }
            showToast("Sleep timer off")
            return
        }
        val durationMs = preset.durationMs
        _uiState.update {
            it.copy(
                sleepTimerPreset = preset,
                sleepTimerRemainingMs = durationMs,
            )
        }
        if (durationMs == null) {
            // End of video
            showToast("Sleep timer: End of video")
            return
        }
        showToast("Sleep timer: ${preset.label}")
        sleepTimerJob = viewModelScope.launch {
            var remaining: Long = durationMs
            while (remaining > 0L) {
                delay(1_000L)
                remaining = (remaining - 1_000L).coerceAtLeast(0L)
                _uiState.update { cur ->
                    if (cur.sleepTimerPreset == preset) {
                        cur.copy(sleepTimerRemainingMs = remaining)
                    } else {
                        cur
                    }
                }
            }
            _uiState.update {
                it.copy(
                    sleepTimerPreset = SleepTimerPreset.OFF,
                    sleepTimerRemainingMs = null,
                )
            }
            _sleepTimerPauseEvents.tryEmit(Unit)
            showToast("Sleep timer paused playback")
        }
    }

    fun toggleStatsForNerds() {
        val next = !_uiState.value.statsForNerdsVisible
        _uiState.update { it.copy(statsForNerdsVisible = next) }
        showToast(if (next) "Stats for Nerds on" else "Stats for Nerds off")
    }

    fun updateStatsSnapshot(snapshot: PlayerStatsSnapshot) {
        if (_uiState.value.statsSnapshot != snapshot) {
            _uiState.update { it.copy(statsSnapshot = snapshot) }
        }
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
            val activePreset = if (st.qualityPreset.isDirectPlay) QualityPreset.HLS_1080P else st.qualityPreset
            val hlsUrl = jellyfinApi.hlsUrlForPreset(
                itemId = item.id,
                mediaSourceId = item.mediaSourceId,
                playSessionId = newSessionId,
                preset = activePreset,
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
                    autoPlayOnLoad = subtitleReloadAutoPlay(cur),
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
        if (_uiState.value.playerPrefs.audioDelayMs == 0L) return
        persistPlayerPrefsUpdate { it.copy(audioDelayMs = 0L) }
        showToast("Audio delay reset")
    }

    // ------------------------------------------------------------------ Subtitles, Styling, Offset & Remote Search

    private fun subtitleCueCacheKey(
        itemId: String,
        mediaSourceId: String,
        streamIndex: Int,
        cacheBust: Long,
    ): String = "$itemId:$mediaSourceId:$streamIndex:$cacheBust"

    private fun clearVttCaches() {
        rawVttCache.clear()
        parsedVttCuesCache.clear()
    }

    private fun nextCacheBust(): Long {
        val now = System.currentTimeMillis()
        val prev = _uiState.value.subtitleCacheBust
        return if (now > prev) now else prev + 1L
    }

    private fun cancelTrackScopedSubtitleJobs() {
        subCueFetchJob?.cancel()
        subCueFetchJob = null
        nearbyCuesFetchJob?.cancel()
        nearbyCuesFetchJob = null
        activeCueFetchKey = null
        rollbackOffsetForActiveFetch = null
        showSyncToastForActiveFetch = false
        subStatusProbeJob?.cancel()
        subStatusProbeJob = null
        subAutoSyncJob?.cancel()
        subAutoSyncJob = null
        subSaveJob?.cancel()
        subSaveJob = null
        subRestoreJob?.cancel()
        subRestoreJob = null
    }

    private fun isSameSubtitleTrackContext(
        itemId: String,
        mediaSourceId: String,
        trackId: String,
        cacheBust: Long,
    ): Boolean {
        val cur = _uiState.value
        val curItem = cur.item ?: return false
        return curItem.id == itemId &&
            curItem.mediaSourceId == mediaSourceId &&
            cur.selectedSubtitleId == trackId &&
            cur.subtitleCacheBust == cacheBust
    }

    private fun syncInMemorySubtitlesIfNeeded(
        rollbackOffsetOnFailure: Long? = null,
        showSyncToastOnSuccess: Boolean = false,
    ) {
        val st = _uiState.value
        val item = st.item ?: return
        val track = st.selectedSubtitleTrack
        if (shouldUseInMemorySubtitleOverlay(
                track = track,
                isHls = st.isHls,
                subtitleOffsetMs = st.subtitleOffsetMs,
                forceInMemoryOverlay = st.forceInMemorySubtitleOverlay,
            ) && track != null
        ) {
            ensureInMemorySubtitleCuesLoaded(
                item = item,
                track = track,
                cacheBust = st.subtitleCacheBust,
                rollbackOffsetOnFailure = rollbackOffsetOnFailure,
                showSyncToastOnSuccess = showSyncToastOnSuccess,
            )
        } else {
            subCueFetchJob?.cancel()
            subCueFetchJob = null
            activeCueFetchKey = null
            rollbackOffsetForActiveFetch = null
            showSyncToastForActiveFetch = false
            if (st.applyingSubtitleOffset) {
                _uiState.update { it.copy(applyingSubtitleOffset = false) }
            }
        }
    }

    fun selectSubtitleTrack(
        subtitleId: String?,
        closeAfter: Boolean = true,
        persistPreference: Boolean = true,
    ) {
        val curBefore = _uiState.value
        val trackChanged = curBefore.selectedSubtitleId != subtitleId
        if (trackChanged) {
            cancelTrackScopedSubtitleJobs()
            remoteSubtitleJob?.cancel()
            remoteSubtitleJob = null
        }
        val chosenTrack = subtitleId?.let { id ->
            curBefore.subtitleTracks.firstOrNull { it.id == id }
        }
        if (subtitleId != null) {
            lastSelectedSubtitleIdForToggle = subtitleId
        }
        val configured = pcApiSubsyncClient?.isConfigured == true
        val optimisticWrite = configured && chosenTrack?.isExternal == true && !chosenTrack.isBitmapSubtitle
        _uiState.update { cur ->
            val changed = cur.selectedSubtitleId != subtitleId
            cur.copy(
                selectedSubtitleId = subtitleId,
                subtitleOffsetMs = if (changed) 0L else cur.subtitleOffsetMs,
                activeSubtitleCues = if (changed) emptyList() else cur.activeSubtitleCues,
                nearbySubtitleCues = if (changed) emptyList() else cur.nearbySubtitleCues,
                loadingNearbyCues = if (changed) false else cur.loadingNearbyCues,
                forceInMemorySubtitleOverlay = if (changed) false else cur.forceInMemorySubtitleOverlay,
                shiftedSubtitleUri = if (changed) null else cur.shiftedSubtitleUri,
                shiftedSubtitleTrackId = if (changed) null else cur.shiftedSubtitleTrackId,
                applyingSubtitleOffset = if (changed) false else cur.applyingSubtitleOffset,
                subtitleCapabilitiesProbed = if (changed) false else cur.subtitleCapabilitiesProbed,
                subtitleHasBackup = if (changed) false else cur.subtitleHasBackup,
                subtitleCanWriteFile = if (changed) optimisticWrite else cur.subtitleCanWriteFile,
                subtitleCanShiftFile = if (changed) optimisticWrite else cur.subtitleCanShiftFile,
                subtitleCanAutoSync = if (changed) optimisticWrite else cur.subtitleCanAutoSync,
                subtitleAutoSyncBusy = if (changed) false else cur.subtitleAutoSyncBusy,
                subtitleSaveBusy = if (changed) false else cur.subtitleSaveBusy,
                subtitleRestoreBusy = if (changed) false else cur.subtitleRestoreBusy,
                subtitleSyncStatusMessage = if (changed) null else cur.subtitleSyncStatusMessage,
                subtitleSyncError = if (changed) null else cur.subtitleSyncError,
                activeDrawer = if (closeAfter) PlayerDrawer.NONE else cur.activeDrawer,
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
        syncInMemorySubtitlesIfNeeded()
        showToast(if (subtitleId == null) "Subtitles off" else "Subtitles updated")
        sendProgressNow(eventName = "timeupdate", isPaused = !_uiState.value.isPlaying)
    }

    private fun subtitleReloadAutoPlay(cur: PlayerUiState): Boolean {
        val sp = syncPlayManager.state.value
        return resolveSubtitleReloadAutoPlay(
            localIsPlaying = cur.isPlaying || (!hasStartedOrSeeked && cur.autoPlayOnLoad),
            syncPlayJoined = sp.joined,
            syncPlayGroupState = sp.groupState,
        )
    }

    /** Called by PlayerScreen every time it hands a new MediaItem to ExoPlayer. */
    fun onSubtitleSidecarsAttached(sidecars: List<PlayerSubtitleTrack>) {
        attachedSidecarSubtitles = sidecars.associateBy { it.id }
    }

    /**
     * Picks up subtitles added outside the app (PC Control, Jellyfin Web) while this item is playing.
     * Only touches UI state when new tracks appeared; playback continues untouched and any moved
     * external track refreshes its cues in memory without reloading ExoPlayer.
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
            clearVttCaches()
            val selectionMoved = plan.selectedSubtitleId != cur0.selectedSubtitleId
            val needsCueRefresh = selectionMoved || plan.cuesRefreshRequired
            val nextBust = if (needsCueRefresh) nextCacheBust() else cur0.subtitleCacheBust
            if (needsCueRefresh) {
                subCueFetchJob?.cancel()
                subCueFetchJob = null
                activeCueFetchKey = null
            }
            _uiState.update { cur ->
                cur.copy(
                    item = refreshed,
                    subtitleTracks = plan.tracks,
                    selectedSubtitleId = plan.selectedSubtitleId,
                    activeSubtitleCues = if (needsCueRefresh) emptyList() else cur.activeSubtitleCues,
                    shiftedSubtitleUri = if (needsCueRefresh) null else cur.shiftedSubtitleUri,
                    shiftedSubtitleTrackId = if (needsCueRefresh) null else cur.shiftedSubtitleTrackId,
                    subtitleCacheBust = nextBust,
                )
            }
            if (needsCueRefresh) {
                syncInMemorySubtitlesIfNeeded()
            }
            val added = plan.tracks.size - cur0.subtitleTracks.size
            if (added > 0) showToast(if (added == 1) "New subtitle found" else "$added new subtitles found")
        }
    }

    private fun handleRemoteSubtitleSelection(
        streamIndex: Int,
        reload: Boolean = false,
        version: String? = null,
    ) {
        val cleanVersion = version?.trim()?.takeIf { it.isNotEmpty() }
        val versionChanged = cleanVersion != null && cleanVersion != lastRemoteSubtitleVersion
        if (cleanVersion != null) {
            lastRemoteSubtitleVersion = cleanVersion
        }

        if (streamIndex < 0) {
            remoteSubtitleJob?.cancel()
            remoteSubtitleJob = null
            selectSubtitleTrack(null, closeAfter = false, persistPreference = false)
            return
        }

        val forceReload = reload || versionChanged
        val curState = _uiState.value
        val existing = curState.subtitleTracks.firstOrNull { it.streamIndex == streamIndex }
        if (existing != null && !forceReload) {
            selectSubtitleTrack(existing.id, closeAfter = false, persistPreference = false)
            return
        }

        val item = curState.item ?: return
        remoteSubtitleJob?.cancel()
        remoteSubtitleJob = viewModelScope.launch {
            var resolvedItem: MediaItem? = null
            var resolvedTracks: List<PlayerSubtitleTrack> = emptyList()
            var target: PlayerSubtitleTrack? = null

            if (existing != null) {
                // Force reload of an existing track (modified/auto-synced/saved/restored/overwritten at same index)
                val refreshed = fetchRefreshedMediaItem(item) ?: item
                if (_uiState.value.item?.id != item.id) return@launch
                val tracks = buildSubtitleTracks(refreshed)
                resolvedItem = refreshed
                resolvedTracks = tracks
                target = tracks.firstOrNull { it.streamIndex == streamIndex } ?: existing
            } else {
                // Newly added subtitle from remote device — retry PlaybackInfo with backoff while Jellyfin indexes
                val retryDelaysMs = longArrayOf(0L, 600L, 1_200L, 1_800L)
                for (delayMs in retryDelaysMs) {
                    if (delayMs > 0L) delay(delayMs)
                    if (_uiState.value.item?.id != item.id) return@launch
                    val refreshed = fetchRefreshedMediaItem(item) ?: continue
                    val tracks = buildSubtitleTracks(refreshed)
                    val found = tracks.firstOrNull { it.streamIndex == streamIndex }
                    if (found != null) {
                        resolvedItem = refreshed
                        resolvedTracks = tracks
                        target = found
                        break
                    }
                }
            }

            val finalItem = resolvedItem ?: return@launch
            val finalTarget = target ?: return@launch
            if (_uiState.value.item?.id != item.id) return@launch

            val wasAlreadySelected = _uiState.value.selectedSubtitleId == finalTarget.id
            cancelTrackScopedSubtitleJobs()
            clearVttCaches()
            val bust = nextCacheBust()
            val configured = pcApiSubsyncClient?.isConfigured == true
            val optimisticWrite = configured && finalTarget.isExternal && !finalTarget.isBitmapSubtitle
            val useForcedOverlay = forceReload && finalTarget.isTextSubtitle && finalTarget.deliveryUri.isNotBlank()

            _uiState.update { cur ->
                cur.copy(
                    item = finalItem,
                    subtitleTracks = resolvedTracks.ifEmpty { cur.subtitleTracks },
                    selectedSubtitleId = finalTarget.id,
                    subtitleOffsetMs = 0L,
                    activeSubtitleCues = emptyList(),
                    forceInMemorySubtitleOverlay = useForcedOverlay,
                    subtitleCacheBust = bust,
                    shiftedSubtitleUri = null,
                    shiftedSubtitleTrackId = null,
                    applyingSubtitleOffset = false,
                    subtitleCapabilitiesProbed = false,
                    subtitleCanWriteFile = optimisticWrite,
                    subtitleCanShiftFile = optimisticWrite,
                    subtitleCanAutoSync = optimisticWrite,
                    subtitleHasBackup = false,
                    subtitleAutoSyncBusy = false,
                    subtitleSaveBusy = false,
                    subtitleRestoreBusy = false,
                    subtitleSyncStatusMessage = null,
                    subtitleSyncError = null,
                )
            }
            syncInMemorySubtitlesIfNeeded()
            sendProgressNow(eventName = "timeupdate", isPaused = !_uiState.value.isPlaying)
            showToast(
                if (forceReload && wasAlreadySelected) {
                    "Subtitles reloaded: ${finalTarget.label}"
                } else {
                    "Subtitles: ${finalTarget.label}"
                },
            )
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

    fun toggleCaptions() {
        val st = _uiState.value
        if (st.subtitleTracks.isEmpty()) {
            showToast("No subtitles available")
            return
        }
        if (st.selectedSubtitleId != null) {
            lastSelectedSubtitleIdForToggle = st.selectedSubtitleId
            selectSubtitleTrack(null, closeAfter = false)
        } else {
            val targetId = lastSelectedSubtitleIdForToggle?.takeIf { id ->
                st.subtitleTracks.any { it.id == id }
            } ?: resolveInitialSubtitleTrackId(
                subtitleTracks = st.subtitleTracks,
                prefs = st.playerPrefs.copy(subtitlePreferenceMode = SubtitlePreferenceMode.ON),
            ) ?: st.subtitleTracks.firstOrNull()?.id
            selectSubtitleTrack(targetId, closeAfter = false)
        }
    }

    fun setSubtitleSizeScale(scale: Float) {
        persistPlayerPrefsUpdate { it.copy(subtitleSizeScale = scale.coerceIn(0.65f, 1.6f)) }
    }

    fun setSubtitleBgStyle(style: SubtitleBgStyle) {
        persistPlayerPrefsUpdate { it.copy(subtitleBgStyle = style) }
    }

    fun setSubtitleEdgeStyle(style: SubtitleEdgeStyle) {
        persistPlayerPrefsUpdate { it.copy(subtitleEdgeStyle = style) }
    }

    fun setSubtitleTextColor(color: SubtitleTextColor) {
        persistPlayerPrefsUpdate { it.copy(subtitleTextColor = color) }
    }

    fun setSubtitleBottomMarginPct(pct: Int) {
        persistPlayerPrefsUpdate { it.copy(subtitleBottomMarginPct = pct.coerceIn(2, 24)) }
    }

    /**
     * Loads nearby dialogue cues (within ±20s of current playback time) for 1-click "Heard It Now"
     * subtitle alignment. Uses in-memory parsed VTT cues immediately when available, or fetches
     * VTT/pc-api cues in the background without ever reloading ExoPlayer.
     */
    fun refreshNearbySubtitleCues() {
        val st = _uiState.value
        val item = st.item ?: return
        val track = st.selectedSubtitleTrack
        if (track == null || track.isBitmapSubtitle || !track.isTextSubtitle || track.deliveryUri.isBlank()) {
            _uiState.update { it.copy(nearbySubtitleCues = emptyList(), loadingNearbyCues = false) }
            return
        }

        val cacheKey = subtitleCueCacheKey(item.id, item.mediaSourceId, track.streamIndex, st.subtitleCacheBust)
        val cachedCues = parsedVttCuesCache[cacheKey] ?: st.activeSubtitleCues.takeIf { it.isNotEmpty() }
        if (cachedCues != null) {
            val nearby = selectNearbyLocalDialogueCues(
                cues = cachedCues,
                positionMs = st.currentPositionMs,
                subtitleOffsetMs = st.subtitleOffsetMs,
            )
            _uiState.update { it.copy(nearbySubtitleCues = nearby, loadingNearbyCues = false) }
            return
        }

        nearbyCuesFetchJob?.cancel()
        _uiState.update { it.copy(loadingNearbyCues = true) }
        nearbyCuesFetchJob = viewModelScope.launch {
            val effectiveUri = WebVttShifter.withCacheBustQueryParam(track.deliveryUri, st.subtitleCacheBust)
            val rawVtt = rawVttCache[cacheKey] ?: when (val fetched = jellyfinApi.fetchSubtitleVttText(effectiveUri)) {
                is JfResult.Ok -> fetched.data.also { rawVttCache[cacheKey] = it }
                is JfResult.Err -> null
            }
            if (rawVtt == null) {
                if (isSameSubtitleTrackContext(item.id, item.mediaSourceId, track.id, st.subtitleCacheBust)) {
                    _uiState.update { it.copy(loadingNearbyCues = false) }
                }
                return@launch
            }
            val parsed = withContext(Dispatchers.Default) { WebVttShifter.parseCues(rawVtt) }
            parsedVttCuesCache[cacheKey] = parsed
            if (!isSameSubtitleTrackContext(item.id, item.mediaSourceId, track.id, st.subtitleCacheBust)) {
                return@launch
            }
            val cur = _uiState.value
            val nearby = selectNearbyLocalDialogueCues(
                cues = parsed,
                positionMs = cur.currentPositionMs,
                subtitleOffsetMs = cur.subtitleOffsetMs,
            )
            _uiState.update {
                it.copy(
                    nearbySubtitleCues = nearby,
                    loadingNearbyCues = false,
                )
            }
        }
    }

    fun applyHeardItNowCue(cue: SubtitleDialogueCue) {
        val st = _uiState.value
        val track = st.selectedSubtitleTrack
        if (track == null) {
            showToast("Select a subtitle track first")
            return
        }
        if (track.isBitmapSubtitle || track.deliveryUri.isBlank()) {
            showToast("Heard It Now requires a text subtitle")
            return
        }
        val targetOffsetMs = computeHeardItNowOffsetMs(
            currentPlaybackMs = st.currentPositionMs,
            cueStartMs = cue.startMs,
        )
        applyInMemorySubtitleOffset(track, targetOffsetMs)
        refreshNearbySubtitleCues()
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
        val stillNeedsOverlay = shouldUseInMemorySubtitleOverlay(
            track = st.selectedSubtitleTrack,
            isHls = st.isHls,
            subtitleOffsetMs = 0L,
            forceInMemoryOverlay = st.forceInMemorySubtitleOverlay,
        )
        if (!stillNeedsOverlay) {
            subCueFetchJob?.cancel()
            subCueFetchJob = null
            activeCueFetchKey = null
            rollbackOffsetForActiveFetch = null
            showSyncToastForActiveFetch = false
        } else {
            rollbackOffsetForActiveFetch = null
            showSyncToastForActiveFetch = false
        }
        _uiState.update { cur ->
            cur.copy(
                subtitleOffsetMs = 0L,
                shiftedSubtitleUri = null,
                shiftedSubtitleTrackId = null,
                applyingSubtitleOffset = if (stillNeedsOverlay) cur.applyingSubtitleOffset else false,
                subtitleSyncError = null,
            )
        }
        showToast("Subtitle offset reset")
    }

    /**
     * Applies live subtitle offset in memory via parsed WebVTT cues — ZERO video stream reload
     * and instant (<1ms) response on subsequent coarse/fine nudges. Rapid keypresses while the
     * one-time VTT fetch is in flight update only `subtitleOffsetMs` without cancelling the HTTP fetch.
     */
    private fun applyInMemorySubtitleOffset(track: PlayerSubtitleTrack, targetOffsetMs: Long) {
        val st = _uiState.value
        val item = st.item ?: return
        if (targetOffsetMs == 0L) {
            resetSubtitleOffset()
            return
        }

        val cacheKey = subtitleCueCacheKey(item.id, item.mediaSourceId, track.streamIndex, st.subtitleCacheBust)
        val cachedCues = parsedVttCuesCache[cacheKey]
        if (cachedCues != null) {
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

        val previousOffsetMs = st.subtitleOffsetMs
        if (activeCueFetchKey == cacheKey && subCueFetchJob?.isActive == true) {
            // Deduplicate: keep the in-flight HTTP fetch running and update only the target offset
            if (rollbackOffsetForActiveFetch == null) {
                rollbackOffsetForActiveFetch = previousOffsetMs
            }
            showSyncToastForActiveFetch = true
            _uiState.update { cur ->
                cur.copy(
                    subtitleOffsetMs = targetOffsetMs,
                    applyingSubtitleOffset = true,
                    subtitleSyncError = null,
                )
            }
            return
        }

        _uiState.update { cur ->
            cur.copy(
                subtitleOffsetMs = targetOffsetMs,
                applyingSubtitleOffset = true,
                subtitleSyncError = null,
            )
        }
        ensureInMemorySubtitleCuesLoaded(
            item = item,
            track = track,
            cacheBust = st.subtitleCacheBust,
            rollbackOffsetOnFailure = previousOffsetMs,
            showSyncToastOnSuccess = true,
        )
    }

    /**
     * Fetches and parses WebVTT cues once per `(itemId, mediaSourceId, streamIndex, cacheBust)`
     * for the decoupled in-memory `SubtitleView` cue overlay.
     */
    private fun ensureInMemorySubtitleCuesLoaded(
        item: MediaItem,
        track: PlayerSubtitleTrack,
        cacheBust: Long,
        rollbackOffsetOnFailure: Long? = null,
        showSyncToastOnSuccess: Boolean = false,
    ) {
        if (!track.isTextSubtitle || track.isBitmapSubtitle || track.deliveryUri.isBlank()) return
        val cacheKey = subtitleCueCacheKey(item.id, item.mediaSourceId, track.streamIndex, cacheBust)
        val cachedCues = parsedVttCuesCache[cacheKey]
        if (cachedCues != null) {
            if (activeCueFetchKey != cacheKey) {
                subCueFetchJob?.cancel()
                subCueFetchJob = null
                activeCueFetchKey = null
                rollbackOffsetForActiveFetch = null
                showSyncToastForActiveFetch = false
            }
            if (isSameSubtitleTrackContext(item.id, item.mediaSourceId, track.id, cacheBust)) {
                val finalOffsetMs = _uiState.value.subtitleOffsetMs
                _uiState.update { cur ->
                    cur.copy(
                        activeSubtitleCues = cachedCues,
                        applyingSubtitleOffset = false,
                        subtitleSyncError = null,
                    )
                }
                if (showSyncToastOnSuccess && finalOffsetMs != 0L) {
                    showToast("Subtitle sync ${WebVttShifter.formatOffsetLabel(finalOffsetMs)}")
                }
            }
            return
        }

        if (activeCueFetchKey == cacheKey && subCueFetchJob?.isActive == true) {
            if (rollbackOffsetOnFailure != null && rollbackOffsetForActiveFetch == null) {
                rollbackOffsetForActiveFetch = rollbackOffsetOnFailure
            }
            if (showSyncToastOnSuccess) {
                showSyncToastForActiveFetch = true
            }
            return
        }

        subCueFetchJob?.cancel()
        activeCueFetchKey = cacheKey
        rollbackOffsetForActiveFetch = rollbackOffsetOnFailure
        showSyncToastForActiveFetch = showSyncToastOnSuccess

        _uiState.update { cur ->
            if (cur.item?.id == item.id && cur.selectedSubtitleId == track.id) {
                cur.copy(applyingSubtitleOffset = true, subtitleSyncError = null)
            } else {
                cur
            }
        }

        subCueFetchJob = viewModelScope.launch {
            try {
                val effectiveUri = WebVttShifter.withCacheBustQueryParam(track.deliveryUri, cacheBust)
                val rawVtt = rawVttCache[cacheKey] ?: when (val fetched = jellyfinApi.fetchSubtitleVttText(effectiveUri)) {
                    is JfResult.Ok -> fetched.data.also { rawVttCache[cacheKey] = it }
                    is JfResult.Err -> {
                        if (isSameSubtitleTrackContext(item.id, item.mediaSourceId, track.id, cacheBust)) {
                            val rollback = rollbackOffsetForActiveFetch
                            val errMsg = if (rollback != null) {
                                "Could not load subtitle for live sync"
                            } else {
                                "Could not load subtitle"
                            }
                            _uiState.update { cur ->
                                cur.copy(
                                    subtitleOffsetMs = rollback ?: cur.subtitleOffsetMs,
                                    applyingSubtitleOffset = false,
                                    subtitleSyncError = errMsg,
                                )
                            }
                            showToast(errMsg)
                        }
                        return@launch
                    }
                }

                val parsedCues = withContext(Dispatchers.Default) {
                    WebVttShifter.parseCues(rawVtt)
                }
                parsedVttCuesCache[cacheKey] = parsedCues
                if (!isSameSubtitleTrackContext(item.id, item.mediaSourceId, track.id, cacheBust)) {
                    return@launch
                }

                val finalOffsetMs = _uiState.value.subtitleOffsetMs
                val shouldToast = showSyncToastForActiveFetch
                _uiState.update { cur ->
                    cur.copy(
                        activeSubtitleCues = parsedCues,
                        applyingSubtitleOffset = false,
                        subtitleSyncError = null,
                    )
                }
                if (shouldToast && finalOffsetMs != 0L) {
                    showToast("Subtitle sync ${WebVttShifter.formatOffsetLabel(finalOffsetMs)}")
                }
            } finally {
                if (activeCueFetchKey == cacheKey) {
                    activeCueFetchKey = null
                    rollbackOffsetForActiveFetch = null
                    showSyncToastForActiveFetch = false
                }
            }
        }
    }

    fun probeActiveSubtitleSyncStatus() {
        val client = pcApiSubsyncClient
        val st = _uiState.value
        val item = st.item
        val track = st.selectedSubtitleTrack
        val configured = client?.isConfigured == true
        val optimisticWrite = configured && track?.isExternal == true && !track.isBitmapSubtitle
        _uiState.update {
            it.copy(
                subtitleSyncServerConfigured = configured,
                subtitleCapabilitiesProbed = false,
                subtitleCanWriteFile = optimisticWrite,
                subtitleCanShiftFile = optimisticWrite,
                subtitleCanAutoSync = optimisticWrite,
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
                        val serverCues = res.data.cues
                            .mapNotNull { dto ->
                                val clean = dto.text.replace("\r\n", " ").replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
                                if (clean.isEmpty()) null else SubtitleDialogueCue(dto.startMs, dto.endMs, clean)
                            }
                            .take(7)
                        _uiState.update { cur ->
                            cur.copy(
                                subtitleCapabilitiesProbed = true,
                                subtitleCanWriteFile = res.data.canWrite,
                                subtitleCanShiftFile = res.data.effectiveCanShiftFile,
                                subtitleCanAutoSync = res.data.effectiveCanAutoSync,
                                subtitleHasBackup = res.data.hasBackup,
                                nearbySubtitleCues = if (cur.nearbySubtitleCues.isEmpty() && serverCues.isNotEmpty()) {
                                    serverCues
                                } else {
                                    cur.nearbySubtitleCues
                                },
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
        if (st.subtitleCapabilitiesProbed && !st.subtitleCanAutoSync) {
            _uiState.update {
                it.copy(subtitleSyncError = "Auto-Sync is not available for this subtitle file on the server.")
            }
            return
        }
        if (st.subtitleAutoSyncBusy || st.subtitleSaveBusy || st.subtitleRestoreBusy) return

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
                    val cur0 = _uiState.value
                    if (cur0.item?.id != item.id || cur0.selectedSubtitleId != track.id) return@launch
                    val data = res.data
                    val offsetLabel = WebVttShifter.formatOffsetLabel(data.offsetMs)
                    val summary = "Synced $offsetLabel · Backup saved"
                    _uiState.update { cur ->
                        if (cur.item?.id != item.id || cur.selectedSubtitleId != track.id) {
                            cur
                        } else {
                            cur.copy(
                                subtitleAutoSyncBusy = false,
                                subtitleHasBackup = data.hasBackup,
                                subtitleSyncStatusMessage = summary,
                                subtitleSyncError = null,
                            )
                        }
                    }
                    showToast(summary)
                    reloadActiveSubtitleTrackInPlace(
                        expectedItemId = item.id,
                        expectedTrackId = track.id,
                        preferredStreamIndex = data.subtitleIndex.takeIf { it >= 0 } ?: track.streamIndex,
                    )
                }
                is SubsyncResult.Err -> {
                    val cur0 = _uiState.value
                    if (cur0.item?.id != item.id || cur0.selectedSubtitleId != track.id) return@launch
                    _uiState.update { cur ->
                        if (cur.item?.id != item.id || cur.selectedSubtitleId != track.id) {
                            cur
                        } else {
                            cur.copy(
                                subtitleAutoSyncBusy = false,
                                subtitleSyncError = res.message,
                            )
                        }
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
        if (st.subtitleCapabilitiesProbed && !st.subtitleCanShiftFile) {
            _uiState.update {
                it.copy(subtitleSyncError = "This subtitle file is read-only or cannot be shifted on the server.")
            }
            return
        }
        if (st.subtitleAutoSyncBusy || st.subtitleSaveBusy || st.subtitleRestoreBusy) return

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
                    val cur0 = _uiState.value
                    if (cur0.item?.id != item.id || cur0.selectedSubtitleId != track.id) return@launch
                    val data = res.data
                    val summary = "Saved ${WebVttShifter.formatOffsetLabel(data.offsetMs)} to .srt"
                    _uiState.update { cur ->
                        if (cur.item?.id != item.id || cur.selectedSubtitleId != track.id) {
                            cur
                        } else {
                            cur.copy(
                                subtitleSaveBusy = false,
                                subtitleHasBackup = data.hasBackup,
                                subtitleSyncStatusMessage = summary,
                                subtitleSyncError = null,
                            )
                        }
                    }
                    showToast(summary)
                    reloadActiveSubtitleTrackInPlace(
                        expectedItemId = item.id,
                        expectedTrackId = track.id,
                        preferredStreamIndex = data.subtitleIndex.takeIf { it >= 0 } ?: track.streamIndex,
                    )
                }
                is SubsyncResult.Err -> {
                    val cur0 = _uiState.value
                    if (cur0.item?.id != item.id || cur0.selectedSubtitleId != track.id) return@launch
                    _uiState.update { cur ->
                        if (cur.item?.id != item.id || cur.selectedSubtitleId != track.id) {
                            cur
                        } else {
                            cur.copy(
                                subtitleSaveBusy = false,
                                subtitleSyncError = res.message,
                            )
                        }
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
                    val cur0 = _uiState.value
                    if (cur0.item?.id != item.id || cur0.selectedSubtitleId != track.id) return@launch
                    val data = res.data
                    val summary = "Restored original subtitle (.orig)"
                    _uiState.update { cur ->
                        if (cur.item?.id != item.id || cur.selectedSubtitleId != track.id) {
                            cur
                        } else {
                            cur.copy(
                                subtitleRestoreBusy = false,
                                subtitleHasBackup = data.hasBackup,
                                subtitleSyncStatusMessage = summary,
                                subtitleSyncError = null,
                            )
                        }
                    }
                    showToast(summary)
                    reloadActiveSubtitleTrackInPlace(
                        expectedItemId = item.id,
                        expectedTrackId = track.id,
                        preferredStreamIndex = data.subtitleIndex.takeIf { it >= 0 } ?: track.streamIndex,
                    )
                }
                is SubsyncResult.Err -> {
                    val cur0 = _uiState.value
                    if (cur0.item?.id != item.id || cur0.selectedSubtitleId != track.id) return@launch
                    _uiState.update { cur ->
                        if (cur.item?.id != item.id || cur.selectedSubtitleId != track.id) {
                            cur
                        } else {
                            cur.copy(
                                subtitleRestoreBusy = false,
                                subtitleSyncError = res.message,
                            )
                        }
                    }
                    showToast("Restore failed")
                }
            }
        }
    }

    /**
     * Reloads the active subtitle track in memory (cache-busted VTT fetch + cue swap) without
     * re-preparing ExoPlayer so playback continues seamlessly and SyncPlay never reports Buffering.
     */
    private suspend fun reloadActiveSubtitleTrackInPlace(
        expectedItemId: String,
        expectedTrackId: String,
        preferredStreamIndex: Int,
    ) {
        val st = _uiState.value
        val currentItem = st.item ?: return
        if (currentItem.id != expectedItemId || st.selectedSubtitleId != expectedTrackId) return
        val refreshed = fetchRefreshedMediaItem(currentItem) ?: currentItem
        val latest = _uiState.value
        if (latest.item?.id != expectedItemId || latest.selectedSubtitleId != expectedTrackId) return

        val updatedTracks = buildSubtitleTracks(refreshed)
        val chosen = updatedTracks.firstOrNull { it.streamIndex == preferredStreamIndex }
            ?: updatedTracks.firstOrNull { it.id == latest.selectedSubtitleId }
        subCueFetchJob?.cancel()
        subCueFetchJob = null
        activeCueFetchKey = null
        rollbackOffsetForActiveFetch = null
        showSyncToastForActiveFetch = false
        clearVttCaches()
        val bust = nextCacheBust()
        val useForcedOverlay = chosen != null && chosen.isTextSubtitle && chosen.deliveryUri.isNotBlank()
        _uiState.update { cur ->
            if (cur.item?.id != expectedItemId || cur.selectedSubtitleId != expectedTrackId) {
                cur
            } else {
                cur.copy(
                    item = refreshed,
                    subtitleTracks = updatedTracks,
                    selectedSubtitleId = chosen?.id ?: cur.selectedSubtitleId,
                    subtitleOffsetMs = 0L,
                    activeSubtitleCues = emptyList(),
                    forceInMemorySubtitleOverlay = useForcedOverlay,
                    subtitleCacheBust = bust,
                    shiftedSubtitleUri = null,
                    shiftedSubtitleTrackId = null,
                    applyingSubtitleOffset = false,
                )
            }
        }
        syncInMemorySubtitlesIfNeeded()
        sendProgressNow(eventName = "timeupdate", isPaused = !_uiState.value.isPlaying)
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
        remoteSubSearchJob?.cancel()
        remoteSubSearchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    remoteSubSearchLang = language,
                    remoteSubSearching = true,
                    remoteSubError = null,
                )
            }
            when (val res = jellyfinApi.searchRemoteSubtitles(itemId, language)) {
                is JfResult.Ok -> {
                    val cur = _uiState.value
                    if (cur.item?.id != itemId) return@launch
                    val preferHi = cur.selectedSubtitleTrack?.let {
                        SubtitleReleaseMatcher.isLabelHearingImpaired(it.label)
                    }
                    val ranked = SubtitleReleaseMatcher.rankRemoteSubtitles(
                        results = res.data,
                        playingFileName = cur.item.filePath ?: cur.item.name,
                        preferHearingImpaired = preferHi,
                    )
                    _uiState.update {
                        it.copy(
                            remoteSubSearching = false,
                            remoteSubResults = ranked,
                            remoteSubError = if (ranked.isEmpty()) "No subtitles found for this language." else null,
                        )
                    }
                }
                is JfResult.Err -> {
                    if (_uiState.value.item?.id != itemId) return@launch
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

        remoteSubDownloadJob?.cancel()
        remoteSubDownloadJob = viewModelScope.launch {
            _uiState.update { it.copy(downloadingRemoteSubId = result.id, remoteSubError = null) }
            when (val dl = jellyfinApi.downloadRemoteSubtitle(item.id, result.id)) {
                is JfResult.Err -> {
                    if (_uiState.value.item?.id == item.id) {
                        _uiState.update {
                            it.copy(downloadingRemoteSubId = null, remoteSubError = dl.message)
                        }
                        showToast("Subtitle download failed")
                    }
                }
                is JfResult.Ok -> {
                    showToast("Subtitle downloaded — indexing…")
                    // Prompt Jellyfin to scan and index the newly downloaded sidecar immediately
                    runCatching { jellyfinApi.refreshItemMetadata(item.id) }

                    var refreshedItem: MediaItem? = null
                    var detectedTrack: PlayerSubtitleTrack? = null
                    // Backoff polling up to ~12 seconds for slower disks / network libraries
                    val pollDelaysMs = longArrayOf(600L, 800L, 1_000L, 1_200L, 1_500L, 1_800L, 2_200L, 2_900L)

                    for (delayMs in pollDelaysMs) {
                        delay(delayMs)
                        if (_uiState.value.item?.id != item.id) {
                            return@launch
                        }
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
                        return@launch
                    }

                    val finalItem = refreshedItem ?: item
                    val finalTracks = buildSubtitleTracks(finalItem)
                    val resolution = if (detectedTrack != null) {
                        DownloadedSubtitleResolution(track = detectedTrack, isNewlyDetected = true)
                    } else {
                        resolveDownloadedSubtitleResult(
                            previousTracks = previousTracks,
                            updatedTracks = finalTracks,
                            preferredLanguage = preferredLang,
                        )
                    }
                    val chosen = resolution.track
                    val isNewlyDetected = resolution.isNewlyDetected

                    val shouldApplyTrack = chosen != null && (isNewlyDetected || chosen.id == _uiState.value.selectedSubtitleId)
                    val shouldBustCache = shouldApplyTrack || finalTracks != previousTracks
                    if (shouldApplyTrack) {
                        cancelTrackScopedSubtitleJobs()
                    }
                    if (shouldBustCache) {
                        clearVttCaches()
                    }
                    val nextBust = if (shouldBustCache) nextCacheBust() else _uiState.value.subtitleCacheBust
                    val configured = pcApiSubsyncClient?.isConfigured == true
                    val optimisticWrite = configured && chosen?.isExternal == true && !chosen.isBitmapSubtitle

                    // External text tracks render via the decoupled in-memory cue pipeline — zero ExoPlayer reload
                    val shouldReloadPlayer = false
                    _uiState.update { cur ->
                        cur.copy(
                            item = finalItem,
                            subtitleTracks = finalTracks,
                            selectedSubtitleId = if (shouldApplyTrack) chosen!!.id else cur.selectedSubtitleId,
                            subtitleOffsetMs = if (shouldApplyTrack) 0L else cur.subtitleOffsetMs,
                            activeSubtitleCues = if (shouldApplyTrack) emptyList() else cur.activeSubtitleCues,
                            forceInMemorySubtitleOverlay = if (shouldApplyTrack) false else cur.forceInMemorySubtitleOverlay,
                            subtitleCacheBust = nextBust,
                            shiftedSubtitleUri = if (shouldApplyTrack) null else cur.shiftedSubtitleUri,
                            shiftedSubtitleTrackId = if (shouldApplyTrack) null else cur.shiftedSubtitleTrackId,
                            applyingSubtitleOffset = if (shouldApplyTrack) false else cur.applyingSubtitleOffset,
                            subtitleCapabilitiesProbed = if (shouldApplyTrack) false else cur.subtitleCapabilitiesProbed,
                            subtitleCanWriteFile = if (shouldApplyTrack) optimisticWrite else cur.subtitleCanWriteFile,
                            subtitleCanShiftFile = if (shouldApplyTrack) optimisticWrite else cur.subtitleCanShiftFile,
                            subtitleCanAutoSync = if (shouldApplyTrack) optimisticWrite else cur.subtitleCanAutoSync,
                            subtitleHasBackup = if (shouldApplyTrack) false else cur.subtitleHasBackup,
                            subtitleAutoSyncBusy = if (shouldApplyTrack) false else cur.subtitleAutoSyncBusy,
                            subtitleSaveBusy = if (shouldApplyTrack) false else cur.subtitleSaveBusy,
                            subtitleRestoreBusy = if (shouldApplyTrack) false else cur.subtitleRestoreBusy,
                            subtitleSyncStatusMessage = if (shouldApplyTrack) null else cur.subtitleSyncStatusMessage,
                            subtitleSyncError = if (shouldApplyTrack) null else cur.subtitleSyncError,
                            downloadingRemoteSubId = null,
                            activeDrawer = PlayerDrawer.NONE,
                            streamVersion = if (shouldReloadPlayer) cur.streamVersion + 1 else cur.streamVersion,
                            startPositionMs = if (shouldReloadPlayer) cur.currentPositionMs.coerceAtLeast(0L) else cur.startPositionMs,
                            autoPlayOnLoad = if (shouldReloadPlayer) subtitleReloadAutoPlay(cur) else cur.autoPlayOnLoad,
                        )
                    }

                    if (isNewlyDetected && chosen != null) {
                        val normLang = normalizeSubtitleLanguage(chosen.language)
                            .ifBlank { normalizeSubtitleLanguage(preferredLang) }
                        persistPlayerPrefsUpdate { cur ->
                            cur.copy(
                                subtitlePreferenceMode = SubtitlePreferenceMode.ON,
                                preferredSubtitleLanguage = normLang.ifBlank { cur.preferredSubtitleLanguage },
                                preferredSubtitleForced = chosen.isForced,
                            )
                        }
                        syncInMemorySubtitlesIfNeeded()
                        sendProgressNow(eventName = "timeupdate", isPaused = !_uiState.value.isPlaying)
                        showToast("Subtitle downloaded & enabled")
                    } else if (shouldApplyTrack) {
                        syncInMemorySubtitlesIfNeeded()
                        sendProgressNow(eventName = "timeupdate", isPaused = !_uiState.value.isPlaying)
                        showToast("Subtitle downloaded — refreshed existing track")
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
            refreshNearbySubtitleCues()
        }
    }

    fun closeDrawer() {
        _uiState.update { it.copy(activeDrawer = PlayerDrawer.NONE) }
    }

    fun dismissNextEpisode() {
        nextEpCountdownJob?.cancel()
        val cur = _uiState.value
        _uiState.update { it.copy(nextEpisodeDismissed = true, nextEpisodeCountdownSec = null) }
        if (cur.isEnded) {
            emitAutoExitOnce(cur)
        }
    }

    fun playNextEpisodeNow(fromEndOfEpisodePrompt: Boolean = false) {
        val st = _uiState.value
        val next = st.nextEpisode ?: return
        nextEpCountdownJob?.cancel()
        val markPlayed = shouldMarkCurrentPlayedOnNextEpisode(
            fromEndOfEpisodePrompt = fromEndOfEpisodePrompt,
            isEnded = st.isEnded,
            currentPositionMs = st.currentPositionMs,
            durationMs = st.durationMs,
            segments = st.segments,
        )
        if (markPlayed) {
            val completedPosMs = st.durationMs.takeIf { it > 0L }
                ?: Formatters.ticksToMs(st.item?.runtimeTicks).takeIf { it > 0L }
                ?: st.currentPositionMs
            reportStopSync(explicitPositionMs = completedPosMs, completed = true)
        }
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
        if (_uiState.value.playSessionId.isNotBlank() && stopReportedForSessionId == _uiState.value.playSessionId) {
            stopReportedForSessionId = ""
        }
        _uiState.update { it.copy(currentPositionMs = safe) }
        sendProgressNow(eventName = "timeupdate", isPaused = !_uiState.value.isPlaying, forceUserData = true)
    }

    fun onPlayerError(
        message: String,
        errorCode: Int = 0,
        httpStatusCode: Int? = null,
    ) {
        val st = _uiState.value
        if (isTransientPlaybackNetworkError(errorCode, httpStatusCode) &&
            networkRetryAttempts < MAX_TRANSIENT_NETWORK_RETRIES
        ) {
            networkRetryAttempts++
            val attempt = networkRetryAttempts
            val retryDelay = transientRetryDelayMs(attempt)
            onEvictIdleConnections()
            showToast("Connection interrupted — reconnecting ($attempt/$MAX_TRANSIENT_NETWORK_RETRIES)…")
            _uiState.update {
                it.copy(
                    isBuffering = true,
                    networkRetryAttempt = attempt,
                    error = null,
                )
            }
            networkRetryJob?.cancel()
            networkRetryJob = viewModelScope.launch {
                delay(retryDelay)
                val latest = _uiState.value
                if (latest.item == null || latest.loading) return@launch
                _uiState.update { cur ->
                    cur.copy(
                        streamVersion = cur.streamVersion + 1,
                        startPositionMs = cur.currentPositionMs.coerceAtLeast(0L),
                        autoPlayOnLoad = subtitleReloadAutoPlay(cur),
                        isBuffering = true,
                        error = null,
                    )
                }
            }
            return
        }

        if (!st.isHls && !hlsFallbackAttempted) {
            switchToHlsFallback("Direct Play unsupported — switching to HLS…")
            return
        }
        _uiState.update {
            it.copy(
                isBuffering = false,
                networkRetryAttempt = 0,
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

        if (isPlaying && !isBuffering && networkRetryAttempts > 0) {
            networkRetryAttempts = 0
            networkRetryJob?.cancel()
            networkRetryJob = null
        }

        _uiState.update { cur ->
            cur.copy(
                currentPositionMs = effectivePos,
                bufferedPositionMs = bufferedMs.coerceAtLeast(effectivePos),
                durationMs = safeDur,
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                isEnded = isEnded,
                networkRetryAttempt = if (isPlaying && !isBuffering) 0 else cur.networkRetryAttempt,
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
            sendProgressNow(eventName = "pause", isPaused = true, forceUserData = true)
        } else if (!justReportedStart && !prev.isPlaying && isPlaying && startedReported && canPersistPosition(updated)) {
            sendProgressNow(eventName = "unpause", isPaused = false)
        }

        // Prefetch next episode playback context quietly as we approach credits / final minute
        val nextEp = updated.nextEpisode
        if (nextEp != null && prefetchedNextEpisodeId != nextEp.id) {
            val nearEnd = (safeDur > 60_000L && effectivePos > 0L && (safeDur - effectivePos) <= 60_000L) ||
                updated.showNextEpisodeCard
            if (nearEnd) {
                prefetchedNextEpisodeId = nextEp.id
                viewModelScope.launch { jellyfinApi.prefetchPlaybackContext(nextEp.id) }
            }
        }

        if (isEnded && !prev.isEnded) {
            hasStartedOrSeeked = true
            val endPosMs = safeDur.takeIf { it > 0L }
                ?: Formatters.ticksToMs(updated.item?.runtimeTicks).takeIf { it > 0L }
                ?: effectivePos
            reportStopSync(explicitPositionMs = endPosMs, completed = true)
            val sleepPresetAtEnd = updated.sleepTimerPreset
            if (sleepPresetAtEnd == SleepTimerPreset.END_OF_EPISODE) {
                sleepTimerJob?.cancel()
                sleepTimerJob = null
                _uiState.update {
                    it.copy(
                        sleepTimerPreset = SleepTimerPreset.OFF,
                        sleepTimerRemainingMs = null,
                    )
                }
                showToast("Sleep timer paused at end of video")
            }
            if (shouldAutoCloseOnPlaybackEnded(
                    hasNextEpisode = updated.nextEpisode != null,
                    nextEpisodeDismissed = updated.nextEpisodeDismissed,
                    sleepTimerPreset = sleepPresetAtEnd,
                )
            ) {
                emitAutoExitOnce(updated)
            } else {
                startNextEpisodeCountdown()
            }
        }
    }

    private fun emitAutoExitOnce(st: PlayerUiState) {
        val item = st.item ?: return
        val sid = st.playSessionId
        if (sid.isBlank() || autoExitEmittedForSessionId == sid) return
        autoExitEmittedForSessionId = sid
        _autoExitEvents.tryEmit(
            PlayerAutoExitEvent(
                itemId = item.id,
                seriesId = item.seriesId,
                completed = true,
            ),
        )
    }

    private fun startNextEpisodeCountdown() {
        nextEpCountdownJob?.cancel()
        nextEpCountdownJob = viewModelScope.launch {
            for (sec in 10 downTo 1) {
                _uiState.update { it.copy(nextEpisodeCountdownSec = sec) }
                delay(1_000L)
                if (_uiState.value.nextEpisodeDismissed) return@launch
            }
            playNextEpisodeNow(fromEndOfEpisodePrompt = true)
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
        subtitleStreamIndex = resolveSubtitleStreamIndexForSessionReport(st.subtitleTracks, st.selectedSubtitleId),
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
        subtitleStreamIndex = resolveSubtitleStreamIndexForSessionReport(st.subtitleTracks, st.selectedSubtitleId),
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

    private fun sendProgressNow(
        eventName: String,
        isPaused: Boolean,
        forceUserData: Boolean = false,
    ) {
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
        syncUserDataProgress(
            item = item,
            positionMs = st.currentPositionMs,
            durationMs = st.durationMs,
            isPaused = isPaused,
            force = forceUserData || eventName == "pause",
        )
    }

    private fun syncUserDataProgress(
        item: MediaItem,
        positionMs: Long,
        durationMs: Long,
        isPaused: Boolean,
        force: Boolean,
    ) {
        val now = nowMonoMs()
        val safePos = positionMs.coerceAtLeast(0L)
        if (!force && !shouldWriteUserDataProgress(
                nowMonoMs = now,
                lastWriteMonoMs = lastUserDataWriteMonoMs,
                positionMs = safePos,
                lastWrittenPosMs = lastUserDataWritePosMs,
                isPaused = isPaused,
            )
        ) {
            return
        }
        val effectiveDur = durationMs.takeIf { it > 0L } ?: Formatters.ticksToMs(item.runtimeTicks)
        val isComplete = isPlaybackConsideredComplete(safePos, effectiveDur)
        lastUserDataWriteMonoMs = now
        lastUserDataWritePosMs = if (isComplete) 0L else safePos
        reportingScope.launch {
            withContext(NonCancellable) {
                if (isComplete) {
                    runCatching { jellyfinApi.updateUserData(item.id, played = true, positionTicks = 0L) }
                    runCatching { jellyfinApi.setPlayed(item.id, played = true) }
                } else {
                    runCatching {
                        jellyfinApi.updateUserData(
                            itemId = item.id,
                            played = false,
                            positionTicks = Formatters.msToTicks(safePos),
                        )
                    }
                }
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

    fun reportStopSync(
        explicitPositionMs: Long? = null,
        completed: Boolean = false,
    ) {
        val st = _uiState.value
        val item = st.item ?: return
        if (st.playSessionId.isBlank() || stopReportedForSessionId == st.playSessionId) return
        val waitingForInitialSeek = pendingInitialSeekMs > 0L && !hasStartedOrSeeked
        if (!completed && waitingForInitialSeek && (explicitPositionMs ?: 0L) < 1_000L) return
        if (!startedReported && !hasStartedOrSeeked && !completed && explicitPositionMs == null) return
        stopReportedForSessionId = st.playSessionId
        volumeDebouncer.cancelPending()

        val posMs = (explicitPositionMs ?: st.currentPositionMs).coerceAtLeast(0L)
        val resolution = resolveStopReportTicks(
            positionMs = posMs,
            itemRuntimeTicks = item.runtimeTicks,
            durationMs = st.durationMs,
            completed = completed || st.isEnded,
        )
        val stopReq = JfPlaybackStopRequest(
            itemId = item.id,
            mediaSourceId = item.mediaSourceId,
            playSessionId = st.playSessionId,
            positionTicks = resolution.stopPositionTicks,
        )
        val wasHls = st.isHls
        val sessionId = st.playSessionId
        val reportTimestamp = nowMonoMs()
        lastUserDataWriteMonoMs = reportTimestamp
        lastUserDataWritePosMs = if (resolution.isComplete) 0L else posMs

        // Immediately notify Details & Home optimistically before Player closes so stale resume state never shows.
        jellyfinApi.publishPlaybackState(
            PlaybackStateSyncEvent(
                itemId = item.id,
                seriesId = item.seriesId,
                played = resolution.isComplete,
                playbackPositionTicks = resolution.userDataPositionTicks,
                phase = PlaybackStateSyncPhase.OPTIMISTIC,
                updatedAtMonoMs = reportTimestamp,
            ),
        )

        // App-scoped NonCancellable flush so closing PlayerScreen / clearing ViewModel NEVER cancels HTTP reporting.
        reportingScope.launch {
            withContext(NonCancellable) {
                runCatching { jellyfinApi.reportPlaybackStopped(stopReq) }
                if (resolution.isComplete) {
                    runCatching { jellyfinApi.updateUserData(item.id, played = true, positionTicks = 0L) }
                    runCatching { jellyfinApi.setPlayed(item.id, played = true) }
                } else {
                    runCatching {
                        jellyfinApi.updateUserData(
                            itemId = item.id,
                            played = false,
                            positionTicks = resolution.userDataPositionTicks,
                        )
                    }
                }
                if (wasHls) {
                    runCatching { jellyfinApi.stopActiveEncodings(sessionId) }
                }
                jellyfinApi.publishPlaybackState(
                    PlaybackStateSyncEvent(
                        itemId = item.id,
                        seriesId = item.seriesId,
                        played = resolution.isComplete,
                        playbackPositionTicks = resolution.userDataPositionTicks,
                        phase = PlaybackStateSyncPhase.COMMITTED,
                        updatedAtMonoMs = reportTimestamp,
                    ),
                )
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
        sleepTimerJob?.cancel()
        networkRetryJob?.cancel()
        nearbyCuesFetchJob?.cancel()
        cancelTrackScopedSubtitleJobs()
        remoteSubtitleJob?.cancel()
        subtitleTracksRefreshJob?.cancel()
        remoteSubDownloadJob?.cancel()
        remoteSubSearchJob?.cancel()
        volumeDebouncer.cancelPending()
        reportStopSync()
        syncPlayManager.setPlayerActive(false)
        super.onCleared()
    }
}
