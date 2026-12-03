package com.neekhar.jellyfinprojectortv.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfResult
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val searching: Boolean = false,
    val hasSearched: Boolean = false,
    val results: List<MediaItem> = emptyList(),
    val error: String? = null,
)

class SearchViewModel(
    private val jellyfinApi: JellyfinApiClient,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    fun onQueryChange(newQuery: String) {
        _uiState.update { it.copy(query = newQuery, error = null) }
        searchJob?.cancel()
        val clean = newQuery.trim()
        if (clean.isEmpty()) {
            _uiState.update {
                it.copy(searching = false, hasSearched = false, results = emptyList(), error = null)
            }
            return
        }
        searchJob = viewModelScope.launch {
            delay(320L)
            executeSearch(clean)
        }
    }

    fun submitSearch() {
        searchJob?.cancel()
        val clean = _uiState.value.query.trim()
        if (clean.isEmpty()) return
        searchJob = viewModelScope.launch {
            executeSearch(clean)
        }
    }

    fun clear() {
        searchJob?.cancel()
        _uiState.value = SearchUiState()
    }

    private suspend fun executeSearch(query: String) {
        _uiState.update { it.copy(searching = true, error = null) }
        when (val res = jellyfinApi.searchItems(query)) {
            is JfResult.Ok -> {
                _uiState.update {
                    it.copy(
                        searching = false,
                        hasSearched = true,
                        results = res.data,
                        error = null,
                    )
                }
            }
            is JfResult.Err -> {
                _uiState.update {
                    it.copy(
                        searching = false,
                        hasSearched = true,
                        error = res.message,
                    )
                }
            }
        }
    }
}
