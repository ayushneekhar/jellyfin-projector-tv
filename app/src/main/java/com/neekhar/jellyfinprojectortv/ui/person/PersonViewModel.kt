package com.neekhar.jellyfinprojectortv.ui.person

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neekhar.jellyfinprojectortv.data.jellyfin.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PersonUiState(
    val loading: Boolean = true,
    val details: PersonDetails? = null,
    val rails: List<FilmographyRail> = emptyList(),
    val error: String? = null,
)

class PersonViewModel(private val api: JellyfinApiClient, private val personId: String) : ViewModel() {
    private val state = MutableStateFlow(PersonUiState())
    val uiState = state.asStateFlow()

    init { load() }

    fun load() {
        state.value = PersonUiState()
        viewModelScope.launch {
            val profile = async(Dispatchers.IO) { api.getPersonDetails(personId) }
            val credits = async(Dispatchers.IO) { api.getPersonFilmography(personId) }
            val details = (profile.await() as? JfResult.Ok)?.data
            val rails = (credits.await() as? JfResult.Ok)?.data
            state.value = PersonUiState(
                loading = false,
                details = details,
                rails = rails.orEmpty(),
                error = when {
                    details == null && rails == null -> "Couldn’t load this person."
                    details == null -> "Couldn’t load the biography."
                    rails == null -> "Couldn’t load the filmography."
                    else -> null
                },
            )
        }
    }
}
