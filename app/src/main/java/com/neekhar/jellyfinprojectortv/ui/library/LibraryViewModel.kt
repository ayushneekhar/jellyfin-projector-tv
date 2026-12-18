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

import java.util.Locale

internal fun isBoxSetOrCollectionsLibrary(library: LibraryView): Boolean {
    val ct = library.collectionType.trim().lowercase(Locale.US)
    val name = library.name.trim().lowercase(Locale.US)
    return ct == "boxsets" || name == "collections"
}

/**
 * Ranks libraries for automatic default landing when opening the top Library tab:
 * 1. Populated / unknown-count libraries always come before known-empty (`itemCount == 0`) libraries.
 * 2. Prefers `movies` > `tvshows` > other video libraries > `boxsets` / `Collections`.
 * 3. Preserves original Jellyfin view order among equal-priority libraries.
 */
internal fun rankDefaultLibraryCandidates(libraries: List<LibraryView>): List<LibraryView> {
    if (libraries.size <= 1) return libraries
    return libraries
        .withIndex()
        .sortedWith(
            compareBy<IndexedValue<LibraryView>>(
                { if (it.value.itemCount == 0) 1 else 0 },
                {
                    val ct = it.value.collectionType.trim().lowercase(Locale.US)
                    when {
                        ct == "movies" -> 0
                        ct == "tvshows" -> 1
                        isBoxSetOrCollectionsLibrary(it.value) -> 3
                        else -> 2
                    }
                },
                { if ((it.value.itemCount ?: 0) > 0) 0 else 1 },
                { it.index },
            ),
        )
        .map { it.value }
}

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
    private var userExplicitlySelectedLibrary: Boolean = false

    fun setLibraries(libraries: List<LibraryView>, selectLibraryId: String? = null) {
        val prev = _uiState.value

        if (selectLibraryId != null) {
            userExplicitlySelectedLibrary = true
            val changed = libraries != prev.libraries || selectLibraryId != prev.selectedLibraryId
            _uiState.update {
                it.copy(
                    libraries = libraries,
                    selectedLibraryId = selectLibraryId,
                )
            }
            if (changed || prev.items.isEmpty()) {
                loadItems()
            }
            return
        }

        if (userExplicitlySelectedLibrary) {
            val existingValid = prev.selectedLibraryId == null ||
                libraries.any { it.id == prev.selectedLibraryId }
            if (existingValid) {
                val changed = libraries != prev.libraries
                _uiState.update { it.copy(libraries = libraries) }
                if (changed && prev.items.isEmpty() && !prev.loading) {
                    loadItems()
                }
                return
            }
            // Previously chosen library disappeared from server — fall back to smart default
            userExplicitlySelectedLibrary = false
        }

        val currentSelValidAndPopulated = prev.selectedLibraryId != null &&
            libraries.any { it.id == prev.selectedLibraryId } &&
            prev.items.isNotEmpty()
        if (currentSelValidAndPopulated) {
            _uiState.update { it.copy(libraries = libraries) }
            return
        }

        val ranked = rankDefaultLibraryCandidates(libraries)
        val initialCandidateId = ranked.firstOrNull()?.id
        _uiState.update {
            it.copy(
                libraries = libraries,
                selectedLibraryId = initialCandidateId,
            )
        }
        if (ranked.isEmpty()) {
            loadItems()
        } else {
            loadDefaultNonEmptyLibrary(ranked)
        }
    }

    fun selectLibrary(libraryId: String?) {
        userExplicitlySelectedLibrary = true
        if (_uiState.value.selectedLibraryId == libraryId &&
            _uiState.value.items.isNotEmpty() &&
            _uiState.value.error == null
        ) {
            return
        }
        _uiState.update { it.copy(selectedLibraryId = libraryId) }
        loadItems()
    }

    fun selectSort(sort: LibrarySort) {
        if (_uiState.value.selectedSort == sort) return
        _uiState.update { it.copy(selectedSort = sort) }
        loadItems()
    }

    private fun loadDefaultNonEmptyLibrary(candidates: List<LibraryView>) {
        loadJob?.cancel()
        val sort = _uiState.value.selectedSort
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = null) }
            var firstError: String? = null
            var hadAnySuccess = false

            for (candidate in candidates) {
                when (val res = jellyfinApi.getLibraryItems(parentId = candidate.id, sort = sort)) {
                    is JfResult.Ok -> {
                        hadAnySuccess = true
                        if (res.data.isNotEmpty()) {
                            _uiState.update {
                                it.copy(
                                    selectedLibraryId = candidate.id,
                                    items = res.data,
                                    loading = false,
                                    error = null,
                                )
                            }
                            return@launch
                        }
                    }
                    is JfResult.Err -> {
                        if (firstError == null) firstError = res.message
                    }
                }
            }

            // If all individual libraries returned empty, check "All" before showing an empty state.
            if (hadAnySuccess) {
                val allRes = jellyfinApi.getLibraryItems(parentId = null, sort = sort)
                if (allRes is JfResult.Ok && allRes.data.isNotEmpty()) {
                    _uiState.update {
                        it.copy(
                            selectedLibraryId = null,
                            items = allRes.data,
                            loading = false,
                            error = null,
                        )
                    }
                    return@launch
                }
            }

            _uiState.update {
                it.copy(
                    selectedLibraryId = candidates.firstOrNull()?.id,
                    items = emptyList(),
                    loading = false,
                    error = if (hadAnySuccess) null else firstError,
                )
            }
        }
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
