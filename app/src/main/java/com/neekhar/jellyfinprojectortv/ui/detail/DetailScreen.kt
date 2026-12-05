package com.neekhar.jellyfinprojectortv.ui.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import coil3.compose.AsyncImage
import com.neekhar.jellyfinprojectortv.core.theme.TabularNumStyle
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.core.ui.RequestInitialFocus
import com.neekhar.jellyfinprojectortv.core.ui.SyncPlayStatusBadge
import com.neekhar.jellyfinprojectortv.core.ui.TvButton
import com.neekhar.jellyfinprojectortv.core.ui.TvButtonVariant
import com.neekhar.jellyfinprojectortv.core.ui.TvNavPill
import com.neekhar.jellyfinprojectortv.core.ui.requestFocusWithRetry
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayHelpers
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayUiState
import java.util.Locale

@Composable
fun DetailScreen(
    viewModel: DetailViewModel,
    syncPlayState: SyncPlayUiState,
    onBack: () -> Unit,
    onPlay: (item: MediaItem, startPositionMs: Long, mediaSourceId: String?) -> Unit,
    onStartSyncPlayWithItem: (item: MediaItem, startPositionMs: Long, mediaSourceId: String?) -> Unit,
    onJoinSyncPlayGroup: (groupId: String) -> Unit,
    onOpenSyncPlayPanel: () -> Unit,
    focusRestoreKey: Int = 0,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val playFocus = remember { FocusRequester() }
    val backFallbackFocus = remember { FocusRequester() }
    val errorRetryFocus = remember { FocusRequester() }
    var hasFocusedPlay by remember(state.item?.id) { mutableStateOf(false) }
    var detailHasFocus by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TvColors.bg)
            .onFocusChanged { detailHasFocus = it.hasFocus },
    ) {
        // Dimmed backdrop image with solid dark scrim (zero gradients/glow)
        val backdrop = state.item?.backdropUrl
        if (!backdrop.isNullOrBlank()) {
            AsyncImage(
                model = backdrop,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.22f,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(TvColors.scrim.copy(alpha = 0.72f)),
            )
        }

        when {
            state.loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        color = TvColors.accent,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }
            !state.error.isNullOrBlank() || state.item == null -> {
                RequestInitialFocus(
                    focusRequester = errorRetryFocus,
                    enabled = true,
                    key1 = "detail_error",
                    key2 = focusRestoreKey,
                )
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = state.error ?: "Item not found",
                            color = TvColors.bad,
                            fontSize = 15.sp,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TvButton(
                                label = "Retry",
                                onClick = { viewModel.load() },
                                variant = TvButtonVariant.Primary,
                                icon = Icons.Rounded.Refresh,
                                modifier = Modifier.focusRequester(errorRetryFocus),
                            )
                            TvButton(
                                label = "Back",
                                onClick = onBack,
                                variant = TvButtonVariant.Secondary,
                                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            )
                        }
                    }
                }
            }
            else -> {
                val item = state.item!!
                val playable = state.primaryPlayable
                val matchingGroups = remember(syncPlayState.openGroups, item, state.allSeriesEpisodes) {
                    SyncPlayHelpers.matchingGroupsForItem(
                        groups = syncPlayState.openGroups,
                        item = item,
                        episodes = state.allSeriesEpisodes,
                    )
                }

                LaunchedEffect(item.id, playable?.id, state.loadingEpisodes) {
                    if (!hasFocusedPlay) {
                        when {
                            playable != null -> {
                                if (playFocus.requestFocusWithRetry(isTargetFocused = { detailHasFocus })) {
                                    hasFocusedPlay = true
                                }
                            }
                            !state.loadingEpisodes -> {
                                backFallbackFocus.requestFocusWithRetry(isTargetFocused = { detailHasFocus })
                            }
                        }
                    }
                }
                LaunchedEffect(focusRestoreKey) {
                    if (focusRestoreKey > 0) {
                        val target = if (playable != null) playFocus else backFallbackFocus
                        target.requestFocusWithRetry(isTargetFocused = { detailHasFocus })
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 44.dp, vertical = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    // Top bar with Back + SyncPlay status
                    item(key = "topbar") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            TvButton(
                                label = "Back",
                                onClick = onBack,
                                variant = TvButtonVariant.Ghost,
                                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                compact = true,
                                modifier = Modifier.focusRequester(backFallbackFocus),
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                syncPlayState.statusChip?.let { SyncPlayStatusBadge(chip = it) }
                                TvButton(
                                    label = if (syncPlayState.joined) "SyncPlay" else "SyncPlay Groups",
                                    onClick = onOpenSyncPlayPanel,
                                    variant = TvButtonVariant.Secondary,
                                    icon = Icons.Rounded.Group,
                                    compact = true,
                                )
                            }
                        }
                    }

                    // Hero metadata + actions
                    item(key = "hero") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(28.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            // Poster
                            Box(
                                modifier = Modifier
                                    .width(196.dp)
                                    .aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(TvColors.surface)
                                    .border(1.dp, TvColors.hairline, RoundedCornerShape(12.dp)),
                            ) {
                                val poster = item.posterUrl ?: item.thumbUrl
                                if (!poster.isNullOrBlank()) {
                                    AsyncImage(
                                        model = poster,
                                        contentDescription = item.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }

                            // Details column
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = item.name,
                                    color = TvColors.text,
                                    fontSize = 32.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 38.sp,
                                )

                                // Metadata row
                                val metaParts = buildList {
                                    item.productionYear?.let { add(it.toString()) }
                                    item.officialRating?.let { add(it) }
                                    Formatters.formatRuntimeShort(item.runtimeTicks)
                                        .takeIf { it.isNotEmpty() }?.let { add(it) }
                                    item.communityRating?.let {
                                        add(String.format(Locale.US, "★ %.1f", it))
                                    }
                                }
                                if (metaParts.isNotEmpty()) {
                                    Text(
                                        text = metaParts.joinToString("  ·  "),
                                        color = TvColors.textDim,
                                        style = TabularNumStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                                    )
                                }

                                // Genres & Tech specs pills (reflects selected version when multi-version)
                                val selectedSourceId = playable?.let { state.resolvedMediaSourceId(it) }
                                val activeSpecItem = if (playable != null && selectedSourceId != null) {
                                    playable.withMediaSource(selectedSourceId)
                                } else {
                                    item
                                }
                                val badges = buildList {
                                    Formatters.formatResolution(activeSpecItem.width, activeSpecItem.height)
                                        .takeIf { it.isNotEmpty() }?.let { add(it) }
                                    activeSpecItem.videoCodec?.uppercase(Locale.US)
                                        ?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    activeSpecItem.audioCodec?.uppercase(Locale.US)
                                        ?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    activeSpecItem.container?.uppercase(Locale.US)
                                        ?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    addAll(item.genres.take(3))
                                }
                                if (badges.isNotEmpty()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        badges.forEach { badge ->
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(TvColors.surfaceRaised)
                                                    .border(1.dp, TvColors.hairline, RoundedCornerShape(6.dp))
                                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                            ) {
                                                Text(
                                                    text = badge,
                                                    color = TvColors.textDim,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                )
                                            }
                                        }
                                    }
                                }

                                if (!item.overview.isNullOrBlank()) {
                                    Text(
                                        text = item.overview,
                                        color = TvColors.textDim,
                                        fontSize = 14.5.sp,
                                        lineHeight = 22.sp,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                // Multi-version (MediaSources) selector when item has >1 source
                                if (playable != null && playable.mediaSources.size > 1) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = "Version",
                                            color = TvColors.textDim,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            items(playable.mediaSources, key = { it.id }) { src ->
                                                val isChosen = src.id.equals(selectedSourceId, ignoreCase = true)
                                                TvNavPill(
                                                    label = src.label,
                                                    selected = isChosen,
                                                    highlightAccent = isChosen,
                                                    onClick = { viewModel.selectMediaSource(src.id) },
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(Modifier.height(4.dp))

                                // Action buttons
                                if (playable != null) {
                                    val resumeMs = Formatters.ticksToMs(playable.playbackPositionTicks)
                                    val playLabel = when {
                                        playable.isEpisode && item.isSeries -> {
                                            val code = Formatters.formatEpisodeCode(
                                                playable.parentIndexNumber,
                                                playable.indexNumber,
                                            )
                                            if (resumeMs > 0L && !playable.played) {
                                                "Resume $code (${Formatters.formatDurationMs(resumeMs)})"
                                            } else {
                                                "Play $code"
                                            }
                                        }
                                        resumeMs > 0L && !playable.played ->
                                            "Resume (${Formatters.formatDurationMs(resumeMs)})"
                                        else -> "Play"
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        TvButton(
                                            label = playLabel,
                                            onClick = { onPlay(playable, resumeMs, selectedSourceId) },
                                            variant = TvButtonVariant.Primary,
                                            icon = Icons.Rounded.PlayArrow,
                                            modifier = Modifier.focusRequester(playFocus),
                                        )

                                        if (resumeMs > 0L && !playable.played) {
                                            TvButton(
                                                label = "From Start",
                                                onClick = { onPlay(playable, 0L, selectedSourceId) },
                                                variant = TvButtonVariant.Secondary,
                                                icon = Icons.Rounded.Replay,
                                            )
                                        }

                                        val matchingGroup = matchingGroups.firstOrNull()
                                        when {
                                            syncPlayState.joined -> {
                                                TvButton(
                                                    label = "Play in SyncPlay",
                                                    onClick = { onStartSyncPlayWithItem(playable, resumeMs, selectedSourceId) },
                                                    variant = TvButtonVariant.Secondary,
                                                    icon = Icons.Rounded.Group,
                                                )
                                            }
                                            matchingGroup != null -> {
                                                TvButton(
                                                    label = "Join ${matchingGroup.groupName}",
                                                    onClick = { onJoinSyncPlayGroup(matchingGroup.groupId) },
                                                    variant = TvButtonVariant.Secondary,
                                                    icon = Icons.Rounded.Group,
                                                )
                                            }
                                            else -> {
                                                TvButton(
                                                    label = "Watch Together",
                                                    onClick = { onStartSyncPlayWithItem(playable, resumeMs, selectedSourceId) },
                                                    variant = TvButtonVariant.Secondary,
                                                    icon = Icons.Rounded.Group,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Season tabs (if series)
                    if (state.seasons.isNotEmpty()) {
                        item(key = "seasons") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(state.seasons, key = { it.id }) { season ->
                                    TvNavPill(
                                        label = season.name,
                                        selected = state.selectedSeasonId == season.id,
                                        onClick = { viewModel.selectSeason(season.id) },
                                    )
                                }
                            }
                        }
                    }

                    // Episode list
                    if (state.loadingEpisodes) {
                        item(key = "ep_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    color = TvColors.accent,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                    } else if (state.episodes.isNotEmpty()) {
                        items(state.episodes, key = { "ep_${it.id}" }) { ep ->
                            EpisodeRowCard(
                                episode = ep,
                                onClick = {
                                    val pos = if (ep.played) 0L else Formatters.ticksToMs(ep.playbackPositionTicks)
                                    onPlay(ep, pos, ep.mediaSources.firstOrNull()?.id)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeRowCard(
    episode: MediaItem,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = TvColors.surface,
            focusedContainerColor = TvColors.surfaceFocused,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, TvColors.hairline), shape = shape),
            focusedBorder = Border(BorderStroke(2.dp, TvColors.accent), shape = shape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(176.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(TvColors.bg),
            ) {
                val thumb = episode.thumbUrl ?: episode.posterUrl
                if (!thumb.isNullOrBlank()) {
                    AsyncImage(
                        model = thumb,
                        contentDescription = episode.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (episode.played) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(TvColors.accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Watched",
                            tint = TvColors.onAccent,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
                val progress = Formatters.playedFraction(episode.playbackPositionTicks, episode.runtimeTicks)
                if (progress > 0.01f && !episode.played) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(TvColors.meterTrack),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .height(3.dp)
                                .background(TvColors.accent),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val epCode = Formatters.formatEpisodeCode(episode.parentIndexNumber, episode.indexNumber)
                    if (epCode.isNotEmpty()) {
                        Text(
                            text = epCode,
                            color = TvColors.accent,
                            style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                        )
                    }
                    Text(
                        text = episode.name,
                        color = TvColors.text,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    val rt = Formatters.formatRuntimeShort(episode.runtimeTicks)
                    if (rt.isNotEmpty()) {
                        Text(
                            text = rt,
                            color = TvColors.textFaint,
                            style = TabularNumStyle.copy(fontSize = 12.5.sp),
                        )
                    }
                }
                if (!episode.overview.isNullOrBlank()) {
                    Text(
                        text = episode.overview,
                        color = TvColors.textDim,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
