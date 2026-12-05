package com.neekhar.jellyfinprojectortv.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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
import com.neekhar.jellyfinprojectortv.core.ui.TvLandscapeCard
import com.neekhar.jellyfinprojectortv.core.ui.TvPosterCard
import com.neekhar.jellyfinprojectortv.core.ui.TvSectionHeader
import com.neekhar.jellyfinprojectortv.core.ui.requestFocusWithRetry
import com.neekhar.jellyfinprojectortv.data.jellyfin.LibraryView
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayHelpers
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayUiState
import kotlinx.coroutines.delay
import java.util.Locale

private const val HERO_AUTO_ADVANCE_MS = 7_000
private const val HERO_INTERACTION_COOLDOWN_MS = 1_500L
private val HERO_INACTIVE_PILL_COLOR = Color(0xFF404040)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    syncPlayState: SyncPlayUiState,
    onOpenItem: (MediaItem) -> Unit,
    onPlayItemDirect: (MediaItem) -> Unit,
    onOpenLibrary: (LibraryView) -> Unit,
    onOpenSyncPlayPanel: () -> Unit,
    onJoinGroup: (String) -> Unit,
    primaryFocusRequester: FocusRequester = remember { FocusRequester() },
    topBarFocusRequester: FocusRequester? = null,
    onScrollStateChanged: (Boolean) -> Unit = {},
    focusRestoreKey: Int = 0,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val retryFocus = remember { FocusRequester() }
    val emptyRefreshFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()

    var hasClaimedInitialFocus by remember { mutableStateOf(false) }
    var homeContentHasFocus by remember { mutableStateOf(false) }
    var heroHasFocus by remember { mutableStateOf(false) }
    var playButtonHasFocus by remember { mutableStateOf(false) }
    var heroFocusTick by remember { mutableIntStateOf(0) }

    val heroSlides = state.heroSlides
    val hasAnyRail = heroSlides.isNotEmpty() ||
        state.feed.continueWatching.isNotEmpty() ||
        state.feed.nextUp.isNotEmpty() ||
        state.feed.recentlyAdded.isNotEmpty() ||
        state.feed.libraries.isNotEmpty()

    val initialTargetKey = remember(
        heroSlides.firstOrNull()?.id,
        state.feed.continueWatching.firstOrNull()?.id,
        state.feed.nextUp.firstOrNull()?.id,
        state.feed.recentlyAdded.firstOrNull()?.id,
        state.feed.libraries.firstOrNull()?.id,
        syncPlayState.joined,
        syncPlayState.openGroups.firstOrNull()?.groupId,
    ) {
        when {
            heroSlides.isNotEmpty() -> "hero"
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
            val isHeroVisibleAtTop by remember(listState) {
                derivedStateOf {
                    listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 100
                }
            }
            val isScrolledPastTop by remember(listState) {
                derivedStateOf {
                    listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 36
                }
            }
            val isNavigatingRails = homeContentHasFocus && !heroHasFocus

            LaunchedEffect(isScrolledPastTop) {
                onScrollStateChanged(isScrolledPastTop)
            }

            RequestInitialFocus(
                focusRequester = primaryFocusRequester,
                enabled = !hasClaimedInitialFocus,
                key1 = initialTargetKey,
                isTargetFocused = {
                    val focused = if (initialTargetKey == "hero") playButtonHasFocus else homeContentHasFocus
                    if (focused) hasClaimedInitialFocus = true
                    focused
                },
            )
            LaunchedEffect(focusRestoreKey) {
                if (focusRestoreKey > 0) {
                    primaryFocusRequester.requestFocusWithRetry(
                        isTargetFocused = {
                            if (initialTargetKey == "hero") playButtonHasFocus else homeContentHasFocus
                        },
                    )
                }
            }
            // Keep Hero 100% framed at (0, 0) whenever any control inside the Hero receives focus
            LaunchedEffect(
                heroHasFocus,
                heroFocusTick,
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
            ) {
                if (heroHasFocus && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
                    listState.animateScrollToItem(0, 0)
                }
            }

            val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
            val heroSafeBringIntoViewSpec = remember(defaultBringIntoViewSpec) {
                object : BringIntoViewSpec {
                    override fun calculateScrollDistance(
                        offset: Float,
                        size: Float,
                        containerSize: Float,
                    ): Float {
                        if (heroHasFocus) return 0f
                        return defaultBringIntoViewSpec.calculateScrollDistance(offset, size, containerSize)
                    }
                }
            }

            CompositionLocalProvider(LocalBringIntoViewSpec provides heroSafeBringIntoViewSpec) {
            LazyColumn(
                state = listState,
                modifier = modifier
                    .fillMaxSize()
                    .onFocusChanged { homeContentHasFocus = it.hasFocus },
                contentPadding = PaddingValues(
                    top = if (heroSlides.isNotEmpty()) 0.dp else 74.dp,
                    bottom = 36.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // Cinematic Full-Bleed Hero Carousel
                if (heroSlides.isNotEmpty()) {
                    item(key = "hero_carousel") {
                        HomeHeroCarousel(
                            slides = heroSlides,
                            paused = !isHeroVisibleAtTop || isNavigatingRails,
                            playButtonFocusRequester = if (initialTargetKey == "hero") primaryFocusRequester else null,
                            topBarFocusRequester = topBarFocusRequester,
                            onHeroFocusChanged = { heroHasFocus = it },
                            onPlayButtonFocusChanged = { playButtonHasFocus = it },
                            onHeroControlFocused = { heroFocusTick++ },
                            onPlaySlide = { slide -> onPlayItemDirect(slide.item) },
                            onOpenSlideDetails = { slide -> onOpenItem(slide.item) },
                        )
                    }
                }

                // Active SyncPlay status or Open Groups quick-join banner
                if (syncPlayState.joined || syncPlayState.openGroups.isNotEmpty()) {
                    item(key = "syncplay_banner") {
                        HomeSyncPlayBanner(
                            syncPlayState = syncPlayState,
                            onOpenSyncPlayPanel = onOpenSyncPlayPanel,
                            onJoinGroup = onJoinGroup,
                            primaryFocusRequester = if (initialTargetKey == "syncplay") primaryFocusRequester else null,
                            modifier = Modifier.padding(horizontal = 40.dp),
                        )
                    }
                }

                // Continue Watching
                if (state.feed.continueWatching.isNotEmpty()) {
                    item(key = "continue_watching") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            TvSectionHeader(
                                title = "Continue Watching",
                                trailing = "Select to resume",
                                modifier = Modifier.padding(horizontal = 40.dp),
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 40.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                itemsIndexed(state.feed.continueWatching, key = { _, it -> "cw_${it.id}" }) { idx, item ->
                                    TvLandscapeCard(
                                        item = item,
                                        width = 228.dp,
                                        onClick = { onPlayItemDirect(item) },
                                        focusRequester = if (initialTargetKey == "cw" && idx == 0) primaryFocusRequester else null,
                                    )
                                }
                            }
                        }
                    }
                }

                // Next Up
                if (state.feed.nextUp.isNotEmpty()) {
                    item(key = "next_up") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            TvSectionHeader(
                                title = "Next Up",
                                modifier = Modifier.padding(horizontal = 40.dp),
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 40.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                itemsIndexed(state.feed.nextUp, key = { _, it -> "nu_${it.id}" }) { idx, item ->
                                    TvLandscapeCard(
                                        item = item,
                                        width = 228.dp,
                                        onClick = { onPlayItemDirect(item) },
                                        focusRequester = if (initialTargetKey == "nu" && idx == 0) primaryFocusRequester else null,
                                    )
                                }
                            }
                        }
                    }
                }

                // Recently Added
                if (state.feed.recentlyAdded.isNotEmpty()) {
                    item(key = "recently_added") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            TvSectionHeader(
                                title = "Recently Added",
                                modifier = Modifier.padding(horizontal = 40.dp),
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 40.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                itemsIndexed(state.feed.recentlyAdded, key = { _, it -> "ra_${it.id}" }) { idx, item ->
                                    TvPosterCard(
                                        item = item,
                                        width = 132.dp,
                                        onClick = { onOpenItem(item) },
                                        focusRequester = if (initialTargetKey == "ra" && idx == 0) primaryFocusRequester else null,
                                    )
                                }
                            }
                        }
                    }
                }

                // Libraries quick row
                if (state.feed.libraries.isNotEmpty()) {
                    item(key = "libraries") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            TvSectionHeader(
                                title = "Libraries",
                                modifier = Modifier.padding(horizontal = 40.dp),
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 40.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                itemsIndexed(state.feed.libraries, key = { _, it -> "lib_${it.id}" }) { idx, lib ->
                                    LibraryTile(
                                        library = lib,
                                        onClick = { onOpenLibrary(lib) },
                                        focusRequester = if (initialTargetKey == "lib" && idx == 0) primaryFocusRequester else null,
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

@Composable
private fun HomeHeroCarousel(
    slides: List<HeroSlide>,
    paused: Boolean,
    playButtonFocusRequester: FocusRequester?,
    topBarFocusRequester: FocusRequester?,
    onHeroFocusChanged: (Boolean) -> Unit,
    onPlayButtonFocusChanged: (Boolean) -> Unit,
    onHeroControlFocused: () -> Unit,
    onPlaySlide: (HeroSlide) -> Unit,
    onOpenSlideDetails: (HeroSlide) -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeIndex by remember(slides) { mutableIntStateOf(0) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var hasSeenInitialFocus by remember { mutableStateOf(false) }
    var needsCooldown by remember { mutableStateOf(false) }
    val safeIndex = activeIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
    val activeSlide = slides[safeIndex]
    val progress = remember { Animatable(0f) }

    LaunchedEffect(safeIndex, slides.size, paused, interactionTick) {
        if (slides.size <= 1) {
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        if (paused) {
            return@LaunchedEffect
        }
        progress.snapTo(0f)
        if (needsCooldown) {
            needsCooldown = false
            delay(HERO_INTERACTION_COOLDOWN_MS)
        }
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = HERO_AUTO_ADVANCE_MS,
                easing = LinearEasing,
            ),
        )
        activeIndex = (safeIndex + 1) % slides.size
    }

    val recordUserInteraction: () -> Unit = {
        needsCooldown = true
        interactionTick++
    }

    val onButtonFocused: () -> Unit = {
        if (hasSeenInitialFocus) {
            recordUserInteraction()
        } else {
            hasSeenInitialFocus = true
        }
    }

    val goPrevSlide: () -> Unit = {
        if (slides.size > 1) {
            activeIndex = if (safeIndex == 0) slides.lastIndex else safeIndex - 1
            recordUserInteraction()
        }
    }
    val goNextSlide: () -> Unit = {
        if (slides.size > 1) {
            activeIndex = (safeIndex + 1) % slides.size
            recordUserInteraction()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(320.dp)
            .background(TvColors.bg)
            .onFocusChanged { onHeroFocusChanged(it.hasFocus) },
    ) {
        // Crossfading full-bleed backdrop art
        Crossfade(
            targetState = activeSlide,
            animationSpec = tween(durationMillis = 600),
            label = "heroBackdrop",
            modifier = Modifier.fillMaxSize(),
        ) { slide ->
            AsyncImage(
                model = slide.backdropUrl,
                contentDescription = slide.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Left-side dark readability scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to TvColors.bg.copy(alpha = 0.94f),
                        0.42f to TvColors.bg.copy(alpha = 0.72f),
                        0.72f to TvColors.bg.copy(alpha = 0.28f),
                        1.0f to TvColors.bg.copy(alpha = 0.35f),
                    ),
                ),
        )

        // Bottom dark readability scrim melting cleanly into #000000 canvas (top scrim is provided by overlaid Top Bar)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.62f to TvColors.bg.copy(alpha = 0.74f),
                        1.0f to TvColors.bg,
                    ),
                ),
        )

        // Foreground content column (top padding clears the overlaid translucent Top Bar)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 40.dp, end = 40.dp, top = 66.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Animated slide metadata & typography (kept separate from action row so focus never drops)
            AnimatedContent(
                targetState = activeSlide,
                transitionSpec = {
                    fadeIn(animationSpec = tween(360)) togetherWith fadeOut(animationSpec = tween(220))
                },
                label = "heroContent",
                modifier = Modifier.weight(1f),
            ) { slide ->
                var logoFailed by remember(slide.id, slide.logoUrl) { mutableStateOf(false) }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 580.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // Compact restrained uppercase eyebrow label + optional episode/tagline subtitle
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = slide.badgeLabel.uppercase(Locale.US),
                            color = TvColors.accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.1.sp,
                            maxLines = 1,
                        )
                        slide.subtitle?.let { sub ->
                            Text(
                                text = "·",
                                color = TvColors.textFaint,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = sub,
                                color = TvColors.textDim,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // Official ClearLogo title art (fallback to bold crisp headline)
                    if (!slide.logoUrl.isNullOrBlank() && !logoFailed) {
                        AsyncImage(
                            model = slide.logoUrl,
                            contentDescription = slide.title,
                            contentScale = ContentScale.Fit,
                            alignment = Alignment.CenterStart,
                            onError = { logoFailed = true },
                            modifier = Modifier
                                .heightIn(max = 52.dp)
                                .widthIn(max = 340.dp),
                        )
                    } else {
                        Text(
                            text = slide.title,
                            color = TvColors.text,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 33.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 560.dp),
                        )
                    }

                    // Concise metadata pills row
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val basicMeta = buildList {
                            slide.productionYear?.let { add(it.toString()) }
                            Formatters.formatRuntimeShort(slide.runtimeTicks)
                                .takeIf { it.isNotEmpty() }?.let { add(it) }
                        }
                        if (basicMeta.isNotEmpty()) {
                            Text(
                                text = basicMeta.joinToString(" · "),
                                color = TvColors.textDim,
                                style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                            )
                        }
                        slide.officialRating?.let { rating ->
                            HeroMetaPill(text = rating)
                        }
                        slide.communityRating?.takeIf { it > 0.0 }?.let { rating ->
                            HeroMetaPill(
                                text = String.format(Locale.US, "★ %.1f", rating),
                                textColor = TvColors.warn,
                                borderColor = TvColors.warn.copy(alpha = 0.45f),
                                bgColor = TvColors.warnSoft,
                            )
                        }
                        if (slide.genres.isNotEmpty()) {
                            Text(
                                text = slide.genres.joinToString(" · "),
                                color = TvColors.textDim,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // 2-line overview
                    if (!slide.overview.isNullOrBlank()) {
                        Text(
                            text = slide.overview,
                            color = TvColors.text.copy(alpha = 0.82f),
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 540.dp),
                        )
                    }

                    // Subtle resume progress indicator if partially watched
                    if (slide.resumeFraction > 0.01f) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.widthIn(max = 300.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(TvColors.meterTrack),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(slide.resumeFraction)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(TvColors.accent),
                                )
                            }
                            slide.remainingMinutes?.let { rem ->
                                Text(
                                    text = "${rem}m left",
                                    color = TvColors.textDim,
                                    style = TabularNumStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                                )
                            }
                        }
                    }
                }
            }

            // Stable Action Row (Netflix-style D-pad Left on Play -> prev slide, Right on Details -> next slide)
            val playLabel = when {
                activeSlide.resumePositionMs > 0L && activeSlide.item.isPlayable ->
                    "Resume (${Formatters.formatDurationMs(activeSlide.resumePositionMs)})"
                else -> "Play"
            }
            val upFocusModifier = if (topBarFocusRequester != null) {
                Modifier.focusProperties { up = topBarFocusRequester }
            } else {
                Modifier
            }
            val heroButtonPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TvButton(
                        label = playLabel,
                        onClick = { onPlaySlide(activeSlide) },
                        variant = TvButtonVariant.Primary,
                        icon = Icons.Rounded.PlayArrow,
                        contentPadding = heroButtonPadding,
                        modifier = Modifier
                            .height(38.dp)
                            .then(
                                if (playButtonFocusRequester != null) {
                                    Modifier.focusRequester(playButtonFocusRequester)
                                } else {
                                    Modifier
                                },
                            )
                            .then(upFocusModifier)
                            .onPreviewKeyEvent { keyEvent ->
                                if (slides.size > 1 && keyEvent.key == Key.DirectionLeft) {
                                    if (keyEvent.type == KeyEventType.KeyDown && keyEvent.nativeKeyEvent.repeatCount == 0) {
                                        goPrevSlide()
                                    }
                                    true
                                } else {
                                    false
                                }
                            }
                            .onFocusChanged {
                                onPlayButtonFocusChanged(it.isFocused)
                                if (it.isFocused) {
                                    onButtonFocused()
                                    onHeroControlFocused()
                                }
                            },
                    )
                    TvButton(
                        label = "Details",
                        onClick = { onOpenSlideDetails(activeSlide) },
                        variant = TvButtonVariant.Secondary,
                        icon = Icons.Rounded.Info,
                        contentPadding = heroButtonPadding,
                        modifier = Modifier
                            .height(38.dp)
                            .then(upFocusModifier)
                            .onPreviewKeyEvent { keyEvent ->
                                if (slides.size > 1 && keyEvent.key == Key.DirectionRight) {
                                    if (keyEvent.type == KeyEventType.KeyDown && keyEvent.nativeKeyEvent.repeatCount == 0) {
                                        goNextSlide()
                                    }
                                    true
                                } else {
                                    false
                                }
                            }
                            .onFocusChanged {
                                if (it.isFocused) {
                                    onButtonFocused()
                                    onHeroControlFocused()
                                }
                            },
                    )
                }

                // Animated Progress Indicator Pills (PC Control Watch Hero Carousel style)
                if (slides.size > 1) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        slides.forEachIndexed { idx, _ ->
                            val isActive = idx == safeIndex
                            val pillWidth by animateDpAsState(
                                targetValue = if (isActive) 40.dp else 18.dp,
                                animationSpec = tween(durationMillis = 280),
                                label = "heroPillWidth",
                            )
                            Box(
                                modifier = Modifier
                                    .width(pillWidth)
                                    .height(3.5.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(HERO_INACTIVE_PILL_COLOR),
                            ) {
                                if (isActive) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(progress.value.coerceIn(0f, 1f))
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(TvColors.accent),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "${safeIndex + 1}/${slides.size}",
                            color = TvColors.textFaint,
                            style = TabularNumStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroMetaPill(
    text: String,
    textColor: Color = TvColors.textDim,
    borderColor: Color = TvColors.hairline,
    bgColor: Color = TvColors.surfaceRaised,
) {
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bgColor)
            .border(1.dp, borderColor, shape)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            color = textColor,
            style = TabularNumStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
        )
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
            .width(190.dp)
            .height(74.dp)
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
