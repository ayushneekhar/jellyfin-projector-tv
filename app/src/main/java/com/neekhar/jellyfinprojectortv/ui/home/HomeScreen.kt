package com.neekhar.jellyfinprojectortv.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import com.neekhar.jellyfinprojectortv.core.ui.RequestInitialFocus
import com.neekhar.jellyfinprojectortv.core.ui.SyncPlayStatusBadge
import com.neekhar.jellyfinprojectortv.core.ui.TvButton
import com.neekhar.jellyfinprojectortv.core.ui.TvButtonVariant
import com.neekhar.jellyfinprojectortv.core.ui.TvLandscapeCard
import com.neekhar.jellyfinprojectortv.core.ui.TvPosterCard
import com.neekhar.jellyfinprojectortv.core.ui.TvSectionHeader
import com.neekhar.jellyfinprojectortv.core.ui.requestFocusWithRetry
import com.neekhar.jellyfinprojectortv.data.jellyfin.LibraryView
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayHelpers
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayUiState

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    syncPlayState: SyncPlayUiState,
    onOpenItem: (MediaItem) -> Unit,
    onPlayItemDirect: (MediaItem) -> Unit,
    onOpenLibrary: (LibraryView) -> Unit,
    onOpenSyncPlayPanel: () -> Unit,
    onJoinGroup: (String) -> Unit,
    focusRestoreKey: Int = 0,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val initialFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val emptyRefreshFocus = remember { FocusRequester() }

    var hasClaimedInitialFocus by remember { mutableStateOf(false) }
    var homeContentHasFocus by remember { mutableStateOf(false) }

    val hasAnyRail = state.feed.continueWatching.isNotEmpty() ||
        state.feed.nextUp.isNotEmpty() ||
        state.feed.recentlyAdded.isNotEmpty() ||
        state.feed.libraries.isNotEmpty()

    val initialTargetKey = remember(
        state.feed.continueWatching.firstOrNull()?.id,
        state.feed.nextUp.firstOrNull()?.id,
        state.feed.recentlyAdded.firstOrNull()?.id,
        state.feed.libraries.firstOrNull()?.id,
        syncPlayState.joined,
        syncPlayState.openGroups.firstOrNull()?.groupId,
    ) {
        when {
            state.feed.continueWatching.isNotEmpty() -> "cw"
            state.feed.nextUp.isNotEmpty() -> "nu"
            state.feed.recentlyAdded.isNotEmpty() -> "ra"
            state.feed.libraries.isNotEmpty() -> "lib"
            syncPlayState.joined || syncPlayState.openGroups.isNotEmpty() -> "syncplay"
            else -> null
        }
    }

    when {
        state.loading && !hasAnyRail -> {
            Box(
                modifier = modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    color = TvColors.accent,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(36.dp),
                )
            }
        }
        !state.error.isNullOrBlank() && !hasAnyRail -> {
            RequestInitialFocus(
                focusRequester = retryFocus,
                enabled = true,
                key1 = "home_error",
                key2 = focusRestoreKey,
            )
            Box(
                modifier = modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = state.error ?: "Could not load library",
                        color = TvColors.bad,
                        fontSize = 15.sp,
                    )
                    TvButton(
                        label = "Retry",
                        onClick = { viewModel.refresh() },
                        variant = TvButtonVariant.Primary,
                        icon = Icons.Rounded.Refresh,
                        modifier = Modifier.focusRequester(retryFocus),
                    )
                }
            }
        }
        initialTargetKey == null -> {
            RequestInitialFocus(
                focusRequester = emptyRefreshFocus,
                enabled = true,
                key1 = "home_empty",
                key2 = focusRestoreKey,
            )
            Box(
                modifier = modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = "No media items found yet",
                        color = TvColors.textDim,
                        fontSize = 15.sp,
                    )
                    TvButton(
                        label = "Refresh",
                        onClick = { viewModel.refresh() },
                        variant = TvButtonVariant.Primary,
                        icon = Icons.Rounded.Refresh,
                        modifier = Modifier.focusRequester(emptyRefreshFocus),
                    )
                }
            }
        }
        else -> {
            LaunchedEffect(initialTargetKey) {
                if (!hasClaimedInitialFocus) {
                    if (initialFocus.requestFocusWithRetry(isTargetFocused = { homeContentHasFocus })) {
                        hasClaimedInitialFocus = true
                    }
                }
            }
            LaunchedEffect(focusRestoreKey) {
                if (focusRestoreKey > 0) {
                    initialFocus.requestFocusWithRetry(isTargetFocused = { homeContentHasFocus })
                }
            }

            LazyColumn(
                modifier = modifier
                    .fillMaxSize()
                    .onFocusChanged { homeContentHasFocus = it.hasFocus },
                contentPadding = PaddingValues(top = 12.dp, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(26.dp),
            ) {
                // Active SyncPlay status or Open Groups quick-join banner
                if (syncPlayState.joined || syncPlayState.openGroups.isNotEmpty()) {
                    item(key = "syncplay_banner") {
                        HomeSyncPlayBanner(
                            syncPlayState = syncPlayState,
                            onOpenSyncPlayPanel = onOpenSyncPlayPanel,
                            onJoinGroup = onJoinGroup,
                            primaryFocusRequester = if (initialTargetKey == "syncplay") initialFocus else null,
                            modifier = Modifier.padding(horizontal = 40.dp),
                        )
                    }
                }

                // Continue Watching
                if (state.feed.continueWatching.isNotEmpty()) {
                    item(key = "continue_watching") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            TvSectionHeader(
                                title = "Continue Watching",
                                trailing = "Select to resume",
                                modifier = Modifier.padding(horizontal = 40.dp),
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 40.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                itemsIndexed(state.feed.continueWatching, key = { _, it -> "cw_${it.id}" }) { idx, item ->
                                    TvLandscapeCard(
                                        item = item,
                                        onClick = { onPlayItemDirect(item) },
                                        focusRequester = if (initialTargetKey == "cw" && idx == 0) initialFocus else null,
                                    )
                                }
                            }
                        }
                    }
                }

                // Next Up
                if (state.feed.nextUp.isNotEmpty()) {
                    item(key = "next_up") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            TvSectionHeader(
                                title = "Next Up",
                                modifier = Modifier.padding(horizontal = 40.dp),
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 40.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                itemsIndexed(state.feed.nextUp, key = { _, it -> "nu_${it.id}" }) { idx, item ->
                                    TvLandscapeCard(
                                        item = item,
                                        onClick = { onPlayItemDirect(item) },
                                        focusRequester = if (initialTargetKey == "nu" && idx == 0) initialFocus else null,
                                    )
                                }
                            }
                        }
                    }
                }

                // Recently Added
                if (state.feed.recentlyAdded.isNotEmpty()) {
                    item(key = "recently_added") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            TvSectionHeader(
                                title = "Recently Added",
                                modifier = Modifier.padding(horizontal = 40.dp),
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 40.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                itemsIndexed(state.feed.recentlyAdded, key = { _, it -> "ra_${it.id}" }) { idx, item ->
                                    TvPosterCard(
                                        item = item,
                                        onClick = { onOpenItem(item) },
                                        focusRequester = if (initialTargetKey == "ra" && idx == 0) initialFocus else null,
                                    )
                                }
                            }
                        }
                    }
                }

                // Libraries quick row
                if (state.feed.libraries.isNotEmpty()) {
                    item(key = "libraries") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            TvSectionHeader(
                                title = "Libraries",
                                modifier = Modifier.padding(horizontal = 40.dp),
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 40.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                itemsIndexed(state.feed.libraries, key = { _, it -> "lib_${it.id}" }) { idx, lib ->
                                    LibraryTile(
                                        library = lib,
                                        onClick = { onOpenLibrary(lib) },
                                        focusRequester = if (initialTargetKey == "lib" && idx == 0) initialFocus else null,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeSyncPlayBanner(
    syncPlayState: SyncPlayUiState,
    onOpenSyncPlayPanel: () -> Unit,
    onJoinGroup: (String) -> Unit,
    primaryFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    if (syncPlayState.joined) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clip(shape)
                .background(TvColors.surface)
                .border(1.dp, TvColors.accent.copy(alpha = 0.45f), shape)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(TvColors.accent),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = syncPlayState.groupName.orEmpty().ifBlank { "SyncPlay Active" },
                        color = TvColors.text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    syncPlayState.statusChip?.let { SyncPlayStatusBadge(chip = it) }
                }
                val members = syncPlayState.participants.joinToString(", ") {
                    SyncPlayHelpers.formatDisplayName(it)
                }
                if (members.isNotEmpty()) {
                    Text(
                        text = "Watching with: $members",
                        color = TvColors.textDim,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            TvButton(
                label = "Manage SyncPlay",
                onClick = onOpenSyncPlayPanel,
                variant = TvButtonVariant.Secondary,
                icon = Icons.Rounded.Group,
                compact = true,
                modifier = if (primaryFocusRequester != null) {
                    Modifier.focusRequester(primaryFocusRequester)
                } else {
                    Modifier
                },
            )
        }
    } else {
        val firstGroup = syncPlayState.openGroups.firstOrNull() ?: return
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clip(shape)
                .background(TvColors.surface)
                .border(1.dp, TvColors.hairline, shape)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Group,
                contentDescription = null,
                tint = TvColors.accent,
                modifier = Modifier.size(22.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Live SyncPlay: ${firstGroup.groupName}",
                    color = TvColors.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = SyncPlayHelpers.formatGroupSubtitle(firstGroup, syncPlayState.selfUserName),
                    color = TvColors.textDim,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TvButton(
                label = "Join Now",
                onClick = { onJoinGroup(firstGroup.groupId) },
                variant = TvButtonVariant.Primary,
                icon = Icons.Rounded.PlayArrow,
                busy = syncPlayState.busy,
                compact = true,
                modifier = if (primaryFocusRequester != null) {
                    Modifier.focusRequester(primaryFocusRequester)
                } else {
                    Modifier
                },
            )
            if (syncPlayState.openGroups.size > 1) {
                TvButton(
                    label = "All (${syncPlayState.openGroups.size})",
                    onClick = onOpenSyncPlayPanel,
                    variant = TvButtonVariant.Secondary,
                    compact = true,
                )
            }
        }
    }
}

@Composable
private fun LibraryTile(
    library: LibraryView,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    val shape = RoundedCornerShape(12.dp)
    val icon = when (library.collectionType.lowercase()) {
        "movies" -> Icons.Rounded.Movie
        "tvshows" -> Icons.Rounded.Tv
        else -> Icons.Rounded.VideoLibrary
    }
    Surface(
        onClick = onClick,
        modifier = Modifier
            .width(200.dp)
            .height(82.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = TvColors.surface,
            focusedContainerColor = TvColors.surfaceFocused,
            contentColor = TvColors.text,
            focusedContentColor = TvColors.text,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, TvColors.hairline), shape = shape),
            focusedBorder = Border(BorderStroke(2.dp, TvColors.accent), shape = shape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = TvColors.accent,
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = library.name,
                color = TvColors.text,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
