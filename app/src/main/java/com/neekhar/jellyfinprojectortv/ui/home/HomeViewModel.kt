package com.neekhar.jellyfinprojectortv.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neekhar.jellyfinprojectortv.data.jellyfin.HomeFeed
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val feed: HomeFeed = HomeFeed(),
)

class HomeViewModel(
    private val jellyfinApi: JellyfinApiClient,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = null) }
            when (val res = jellyfinApi.getHomeFeed()) {
                is JfResult.Ok -> {
                    _uiState.update {
                        it.copy(
                            loading = false,
                            error = null,
                            feed = res.data,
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
