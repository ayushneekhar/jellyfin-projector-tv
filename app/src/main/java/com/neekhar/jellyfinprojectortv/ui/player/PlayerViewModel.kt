package com.neekhar.jellyfinprojectortv.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfPlaybackProgressRequest
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfPlaybackStartRequest
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfPlaybackStopRequest
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfResult
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaStreamInfo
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
import java.util.UUID

enum class PlayerDrawer {
    NONE,
    AUDIO,
    SUBTITLES,
    SYNCPLAY,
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
    val deliveryUri: String,
    val isExternal: Boolean,
    val isDefault: Boolean,
    val isForced: Boolean,
    val isTextSubtitle: Boolean,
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
    val audioTracks: List<PlayerAudioTrack> = emptyList(),
    val selectedAudioIndex: Int? = null,
    val subtitleTracks: List<PlayerSubtitleTrack> = emptyList(),
    val selectedSubtitleId: String? = null,
    val nextEpisode: MediaItem? = null,
    val nextEpisodeDismissed: Boolean = false,
    val nextEpisodeCountdownSec: Int? = null,
    val controlsVisible: Boolean = true,
    val activeDrawer: PlayerDrawer = PlayerDrawer.NONE,
    val toastMessage: String? = null,
) {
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
    initialItemId: String,
    initialStartPositionMs: Long,
    initialAutoPlay: Boolean,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var progressJob: Job? = null
    private var nextEpCountdownJob: Job? = null
    private var toastJob: Job? = null

    private var startedReported = false
    private var hlsFallbackAttempted = false
    private var pendingInitialSeekMs = 0L
    private var hasStartedOrSeeked = false
    private var stopReportedForSessionId: String = ""

    companion object {
        private val reportingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private const val PROGRESS_INTERVAL_MS = 10_000L
    }

    init {
        viewModelScope.launch {
            syncPlayManager.commands.collect { cmd ->
                if (cmd is SyncPlayPlayerCommand.SwitchItem) {
                    loadItem(
                        itemId = cmd.jellyfinItemId,
                        overrideStartMs = cmd.startPositionMs,
                        autoPlayOnLoad = cmd.autoPlay,
                    )
                }
            }
        }
        viewModelScope.launch {
            syncPlayManager.toasts.collect { msg ->
                showToast(msg)
            }
        }
        loadItem(
            itemId = initialItemId,
            overrideStartMs = initialStartPositionMs.takeIf { it >= 0L },
            autoPlayOnLoad = initialAutoPlay,
        )
    }

    fun loadItem(
        itemId: String,
        overrideStartMs: Long? = null,
        autoPlayOnLoad: Boolean = true,
    ) {
        reportStopSync()
        loadJob?.cancel()
        progressJob?.cancel()
        nextEpCountdownJob?.cancel()

        startedReported = false
        hlsFallbackAttempted = false
        pendingInitialSeekMs = 0L
        hasStartedOrSeeked = false
        stopReportedForSessionId = ""

        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    loading = true,
                    error = null,
                    isEnded = false,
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
                    val item = res.data
                    val playSessionId = UUID.randomUUID().toString().replace("-", "")
                    val startMs = overrideStartMs?.coerceAtLeast(0L)
                        ?: if (item.played) 0L else Formatters.ticksToMs(item.playbackPositionTicks)
                    val durationMs = Formatters.ticksToMs(item.runtimeTicks)

                    val audioTracks = item.audioStreams.map { s ->
                        PlayerAudioTrack(
                            streamIndex = s.index,
                            label = s.label,
                            language = s.language,
                            codec = s.codec,
                            isDefault = s.isDefault,
                        )
                    }
                    val defaultAudio = audioTracks.firstOrNull { it.isDefault } ?: audioTracks.firstOrNull()

                    val subtitleTracks = item.subtitleStreams
                        .filter { it.isTextSubtitle || it.isExternal || isLikelyTextCodec(it.codec) }
                        .map { s ->
                            PlayerSubtitleTrack(
                                id = "sub:${s.index}",
                                streamIndex = s.index,
                                label = s.label,
                                language = s.language,
                                deliveryUri = jellyfinApi.subtitleVttUrl(item.id, item.mediaSourceId, s),
                                isExternal = s.isExternal,
                                isDefault = s.isDefault,
                                isForced = s.isForced,
                                isTextSubtitle = s.isTextSubtitle || isLikelyTextCodec(s.codec),
                            )
                        }
                    val defaultSub = subtitleTracks.firstOrNull { it.isDefault }?.id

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
                            selectedAudioIndex = defaultAudio?.streamIndex,
                            subtitleTracks = subtitleTracks,
                            selectedSubtitleId = defaultSub,
                            isBuffering = true,
                        )
                    }

                    startPeriodicProgressReporting()
                    if (item.isEpisode && !item.seriesId.isNullOrBlank()) {
                        fetchNextEpisode(item)
                    }
                }
            }
        }
    }

    private fun fetchNextEpisode(currentEp: MediaItem) {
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
            val next = if (idx >= 0 && idx + 1 < sorted.size) sorted[idx + 1] else null
            _uiState.update { it.copy(nextEpisode = next) }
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

    fun selectAudioTrack(streamIndex: Int) {
        val st = _uiState.value
        val item = st.item ?: return
        if (st.selectedAudioIndex == streamIndex) {
            closeDrawer()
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
                    activeDrawer = PlayerDrawer.NONE,
                )
            }
        } else {
            _uiState.update { it.copy(selectedAudioIndex = streamIndex, activeDrawer = PlayerDrawer.NONE) }
        }
        showToast("Audio track updated")
    }

    fun selectSubtitleTrack(subtitleId: String?) {
        _uiState.update { it.copy(selectedSubtitleId = subtitleId, activeDrawer = PlayerDrawer.NONE) }
        showToast(if (subtitleId == null) "Subtitles off" else "Subtitles updated")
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
        if (!startedReported && isPlaying && canPersistPosition(updated)) {
            startedReported = true
            sendStartNow(updated)
        }

        if (prev.isPlaying && !isPlaying && !isEnded && canPersistPosition(updated)) {
            sendProgressNow(eventName = "pause", isPaused = true)
        } else if (!prev.isPlaying && isPlaying && startedReported && canPersistPosition(updated)) {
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
                delay(PROGRESS_INTERVAL_MS)
                val st = _uiState.value
                if (st.isPlaying && canPersistPosition(st)) {
                    sendProgressNow(eventName = "timeupdate", isPaused = false)
                }
            }
        }
    }

    private fun canPersistPosition(st: PlayerUiState): Boolean {
        if (st.item == null || st.playSessionId.isBlank()) return false
        if (pendingInitialSeekMs > 0L && !hasStartedOrSeeked) return false
        if (st.currentPositionMs <= 0L && !hasStartedOrSeeked && !st.isEnded) return false
        return true
    }

    private fun sendStartNow(st: PlayerUiState) {
        val item = st.item ?: return
        val req = JfPlaybackStartRequest(
            itemId = item.id,
            mediaSourceId = item.mediaSourceId,
            playSessionId = st.playSessionId,
            positionTicks = Formatters.msToTicks(st.currentPositionMs),
            isPaused = !st.isPlaying,
            playMethod = if (st.isHls) "Transcode" else "DirectPlay",
            audioStreamIndex = st.selectedAudioIndex,
            subtitleStreamIndex = st.subtitleTracks.firstOrNull { it.id == st.selectedSubtitleId }?.streamIndex,
        )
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
        val req = JfPlaybackProgressRequest(
            itemId = item.id,
            mediaSourceId = item.mediaSourceId,
            playSessionId = st.playSessionId,
            positionTicks = Formatters.msToTicks(st.currentPositionMs),
            isPaused = isPaused,
            playMethod = if (st.isHls) "Transcode" else "DirectPlay",
            eventName = eventName,
            audioStreamIndex = st.selectedAudioIndex,
            subtitleStreamIndex = st.subtitleTracks.firstOrNull { it.id == st.selectedSubtitleId }?.streamIndex,
        )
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
        reportStopSync()
        syncPlayManager.setPlayerActive(false)
        super.onCleared()
    }

    private fun isLikelyTextCodec(codec: String): Boolean {
        val c = codec.trim().lowercase()
        return c in setOf("subrip", "srt", "webvtt", "vtt", "ass", "ssa", "mov_text", "tx3g", "text")
    }
}
