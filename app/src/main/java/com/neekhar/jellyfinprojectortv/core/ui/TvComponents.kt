package com.neekhar.jellyfinprojectortv.core.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon as TvIcon
import androidx.tv.material3.LocalContentColor as TvLocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text as TvText
import coil3.compose.AsyncImage
import com.neekhar.jellyfinprojectortv.core.theme.TabularNumStyle
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayChipTone
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayStatusChip
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

// ------------------------------------------------------------------ Cached GPU Scrim Modifiers

/**
 * Single-pass cached cinema readability scrim for the Hero Stage and Detail header.
 * Caches both horizontal (left metadata fade) and vertical (bottom melt to #000000) brushes
 * per canvas size so zero Brush/Shader objects are allocated during animation or recomposition.
 */
fun Modifier.heroStageScrim(includeTopVignette: Boolean = false): Modifier = this.drawWithCache {
    val horizBrush = Brush.horizontalGradient(
        0.0f to TvColors.bg.copy(alpha = 0.96f),
        0.38f to TvColors.bg.copy(alpha = 0.80f),
        0.65f to TvColors.bg.copy(alpha = 0.30f),
        1.0f to TvColors.bg.copy(alpha = 0.14f),
    )
    val vertBrush = if (includeTopVignette) {
        Brush.verticalGradient(
            0.0f to TvColors.bg.copy(alpha = 0.62f),
            0.22f to Color.Transparent,
            0.66f to TvColors.bg.copy(alpha = 0.78f),
            1.0f to TvColors.bg,
        )
    } else {
        Brush.verticalGradient(
            0.0f to TvColors.bg.copy(alpha = 0.42f),
            0.20f to Color.Transparent,
            0.64f to TvColors.bg.copy(alpha = 0.72f),
            1.0f to TvColors.bg,
        )
    }
    onDrawBehind {
        drawRect(brush = horizBrush)
        drawRect(brush = vertBrush)
    }
}

/**
 * Cached bottom readability scrim for media cards — zero allocations on recomposition.
 */
fun Modifier.cardBottomScrim(): Modifier = this.drawWithCache {
    val brush = Brush.verticalGradient(
        0.0f to Color.Transparent,
        0.42f to Color.Transparent,
        0.78f to Color(0xB8000000),
        1.0f to Color(0xEE000000),
    )
    onDrawBehind {
        drawRect(brush = brush)
    }
}

/**
 * Cached top navigation bar gradient scrim when overlaid above the Hero Stage.
 */
fun Modifier.topBarGradientScrim(elevated: Boolean): Modifier = this.drawWithCache {
    val brush = if (elevated) {
        Brush.verticalGradient(
            0.0f to Color.Black.copy(alpha = 0.92f),
            0.72f to Color.Black.copy(alpha = 0.84f),
            1.0f to Color.Black.copy(alpha = 0.72f),
        )
    } else {
        Brush.verticalGradient(
            0.0f to Color.Black.copy(alpha = 0.72f),
            0.68f to Color.Black.copy(alpha = 0.24f),
            1.0f to Color.Transparent,
        )
    }
    onDrawBehind {
        drawRect(brush = brush)
    }
}

// ------------------------------------------------------------------ TV Focus Edge Clamping

@Immutable
data class RailFocusBoundary(
    val blockLeft: Boolean,
    val blockRight: Boolean,
    val blockDown: Boolean,
)

/**
 * Computes directional D-pad edge locks for a horizontal TV rail item so focus never wraps
 * past the first/last item or escapes past the bottom-most section back to the top bar.
 */
fun computeRailFocusBoundary(
    index: Int,
    itemCount: Int,
    isBottomSection: Boolean,
): RailFocusBoundary = RailFocusBoundary(
    blockLeft = index <= 0,
    blockRight = itemCount <= 0 || index >= itemCount - 1,
    blockDown = isBottomSection,
)

fun Modifier.railFocusBoundary(
    index: Int,
    itemCount: Int,
    isBottomSection: Boolean,
): Modifier {
    val boundary = computeRailFocusBoundary(index, itemCount, isBottomSection)
    if (!boundary.blockLeft && !boundary.blockRight && !boundary.blockDown) return this
    return this.focusProperties {
        if (boundary.blockLeft) left = FocusRequester.Cancel
        if (boundary.blockRight) right = FocusRequester.Cancel
        if (boundary.blockDown) down = FocusRequester.Cancel
    }
}

// ------------------------------------------------------------------ Shared TV Motion & Scroll Specs

/**
 * Computes Netflix-style leading-edge pivot scroll delta so the focused item smoothly glides
 * to [pivotOffsetPx] (the leading start padding of the rail) while the rail scrolls underneath it.
 */
fun calculateNetflixPivotScrollDistance(
    offset: Float,
    size: Float,
    containerSize: Float,
    pivotOffsetPx: Float = 0f,
    tolerancePx: Float = 0.5f,
): Float {
    if (containerSize <= 0f || size <= 0f) return 0f
    val clampedPivot = pivotOffsetPx.coerceIn(0f, (containerSize - size).coerceAtLeast(0f))
    val delta = offset - clampedPivot
    return if (abs(delta) <= tolerancePx) 0f else delta
}

/**
 * Computes padded vertical/grid BringIntoView scroll distance so focused cards and rails
 * keep clean breathing room away from the top nav bar and bottom bezel without clipping.
 */
fun calculatePaddedBringIntoViewScrollDistance(
    offset: Float,
    size: Float,
    containerSize: Float,
    topClearancePx: Float,
    bottomClearancePx: Float,
): Float {
    if (containerSize <= 0f || size <= 0f) return 0f
    val maxUsableTop = (containerSize - size).coerceAtLeast(0f)
    val safeTop = topClearancePx.coerceIn(0f, maxUsableTop)
    val usableBand = (containerSize - safeTop - bottomClearancePx).coerceAtLeast(0f)
    if (size >= usableBand) {
        return offset - safeTop
    }
    val safeBottom = (containerSize - bottomClearancePx).coerceAtLeast(safeTop + size)
    val trailingEdge = offset + size
    return when {
        offset < safeTop -> offset - safeTop
        trailingEdge > safeBottom -> trailingEdge - safeBottom
        else -> 0f
    }
}

@OptIn(ExperimentalFoundationApi::class)
class NetflixPivotBringIntoViewSpec(
    private val pivotOffsetPx: Float,
) : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float = calculateNetflixPivotScrollDistance(
        offset = offset,
        size = size,
        containerSize = containerSize,
        pivotOffsetPx = pivotOffsetPx,
    )
}

@OptIn(ExperimentalFoundationApi::class)
class TvVerticalPaddedBringIntoViewSpec(
    private val topClearancePx: Float,
    private val bottomClearancePx: Float,
    private val suppressScroll: () -> Boolean = { false },
) : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float {
        if (suppressScroll()) return 0f
        return calculatePaddedBringIntoViewScrollDistance(
            offset = offset,
            size = size,
            containerSize = containerSize,
            topClearancePx = topClearancePx,
            bottomClearancePx = bottomClearancePx,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberNetflixPivotBringIntoViewSpec(
    pivotOffset: Dp = 40.dp,
): BringIntoViewSpec {
    val density = LocalDensity.current
    val pivotPx = with(density) { pivotOffset.toPx() }
    return remember(pivotPx) { NetflixPivotBringIntoViewSpec(pivotOffsetPx = pivotPx) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberTvVerticalPaddedBringIntoViewSpec(
    topClearance: Dp = 24.dp,
    bottomClearance: Dp = 36.dp,
    suppressScroll: () -> Boolean = { false },
): BringIntoViewSpec {
    val density = LocalDensity.current
    val topPx = with(density) { topClearance.toPx() }
    val bottomPx = with(density) { bottomClearance.toPx() }
    return remember(topPx, bottomPx, suppressScroll) {
        TvVerticalPaddedBringIntoViewSpec(
            topClearancePx = topPx,
            bottomClearancePx = bottomPx,
            suppressScroll = suppressScroll,
        )
    }
}

// ------------------------------------------------------------------ Testable Visual State Helpers

@Immutable
data class TopBarVisualMetrics(
    val pillHeightDp: Float,
    val iconSizeDp: Float,
    val fontSizeSp: Float,
    val horizontalPaddingDp: Float,
    val barAlpha: Float,
    val barScale: Float = 1.0f,
)

/**
 * Keeps Top Navigation Bar layout geometry constant between unfocused & focused states
 * (zero relayout / measure thrashing on Mali-G52) and transitions purely via GPU alpha + scale.
 */
fun computeTopBarVisualMetrics(hasFocus: Boolean): TopBarVisualMetrics =
    TopBarVisualMetrics(
        pillHeightDp = 34f,
        iconSizeDp = 15f,
        fontSizeSp = 12.5f,
        horizontalPaddingDp = 12f,
        barAlpha = if (hasFocus) 1.0f else 0.72f,
        barScale = if (hasFocus) 1.0f else 0.96f,
    )

@Immutable
data class NetflixRailCardState(
    val targetWidthDp: Float,
    val targetHeightDp: Float,
    val scale: Float,
    val borderWidthDp: Float,
    val useWideBackdropArt: Boolean,
    val showExpandedMetadata: Boolean,
    val showTrailerLayer: Boolean,
)

internal const val NETFLIX_LANDSCAPE_CARD_WIDTH_DP = 240f
internal const val NETFLIX_LANDSCAPE_CARD_HEIGHT_DP = 136f
internal const val NETFLIX_POSTER_CARD_WIDTH_DP = 128f
internal const val NETFLIX_POSTER_CARD_HEIGHT_DP = 184f

/** Expanded poster card: same 184dp height, 16:9 width so trailers fit without letterboxing. */
internal const val NETFLIX_POSTER_EXPANDED_WIDTH_DP = NETFLIX_POSTER_CARD_HEIGHT_DP * 16f / 9f

/**
 * Focus dwell before a poster card widens. Rapid D-pad scrubbing never triggers the width
 * animation, so LazyRow relayout only happens once the user settles on a title.
 */
const val NETFLIX_CARD_EXPAND_DWELL_MS = 420L
internal const val NETFLIX_CARD_EXPAND_ANIM_MS = 240

/**
 * Rail card visual metrics.
 * - Landscape cards (Continue Watching / Next Up) keep constant geometry; focus is a GPU scale + border.
 * - Poster cards (Recently Added, Suggested, Recommendations) widen from 2:3 to a 16:9 card
 *   once [isExpanded] (focused + dwell), swapping to wide backdrop art so the inline trailer fits.
 *   Height never changes, so the rail's vertical layout stays fixed.
 */
fun computeNetflixRailCardState(
    isFocused: Boolean,
    isTrailerPlaying: Boolean = false,
    preferPoster: Boolean = false,
    isExpanded: Boolean = false,
): NetflixRailCardState {
    val expandedPoster = preferPoster && isFocused && isExpanded
    return NetflixRailCardState(
        targetWidthDp = when {
            !preferPoster -> NETFLIX_LANDSCAPE_CARD_WIDTH_DP
            expandedPoster -> NETFLIX_POSTER_EXPANDED_WIDTH_DP
            else -> NETFLIX_POSTER_CARD_WIDTH_DP
        },
        targetHeightDp = if (preferPoster) NETFLIX_POSTER_CARD_HEIGHT_DP else NETFLIX_LANDSCAPE_CARD_HEIGHT_DP,
        // Expanded cards already stand out by width; a smaller lift avoids overlapping neighbours.
        scale = when {
            expandedPoster -> 1.03f
            isFocused -> 1.055f
            else -> 1.0f
        },
        borderWidthDp = if (isFocused) 2.2f else 1.0f,
        useWideBackdropArt = !preferPoster || expandedPoster,
        showExpandedMetadata = isFocused,
        showTrailerLayer = isFocused && isTrailerPlaying && (!preferPoster || expandedPoster),
    )
}

// ------------------------------------------------------------------ Cohesive TV Buttons & Pills

enum class TvButtonVariant {
    Primary,
    Secondary,
    Danger,
    Ghost,
}

@Composable
fun TvButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: TvButtonVariant = TvButtonVariant.Secondary,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
    compact: Boolean = false,
    contentPadding: PaddingValues? = null,
) {
    val containerColor = when (variant) {
        TvButtonVariant.Primary -> TvColors.accent
        TvButtonVariant.Secondary -> TvColors.surfaceRaised
        TvButtonVariant.Danger -> TvColors.badSoft
        TvButtonVariant.Ghost -> Color.Transparent
    }
    val focusedContainerColor = when (variant) {
        TvButtonVariant.Primary -> TvColors.accent
        TvButtonVariant.Secondary -> TvColors.surfaceFocused
        TvButtonVariant.Danger -> TvColors.bad
        TvButtonVariant.Ghost -> TvColors.surfaceRaised
    }
    val contentColor = when (variant) {
        TvButtonVariant.Primary -> TvColors.onAccent
        TvButtonVariant.Secondary -> TvColors.text
        TvButtonVariant.Danger -> TvColors.bad
        TvButtonVariant.Ghost -> TvColors.textDim
    }
    val focusedContentColor = when (variant) {
        TvButtonVariant.Primary -> TvColors.onAccent
        TvButtonVariant.Secondary -> TvColors.text
        TvButtonVariant.Danger -> TvColors.bg
        TvButtonVariant.Ghost -> TvColors.text
    }
    val focusedBorderColor = when (variant) {
        TvButtonVariant.Primary -> TvColors.text
        TvButtonVariant.Danger -> TvColors.bad
        else -> TvColors.accent
    }
    val shape = RoundedCornerShape(8.dp)
    val targetHeight = if (compact) 34.dp else 38.dp
    val pad = contentPadding ?: if (compact) {
        PaddingValues(horizontal = 12.dp, vertical = 0.dp)
    } else {
        PaddingValues(horizontal = 15.dp, vertical = 0.dp)
    }

    Surface(
        onClick = { if (enabled && !busy) onClick() },
        enabled = enabled && !busy,
        modifier = modifier.height(targetHeight),
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = containerColor,
            contentColor = contentColor,
            focusedContainerColor = focusedContainerColor,
            focusedContentColor = focusedContentColor,
            pressedContainerColor = focusedContainerColor,
            pressedContentColor = focusedContentColor,
            disabledContainerColor = TvColors.surface,
            disabledContentColor = TvColors.textFaint,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(
                    1.dp,
                    when (variant) {
                        TvButtonVariant.Primary -> TvColors.accent
                        TvButtonVariant.Danger -> TvColors.bad.copy(alpha = 0.45f)
                        TvButtonVariant.Secondary -> TvColors.hairline
                        TvButtonVariant.Ghost -> Color.Transparent
                    },
                ),
                shape = shape,
            ),
            focusedBorder = Border(
                border = BorderStroke(2.dp, focusedBorderColor),
                shape = shape,
            ),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
    ) {
        Box(
            modifier = Modifier.fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier.padding(pad),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                val fgColor = TvLocalContentColor.current
                if (busy) {
                    CircularProgressIndicator(
                        color = fgColor,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                } else if (icon != null) {
                    TvIcon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = fgColor,
                        modifier = Modifier.size(if (compact) 15.dp else 16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                TvText(
                    text = label,
                    color = fgColor,
                    fontSize = if (compact) 12.5.sp else 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun TvNavPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    badgeCount: Int = 0,
    highlightAccent: Boolean = false,
    height: Dp = 32.dp,
    horizontalPadding: Dp = 12.dp,
    iconSize: Dp = 14.dp,
    fontSize: TextUnit = 12.5.sp,
    iconSpacing: Dp = 6.dp,
    maxLabelWidth: Dp = Dp.Unspecified,
) {
    val shape = RoundedCornerShape(999.dp)
    val bg = when {
        highlightAccent -> TvColors.accentSoft
        selected -> TvColors.surfaceRaised
        else -> Color.Transparent
    }
    val fg = when {
        highlightAccent -> TvColors.accent
        selected -> TvColors.text
        else -> TvColors.textDim
    }
    Surface(
        onClick = onClick,
        modifier = modifier.height(height),
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = bg,
            contentColor = fg,
            focusedContainerColor = TvColors.surfaceFocused,
            focusedContentColor = TvColors.text,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(
                    1.dp,
                    when {
                        highlightAccent -> TvColors.accent.copy(alpha = 0.55f)
                        selected -> TvColors.hairline
                        else -> Color.Transparent
                    },
                ),
                shape = shape,
            ),
            focusedBorder = Border(
                border = BorderStroke(2.dp, TvColors.accent),
                shape = shape,
            ),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
    ) {
        Box(
            modifier = Modifier.fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = horizontalPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(iconSpacing),
            ) {
                val fgColor = TvLocalContentColor.current
                if (icon != null) {
                    TvIcon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = fgColor,
                        modifier = Modifier.size(iconSize),
                    )
                }
                TvText(
                    text = label,
                    color = fgColor,
                    fontSize = fontSize,
                    fontWeight = if (selected || highlightAccent) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (maxLabelWidth != Dp.Unspecified) {
                        Modifier.widthIn(max = maxLabelWidth)
                    } else {
                        Modifier
                    },
                )
                if (badgeCount > 0) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(TvColors.accent)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = badgeCount.toString(),
                            color = TvColors.onAccent,
                            style = TabularNumStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SyncPlayStatusBadge(
    chip: SyncPlayStatusChip,
    modifier: Modifier = Modifier,
) {
    val (bg, border, fg) = when (chip.tone) {
        SyncPlayChipTone.OK -> Triple(TvColors.okSoft, TvColors.ok, TvColors.ok)
        SyncPlayChipTone.WARN -> Triple(TvColors.warnSoft, TvColors.warn, TvColors.warn)
        SyncPlayChipTone.BAD -> Triple(TvColors.badSoft, TvColors.bad, TvColors.bad)
        SyncPlayChipTone.NEUTRAL -> Triple(TvColors.surfaceRaised, TvColors.hairline, TvColors.textDim)
    }
    Row(
        modifier = modifier
            .height(28.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(1.dp, border.copy(alpha = 0.6f), RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Group,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = chip.label,
            color = fg,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

// ------------------------------------------------------------------ Netflix Cinema Rail Card

private val CARD_CORNER_SHAPE = RoundedCornerShape(10.dp)
private val BADGE_PILL_SHAPE = RoundedCornerShape(5.dp)

/**
 * TV rail card tuned for Mali-G52 / Cortex-A53 (`render_dirty_regions=false`):
 * - Fixed height. Landscape cards keep a fixed width; poster cards widen once to 16:9 after a
 *   [NETFLIX_CARD_EXPAND_DWELL_MS] focus dwell (no relayout while scrubbing) to host the inline trailer.
 * - Pure GPU `graphicsLayer { scaleX; scaleY }` focus lift (1.0 -> 1.055) + crisp white focus border.
 * - Zero `shadowElevation`, zero nested `Crossfade`, single `AsyncImage`, cached scrim via `drawWithCache`.
 * - Landscape mode (Continue Watching / Next Up): 240x136dp 16:9 tile with unmistakable 4dp progress bar,
 *   remaining time pill, and `S1 E4 · Title` episode label.
 * - Poster mode (Recently Added): 128x184dp 2:3 cinema poster tile with clean bottom metadata scrim.
 */
@Composable
fun TvNetflixRailCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    preferPosterWhenCompact: Boolean = true,
    isTrailerPlaying: Boolean = false,
    onFocusedChanged: (Boolean) -> Unit = {},
    trailerLayer: (@Composable () -> Unit)? = null,
) {
    var isFocused by remember { mutableStateOf(false) }
    var isExpanded by remember { mutableStateOf(false) }
    val usePosterLayout = preferPosterWhenCompact && !item.isEpisode

    // Widen only after a short focus dwell; collapse immediately on focus loss.
    LaunchedEffect(isFocused, usePosterLayout) {
        if (isFocused && usePosterLayout) {
            delay(NETFLIX_CARD_EXPAND_DWELL_MS)
            isExpanded = true
        } else {
            isExpanded = false
        }
    }

    val cardState = remember(isFocused, usePosterLayout, isExpanded, isTrailerPlaying) {
        computeNetflixRailCardState(
            isFocused = isFocused,
            isTrailerPlaying = isTrailerPlaying,
            preferPoster = usePosterLayout,
            isExpanded = isExpanded,
        )
    }

    val animatedScale by animateFloatAsState(
        targetValue = cardState.scale,
        animationSpec = tween(durationMillis = 115, easing = FastOutSlowInEasing),
        label = "netflixCardScale",
    )
    // Width is the only animated layout property (height is fixed), so the vertical rail never relayouts.
    val animatedWidth by animateDpAsState(
        targetValue = cardState.targetWidthDp.dp,
        animationSpec = tween(durationMillis = NETFLIX_CARD_EXPAND_ANIM_MS, easing = FastOutSlowInEasing),
        label = "netflixCardWidth",
    )
    val showWideArt = usePosterLayout && cardState.useWideBackdropArt
    val wideArtAlpha by animateFloatAsState(
        targetValue = if (showWideArt) 1f else 0f,
        animationSpec = tween(durationMillis = NETFLIX_CARD_EXPAND_ANIM_MS),
        label = "netflixCardWideArtAlpha",
    )

    val imgUrl = remember(item.id, item.posterUrl, item.thumbUrl, item.backdropUrl, usePosterLayout) {
        if (usePosterLayout) {
            item.posterUrl ?: item.thumbUrl ?: item.backdropUrl
        } else {
            item.thumbUrl ?: item.backdropUrl ?: item.posterUrl
        }
    }
    val wideImgUrl = remember(item.id, item.backdropUrl, item.thumbUrl) {
        item.backdropUrl ?: item.thumbUrl
    }
    val compactText = usePosterLayout && !showWideArt

    val primaryTitle = remember(item.id, item.name, item.seriesName, item.isEpisode) {
        if (item.isEpisode && !item.seriesName.isNullOrBlank()) {
            item.seriesName
        } else {
            item.name
        }
    }

    val secondaryLine = remember(
        item.id,
        item.isEpisode,
        item.parentIndexNumber,
        item.indexNumber,
        item.name,
        item.productionYear,
        item.runtimeTicks,
        item.isSeries,
    ) {
        if (item.isEpisode) {
            Formatters.formatCompactEpisodeLabel(
                season = item.parentIndexNumber,
                episode = item.indexNumber,
                episodeTitle = item.name,
            )
        } else {
            listOfNotNull(
                item.productionYear?.toString(),
                Formatters.formatRuntimeShort(item.runtimeTicks).takeIf { it.isNotEmpty() },
                if (item.isSeries) "Series" else null,
            ).joinToString(" · ")
        }
    }

    val posMs = Formatters.ticksToMs(item.playbackPositionTicks)
    val durMs = Formatters.ticksToMs(item.runtimeTicks)
    val remainingMin = if (!item.played && posMs > 0L && durMs > posMs) {
        ((durMs - posMs) / 60_000L).coerceAtLeast(1L)
    } else {
        null
    }
    val progress = if (item.played) 0f else Formatters.playedFraction(item.playbackPositionTicks, item.runtimeTicks)

    Surface(
        onClick = onClick,
        modifier = modifier
            .zIndex(if (isFocused) 1f else 0f)
            .width(if (usePosterLayout) animatedWidth else cardState.targetWidthDp.dp)
            .height(cardState.targetHeightDp.dp)
            .graphicsLayer {
                scaleX = animatedScale
                scaleY = animatedScale
            }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { fs ->
                if (isFocused != fs.isFocused) {
                    isFocused = fs.isFocused
                    onFocusedChanged(fs.isFocused)
                }
            },
        shape = ClickableSurfaceDefaults.shape(shape = CARD_CORNER_SHAPE),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = TvColors.surface,
            focusedContainerColor = TvColors.surfaceRaised,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, TvColors.hairline), shape = CARD_CORNER_SHAPE),
            focusedBorder = Border(BorderStroke(2.2.dp, TvColors.text), shape = CARD_CORNER_SHAPE),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CARD_CORNER_SHAPE),
        ) {
            if (!imgUrl.isNullOrBlank()) {
                AsyncImage(
                    model = imgUrl,
                    contentDescription = item.displayTitle,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(TvColors.surface),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = TvColors.textFaint,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }

            // Expanded poster card: 16:9 backdrop fades in over the poster (GPU alpha only)
            if (usePosterLayout && !wideImgUrl.isNullOrBlank() && (showWideArt || wideArtAlpha > 0.01f)) {
                AsyncImage(
                    model = wideImgUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = wideArtAlpha },
                )
            }

            // Inline trailer / preview clip inside the focused card (TextureView, hardware layer)
            if (trailerLayer != null && isFocused && (!usePosterLayout || showWideArt)) {
                Box(modifier = Modifier.fillMaxSize()) {
                    trailerLayer()
                }
            }

            // Cached bottom cinema readability scrim (zero per-frame Brush allocations)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .cardBottomScrim(),
            )

            // Top-right badge: Watched checkmark or Remaining time
            if (item.played) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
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
            } else if (remainingMin != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .clip(BADGE_PILL_SHAPE)
                        .background(Color(0xCC000000))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "${remainingMin}m left",
                        color = TvColors.text,
                        style = TabularNumStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                    )
                }
            }

            // Bottom title & metadata overlay
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(
                        start = 9.dp,
                        end = 9.dp,
                        bottom = if (progress > 0.01f) 9.dp else 7.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(1.5.dp),
            ) {
                Text(
                    text = primaryTitle,
                    color = if (isFocused) TvColors.text else TvColors.text.copy(alpha = 0.90f),
                    fontSize = if (compactText) 11.5.sp else 12.5.sp,
                    fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (secondaryLine.isNotEmpty()) {
                    Text(
                        text = secondaryLine,
                        color = if (isFocused) TvColors.textDim else TvColors.textDim.copy(alpha = 0.85f),
                        style = TabularNumStyle.copy(
                            fontSize = if (compactText) 10.sp else 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Unmistakable bottom resume progress bar for Continue Watching
            if (progress > 0.01f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(TvColors.meterTrack),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .background(TvColors.accent),
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Standard Grid / Detail Cards

@Composable
fun TvPosterCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 148.dp,
    focusRequester: FocusRequester? = null,
) {
    var isFocused by remember { mutableStateOf(false) }
    val animatedScale by animateFloatAsState(
        targetValue = if (isFocused) 1.045f else 1.0f,
        animationSpec = tween(durationMillis = 115, easing = FastOutSlowInEasing),
        label = "posterCardScale",
    )
    val imgUrl = remember(item.id, item.posterUrl, item.thumbUrl, item.backdropUrl) {
        item.posterUrl ?: item.thumbUrl ?: item.backdropUrl
    }
    val sub = remember(item.id, item.productionYear, item.isEpisode, item.parentIndexNumber, item.indexNumber, item.isSeries) {
        buildList {
            item.productionYear?.let { add(it.toString()) }
            if (item.isEpisode) {
                Formatters.formatEpisodeCode(item.parentIndexNumber, item.indexNumber)
                    .takeIf { it.isNotEmpty() }?.let { add(it) }
            }
            if (item.isSeries) add("Series")
        }.joinToString(" · ")
    }
    val progress = if (item.played) 0f else Formatters.playedFraction(item.playbackPositionTicks, item.runtimeTicks)

    Column(
        modifier = modifier
            .zIndex(if (isFocused) 1f else 0f)
            .width(width)
            .wrapContentHeight(),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Surface(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .graphicsLayer {
                    scaleX = animatedScale
                    scaleY = animatedScale
                }
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .onFocusChanged { isFocused = it.isFocused },
            shape = ClickableSurfaceDefaults.shape(shape = CARD_CORNER_SHAPE),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = TvColors.surface,
                focusedContainerColor = TvColors.surfaceRaised,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, TvColors.hairline), shape = CARD_CORNER_SHAPE),
                focusedBorder = Border(BorderStroke(2.2.dp, TvColors.text), shape = CARD_CORNER_SHAPE),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CARD_CORNER_SHAPE),
            ) {
                if (!imgUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = imgUrl,
                        contentDescription = item.displayTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(TvColors.surface),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Movie,
                            contentDescription = null,
                            tint = TvColors.textFaint,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }

                if (item.played) {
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

                if (progress > 0.01f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(4.dp)
                            .background(TvColors.meterTrack),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .fillMaxHeight()
                                .background(TvColors.accent),
                        )
                    }
                }
            }
        }

        Text(
            text = item.name,
            color = if (isFocused) TvColors.text else TvColors.text.copy(alpha = 0.90f),
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (sub.isNotEmpty()) {
            Text(
                text = sub,
                color = TvColors.textDim,
                style = TabularNumStyle.copy(fontSize = 11.sp, lineHeight = 14.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun TvLandscapeCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 240.dp,
    focusRequester: FocusRequester? = null,
) {
    var isFocused by remember { mutableStateOf(false) }
    val animatedScale by animateFloatAsState(
        targetValue = if (isFocused) 1.045f else 1.0f,
        animationSpec = tween(durationMillis = 115, easing = FastOutSlowInEasing),
        label = "landscapeCardScale",
    )
    val imgUrl = remember(item.id, item.thumbUrl, item.backdropUrl, item.posterUrl) {
        item.thumbUrl ?: item.backdropUrl ?: item.posterUrl
    }
    val primaryTitle = remember(item.id, item.name, item.seriesName, item.isEpisode) {
        if (item.isEpisode && !item.seriesName.isNullOrBlank()) item.seriesName else item.name
    }
    val secondaryLine = remember(
        item.id,
        item.isEpisode,
        item.parentIndexNumber,
        item.indexNumber,
        item.name,
        item.productionYear,
        item.runtimeTicks,
    ) {
        if (item.isEpisode) {
            Formatters.formatCompactEpisodeLabel(item.parentIndexNumber, item.indexNumber, item.name)
        } else {
            listOfNotNull(
                item.productionYear?.toString(),
                Formatters.formatRuntimeShort(item.runtimeTicks).takeIf { it.isNotEmpty() },
            ).joinToString(" · ")
        }
    }
    val posMs = Formatters.ticksToMs(item.playbackPositionTicks)
    val durMs = Formatters.ticksToMs(item.runtimeTicks)
    val progress = if (item.played) 0f else Formatters.playedFraction(item.playbackPositionTicks, item.runtimeTicks)

    Column(
        modifier = modifier
            .zIndex(if (isFocused) 1f else 0f)
            .width(width)
            .wrapContentHeight(),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Surface(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .graphicsLayer {
                    scaleX = animatedScale
                    scaleY = animatedScale
                }
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .onFocusChanged { isFocused = it.isFocused },
            shape = ClickableSurfaceDefaults.shape(shape = CARD_CORNER_SHAPE),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = TvColors.surface,
                focusedContainerColor = TvColors.surfaceRaised,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, TvColors.hairline), shape = CARD_CORNER_SHAPE),
                focusedBorder = Border(BorderStroke(2.2.dp, TvColors.text), shape = CARD_CORNER_SHAPE),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CARD_CORNER_SHAPE),
            ) {
                if (!imgUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = imgUrl,
                        contentDescription = item.displayTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(TvColors.surface),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Movie,
                            contentDescription = null,
                            tint = TvColors.textFaint,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }

                if (!item.played && posMs > 0L && durMs > posMs) {
                    val leftMin = ((durMs - posMs) / 60_000L).coerceAtLeast(1L)
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(TvColors.overlay)
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "${leftMin}m left",
                            color = TvColors.text,
                            style = TabularNumStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                        )
                    }
                }

                if (progress > 0.01f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(4.dp)
                            .background(TvColors.meterTrack),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .fillMaxHeight()
                                .background(TvColors.accent),
                        )
                    }
                }
            }
        }

        Text(
            text = primaryTitle,
            color = if (isFocused) TvColors.text else TvColors.text.copy(alpha = 0.90f),
            fontSize = 13.sp,
            lineHeight = 17.sp,
            fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (secondaryLine.isNotEmpty()) {
            Text(
                text = secondaryLine,
                color = TvColors.textDim,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun TvSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            color = TvColors.text,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                color = TvColors.textFaint,
                fontSize = 11.5.sp,
            )
        }
    }
}
