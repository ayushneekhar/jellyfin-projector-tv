package com.neekhar.jellyfinprojectortv.ui.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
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
import com.neekhar.jellyfinprojectortv.core.ui.TvPosterCard
import com.neekhar.jellyfinprojectortv.core.ui.TvSectionHeader
import com.neekhar.jellyfinprojectortv.core.ui.rememberNetflixPivotBringIntoViewSpec
import com.neekhar.jellyfinprojectortv.core.ui.rememberTvVerticalPaddedBringIntoViewSpec
import com.neekhar.jellyfinprojectortv.core.ui.requestFocusWithRetry
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.jellyfin.PersonCredit
import com.neekhar.jellyfinprojectortv.data.jellyfin.extractMediaTechBadges
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayHelpers
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayUiState
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(
    viewModel: DetailViewModel,
    syncPlayState: SyncPlayUiState,
    onBack: () -> Unit,
    onPlay: (item: MediaItem, startPositionMs: Long, mediaSourceId: String?) -> Unit,
    onStartSyncPlayWithItem: (item: MediaItem, startPositionMs: Long, mediaSourceId: String?) -> Unit,
    onJoinSyncPlayGroup: (groupId: String) -> Unit,
    onOpenSyncPlayPanel: () -> Unit,
    onOpenItem: (MediaItem) -> Unit = {},
    focusRestoreKey: Int = 0,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val playFocus = remember { FocusRequester() }
    val backFallbackFocus = remember { FocusRequester() }
    val errorRetryFocus = remember { FocusRequester() }
    var hasFocusedPlay by remember(state.item?.id) { mutableStateOf(false) }
    var detailHasFocus by remember { mutableStateOf(false) }
    var playButtonFocused by remember(state.item?.id) { mutableStateOf(false) }
    var topBarHasFocus by remember { mutableStateOf(false) }
    var heroHasFocus by remember { mutableStateOf(false) }
    var heroFocusTick by remember { mutableIntStateOf(0) }

    // Whenever DetailScreen enters composition (including returning from Player or reopening
    // a cached DetailViewModel from Activity's ViewModelStore), refresh resume/watched state quietly.
    LaunchedEffect(viewModel) {
        viewModel.refreshOnReenter()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TvColors.bg)
            .onFocusChanged { detailHasFocus = it.hasFocus },
    ) {
        // Full-bleed backdrop hero art with dark readability scrims fading seamlessly to #000000
        val backdrop = state.item?.backdropUrl
        if (!backdrop.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(440.dp)
                    .align(Alignment.TopCenter),
            ) {
                AsyncImage(
                    model = backdrop,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                // Horizontal left-side scrim for razor-sharp hero typography
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                0.0f to TvColors.bg.copy(alpha = 0.94f),
                                0.45f to TvColors.bg.copy(alpha = 0.72f),
                                0.78f to TvColors.bg.copy(alpha = 0.34f),
                                1.0f to TvColors.bg.copy(alpha = 0.45f),
                            ),
                        ),
                )
                // Vertical top & bottom scrims melting into true black canvas
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to TvColors.bg.copy(alpha = 0.65f),
                                0.22f to Color.Transparent,
                                0.68f to TvColors.bg.copy(alpha = 0.78f),
                                1.0f to TvColors.bg,
                            ),
                        ),
                )
            }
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
                val castAndCrew = remember(item.people) { item.castAndCrew }
                val directorsLine = remember(item.people) {
                    val dirs = item.directors.map { it.name }.distinct().take(3)
                    val writers = item.writers.map { it.name }.distinct().take(3)
                    buildList {
                        if (dirs.isNotEmpty()) add("Directed by ${dirs.joinToString(", ")}")
                        if (writers.isNotEmpty()) add("Written by ${writers.joinToString(", ")}")
                    }.joinToString("   ·   ")
                }

                LaunchedEffect(item.id, playable?.id, state.loadingEpisodes) {
                    if (!hasFocusedPlay) {
                        when {
                            playable != null -> {
                                if (playFocus.requestFocusWithRetry(isTargetFocused = { playButtonFocused })) {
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
                        target.requestFocusWithRetry(
                            isTargetFocused = { if (playable != null) playButtonFocused else detailHasFocus },
                        )
                    }
                }

                // Keep Detail Hero (backdrop + ClearLogo + metadata) 100% locked at (0, 0) whenever
                // the top bar or primary hero actions hold focus — never cuts off the top!
                val lockHeroAtTop = topBarHasFocus || heroHasFocus
                LaunchedEffect(
                    lockHeroAtTop,
                    heroFocusTick,
                    listState.firstVisibleItemIndex,
                    listState.firstVisibleItemScrollOffset,
                ) {
                    if (lockHeroAtTop && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
                        listState.animateScrollToItem(0, 0)
                    }
                }

                val detailVerticalSpec = rememberTvVerticalPaddedBringIntoViewSpec(
                    topClearance = 28.dp,
                    bottomClearance = 36.dp,
                    suppressScroll = { topBarHasFocus || heroHasFocus },
                )
                val detailRailPivotSpec = rememberNetflixPivotBringIntoViewSpec(pivotOffset = 44.dp)

                CompositionLocalProvider(LocalBringIntoViewSpec provides detailVerticalSpec) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 20.dp, bottom = 52.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    // Top bar with Back + SyncPlay status
                    item(key = "topbar") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { fs ->
                                    topBarHasFocus = fs.hasFocus
                                    if (fs.hasFocus) heroFocusTick++
                                }
                                .padding(horizontal = 44.dp),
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

                    // Netflix / PC Control-style Full-Bleed Hero Details Block
                    item(key = "hero") {
                        val selectedSourceId = playable?.let { state.resolvedMediaSourceId(it) }
                        val activeSpecItem = if (playable != null && selectedSourceId != null) {
                            playable.withMediaSource(selectedSourceId)
                        } else {
                            item
                        }
                        val techBadges = remember(activeSpecItem) {
                            extractMediaTechBadges(activeSpecItem)
                        }
                        var logoFailed by remember(item.id, item.logoUrl) { mutableStateOf(false) }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { fs ->
                                    heroHasFocus = fs.hasFocus
                                    if (fs.hasFocus) heroFocusTick++
                                }
                                .padding(horizontal = 44.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            // ClearLogo title art (fallback to bold title)
                            if (!item.logoUrl.isNullOrBlank() && !logoFailed) {
                                AsyncImage(
                                    model = item.logoUrl,
                                    contentDescription = item.name,
                                    contentScale = ContentScale.Fit,
                                    alignment = Alignment.CenterStart,
                                    onError = { logoFailed = true },
                                    modifier = Modifier
                                        .heightIn(max = 76.dp)
                                        .widthIn(max = 380.dp),
                                )
                                if (item.isEpisode) {
                                    val epSub = buildList {
                                        Formatters.formatEpisodeCode(item.parentIndexNumber, item.indexNumber)
                                            .takeIf { it.isNotEmpty() }?.let { add(it) }
                                        add(item.name)
                                    }.joinToString(" · ")
                                    Text(
                                        text = epSub,
                                        color = TvColors.text,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            } else {
                                if (item.isEpisode && !item.seriesName.isNullOrBlank()) {
                                    Text(
                                        text = item.seriesName,
                                        color = TvColors.accent,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = item.name,
                                    color = TvColors.text,
                                    fontSize = 36.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 42.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 720.dp),
                                )
                            }

                            // Tagline
                            item.tagline?.let { tagline ->
                                Text(
                                    text = tagline,
                                    color = TvColors.textDim,
                                    fontSize = 14.5.sp,
                                    fontStyle = FontStyle.Italic,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 720.dp),
                                )
                            }

                            // Concise Metadata Row: Year · Runtime/Seasons · Official Rating · IMDb ★ · Critic % · Genres · Studio
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.widthIn(max = 820.dp),
                            ) {
                                item.productionYear?.let { year ->
                                    MetadataTextItem(year.toString())
                                }
                                if (item.isSeries) {
                                    val seasonCount = state.seasons
                                        .count { (it.indexNumber ?: 1) > 0 }
                                        .takeIf { it > 0 }
                                        ?: item.childCount
                                    seasonCount?.takeIf { it > 0 }?.let { sc ->
                                        MetadataTextItem(if (sc == 1) "1 Season" else "$sc Seasons")
                                    }
                                    val epCount = state.allSeriesEpisodes.size.takeIf { it > 0 }
                                        ?: item.recursiveItemCount
                                    epCount?.takeIf { it > 0 }?.let { ec ->
                                        MetadataTextItem(if (ec == 1) "1 Episode" else "$ec Episodes")
                                    }
                                }
                                Formatters.formatRuntimeShort(activeSpecItem.runtimeTicks ?: item.runtimeTicks)
                                    .takeIf { it.isNotEmpty() }
                                    ?.let { rt -> MetadataTextItem(rt) }

                                item.officialRating?.let { rating ->
                                    MetadataChip(text = rating, emphasized = false)
                                }

                                item.communityRating?.takeIf { it > 0.0 }?.let { rating ->
                                    MetadataChip(
                                        text = String.format(Locale.US, "★ %.1f", rating),
                                        textColor = TvColors.warn,
                                        borderColor = TvColors.warn.copy(alpha = 0.45f),
                                        bgColor = TvColors.warnSoft,
                                    )
                                }

                                item.criticRating?.takeIf { it > 0.0 }?.let { critic ->
                                    val pct = critic.roundToInt().coerceIn(0, 100)
                                    val fresh = pct >= 60
                                    MetadataChip(
                                        text = "$pct% Critics",
                                        textColor = if (fresh) TvColors.ok else TvColors.warn,
                                        borderColor = (if (fresh) TvColors.ok else TvColors.warn).copy(alpha = 0.45f),
                                        bgColor = if (fresh) TvColors.okSoft else TvColors.warnSoft,
                                    )
                                }

                                if (item.genres.isNotEmpty()) {
                                    MetadataTextItem(item.genres.take(3).joinToString(" · "))
                                }

                                item.studios.firstOrNull()?.let { studio ->
                                    MetadataTextItem(studio, dim = true)
                                }
                            }

                            // Quality / Codec / HDR / Audio / File Size Pills
                            val techList = techBadges.toDisplayList()
                            if (techList.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.widthIn(max = 820.dp),
                                ) {
                                    techList.forEach { badge ->
                                        val isHighlight = badge == "4K" ||
                                            badge == "DV" ||
                                            badge.startsWith("HDR") ||
                                            badge == "HLG"
                                        MetadataChip(
                                            text = badge,
                                            emphasized = isHighlight,
                                        )
                                    }
                                }
                            }

                            // Action Buttons Row (Primary Play/Resume has immediate default D-pad focus)
                            Row(
                                modifier = Modifier.padding(top = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (playable != null) {
                                    val resumeMs = if (playable.played) 0L else Formatters.ticksToMs(playable.playbackPositionTicks)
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

                                    TvButton(
                                        label = playLabel,
                                        onClick = { onPlay(playable, resumeMs, selectedSourceId) },
                                        variant = TvButtonVariant.Primary,
                                        icon = Icons.Rounded.PlayArrow,
                                        modifier = Modifier
                                            .focusRequester(playFocus)
                                            .onFocusChanged { playButtonFocused = it.isFocused },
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

                                TvButton(
                                    label = if (item.played) "Watched" else "Mark Watched",
                                    onClick = { viewModel.toggleWatched() },
                                    variant = TvButtonVariant.Secondary,
                                    icon = if (item.played) Icons.Rounded.Check else Icons.Rounded.Visibility,
                                    busy = state.togglingWatched,
                                )
                            }

                            // Multi-version (MediaSources) selector when item has >1 source
                            if (playable != null && playable.mediaSources.size > 1) {
                                Column(
                                    modifier = Modifier.padding(top = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "Version",
                                        color = TvColors.textDim,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    val versionRailPivotSpec = rememberNetflixPivotBringIntoViewSpec(pivotOffset = 0.dp)
                                    CompositionLocalProvider(LocalBringIntoViewSpec provides versionRailPivotSpec) {
                                        LazyRow(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .wrapContentHeight(),
                                            contentPadding = PaddingValues(end = 260.dp, top = 4.dp, bottom = 6.dp),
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
                            }

                            // Full Overview
                            if (!item.overview.isNullOrBlank()) {
                                Text(
                                    text = item.overview,
                                    color = TvColors.text.copy(alpha = 0.86f),
                                    fontSize = 14.5.sp,
                                    lineHeight = 22.sp,
                                    maxLines = 6,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .padding(top = 4.dp)
                                        .widthIn(max = 780.dp),
                                )
                            }

                            // Director / Writer line
                            if (directorsLine.isNotEmpty()) {
                                Text(
                                    text = directorsLine,
                                    color = TvColors.textDim,
                                    fontSize = 13.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 780.dp),
                                )
                            }
                        }
                    }

                    // Cast & Crew Horizontal TV Rail
                    if (castAndCrew.isNotEmpty()) {
                        item(key = "cast_and_crew") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .wrapContentHeight(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                TvSectionHeader(
                                    title = "Cast & Crew",
                                    trailing = "${castAndCrew.size} people",
                                    modifier = Modifier.padding(horizontal = 44.dp),
                                )
                                CompositionLocalProvider(LocalBringIntoViewSpec provides detailRailPivotSpec) {
                                    LazyRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .wrapContentHeight(),
                                        contentPadding = PaddingValues(
                                            start = 44.dp,
                                            end = 480.dp,
                                            top = 6.dp,
                                            bottom = 10.dp,
                                        ),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    ) {
                                        items(
                                            items = castAndCrew,
                                            key = { person -> "cast_${person.id.ifBlank { person.name }}_${person.type}" },
                                        ) { person ->
                                            CastPortraitCard(
                                                person = person,
                                                onClick = {
                                                    val rolePart = person.displaySubtitle?.let { " — $it" }.orEmpty()
                                                    viewModel.showToast("${person.name}$rolePart")
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Seasons & Episodes (for TV series / episodes)
                    if (state.seasons.isNotEmpty()) {
                        item(key = "seasons") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .wrapContentHeight(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TvSectionHeader(
                                    title = "Episodes",
                                    trailing = state.episodes.size.takeIf { it > 0 }?.let { "$it episodes" },
                                    modifier = Modifier.padding(horizontal = 44.dp),
                                )
                                CompositionLocalProvider(LocalBringIntoViewSpec provides detailRailPivotSpec) {
                                    LazyRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .wrapContentHeight(),
                                        contentPadding = PaddingValues(
                                            start = 44.dp,
                                            end = 360.dp,
                                            top = 6.dp,
                                            bottom = 8.dp,
                                        ),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        items(state.seasons, key = { it.id }) { season ->
                                            TvNavPill(
                                                label = season.name,
                                                selected = state.selectedSeasonId == season.id,
                                                highlightAccent = state.selectedSeasonId == season.id,
                                                onClick = { viewModel.selectSeason(season.id) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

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
                                modifier = Modifier.padding(horizontal = 44.dp),
                            )
                        }
                    }

                    // Related / More Like This Rail
                    if (state.similarItems.isNotEmpty()) {
                        item(key = "similar_items") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .wrapContentHeight(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                TvSectionHeader(
                                    title = "More Like This",
                                    modifier = Modifier.padding(horizontal = 44.dp),
                                )
                                CompositionLocalProvider(LocalBringIntoViewSpec provides detailRailPivotSpec) {
                                    LazyRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .wrapContentHeight(),
                                        contentPadding = PaddingValues(
                                            start = 44.dp,
                                            end = 480.dp,
                                            top = 8.dp,
                                            bottom = 12.dp,
                                        ),
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    ) {
                                        items(state.similarItems, key = { "sim_${it.id}" }) { sim ->
                                            TvPosterCard(
                                                item = sim,
                                                onClick = { onOpenItem(sim) },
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
        }

        // Local DetailScreen toast feedback (watched toggle, cast info)
        state.toastMessage?.let { msg ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 28.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(TvColors.surfaceRaised)
                    .border(1.dp, TvColors.accent.copy(alpha = 0.6f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Text(
                    text = msg,
                    color = TvColors.text,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun MetadataTextItem(
    text: String,
    dim: Boolean = false,
) {
    Box(
        modifier = Modifier.height(26.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = text,
            color = if (dim) TvColors.textFaint else TvColors.textDim,
            style = TabularNumStyle.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MetadataChip(
    text: String,
    emphasized: Boolean = false,
    textColor: Color = if (emphasized) TvColors.accent else TvColors.textDim,
    borderColor: Color = if (emphasized) TvColors.accent.copy(alpha = 0.55f) else TvColors.hairline,
    bgColor: Color = if (emphasized) TvColors.accentSoft else TvColors.surfaceRaised,
) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bgColor)
            .border(1.dp, borderColor, shape)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = textColor,
            style = TabularNumStyle.copy(
                fontSize = 11.5.sp,
                fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun CastPortraitCard(
    person: PersonCredit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    var photoFailed by remember(person.id, person.imageUrl) { mutableStateOf(false) }

    Column(
        modifier = modifier.width(124.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Surface(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f),
            shape = ClickableSurfaceDefaults.shape(shape = shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = TvColors.surface,
                focusedContainerColor = TvColors.surfaceRaised,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, TvColors.hairline), shape = shape),
                focusedBorder = Border(BorderStroke(2.5.dp, TvColors.accent), shape = shape),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(TvColors.surfaceRaised),
                contentAlignment = Alignment.Center,
            ) {
                // Clean initials fallback always rendered underneath while loading or on 404
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(TvColors.surface)
                        .border(1.dp, TvColors.hairline, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = person.initials,
                        color = TvColors.textDim,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                if (!person.imageUrl.isNullOrBlank() && !photoFailed) {
                    AsyncImage(
                        model = person.imageUrl,
                        contentDescription = person.name,
                        contentScale = ContentScale.Crop,
                        onError = { photoFailed = true },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        Text(
            text = person.name,
            color = TvColors.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        person.displaySubtitle?.let { role ->
            Text(
                text = role,
                color = TvColors.textDim,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EpisodeRowCard(
    episode: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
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
