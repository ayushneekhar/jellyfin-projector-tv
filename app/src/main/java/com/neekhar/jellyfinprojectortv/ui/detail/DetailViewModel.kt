package com.neekhar.jellyfinprojectortv.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfResult
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.jellyfin.PlaybackStateSyncEvent
import com.neekhar.jellyfinprojectortv.data.jellyfin.PlaybackStateSyncPhase
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DetailUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val item: MediaItem? = null,
    val selectedMediaSourceId: String? = null,
    val seasons: List<MediaItem> = emptyList(),
    val selectedSeasonId: String? = null,
    val episodes: List<MediaItem> = emptyList(),
    val allSeriesEpisodes: List<MediaItem> = emptyList(),
    val loadingEpisodes: Boolean = false,
    val similarItems: List<MediaItem> = emptyList(),
    val togglingWatched: Boolean = false,
    val toastMessage: String? = null,
) {
    /**
     * Playable target for the hero Play / Watch Together button:
     * - For Movie/Episode: the item itself.
     * - For Series: first in-progress episode, else first unplayed episode, else first episode.
     */
    val primaryPlayable: MediaItem?
        get() {
            val it = item ?: return null
            if (it.isPlayable) return it
            val pool = allSeriesEpisodes.ifEmpty { episodes }
            if (pool.isEmpty()) return null
            return pool.firstOrNull { ep -> ep.playbackPositionTicks > 0L && !ep.played }
                ?: pool.firstOrNull { ep -> !ep.played }
                ?: pool.firstOrNull()
        }

    fun resolvedMediaSourceId(playable: MediaItem): String? {
        if (playable.mediaSources.isEmpty()) return null
        val chosen = selectedMediaSourceId?.takeIf { sid ->
            playable.mediaSources.any { it.id.equals(sid, ignoreCase = true) }
        }
        return chosen ?: playable.mediaSources.firstOrNull()?.id
    }
}

internal fun applyPlaybackSyncEvent(
    state: DetailUiState,
    event: PlaybackStateSyncEvent,
): DetailUiState {
    fun patch(media: MediaItem): MediaItem =
        if (media.id.equals(event.itemId, ignoreCase = true)) {
            media.copy(
                played = event.played,
                playbackPositionTicks = event.playbackPositionTicks,
            )
        } else {
            media
        }

    val updatedItem = state.item?.let(::patch)
    val updatedAllEps = if (state.allSeriesEpisodes.isEmpty()) {
        state.allSeriesEpisodes
    } else {
        state.allSeriesEpisodes.map(::patch)
    }
    val updatedEps = if (state.episodes.isEmpty()) {
        state.episodes
    } else {
        state.episodes.map(::patch)
    }
    return state.copy(
        item = updatedItem,
        allSeriesEpisodes = updatedAllEps,
        episodes = updatedEps,
    )
}

class DetailViewModel(
    private val jellyfinApi: JellyfinApiClient,
    private val itemId: String,
    private val onWatchedChanged: (() -> Unit)? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DetailUiState())
    val uiState: StateFlow<DetailUiState> = _uiState.asStateFlow()

    private var refreshJob: Job? = null
    private var episodeJob: Job? = null
    private var toastJob: Job? = null

    init {
        load()
        viewModelScope.launch {
            jellyfinApi.playbackStateEvents.collect { event ->
                val curItem = _uiState.value.item
                val matchesItem = event.itemId.equals(itemId, ignoreCase = true)
                val matchesSeries = !event.seriesId.isNullOrBlank() && (
                    event.seriesId.equals(itemId, ignoreCase = true) ||
                        event.seriesId.equals(curItem?.seriesId, ignoreCase = true)
                    )
                if (!matchesItem && !matchesSeries) return@collect
                _uiState.update { applyPlaybackSyncEvent(it, event) }
                if (event.phase == PlaybackStateSyncPhase.COMMITTED) {
                    refreshQuietly()
                }
            }
        }
    }

    fun load() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = null) }
            when (val res = jellyfinApi.getItem(itemId)) {
                is JfResult.Err -> {
                    _uiState.update { it.copy(loading = false, error = res.message) }
                }
                is JfResult.Ok -> {
                    val item = jellyfinApi.applyPendingPlaybackState(res.data)
                    _uiState.update { it.copy(loading = false, item = item, error = null) }
                    loadSimilarItems(if (item.isEpisode && !item.seriesId.isNullOrBlank()) item.seriesId else item.id)
                    if (item.isPlayable) {
                        viewModelScope.launch { jellyfinApi.prefetchPlaybackContext(item.id) }
                    }
                    if (item.isSeries) {
                        loadSeriesStructure(item.id)
                    } else if (item.isEpisode && !item.seriesId.isNullOrBlank()) {
                        loadSeriesStructure(item.seriesId, preferredSeasonId = item.seasonId)
                    }
                }
            }
        }
    }

    /**
     * Re-syncs item & episode resume/watched state when returning to an already-loaded Detail screen
     * (without flashing a full-screen loading spinner).
     */
    fun refreshOnReenter() {
        val st = _uiState.value
        if (st.item != null && !st.loading) {
            refreshQuietly()
        }
    }

    fun refreshQuietly() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            when (val res = jellyfinApi.getItem(itemId, useCache = false)) {
                is JfResult.Ok -> {
                    val item = jellyfinApi.applyPendingPlaybackState(res.data)
                    _uiState.update { it.copy(loading = false, item = item, error = null) }
                    if (item.isSeries) {
                        loadSeriesStructure(
                            seriesId = item.id,
                            preferredSeasonId = _uiState.value.selectedSeasonId,
                            quiet = true,
                        )
                    } else if (item.isEpisode && !item.seriesId.isNullOrBlank()) {
                        loadSeriesStructure(
                            seriesId = item.seriesId,
                            preferredSeasonId = _uiState.value.selectedSeasonId ?: item.seasonId,
                            quiet = true,
                        )
                    }
                }
                is JfResult.Err -> Unit
            }
        }
    }

    private fun loadSimilarItems(targetId: String) {
        viewModelScope.launch {
            when (val res = jellyfinApi.getSimilarItems(targetId, limit = 12)) {
                is JfResult.Ok -> {
                    val filtered = res.data.filterNot { it.id.equals(itemId, ignoreCase = true) }
                    _uiState.update { it.copy(similarItems = filtered) }
                }
                is JfResult.Err -> Unit
            }
        }
    }

    private fun loadSeriesStructure(
        seriesId: String,
        preferredSeasonId: String? = null,
        quiet: Boolean = false,
    ) {
        viewModelScope.launch {
            if (!quiet) {
                _uiState.update { it.copy(loadingEpisodes = true) }
            }
            val seasonsRes = jellyfinApi.getSeasons(seriesId)
            val allEpsRes = jellyfinApi.getEpisodes(seriesId)
            val seasons = (seasonsRes as? JfResult.Ok)?.data.orEmpty()
            val allEps = (allEpsRes as? JfResult.Ok)?.data.orEmpty()
                .map { jellyfinApi.applyPendingPlaybackState(it) }

            val defaultSeason = preferredSeasonId?.takeIf { id -> seasons.any { it.id == id } }
                ?: allEps.firstOrNull { it.playbackPositionTicks > 0L && !it.played }?.seasonId
                ?: allEps.firstOrNull { !it.played }?.seasonId
                ?: seasons.firstOrNull { (it.indexNumber ?: 1) > 0 }?.id
                ?: seasons.firstOrNull()?.id

            val filtered = if (defaultSeason != null) {
                allEps.filter { it.seasonId == defaultSeason }
            } else {
                allEps
            }

            _uiState.update {
                it.copy(
                    seasons = seasons,
                    selectedSeasonId = defaultSeason,
                    allSeriesEpisodes = allEps,
                    episodes = filtered.ifEmpty { allEps },
                    loadingEpisodes = false,
                )
            }
            val nextTarget = _uiState.value.primaryPlayable
            if (nextTarget != null && nextTarget.id != itemId) {
                viewModelScope.launch { jellyfinApi.prefetchPlaybackContext(nextTarget.id) }
            }
        }
    }

    fun selectMediaSource(sourceId: String) {
        _uiState.update { it.copy(selectedMediaSourceId = sourceId) }
    }

    fun toggleWatched() {
        val current = _uiState.value.item ?: return
        if (_uiState.value.togglingWatched) return
        val targetPlayed = !current.played
        viewModelScope.launch {
            _uiState.update { it.copy(togglingWatched = true) }
            when (jellyfinApi.setPlayed(current.id, targetPlayed)) {
                is JfResult.Ok -> {
                    val updatedItem = current.copy(
                        played = targetPlayed,
                        playbackPositionTicks = if (targetPlayed) 0L else current.playbackPositionTicks,
                    )
                    _uiState.update { it.copy(item = updatedItem, togglingWatched = false) }
                    if (current.isSeries) {
                        loadSeriesStructure(current.id, preferredSeasonId = _uiState.value.selectedSeasonId)
                    }
                    showToast(if (targetPlayed) "Marked as watched" else "Marked as unwatched")
                    onWatchedChanged?.invoke()
                }
                is JfResult.Err -> {
                    _uiState.update { it.copy(togglingWatched = false) }
                    showToast("Could not update watched status")
                }
            }
        }
    }

    fun showToast(message: String) {
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            _uiState.update { it.copy(toastMessage = message) }
            delay(2_400L)
            _uiState.update { if (it.toastMessage == message) it.copy(toastMessage = null) else it }
        }
    }

    fun selectSeason(seasonId: String) {
        val st = _uiState.value
        if (st.selectedSeasonId == seasonId) return
        val cached = st.allSeriesEpisodes.filter { it.seasonId == seasonId }
        if (cached.isNotEmpty()) {
            _uiState.update { it.copy(selectedSeasonId = seasonId, episodes = cached) }
            return
        }
        val seriesId = st.item?.let { if (it.isSeries) it.id else it.seriesId } ?: return
        episodeJob?.cancel()
        episodeJob = viewModelScope.launch {
            _uiState.update { it.copy(selectedSeasonId = seasonId, loadingEpisodes = true) }
            when (val res = jellyfinApi.getEpisodes(seriesId, seasonId)) {
                is JfResult.Ok -> {
                    _uiState.update { it.copy(episodes = res.data, loadingEpisodes = false) }
                }
                is JfResult.Err -> {
                    _uiState.update { it.copy(loadingEpisodes = false) }
                }
            }
        }
    }
}
