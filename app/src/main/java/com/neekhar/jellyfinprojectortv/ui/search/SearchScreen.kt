package com.neekhar.jellyfinprojectortv.ui.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import com.neekhar.jellyfinprojectortv.core.ui.TvButton
import com.neekhar.jellyfinprojectortv.core.ui.TvButtonVariant
import com.neekhar.jellyfinprojectortv.core.ui.TvPosterCard
import com.neekhar.jellyfinprojectortv.core.ui.rememberTvVerticalPaddedBringIntoViewSpec
import com.neekhar.jellyfinprojectortv.core.ui.requestFocusWithRetry
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.ui.login.tvTextFieldColors

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    onOpenItem: (MediaItem) -> Unit,
    focusRestoreKey: Int = 0,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val searchFieldFocus = remember { FocusRequester() }
    val firstResultFocus = remember { FocusRequester() }
    var searchFieldHasFocus by remember { mutableStateOf(false) }

    // Always land initial focus directly on the Search input (never leave focus stuck in Top Nav Bar)
    LaunchedEffect(focusRestoreKey) {
        searchFieldFocus.requestFocusWithRetry(isTargetFocused = { searchFieldHasFocus })
    }

    val gridBringIntoViewSpec = rememberTvVerticalPaddedBringIntoViewSpec(
        topClearance = 24.dp,
        bottomClearance = 40.dp,
    )

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 40.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::onQueryChange,
                singleLine = true,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = TvColors.textDim,
                    )
                },
                placeholder = {
                    Text("Search movies, shows, episodes…", color = TvColors.textFaint)
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { viewModel.submitSearch() }),
                colors = tvTextFieldColors(),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(searchFieldFocus)
                    .onFocusChanged { searchFieldHasFocus = it.hasFocus },
            )
            TvButton(
                label = "Search",
                onClick = { viewModel.submitSearch() },
                variant = TvButtonVariant.Primary,
                icon = Icons.Rounded.Search,
            )
            if (state.query.isNotEmpty()) {
                TvButton(
                    label = "Clear",
                    onClick = { viewModel.clear() },
                    variant = TvButtonVariant.Secondary,
                    icon = Icons.Rounded.Clear,
                )
            }
        }

        when {
            state.searching -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = TvColors.accent,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            !state.error.isNullOrBlank() -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = state.error!!, color = TvColors.bad, fontSize = 14.5.sp)
                }
            }
            state.hasSearched && state.results.isEmpty() -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No results for \"${state.query.trim()}\"",
                        color = TvColors.textDim,
                        fontSize = 15.sp,
                    )
                }
            }
            !state.hasSearched -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Type a title to search your Jellyfin server",
                        color = TvColors.textFaint,
                        fontSize = 14.5.sp,
                    )
                }
            }
            else -> {
                CompositionLocalProvider(LocalBringIntoViewSpec provides gridBringIntoViewSpec) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 142.dp),
                        contentPadding = PaddingValues(horizontal = 40.dp, vertical = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(state.results, key = { _, it -> it.id }) { idx, item ->
                            TvPosterCard(
                                item = item,
                                onClick = { onOpenItem(item) },
                                width = 148.dp,
                                focusRequester = if (idx == 0) firstResultFocus else null,
                            )
                        }
                    }
                }
            }
        }
    }
}
