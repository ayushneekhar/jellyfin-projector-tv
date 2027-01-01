package com.neekhar.jellyfinprojectortv.ui.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.zIndex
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
import com.neekhar.jellyfinprojectortv.core.ui.TvNetflixRailCard
import com.neekhar.jellyfinprojectortv.core.ui.TvSectionHeader
import com.neekhar.jellyfinprojectortv.core.ui.heroStageScrim
import com.neekhar.jellyfinprojectortv.core.ui.railFocusBoundary
import com.neekhar.jellyfinprojectortv.core.ui.rememberNetflixPivotBringIntoViewSpec
import com.neekhar.jellyfinprojectortv.core.ui.rememberTvVerticalPaddedBringIntoViewSpec
import com.neekhar.jellyfinprojectortv.core.ui.requestFocusWithRetry
import com.neekhar.jellyfinprojectortv.data.jellyfin.HomeFeed
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.LibraryView
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.jellyfin.extractMediaTechBadges
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayHelpers
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayUiState
import com.neekhar.jellyfinprojectortv.data.trailer.TrailerResolver
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import java.util.Locale

private const val HERO_FOCUS_DEBOUNCE_MS = 120L
private val RAIL_START_PADDING = 40.dp
private val RAIL_TRAILING_PIVOT_PADDING = 640.dp
private val HERO_STAGE_HEIGHT = 264.dp
private val BANNER_SHAPE = RoundedCornerShape(12.dp)
private val LIBRARY_TILE_SHAPE = RoundedCornerShape(10.dp)

@Immutable
internal data class FocusedHeroPresentation(
    val slotKey: String,
    val item: MediaItem,
    val badgeLabel: String,
)

/**
 * Resolves the active inline-card trailer target.
 * Trailers only play when a media rail card actively holds focus (never on the static Hero stage,
 * nor while focus is on the Top Bar, SyncPlay banner, or Libraries row).
 */
internal fun resolveInlineTrailerTarget(
    trailersEnabled: Boolean,
    homeContentHasFocus: Boolean,
    focusedCardSlotKey: String?,
    displayedHero: FocusedHeroPresentation?,
): TrailerFocusTarget? {
    if (!trailersEnabled || !homeContentHasFocus || focusedCardSlotKey == null || displayedHero == null) {
        return null
    }
    if (displayedHero.slotKey != focusedCardSlotKey) {
        return null
    }
    return TrailerFocusTarget(slotKey = displayedHero.slotKey, item = displayedHero.item)
}

internal enum class HomeSectionKey {
    SYNCPLAY,
    CONTINUE_WATCHING,
    NEXT_UP,
    RECENTLY_ADDED,
    SUGGESTED,
    RECOMMENDATIONS,
    TOP_RATED,
    LIBRARIES,
}

private val MEDIA_RAIL_SECTIONS = setOf(
    HomeSectionKey.CONTINUE_WATCHING,
    HomeSectionKey.NEXT_UP,
    HomeSectionKey.RECENTLY_ADDED,
    HomeSectionKey.SUGGESTED,
    HomeSectionKey.RECOMMENDATIONS,
    HomeSectionKey.TOP_RATED,
)

/**
 * Computes the ordered list of populated Home shelf sections so initial focus,
 * top-edge Up-to-NavBar wiring, and bottom-edge Down clamping stay 100% deterministic.
 */
internal fun computeHomeSectionOrder(
    feed: HomeFeed,
    hasSyncPlayBanner: Boolean,
): List<HomeSectionKey> = buildList {
    if (hasSyncPlayBanner) add(HomeSectionKey.SYNCPLAY)
    if (feed.continueWatching.isNotEmpty()) add(HomeSectionKey.CONTINUE_WATCHING)
    if (feed.nextUp.isNotEmpty()) add(HomeSectionKey.NEXT_UP)
    if (feed.recentlyAdded.isNotEmpty()) add(HomeSectionKey.RECENTLY_ADDED)
    if (feed.suggested.isNotEmpty()) add(HomeSectionKey.SUGGESTED)
    if (feed.recommendations.any { it.items.isNotEmpty() }) add(HomeSectionKey.RECOMMENDATIONS)
    if (feed.topRated.isNotEmpty()) add(HomeSectionKey.TOP_RATED)
    if (feed.libraries.isNotEmpty()) add(HomeSectionKey.LIBRARIES)
}

/**
 * Picks which section receives initial Home focus on launch:
 * prefers the first media rail (Netflix TV-style instant browse) while keeping the SyncPlay
 * banner directly one D-pad Up away (full width, 100% reachable), falling back to SyncPlay
 * or Libraries if no media rails exist.
 */
internal fun resolveHomeInitialFocusSection(sections: List<HomeSectionKey>): HomeSectionKey? =
    sections.firstOrNull { it in MEDIA_RAIL_SECTIONS } ?: sections.firstOrNull()

/**
 * Picks the top-most target when moving Down from the Top Navigation Bar:
 * always lands on the top-most populated section (SyncPlay banner first if active, else first rail).
 */
internal fun resolveHomeTopEntrySection(sections: List<HomeSectionKey>): HomeSectionKey? =
    sections.firstOrNull()

/**
 * Guards against Compose's `IllegalStateException: FocusRequester is not initialized`
 * when a LazyColumn item holding a FocusRequester has been scrolled off-screen and disposed.
 */
internal fun canRequestFocusSafely(isTargetAttached: Boolean, hasContent: Boolean): Boolean =
    isTargetAttached && hasContent

/**
 * Builds concise Netflix-style tech/codec pills for the Hero Stage (up to 3 pills: resolution, HDR, audio).
 */
internal fun buildHeroTechBadgePills(item: MediaItem): List<String> {
    val tech = extractMediaTechBadges(item)
    return listOfNotNull(
        tech.resolution,
        tech.hdr,
        tech.audioChannels ?: tech.audioCodec,
    ).distinct().take(3)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    jellyfinApi: JellyfinApiClient,
    trailerResolver: TrailerResolver,
    okHttpClient: OkHttpClient,
    syncPlayState: SyncPlayUiState,
    onOpenItem: (MediaItem) -> Unit,
    onPlayItemDirect: (MediaItem) -> Unit,
    onOpenLibrary: (LibraryView) -> Unit,
    onOpenSyncPlayPanel: () -> Unit,
    onJoinGroup: (String) -> Unit,
    trailersEnabled: Boolean = true,
    primaryFocusRequester: FocusRequester = remember { FocusRequester() },
    topEntryFocusRequester: FocusRequester = remember { FocusRequester() },
    topBarFocusRequester: FocusRequester? = null,
    onTopEntryAttachedChanged: (Boolean) -> Unit = {},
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
    var focusedCardSlotKey by remember { mutableStateOf<String?>(null) }
    var rawFocusedHero by remember { mutableStateOf<FocusedHeroPresentation?>(null) }
    var displayedHero by remember { mutableStateOf<FocusedHeroPresentation?>(null) }

    val hasSyncPlayBanner = syncPlayState.joined || syncPlayState.openGroups.isNotEmpty()
    val sectionOrder = remember(state.feed, hasSyncPlayBanner) {
        computeHomeSectionOrder(state.feed, hasSyncPlayBanner)
    }
    val hasAnySection = sectionOrder.isNotEmpty()
    val initialFocusSection = remember(sectionOrder) {
        resolveHomeInitialFocusSection(sectionOrder)
    }
    val topEntrySection = remember(sectionOrder) {
        resolveHomeTopEntrySection(sectionOrder)
    }
    val bottomSection = sectionOrder.lastOrNull()

    val defaultHeroPresentation = remember(state.heroSlides, state.feed) {
        state.heroSlides.firstOrNull()?.let { slide ->
            FocusedHeroPresentation(
                slotKey = "hero_${slide.item.id}",
                item = slide.item,
                badgeLabel = slide.badgeLabel,
            )
        } ?: state.feed.continueWatching.firstOrNull()?.let {
            FocusedHeroPresentation("cw_${it.id}", it, "Continue Watching")
        } ?: state.feed.nextUp.firstOrNull()?.let {
            FocusedHeroPresentation("nu_${it.id}", it, "Next Up")
        } ?: state.feed.recentlyAdded.firstOrNull()?.let {
            FocusedHeroPresentation("ra_${it.id}", it, "Recently Added")
        }
    }

    // Debounce Hero backdrop/metadata switches while rapidly holding D-pad Left/Right/Up/Down
    LaunchedEffect(rawFocusedHero?.slotKey, defaultHeroPresentation?.slotKey) {
        val target = rawFocusedHero ?: defaultHeroPresentation
        if (target == null) {
            displayedHero = null
            return@LaunchedEffect
        }
        if (displayedHero == null) {
            displayedHero = target
            return@LaunchedEffect
        }
        if (displayedHero?.slotKey != target.slotKey || displayedHero?.item != target.item) {
            delay(HERO_FOCUS_DEBOUNCE_MS)
            displayedHero = target
        }
    }

    val knownItems = remember(state.feed) {
        state.feed.allMediaItems
    }

    val effectiveTrailerTarget: TrailerFocusTarget? = remember(
        trailersEnabled,
        homeContentHasFocus,
        focusedCardSlotKey,
        displayedHero?.slotKey,
        displayedHero?.item?.id,
    ) {
        resolveInlineTrailerTarget(
            trailersEnabled = trailersEnabled,
            homeContentHasFocus = homeContentHasFocus,
            focusedCardSlotKey = focusedCardSlotKey,
            displayedHero = displayedHero,
        )
    }

    val trailerController = rememberTrailerPreviewController(
        trailerResolver = trailerResolver,
        jellyfinApi = jellyfinApi,
        okHttpClient = okHttpClient,
        focusedTarget = effectiveTrailerTarget,
        knownItems = knownItems,
        enabled = trailersEnabled && homeContentHasFocus && focusedCardSlotKey != null,
    )

    // Ensure attachment callback resets cleanly if HomeScreen leaves composition
    DisposableEffect(Unit) {
        onDispose {
            onTopEntryAttachedChanged(false)
        }
    }

    when {
        state.loading && !hasAnySection -> {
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
        !state.error.isNullOrBlank() && !hasAnySection -> {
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
        initialFocusSection == null -> {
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
            val isScrolledPastTop by remember(listState) {
                derivedStateOf {
                    listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 20
                }
            }

            LaunchedEffect(isScrolledPastTop) {
                onScrollStateChanged(isScrolledPastTop)
            }

            RequestInitialFocus(
                focusRequester = primaryFocusRequester,
                enabled = !hasClaimedInitialFocus,
                key1 = initialFocusSection,
                isTargetFocused = {
                    val focused = homeContentHasFocus
                    if (focused) hasClaimedInitialFocus = true
                    focused
                },
            )
            LaunchedEffect(focusRestoreKey) {
                if (focusRestoreKey > 0) {
                    primaryFocusRequester.requestFocusWithRetry(
                        isTargetFocused = { homeContentHasFocus },
                    )
                }
            }

            val verticalBringIntoViewSpec = rememberTvVerticalPaddedBringIntoViewSpec(
                topClearance = 8.dp,
                bottomClearance = 22.dp,
            )
            val railPivotSpec = rememberNetflixPivotBringIntoViewSpec(pivotOffset = RAIL_START_PADDING)

            val activeHero = displayedHero ?: defaultHeroPresentation

            Column(
                modifier = modifier
                    .fillMaxSize()
                    .background(TvColors.bg)
                    .onPreviewKeyEvent { keyEvent ->
                        // Allow Menu / M / Info / Mute key to toggle trailer audio while a preview plays
                        val isMuteToggleKey = keyEvent.key == Key.Menu ||
                            keyEvent.key == Key.M ||
                            keyEvent.key == Key.Info ||
                            keyEvent.key == Key.VolumeMute
                        if (isMuteToggleKey &&
                            activeHero != null &&
                            trailerController.isPlayingFor(activeHero.slotKey)
                        ) {
                            if (keyEvent.type == KeyEventType.KeyDown && keyEvent.nativeKeyEvent.repeatCount == 0) {
                                trailerController.toggleMute()
                            }
                            true
                        } else {
                            false
                        }
                    },
            ) {
                // ---------------------------------------------------------------- Pinned Netflix TV Hero Stage
                if (activeHero != null) {
                    NetflixHeroStage(
                        presentation = activeHero,
                        trailerController = trailerController,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(HERO_STAGE_HEIGHT),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(62.dp),
                    )
                }

                // ---------------------------------------------------------------- Smooth Lower Shelf Viewport
                CompositionLocalProvider(LocalBringIntoViewSpec provides verticalBringIntoViewSpec) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .onFocusChanged { fs ->
                                homeContentHasFocus = fs.hasFocus
                            },
                        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Active SyncPlay status or Open Groups quick-join banner (full-width & 100% D-pad reachable)
                        if (hasSyncPlayBanner) {
                            item(key = "syncplay_banner", contentType = "syncplay_banner") {
                                val isTopEntry = topEntrySection == HomeSectionKey.SYNCPLAY
                                val isInitial = initialFocusSection == HomeSectionKey.SYNCPLAY
                                val isBottom = bottomSection == HomeSectionKey.SYNCPLAY

                                if (isTopEntry) {
                                    DisposableEffect("top_entry_syncplay") {
                                        onTopEntryAttachedChanged(true)
                                        onDispose { onTopEntryAttachedChanged(false) }
                                    }
                                }

                                HomeSyncPlayBanner(
                                    syncPlayState = syncPlayState,
                                    onOpenSyncPlayPanel = {
                                        trailerController.release()
                                        onOpenSyncPlayPanel()
                                    },
                                    onJoinGroup = { gid ->
                                        trailerController.release()
                                        onJoinGroup(gid)
                                    },
                                    primaryFocusRequester = if (isInitial) primaryFocusRequester else null,
                                    topEntryFocusRequester = if (isTopEntry) topEntryFocusRequester else null,
                                    upFocusRequester = if (isTopEntry) topBarFocusRequester else null,
                                    isBottomSection = isBottom,
                                    modifier = Modifier.padding(horizontal = RAIL_START_PADDING),
                                )
                            }
                        }

                        // Continue Watching — 16:9 cinema cards with progress bar, S1 E4 · Title, 1-click resume
                        if (state.feed.continueWatching.isNotEmpty()) {
                            item(key = "continue_watching", contentType = "media_rail") {
                                val isTopEntry = topEntrySection == HomeSectionKey.CONTINUE_WATCHING
                                val isInitial = initialFocusSection == HomeSectionKey.CONTINUE_WATCHING
                                val isBottom = bottomSection == HomeSectionKey.CONTINUE_WATCHING

                                if (isTopEntry) {
                                    DisposableEffect("top_entry_cw") {
                                        onTopEntryAttachedChanged(true)
                                        onDispose { onTopEntryAttachedChanged(false) }
                                    }
                                }

                                NetflixMediaRail(
                                    title = "Continue Watching",
                                    trailing = "Select to resume",
                                    rowKeyPrefix = "cw",
                                    heroBadgeLabel = "Continue Watching",
                                    items = state.feed.continueWatching,
                                    preferPosterWhenCompact = false,
                                    pivotSpec = railPivotSpec,
                                    trailerController = trailerController,
                                    firstItemPrimaryRequester = if (isInitial) primaryFocusRequester else null,
                                    firstItemTopEntryRequester = if (isTopEntry) topEntryFocusRequester else null,
                                    upFocusRequester = if (isTopEntry) topBarFocusRequester else null,
                                    isBottomSection = isBottom,
                                    onItemFocused = { presentation ->
                                        focusedCardSlotKey = presentation.slotKey
                                        rawFocusedHero = presentation
                                    },
                                    onItemFocusLost = { slotKey ->
                                        if (focusedCardSlotKey == slotKey) {
                                            focusedCardSlotKey = null
                                        }
                                    },
                                    onItemClick = { item ->
                                        trailerController.release()
                                        onPlayItemDirect(item)
                                    },
                                )
                            }
                        }

                        // Next Up — 16:9 cinema cards with S1 E4 · Title and 1-click resume
                        if (state.feed.nextUp.isNotEmpty()) {
                            item(key = "next_up", contentType = "media_rail") {
                                val isTopEntry = topEntrySection == HomeSectionKey.NEXT_UP
                                val isInitial = initialFocusSection == HomeSectionKey.NEXT_UP
                                val isBottom = bottomSection == HomeSectionKey.NEXT_UP

                                if (isTopEntry) {
                                    DisposableEffect("top_entry_nu") {
                                        onTopEntryAttachedChanged(true)
                                        onDispose { onTopEntryAttachedChanged(false) }
                                    }
                                }

                                NetflixMediaRail(
                                    title = "Next Up",
                                    rowKeyPrefix = "nu",
                                    heroBadgeLabel = "Next Up",
                                    items = state.feed.nextUp,
                                    preferPosterWhenCompact = false,
                                    pivotSpec = railPivotSpec,
                                    trailerController = trailerController,
                                    firstItemPrimaryRequester = if (isInitial) primaryFocusRequester else null,
                                    firstItemTopEntryRequester = if (isTopEntry) topEntryFocusRequester else null,
                                    upFocusRequester = if (isTopEntry) topBarFocusRequester else null,
                                    isBottomSection = isBottom,
                                    onItemFocused = { presentation ->
                                        focusedCardSlotKey = presentation.slotKey
                                        rawFocusedHero = presentation
                                    },
                                    onItemFocusLost = { slotKey ->
                                        if (focusedCardSlotKey == slotKey) {
                                            focusedCardSlotKey = null
                                        }
                                    },
                                    onItemClick = { item ->
                                        trailerController.release()
                                        onPlayItemDirect(item)
                                    },
                                )
                            }
                        }

                        // Recently Added — crisp 2:3 movie/series posters, GPU-only scale focus
                        if (state.feed.recentlyAdded.isNotEmpty()) {
                            item(key = "recently_added", contentType = "media_rail") {
                                val isTopEntry = topEntrySection == HomeSectionKey.RECENTLY_ADDED
                                val isInitial = initialFocusSection == HomeSectionKey.RECENTLY_ADDED
                                val isBottom = bottomSection == HomeSectionKey.RECENTLY_ADDED

                                if (isTopEntry) {
                                    DisposableEffect("top_entry_ra") {
                                        onTopEntryAttachedChanged(true)
                                        onDispose { onTopEntryAttachedChanged(false) }
                                    }
                                }

                                NetflixMediaRail(
                                    title = "Recently Added",
                                    rowKeyPrefix = "ra",
                                    heroBadgeLabel = "Recently Added",
                                    items = state.feed.recentlyAdded,
                                    preferPosterWhenCompact = true,
                                    pivotSpec = railPivotSpec,
                                    trailerController = trailerController,
                                    firstItemPrimaryRequester = if (isInitial) primaryFocusRequester else null,
                                    firstItemTopEntryRequester = if (isTopEntry) topEntryFocusRequester else null,
                                    upFocusRequester = if (isTopEntry) topBarFocusRequester else null,
                                    isBottomSection = isBottom,
                                    onItemFocused = { presentation ->
                                        focusedCardSlotKey = presentation.slotKey
                                        rawFocusedHero = presentation
                                    },
                                    onItemFocusLost = { slotKey ->
                                        if (focusedCardSlotKey == slotKey) {
                                            focusedCardSlotKey = null
                                        }
                                    },
                                    onItemClick = { item ->
                                        trailerController.release()
                                        onOpenItem(item)
                                    },
                                )
                            }
                        }

                        // Suggested For You — Jellyfin /Users/{uid}/Suggestions
                        if (state.feed.suggested.isNotEmpty()) {
                            item(key = "suggested", contentType = "media_rail") {
                                DiscoveryRailItem(
                                    section = HomeSectionKey.SUGGESTED,
                                    title = "Suggested For You",
                                    rowKeyPrefix = "sg",
                                    items = state.feed.suggested,
                                    isLastRowOfSection = true,
                                    topEntrySection = topEntrySection,
                                    initialFocusSection = initialFocusSection,
                                    bottomSection = bottomSection,
                                    primaryFocusRequester = primaryFocusRequester,
                                    topEntryFocusRequester = topEntryFocusRequester,
                                    topBarFocusRequester = topBarFocusRequester,
                                    onTopEntryAttachedChanged = onTopEntryAttachedChanged,
                                    pivotSpec = railPivotSpec,
                                    trailerController = trailerController,
                                    onItemFocused = { presentation ->
                                        focusedCardSlotKey = presentation.slotKey
                                        rawFocusedHero = presentation
                                    },
                                    onItemFocusLost = { slotKey ->
                                        if (focusedCardSlotKey == slotKey) {
                                            focusedCardSlotKey = null
                                        }
                                    },
                                    onItemClick = { item ->
                                        trailerController.release()
                                        onOpenItem(item)
                                    },
                                )
                            }
                        }

                        // Because You Watched X / Starring Y — Jellyfin /Movies/Recommendations
                        val recommendationRows = state.feed.recommendations.filter { it.items.isNotEmpty() }
                        recommendationRows.forEachIndexed { rowIdx, row ->
                            item(key = "rec_${rowIdx}_${row.id}", contentType = "media_rail") {
                                DiscoveryRailItem(
                                    section = HomeSectionKey.RECOMMENDATIONS,
                                    title = row.title,
                                    rowKeyPrefix = "rc${rowIdx}",
                                    items = row.items,
                                    isFirstRowOfSection = rowIdx == 0,
                                    isLastRowOfSection = rowIdx == recommendationRows.lastIndex,
                                    topEntrySection = topEntrySection,
                                    initialFocusSection = initialFocusSection,
                                    bottomSection = bottomSection,
                                    primaryFocusRequester = primaryFocusRequester,
                                    topEntryFocusRequester = topEntryFocusRequester,
                                    topBarFocusRequester = topBarFocusRequester,
                                    onTopEntryAttachedChanged = onTopEntryAttachedChanged,
                                    pivotSpec = railPivotSpec,
                                    trailerController = trailerController,
                                    onItemFocused = { presentation ->
                                        focusedCardSlotKey = presentation.slotKey
                                        rawFocusedHero = presentation
                                    },
                                    onItemFocusLost = { slotKey ->
                                        if (focusedCardSlotKey == slotKey) {
                                            focusedCardSlotKey = null
                                        }
                                    },
                                    onItemClick = { item ->
                                        trailerController.release()
                                        onOpenItem(item)
                                    },
                                )
                            }
                        }

                        // Top Rated — curated discovery row when Jellyfin has no personal recommendations yet
                        if (state.feed.topRated.isNotEmpty()) {
                            item(key = "top_rated", contentType = "media_rail") {
                                DiscoveryRailItem(
                                    section = HomeSectionKey.TOP_RATED,
                                    title = "Top Rated",
                                    rowKeyPrefix = "tr",
                                    items = state.feed.topRated,
                                    isLastRowOfSection = true,
                                    topEntrySection = topEntrySection,
                                    initialFocusSection = initialFocusSection,
                                    bottomSection = bottomSection,
                                    primaryFocusRequester = primaryFocusRequester,
                                    topEntryFocusRequester = topEntryFocusRequester,
                                    topBarFocusRequester = topBarFocusRequester,
                                    onTopEntryAttachedChanged = onTopEntryAttachedChanged,
                                    pivotSpec = railPivotSpec,
                                    trailerController = trailerController,
                                    onItemFocused = { presentation ->
                                        focusedCardSlotKey = presentation.slotKey
                                        rawFocusedHero = presentation
                                    },
                                    onItemFocusLost = { slotKey ->
                                        if (focusedCardSlotKey == slotKey) {
                                            focusedCardSlotKey = null
                                        }
                                    },
                                    onItemClick = { item ->
                                        trailerController.release()
                                        onOpenItem(item)
                                    },
                                )
                            }
                        }

                        // Libraries quick row — clamped edges so scrolling past the last option never jumps to Home
                        if (state.feed.libraries.isNotEmpty()) {
                            item(key = "libraries", contentType = "libraries_rail") {
                                val isTopEntry = topEntrySection == HomeSectionKey.LIBRARIES
                                val isInitial = initialFocusSection == HomeSectionKey.LIBRARIES
                                val isBottom = bottomSection == HomeSectionKey.LIBRARIES

                                if (isTopEntry) {
                                    DisposableEffect("top_entry_lib") {
                                        onTopEntryAttachedChanged(true)
                                        onDispose { onTopEntryAttachedChanged(false) }
                                    }
                                }

                                LibrariesQuickRail(
                                    libraries = state.feed.libraries,
                                    pivotSpec = railPivotSpec,
                                    firstItemPrimaryRequester = if (isInitial) primaryFocusRequester else null,
                                    firstItemTopEntryRequester = if (isTopEntry) topEntryFocusRequester else null,
                                    upFocusRequester = if (isTopEntry) topBarFocusRequester else null,
                                    isBottomSection = isBottom,
                                    onOpenLibrary = { lib ->
                                        trailerController.release()
                                        onOpenLibrary(lib)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NetflixHeroStage(
    presentation: FocusedHeroPresentation,
    trailerController: TrailerPreviewController,
    modifier: Modifier = Modifier,
) {
    val item = presentation.item
    val backdropUrl = remember(item.id, item.backdropUrl, item.thumbUrl, item.posterUrl) {
        item.backdropUrl ?: item.thumbUrl ?: item.posterUrl
    }
    val primaryTitle = remember(item.id, item.name, item.seriesName, item.isEpisode) {
        if (item.isEpisode && !item.seriesName.isNullOrBlank()) {
            item.seriesName
        } else {
            item.name
        }
    }
    val subtitle = remember(
        item.id,
        item.isEpisode,
        item.parentIndexNumber,
        item.indexNumber,
        item.name,
        item.tagline,
    ) {
        if (item.isEpisode) {
            Formatters.formatCompactEpisodeLabel(
                season = item.parentIndexNumber,
                episode = item.indexNumber,
                episodeTitle = item.name,
            ).takeIf { it.isNotEmpty() }
        } else {
            item.tagline
        }
    }
    val techBadges = remember(item.id, item.streams, item.width, item.height, item.videoCodec, item.audioCodec) {
        buildHeroTechBadgePills(item)
    }
    val basicMetaLine = remember(item.id, item.productionYear, item.runtimeTicks) {
        listOfNotNull(
            item.productionYear?.toString(),
            Formatters.formatRuntimeShort(item.runtimeTicks).takeIf { it.isNotEmpty() },
        ).joinToString(" · ")
    }
    val genresLine = remember(item.id, item.genres) {
        item.genres.take(3).joinToString(" · ")
    }

    val posMs = if (item.played) 0L else Formatters.ticksToMs(item.playbackPositionTicks)
    val durMs = Formatters.ticksToMs(item.runtimeTicks)
    val resumeFraction = if (item.played) 0f else Formatters.playedFraction(item.playbackPositionTicks, item.runtimeTicks)
    val remainingMinutes = if (posMs > 0L && durMs > posMs) {
        ((durMs - posMs) / 60_000L).coerceAtLeast(1L)
    } else {
        null
    }

    val isTrailerPlaying = trailerController.isPlayingFor(presentation.slotKey)
    val isClipFallback = trailerController.activeStream?.isClipFallback == true

    Box(
        modifier = modifier.background(TvColors.bg),
    ) {
        // Strictly static backdrop image (hover trailers always play inline inside the focused rail card)
        if (!backdropUrl.isNullOrBlank()) {
            AsyncImage(
                model = backdropUrl,
                contentDescription = primaryTitle,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Single-pass cached readability scrim fading seamlessly into true black
        Box(
            modifier = Modifier
                .fillMaxSize()
                .heroStageScrim(includeTopVignette = false),
        )

        // Left-aligned Netflix TV Hero metadata (clears floating Top Navigation Bar)
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = RAIL_START_PADDING, end = 40.dp, top = 54.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            var logoFailed by remember(item.id, item.logoUrl) { mutableStateOf(false) }

            // Eyebrow section badge + episode label or tagline
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = presentation.badgeLabel.uppercase(Locale.US),
                    color = TvColors.accent,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.1.sp,
                    maxLines = 1,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = "·",
                        color = TvColors.textFaint,
                        fontSize = 11.sp,
                    )
                    Text(
                        text = subtitle,
                        color = TvColors.textDim,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 420.dp),
                    )
                }
            }

            // Official Jellyfin ClearLogo or crisp bold typography
            if (!item.logoUrl.isNullOrBlank() && !logoFailed) {
                AsyncImage(
                    model = item.logoUrl,
                    contentDescription = primaryTitle,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    onError = { logoFailed = true },
                    modifier = Modifier
                        .heightIn(max = 46.dp)
                        .widthIn(max = 320.dp),
                )
            } else {
                Text(
                    text = primaryTitle,
                    color = TvColors.text,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 30.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 560.dp),
                )
            }

            // Year · Runtime · Rating · ★ Score · 4K · HDR · 5.1 · Genres (clean borderless typography)
            val heroMetaParts = buildList {
                if (basicMetaLine.isNotEmpty()) add(basicMetaLine to TvColors.textDim)
                item.officialRating?.takeIf { it.isNotBlank() }?.let { add(it to TvColors.text) }
                item.communityRating?.takeIf { it > 0.0 }?.let { rating ->
                    add(String.format(Locale.US, "★ %.1f", rating) to TvColors.warn)
                }
                if (techBadges.isNotEmpty()) {
                    add(techBadges.joinToString(" · ") to TvColors.text.copy(alpha = 0.92f))
                }
                if (genresLine.isNotEmpty()) add(genresLine to TvColors.textDim)
            }
            if (heroMetaParts.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.widthIn(max = 640.dp),
                ) {
                    heroMetaParts.forEachIndexed { idx, (label, color) ->
                        if (idx > 0) {
                            Text(
                                text = "·",
                                color = TvColors.textFaint,
                                fontSize = 11.5.sp,
                            )
                        }
                        Text(
                            text = label,
                            color = color,
                            style = TabularNumStyle.copy(
                                fontSize = 12.sp,
                                fontWeight = if (color == TvColors.textDim) FontWeight.Medium else FontWeight.SemiBold,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Concise 2–3 line synopsis
            if (!item.overview.isNullOrBlank()) {
                Text(
                    text = item.overview,
                    color = TvColors.text.copy(alpha = 0.84f),
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    maxLines = if (resumeFraction > 0.01f) 2 else 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 540.dp),
                )
            }

            // Clear resume progress bar for in-progress titles
            if (resumeFraction > 0.01f) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .widthIn(max = 300.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(TvColors.meterTrack),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(resumeFraction)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(999.dp))
                                .background(TvColors.accent),
                        )
                    }
                    remainingMinutes?.let { rem ->
                        Text(
                            text = "${rem}m left",
                            color = TvColors.textDim,
                            style = TabularNumStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Netflix-style subtle mute/unmute indicator badge over the Hero stage
        TrailerAudioStatusBadge(
            visible = isTrailerPlaying,
            isMuted = trailerController.isMuted,
            isClipFallback = isClipFallback,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 40.dp, bottom = 14.dp),
        )
    }
}

/**
 * Discovery poster rail (Suggested / Recommendations / Top Rated) with the same top-entry,
 * initial-focus and bottom-edge wiring as the fixed Home rails. Multi-row sections
 * (recommendations) only wire top-entry on their first row and bottom clamping on their last.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DiscoveryRailItem(
    section: HomeSectionKey,
    title: String,
    rowKeyPrefix: String,
    items: List<MediaItem>,
    isLastRowOfSection: Boolean,
    topEntrySection: HomeSectionKey?,
    initialFocusSection: HomeSectionKey?,
    bottomSection: HomeSectionKey?,
    primaryFocusRequester: FocusRequester,
    topEntryFocusRequester: FocusRequester,
    topBarFocusRequester: FocusRequester?,
    onTopEntryAttachedChanged: (Boolean) -> Unit,
    pivotSpec: androidx.compose.foundation.gestures.BringIntoViewSpec,
    trailerController: TrailerPreviewController,
    onItemFocused: (FocusedHeroPresentation) -> Unit,
    onItemFocusLost: (String) -> Unit,
    onItemClick: (MediaItem) -> Unit,
    isFirstRowOfSection: Boolean = true,
) {
    val isTopEntry = isFirstRowOfSection && topEntrySection == section
    val isInitial = isFirstRowOfSection && initialFocusSection == section
    val isBottom = isLastRowOfSection && bottomSection == section

    if (isTopEntry) {
        DisposableEffect("top_entry_$rowKeyPrefix") {
            onTopEntryAttachedChanged(true)
            onDispose { onTopEntryAttachedChanged(false) }
        }
    }

    NetflixMediaRail(
        title = title,
        rowKeyPrefix = rowKeyPrefix,
        heroBadgeLabel = title,
        items = items,
        preferPosterWhenCompact = true,
        pivotSpec = pivotSpec,
        trailerController = trailerController,
        firstItemPrimaryRequester = if (isInitial) primaryFocusRequester else null,
        firstItemTopEntryRequester = if (isTopEntry) topEntryFocusRequester else null,
        upFocusRequester = if (isTopEntry) topBarFocusRequester else null,
        isBottomSection = isBottom,
        onItemFocused = onItemFocused,
        onItemFocusLost = onItemFocusLost,
        onItemClick = onItemClick,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NetflixMediaRail(
    title: String,
    rowKeyPrefix: String,
    heroBadgeLabel: String,
    items: List<MediaItem>,
    preferPosterWhenCompact: Boolean,
    pivotSpec: androidx.compose.foundation.gestures.BringIntoViewSpec,
    trailerController: TrailerPreviewController,
    firstItemPrimaryRequester: FocusRequester?,
    firstItemTopEntryRequester: FocusRequester?,
    upFocusRequester: FocusRequester?,
    isBottomSection: Boolean,
    onItemFocused: (FocusedHeroPresentation) -> Unit,
    onItemFocusLost: (String) -> Unit,
    onItemClick: (MediaItem) -> Unit,
    trailing: String? = null,
) {
    val rowState = rememberLazyListState()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TvSectionHeader(
            title = title,
            trailing = trailing,
            modifier = Modifier.padding(horizontal = RAIL_START_PADDING),
        )
        CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
            LazyRow(
                state = rowState,
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(),
                contentPadding = PaddingValues(
                    start = RAIL_START_PADDING,
                    end = RAIL_TRAILING_PIVOT_PADDING,
                    top = 6.dp,
                    bottom = 10.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                itemsIndexed(
                    items = items,
                    key = { _, it -> "${rowKeyPrefix}_${it.id}" },
                    contentType = { _, _ -> if (preferPosterWhenCompact) "poster_card" else "landscape_card" },
                ) { idx, item ->
                    val slotKey = "${rowKeyPrefix}_${item.id}"
                    val extraTopEntryMod = if (idx == 0 &&
                        firstItemTopEntryRequester != null &&
                        firstItemTopEntryRequester !== firstItemPrimaryRequester
                    ) {
                        Modifier.focusRequester(firstItemTopEntryRequester)
                    } else {
                        Modifier
                    }
                    val upMod = if (upFocusRequester != null) {
                        Modifier.focusProperties { up = upFocusRequester }
                    } else {
                        Modifier
                    }

                    // Every rail card (16:9 landscape or expanding 2:3 -> 16:9 poster) hosts its trailer inline.
                    val cardTrailerLayer: @Composable () -> Unit = {
                        TrailerPreviewSurface(
                            controller = trailerController,
                            slotKey = slotKey,
                            showBadge = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    TvNetflixRailCard(
                        item = item,
                        onClick = { onItemClick(item) },
                        focusRequester = if (idx == 0) {
                            firstItemPrimaryRequester ?: firstItemTopEntryRequester
                        } else {
                            null
                        },
                        preferPosterWhenCompact = preferPosterWhenCompact,
                        isTrailerPlaying = trailerController.isPlayingFor(slotKey),
                        onFocusedChanged = { focused ->
                            if (focused) {
                                onItemFocused(
                                    FocusedHeroPresentation(
                                        slotKey = slotKey,
                                        item = item,
                                        badgeLabel = heroBadgeLabel,
                                    ),
                                )
                            } else {
                                onItemFocusLost(slotKey)
                            }
                        },
                        trailerLayer = cardTrailerLayer,
                        modifier = Modifier
                            .then(extraTopEntryMod)
                            .then(upMod)
                            .railFocusBoundary(
                                index = idx,
                                itemCount = items.size,
                                isBottomSection = isBottomSection,
                            ),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibrariesQuickRail(
    libraries: List<LibraryView>,
    pivotSpec: androidx.compose.foundation.gestures.BringIntoViewSpec,
    firstItemPrimaryRequester: FocusRequester?,
    firstItemTopEntryRequester: FocusRequester?,
    upFocusRequester: FocusRequester?,
    isBottomSection: Boolean,
    onOpenLibrary: (LibraryView) -> Unit,
) {
    val libRowState = rememberLazyListState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TvSectionHeader(
            title = "Libraries",
            modifier = Modifier.padding(horizontal = RAIL_START_PADDING),
        )
        CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
            LazyRow(
                state = libRowState,
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(),
                contentPadding = PaddingValues(
                    start = RAIL_START_PADDING,
                    end = RAIL_TRAILING_PIVOT_PADDING,
                    top = 6.dp,
                    bottom = 10.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(
                    items = libraries,
                    key = { _, it -> "lib_${it.id}" },
                    contentType = { _, _ -> "library_tile" },
                ) { idx, lib ->
                    val extraTopEntryMod = if (idx == 0 &&
                        firstItemTopEntryRequester != null &&
                        firstItemTopEntryRequester !== firstItemPrimaryRequester
                    ) {
                        Modifier.focusRequester(firstItemTopEntryRequester)
                    } else {
                        Modifier
                    }
                    val upMod = if (upFocusRequester != null) {
                        Modifier.focusProperties { up = upFocusRequester }
                    } else {
                        Modifier
                    }

                    LibraryTile(
                        library = lib,
                        onClick = { onOpenLibrary(lib) },
                        focusRequester = if (idx == 0) {
                            firstItemPrimaryRequester ?: firstItemTopEntryRequester
                        } else {
                            null
                        },
                        modifier = Modifier
                            .then(extraTopEntryMod)
                            .then(upMod)
                            .railFocusBoundary(
                                index = idx,
                                itemCount = libraries.size,
                                isBottomSection = isBottomSection,
                            ),
                    )
                }
            }
        }
    }
}

/**
 * Full-width focusable SyncPlay banner so navigating Up from ANY rail card or Down from the
 * Top Navigation Bar hits "Manage SyncPlay" / "Join Now" 100% deterministically.
 */
@Composable
private fun HomeSyncPlayBanner(
    syncPlayState: SyncPlayUiState,
    onOpenSyncPlayPanel: () -> Unit,
    onJoinGroup: (String) -> Unit,
    primaryFocusRequester: FocusRequester? = null,
    topEntryFocusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    isBottomSection: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val requesterMod = Modifier
        .then(if (primaryFocusRequester != null) Modifier.focusRequester(primaryFocusRequester) else Modifier)
        .then(
            if (topEntryFocusRequester != null && topEntryFocusRequester !== primaryFocusRequester) {
                Modifier.focusRequester(topEntryFocusRequester)
            } else {
                Modifier
            },
        )
    val upMod = if (upFocusRequester != null) {
        Modifier.focusProperties { up = upFocusRequester }
    } else {
        Modifier
    }

    if (syncPlayState.joined) {
        var isFocused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(
            targetValue = if (isFocused) 1.012f else 1.0f,
            animationSpec = tween(durationMillis = 115, easing = FastOutSlowInEasing),
            label = "syncPlayBannerScale",
        )
        Surface(
            onClick = onOpenSyncPlayPanel,
            modifier = modifier
                .fillMaxWidth()
                .zIndex(if (isFocused) 1f else 0f)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .then(requesterMod)
                .then(upMod)
                .railFocusBoundary(index = 0, itemCount = 1, isBottomSection = isBottomSection)
                .onFocusChanged { isFocused = it.isFocused },
            shape = ClickableSurfaceDefaults.shape(shape = BANNER_SHAPE),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = TvColors.surface,
                focusedContainerColor = TvColors.surfaceRaised,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, TvColors.accent.copy(alpha = 0.45f)), shape = BANNER_SHAPE),
                focusedBorder = Border(BorderStroke(2.2.dp, TvColors.text), shape = BANNER_SHAPE),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(TvColors.accent),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = syncPlayState.groupName.orEmpty().ifBlank { "SyncPlay Active" },
                            color = TvColors.text,
                            fontSize = 14.sp,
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
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isFocused) TvColors.accent else Color.Transparent)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Group,
                        contentDescription = null,
                        tint = if (isFocused) TvColors.onAccent else TvColors.textDim,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "Manage SyncPlay",
                        color = if (isFocused) TvColors.onAccent else TvColors.text,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    } else {
        val firstGroup = syncPlayState.openGroups.firstOrNull() ?: return
        val hasMultiple = syncPlayState.openGroups.size > 1
        var isMainFocused by remember { mutableStateOf(false) }
        val mainScale by animateFloatAsState(
            targetValue = if (isMainFocused) 1.012f else 1.0f,
            animationSpec = tween(durationMillis = 115, easing = FastOutSlowInEasing),
            label = "syncPlayJoinScale",
        )

        Row(
            modifier = modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                onClick = { if (!syncPlayState.busy) onJoinGroup(firstGroup.groupId) },
                enabled = !syncPlayState.busy,
                modifier = Modifier
                    .weight(1f)
                    .zIndex(if (isMainFocused) 1f else 0f)
                    .graphicsLayer {
                        scaleX = mainScale
                        scaleY = mainScale
                    }
                    .then(requesterMod)
                    .then(upMod)
                    .railFocusBoundary(
                        index = 0,
                        itemCount = if (hasMultiple) 2 else 1,
                        isBottomSection = isBottomSection,
                    )
                    .onFocusChanged { isMainFocused = it.isFocused },
                shape = ClickableSurfaceDefaults.shape(shape = BANNER_SHAPE),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = TvColors.surface,
                    focusedContainerColor = TvColors.surfaceRaised,
                ),
                border = ClickableSurfaceDefaults.border(
                    border = Border.None,
                    focusedBorder = Border(BorderStroke(2.2.dp, TvColors.text), shape = BANNER_SHAPE),
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Group,
                        contentDescription = null,
                        tint = TvColors.accent,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Live SyncPlay: ${firstGroup.groupName}",
                            color = TvColors.text,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = SyncPlayHelpers.formatGroupSubtitle(firstGroup, syncPlayState.selfUserName),
                            color = TvColors.textDim,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(TvColors.accent)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (syncPlayState.busy) {
                            CircularProgressIndicator(
                                color = TvColors.onAccent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(13.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = TvColors.onAccent,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        Text(
                            text = "Join Now",
                            color = TvColors.onAccent,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }

            if (hasMultiple) {
                TvButton(
                    label = "All (${syncPlayState.openGroups.size})",
                    onClick = onOpenSyncPlayPanel,
                    variant = TvButtonVariant.Secondary,
                    compact = true,
                    modifier = Modifier
                        .then(upMod)
                        .railFocusBoundary(index = 1, itemCount = 2, isBottomSection = isBottomSection),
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
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.045f else 1.0f,
        animationSpec = tween(durationMillis = 115, easing = FastOutSlowInEasing),
        label = "libraryTileScale",
    )
    val icon = when (library.collectionType.lowercase(Locale.US)) {
        "movies" -> Icons.Rounded.Movie
        "tvshows" -> Icons.Rounded.Tv
        else -> Icons.Rounded.VideoLibrary
    }
    Surface(
        onClick = onClick,
        modifier = modifier
            .zIndex(if (isFocused) 1f else 0f)
            .width(178.dp)
            .height(60.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { isFocused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(shape = LIBRARY_TILE_SHAPE),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = TvColors.surface,
            focusedContainerColor = TvColors.surfaceFocused,
            contentColor = TvColors.text,
            focusedContentColor = TvColors.text,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(BorderStroke(2.2.dp, TvColors.text), shape = LIBRARY_TILE_SHAPE),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = TvColors.accent,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = library.name,
                color = TvColors.text,
                fontSize = 14.sp,
                fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
