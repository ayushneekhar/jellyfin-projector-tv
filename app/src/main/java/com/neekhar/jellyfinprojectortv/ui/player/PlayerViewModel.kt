package com.neekhar.jellyfinprojectortv.ui.player

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neekhar.jellyfinprojectortv.core.storage.AudioBoostMode
import com.neekhar.jellyfinprojectortv.core.storage.PlayerPreferences
import com.neekhar.jellyfinprojectortv.core.storage.SessionStore
import com.neekhar.jellyfinprojectortv.core.storage.SubtitleBgStyle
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
import com.neekhar.jellyfinprojectortv.data.syncplay.DeviceAudioState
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
    val shiftedSubtitleUri: String? = null,
    val shiftedSubtitleTrackId: String? = null,
    val applyingSubtitleOffset: Boolean = false,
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
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var progressJob: Job? = null
    private var nextEpCountdownJob: Job? = null
    private var toastJob: Job? = null
    private var subOffsetJob: Job? = null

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

    // Raw VTT cache keyed by "<itemId>:<mediaSourceId>:<streamIndex>" for instant subtitle offset shifts
    private val rawVttCache = mutableMapOf<String, String>()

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
                _uiState.update { it.copy(playerPrefs = prefs) }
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
        volumeDebouncer.cancelPending()

        startedReported = false
        hlsFallbackAttempted = false
        pendingInitialSeekMs = 0L
        hasStartedOrSeeked = false
        stopReportedForSessionId = ""
        lastProgressReportMonoMs = 0L
        rawVttCache.clear()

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
                    shiftedSubtitleUri = null,
                    shiftedSubtitleTrackId = null,
                    applyingSubtitleOffset = false,
                    remoteSubResults = emptyList(),
                    remoteSubError = null,
                    previousEpisode = null,
                    nextEpisode = null,
                    nextEpisodeDismissed = false,
                    nextEpisodeCountdownSec = null,
                    activeDrawer = PlayerDrawer.NONE,
                )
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

                    val subtitleTracks = buildSubtitleTracks(item)
                    val selectedSubId = when {
                        preferredSubtitleStreamIndex != null && preferredSubtitleStreamIndex < 0 -> null
                        preferredSubtitleStreamIndex != null ->
                            subtitleTracks.firstOrNull { it.streamIndex == preferredSubtitleStreamIndex }?.id
                                ?: subtitleTracks.firstOrNull { it.isDefault }?.id
                        else -> subtitleTracks.firstOrNull { it.isDefault }?.id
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
        val defaultSub = subtitleTracks.firstOrNull { it.isDefault }?.id
        val directUrl = jellyfinApi.directPlayUrl(switched.id, switched.mediaSourceId)

        if (wasHls) {
            reportingScope.launch { runCatching { jellyfinApi.stopActiveEncodings(oldSession) } }
        }
        hlsFallbackAttempted = false
        rawVttCache.clear()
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
                shiftedSubtitleUri = null,
                shiftedSubtitleTrackId = null,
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

    fun setAudioBoostMode(mode: AudioBoostMode) {
        val updated = _uiState.value.playerPrefs.copy(audioBoostMode = mode)
        _uiState.update { it.copy(playerPrefs = updated) }
        viewModelScope.launch { sessionStore.savePlayerPrefs(updated) }
        showToast("Audio boost: ${mode.label}")
    }

    fun adjustAudioDelay(deltaMs: Long) {
        val cur = _uiState.value.playerPrefs.audioDelayMs
        val next = (cur + deltaMs).coerceIn(-500L, 500L)
        if (next == cur) return
        val updated = _uiState.value.playerPrefs.copy(audioDelayMs = next)
        _uiState.update { it.copy(playerPrefs = updated) }
        viewModelScope.launch { sessionStore.savePlayerPrefs(updated) }
        val sign = if (next > 0) "+" else ""
        showToast("Audio delay: ${sign}${next} ms")
    }

    fun resetAudioDelay() {
        val updated = _uiState.value.playerPrefs.copy(audioDelayMs = 0L)
        _uiState.update { it.copy(playerPrefs = updated) }
        viewModelScope.launch { sessionStore.savePlayerPrefs(updated) }
        showToast("Audio delay reset")
    }

    // ------------------------------------------------------------------ Subtitles, Styling, Offset & Remote Search

    fun selectSubtitleTrack(subtitleId: String?, closeAfter: Boolean = true) {
        subOffsetJob?.cancel()
        _uiState.update { cur ->
            val trackChanged = cur.selectedSubtitleId != subtitleId
            cur.copy(
                selectedSubtitleId = subtitleId,
                subtitleOffsetMs = if (trackChanged) 0L else cur.subtitleOffsetMs,
                shiftedSubtitleUri = if (trackChanged) null else cur.shiftedSubtitleUri,
                shiftedSubtitleTrackId = if (trackChanged) null else cur.shiftedSubtitleTrackId,
                activeDrawer = if (closeAfter) PlayerDrawer.NONE else cur.activeDrawer,
            )
        }
        showToast(if (subtitleId == null) "Subtitles off" else "Subtitles updated")
        sendProgressNow(eventName = "timeupdate", isPaused = !_uiState.value.isPlaying)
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
        // Newly added subtitle from remote device — refresh item metadata and reload with the new track
        val item = _uiState.value.item ?: return
        viewModelScope.launch {
            val refreshed = (jellyfinApi.getItem(item.id) as? JfResult.Ok)?.data
                ?.withMediaSource(item.mediaSourceId)
                ?: return@launch
            val tracks = buildSubtitleTracks(refreshed)
            val target = tracks.firstOrNull { it.streamIndex == streamIndex } ?: return@launch
            _uiState.update { cur ->
                cur.copy(
                    item = refreshed,
                    subtitleTracks = tracks,
                    selectedSubtitleId = target.id,
                    streamVersion = cur.streamVersion + 1,
                    startPositionMs = cur.currentPositionMs.coerceAtLeast(0L),
                    autoPlayOnLoad = if (syncPlayManager.state.value.joined) false else cur.isPlaying,
                )
            }
            showToast("Subtitles: ${target.label}")
        }
    }

    fun setSubtitleSizeScale(scale: Float) {
        val updated = _uiState.value.playerPrefs.copy(subtitleSizeScale = scale.coerceIn(0.65f, 1.6f))
        _uiState.update { it.copy(playerPrefs = updated) }
        viewModelScope.launch { sessionStore.savePlayerPrefs(updated) }
    }

    fun setSubtitleBgStyle(style: SubtitleBgStyle) {
        val updated = _uiState.value.playerPrefs.copy(subtitleBgStyle = style)
        _uiState.update { it.copy(playerPrefs = updated) }
        viewModelScope.launch { sessionStore.savePlayerPrefs(updated) }
    }

    fun setSubtitleBottomMarginPct(pct: Int) {
        val updated = _uiState.value.playerPrefs.copy(subtitleBottomMarginPct = pct.coerceIn(2, 24))
        _uiState.update { it.copy(playerPrefs = updated) }
        viewModelScope.launch { sessionStore.savePlayerPrefs(updated) }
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
        val next = (st.subtitleOffsetMs + deltaMs).coerceIn(-10_000L, 10_000L)
        if (next == st.subtitleOffsetMs) return
        applySubtitleOffsetDebounced(track, next)
    }

    fun resetSubtitleOffset() {
        val st = _uiState.value
        val track = st.selectedSubtitleTrack
        if (st.subtitleOffsetMs == 0L) return
        if (track == null || track.isBitmapSubtitle) {
            _uiState.update {
                it.copy(subtitleOffsetMs = 0L, shiftedSubtitleUri = null, shiftedSubtitleTrackId = null)
            }
            return
        }
        applySubtitleOffsetDebounced(track, 0L)
    }

    private fun applySubtitleOffsetDebounced(track: PlayerSubtitleTrack, targetOffsetMs: Long) {
        _uiState.update { it.copy(subtitleOffsetMs = targetOffsetMs) }
        subOffsetJob?.cancel()
        subOffsetJob = viewModelScope.launch {
            delay(380L)
            val st = _uiState.value
            val item = st.item ?: return@launch
            if (targetOffsetMs == 0L) {
                _uiState.update { cur ->
                    cur.copy(
                        shiftedSubtitleUri = null,
                        shiftedSubtitleTrackId = null,
                        applyingSubtitleOffset = false,
                        streamVersion = cur.streamVersion + 1,
                        startPositionMs = cur.currentPositionMs.coerceAtLeast(0L),
                        autoPlayOnLoad = if (syncPlayManager.state.value.joined) false else cur.isPlaying,
                    )
                }
                showToast("Subtitle offset reset")
                return@launch
            }

            _uiState.update { it.copy(applyingSubtitleOffset = true) }
            val cacheKey = "${item.id}:${item.mediaSourceId}:${track.streamIndex}"
            val rawVtt = rawVttCache[cacheKey] ?: when (val fetched = jellyfinApi.fetchSubtitleVttText(track.deliveryUri)) {
                is JfResult.Ok -> fetched.data.also { rawVttCache[cacheKey] = it }
                is JfResult.Err -> {
                    _uiState.update { it.copy(applyingSubtitleOffset = false) }
                    showToast("Could not load subtitle for offset")
                    return@launch
                }
            }

            val shiftedFile = withContext(Dispatchers.IO) {
                val shifted = WebVttShifter.shiftVtt(rawVtt, targetOffsetMs)
                val dir = File(cacheDir, "shifted_subs").apply { mkdirs() }
                dir.listFiles()?.forEach { old -> old.delete() }
                val out = File(dir, "sub_${track.streamIndex}_${targetOffsetMs}.vtt")
                out.writeText(shifted, Charsets.UTF_8)
                out
            }

            val sign = if (targetOffsetMs > 0) "+" else ""
            val secStr = String.format(Locale.US, "%s%.2fs", sign, targetOffsetMs / 1000.0)
            _uiState.update { cur ->
                cur.copy(
                    shiftedSubtitleUri = Uri.fromFile(shiftedFile).toString(),
                    shiftedSubtitleTrackId = track.id,
                    applyingSubtitleOffset = false,
                    streamVersion = cur.streamVersion + 1,
                    startPositionMs = cur.currentPositionMs.coerceAtLeast(0L),
                    autoPlayOnLoad = if (syncPlayManager.state.value.joined) false else cur.isPlaying,
                )
            }
            showToast("Subtitle offset $secStr")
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
        val prevIndices = st.subtitleTracks.map { it.streamIndex }.toSet()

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
                    var newTrack: PlayerSubtitleTrack? = null
                    repeat(6) { attempt ->
                        delay(if (attempt == 0) 600L else 900L)
                        val got = (jellyfinApi.getItem(item.id) as? JfResult.Ok)?.data
                            ?.withMediaSource(item.mediaSourceId)
                        if (got != null) {
                            val tracks = buildSubtitleTracks(got)
                            val added = tracks.firstOrNull { it.streamIndex !in prevIndices }
                            if (added != null) {
                                refreshedItem = got
                                newTrack = added
                                return@repeat
                            }
                            refreshedItem = got
                        }
                    }

                    val finalItem = refreshedItem ?: item
                    val finalTracks = buildSubtitleTracks(finalItem)
                    val chosen = newTrack ?: finalTracks.lastOrNull { it.isExternal }
                    _uiState.update { cur ->
                        cur.copy(
                            item = finalItem,
                            subtitleTracks = finalTracks,
                            selectedSubtitleId = chosen?.id ?: cur.selectedSubtitleId,
                            subtitleOffsetMs = 0L,
                            shiftedSubtitleUri = null,
                            shiftedSubtitleTrackId = null,
                            downloadingRemoteSubId = null,
                            activeDrawer = PlayerDrawer.NONE,
                            streamVersion = cur.streamVersion + 1,
                            startPositionMs = cur.currentPositionMs.coerceAtLeast(0L),
                            autoPlayOnLoad = if (syncPlayManager.state.value.joined) false else cur.isPlaying,
                        )
                    }
                    showToast(if (chosen != null) "Loaded: ${chosen.label}" else "Subtitle added")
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
        volumeDebouncer.cancelPending()
        reportStopSync()
        syncPlayManager.setPlayerActive(false)
        super.onCleared()
    }
}
