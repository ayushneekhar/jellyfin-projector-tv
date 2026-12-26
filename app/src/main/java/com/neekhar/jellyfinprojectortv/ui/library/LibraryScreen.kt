package com.neekhar.jellyfinprojectortv.ui.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import com.neekhar.jellyfinprojectortv.core.ui.RequestInitialFocus
import com.neekhar.jellyfinprojectortv.core.ui.TvButton
import com.neekhar.jellyfinprojectortv.core.ui.TvButtonVariant
import com.neekhar.jellyfinprojectortv.core.ui.TvNavPill
import com.neekhar.jellyfinprojectortv.core.ui.TvPosterCard
import com.neekhar.jellyfinprojectortv.core.ui.rememberNetflixPivotBringIntoViewSpec
import com.neekhar.jellyfinprojectortv.core.ui.rememberTvVerticalPaddedBringIntoViewSpec
import com.neekhar.jellyfinprojectortv.core.ui.requestFocusWithRetry
import com.neekhar.jellyfinprojectortv.data.jellyfin.LibrarySort
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenItem: (MediaItem) -> Unit,
    focusRestoreKey: Int = 0,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val firstGridItemFocus = remember { FocusRequester() }
    val selectedFilterFocus = remember { FocusRequester() }
    val errorRetryFocus = remember { FocusRequester() }

    var hasFocusedInitialGrid by remember { mutableStateOf(false) }
    var libraryHasFocus by remember { mutableStateOf(false) }
    var gridHasFocus by remember { mutableStateOf(false) }

    val selectedLibExists = state.selectedLibraryId != null &&
        state.libraries.any { it.id == state.selectedLibraryId }

    LaunchedEffect(state.loading, state.items.firstOrNull()?.id, state.error) {
        when {
            !state.loading && state.items.isNotEmpty() && !hasFocusedInitialGrid -> {
                if (firstGridItemFocus.requestFocusWithRetry(isTargetFocused = { gridHasFocus })) {
                    hasFocusedInitialGrid = true
                }
            }
            !state.loading && state.items.isEmpty() && state.error.isNullOrBlank() && !libraryHasFocus -> {
                selectedFilterFocus.requestFocusWithRetry(isTargetFocused = { libraryHasFocus })
            }
            state.loading && !libraryHasFocus && !hasFocusedInitialGrid -> {
                selectedFilterFocus.requestFocusWithRetry(isTargetFocused = { libraryHasFocus })
            }
        }
    }

    LaunchedEffect(focusRestoreKey) {
        if (focusRestoreKey > 0) {
            when {
                !state.loading && state.items.isNotEmpty() -> {
                    firstGridItemFocus.requestFocusWithRetry(isTargetFocused = { gridHasFocus })
                }
                !state.loading && !state.error.isNullOrBlank() -> {
                    errorRetryFocus.requestFocusWithRetry(isTargetFocused = { libraryHasFocus })
                }
                else -> {
                    selectedFilterFocus.requestFocusWithRetry(isTargetFocused = { libraryHasFocus })
                }
            }
        }
    }

    val filterPivotSpec = rememberNetflixPivotBringIntoViewSpec(pivotOffset = 6.dp)
    val gridBringIntoViewSpec = rememberTvVerticalPaddedBringIntoViewSpec(
        topClearance = 24.dp,
        bottomClearance = 40.dp,
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .onFocusChanged { libraryHasFocus = it.hasFocus },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Library filter & sort bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 40.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides filterPivotSpec) {
                LazyRow(
                    contentPadding = PaddingValues(start = 6.dp, end = 120.dp, top = 4.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .wrapContentHeight(),
                ) {
                    item(key = "all") {
                        TvNavPill(
                            label = "All",
                            selected = state.selectedLibraryId == null,
                            onClick = { viewModel.selectLibrary(null) },
                            modifier = if (!selectedLibExists) {
                                Modifier.focusRequester(selectedFilterFocus)
                            } else {
                                Modifier
                            },
                        )
                    }
                    items(state.libraries, key = { it.id }) { lib ->
                        TvNavPill(
                            label = lib.name,
                            selected = state.selectedLibraryId == lib.id,
                            onClick = { viewModel.selectLibrary(lib.id) },
                            modifier = if (state.selectedLibraryId == lib.id) {
                                Modifier.focusRequester(selectedFilterFocus)
                            } else {
                                Modifier
                            },
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .width(1.dp)
                        .height(16.dp)
                        .background(TvColors.hairline),
                )
                LibrarySort.entries.forEach { sort ->
                    TvNavPill(
                        label = sort.label,
                        selected = state.selectedSort == sort,
                        onClick = { viewModel.selectSort(sort) },
                    )
                }
            }
        }

        when {
            state.loading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = TvColors.accent,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
            !state.error.isNullOrBlank() -> {
                RequestInitialFocus(
                    focusRequester = errorRetryFocus,
                    enabled = true,
                    key1 = "library_error",
                    key2 = focusRestoreKey,
                    isTargetFocused = { libraryHasFocus },
                )
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(text = state.error!!, color = TvColors.bad, fontSize = 14.5.sp)
                        TvButton(
                            label = "Retry",
                            onClick = { viewModel.loadItems() },
                            variant = TvButtonVariant.Primary,
                            icon = Icons.Rounded.Refresh,
                            modifier = Modifier.focusRequester(errorRetryFocus),
                        )
                    }
                }
            }
            state.items.isEmpty() -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No items in this library",
                        color = TvColors.textDim,
                        fontSize = 15.sp,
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
                        modifier = Modifier
                            .fillMaxSize()
                            .onFocusChanged { gridHasFocus = it.hasFocus },
                    ) {
                        itemsIndexed(state.items, key = { _, it -> it.id }) { idx, item ->
                            TvPosterCard(
                                item = item,
                                onClick = { onOpenItem(item) },
                                width = 148.dp,
                                focusRequester = if (idx == 0) firstGridItemFocus else null,
                            )
                        }
                    }
                }
            }
        }
    }
}
