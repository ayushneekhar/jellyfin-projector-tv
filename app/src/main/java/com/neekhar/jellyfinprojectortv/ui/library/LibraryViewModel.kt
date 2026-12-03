package com.neekhar.jellyfinprojectortv.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfResult
import com.neekhar.jellyfinprojectortv.data.jellyfin.LibrarySort
import com.neekhar.jellyfinprojectortv.data.jellyfin.LibraryView
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LibraryUiState(
    val libraries: List<LibraryView> = emptyList(),
    val selectedLibraryId: String? = null,
    val selectedSort: LibrarySort = LibrarySort.RECENT,
    val items: List<MediaItem> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
)

class LibraryViewModel(
    private val jellyfinApi: JellyfinApiClient,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    fun setLibraries(libraries: List<LibraryView>, selectLibraryId: String? = null) {
        val currentSel = selectLibraryId ?: _uiState.value.selectedLibraryId ?: libraries.firstOrNull()?.id
        val changed = libraries != _uiState.value.libraries || currentSel != _uiState.value.selectedLibraryId
        _uiState.update {
            it.copy(
                libraries = libraries,
                selectedLibraryId = currentSel,
            )
        }
        if (changed || _uiState.value.items.isEmpty()) {
            loadItems()
        }
    }

    fun selectLibrary(libraryId: String?) {
        if (_uiState.value.selectedLibraryId == libraryId && _uiState.value.items.isNotEmpty()) return
        _uiState.update { it.copy(selectedLibraryId = libraryId) }
        loadItems()
    }

    fun selectSort(sort: LibrarySort) {
        if (_uiState.value.selectedSort == sort) return
        _uiState.update { it.copy(selectedSort = sort) }
        loadItems()
    }

    fun loadItems() {
        loadJob?.cancel()
        val st = _uiState.value
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = null) }
            when (val res = jellyfinApi.getLibraryItems(parentId = st.selectedLibraryId, sort = st.selectedSort)) {
                is JfResult.Ok -> {
                    _uiState.update {
                        it.copy(
                            loading = false,
                            error = null,
                            items = res.data,
                        )
                    }
                }
                is JfResult.Err -> {
                    _uiState.update {
                        it.copy(
                            loading = false,
                            error = res.message,
                        )
                    }
                }
            }
        }
    }
}
