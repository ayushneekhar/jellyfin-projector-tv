package com.neekhar.jellyfinprojectortv.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.runtime.Immutable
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
import java.util.Locale
import kotlin.math.abs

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
)

fun computeTopBarVisualMetrics(hasFocus: Boolean): TopBarVisualMetrics =
    if (hasFocus) {
        TopBarVisualMetrics(
            pillHeightDp = 38f,
            iconSizeDp = 16f,
            fontSizeSp = 13.5f,
            horizontalPaddingDp = 14f,
            barAlpha = 1.0f,
        )
    } else {
        TopBarVisualMetrics(
            pillHeightDp = 28f,
            iconSizeDp = 12.5f,
            fontSizeSp = 11f,
            horizontalPaddingDp = 9f,
            barAlpha = 0.65f,
        )
    }

@Immutable
data class NetflixRailCardState(
    val targetWidthDp: Float,
    val targetHeightDp: Float,
    val scale: Float,
    val useWideBackdropArt: Boolean,
    val showExpandedMetadata: Boolean,
    val showTrailerLayer: Boolean,
)

internal const val NETFLIX_CARD_COMPACT_WIDTH_DP = 154f
internal const val NETFLIX_CARD_EXPANDED_WIDTH_DP = 284f
internal const val NETFLIX_CARD_FIXED_HEIGHT_DP = 158f

fun computeNetflixRailCardState(
    isFocused: Boolean,
    isTrailerPlaying: Boolean = false,
): NetflixRailCardState = NetflixRailCardState(
    targetWidthDp = if (isFocused) NETFLIX_CARD_EXPANDED_WIDTH_DP else NETFLIX_CARD_COMPACT_WIDTH_DP,
    targetHeightDp = NETFLIX_CARD_FIXED_HEIGHT_DP,
    scale = if (isFocused) 1.03f else 1.0f,
    useWideBackdropArt = isFocused,
    showExpandedMetadata = isFocused,
    showTrailerLayer = isFocused && isTrailerPlaying,
)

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

// ------------------------------------------------------------------ Netflix Expanding Rail Card

/**
 * Netflix-style horizontal rail card:
 * - Unfocused: compact clean 154dp tile showing poster/thumb art and subtle title.
 * - Focused: smoothly widens (220ms) to a 284dp 16:9 cinema preview card while keeping
 *   fixed row height (158dp) so vertical layout never jumps or clips metadata, revealing
 *   crisp widescreen backdrop art, ClearLogo / title, year/rating/runtime, resume progress,
 *   and optional 5-second dwell inline trailer video.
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
    trailerOverlay: (@Composable BoxScope.() -> Unit)? = null,
) {
    var isFocused by remember { mutableStateOf(false) }
    val cardState = remember(isFocused, isTrailerPlaying) {
        computeNetflixRailCardState(
            isFocused = isFocused,
            isTrailerPlaying = isTrailerPlaying,
        )
    }

    val animatedWidth by animateDpAsState(
        targetValue = cardState.targetWidthDp.dp,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "netflixCardWidth",
    )
    val animatedScale by animateFloatAsState(
        targetValue = cardState.scale,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "netflixCardScale",
    )
    val animatedElevation by animateFloatAsState(
        targetValue = if (isFocused) 18f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "netflixCardElevation",
    )

    val shape = RoundedCornerShape(10.dp)
    val compactArtUrl = remember(item.id, item.posterUrl, item.thumbUrl, item.backdropUrl, preferPosterWhenCompact) {
        if (preferPosterWhenCompact && !item.isEpisode) {
            item.posterUrl ?: item.thumbUrl ?: item.backdropUrl
        } else {
            item.thumbUrl ?: item.backdropUrl ?: item.posterUrl
        }
    }
    val expandedArtUrl = remember(item.id, item.backdropUrl, item.thumbUrl, item.posterUrl) {
        item.backdropUrl ?: item.thumbUrl ?: item.posterUrl
    }
    val activeArtUrl = if (cardState.useWideBackdropArt) expandedArtUrl else compactArtUrl

    val primaryTitle = remember(item.id, item.name, item.seriesName, item.isEpisode) {
        if (item.isEpisode && !item.seriesName.isNullOrBlank()) {
            item.seriesName
        } else {
            item.name
        }
    }
    val expandedMetaLine = remember(
        item.id,
        item.isEpisode,
        item.parentIndexNumber,
        item.indexNumber,
        item.name,
        item.productionYear,
        item.runtimeTicks,
    ) {
        if (item.isEpisode) {
            val code = Formatters.formatEpisodeCode(item.parentIndexNumber, item.indexNumber)
            listOf(code, item.name).filter { it.isNotBlank() }.joinToString(" · ")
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
            .width(animatedWidth)
            .height(cardState.targetHeightDp.dp)
            .graphicsLayer {
                scaleX = animatedScale
                scaleY = animatedScale
                shadowElevation = animatedElevation
                this.shape = shape
                clip = false
            }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { fs ->
                if (isFocused != fs.isFocused) {
                    isFocused = fs.isFocused
                    onFocusedChanged(fs.isFocused)
                }
            },
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = TvColors.surface,
            focusedContainerColor = TvColors.surfaceRaised,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, TvColors.hairline), shape = shape),
            focusedBorder = Border(BorderStroke(2.2.dp, TvColors.accent), shape = shape),
        ),
        // Scale is handled via GPU graphicsLayer above to keep 60fps smooth without double-scaling
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape),
        ) {
            // Smooth crossfade between compact poster/thumb art and widescreen backdrop art
            Crossfade(
                targetState = activeArtUrl,
                animationSpec = tween(durationMillis = 220),
                label = "netflixCardArt",
                modifier = Modifier.fillMaxSize(),
            ) { imgUrl ->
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
            }

            // Optional 5-second hover inline trailer video surface
            if (trailerOverlay != null) {
                trailerOverlay()
            }

            // Bottom cinema readability scrim
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.38f to Color.Transparent,
                            0.74f to Color(0xB8000000),
                            1.0f to Color(0xEB000000),
                        ),
                    ),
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
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xC0000000))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "${remainingMin}m left",
                        color = TvColors.text,
                        style = TabularNumStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                    )
                }
            }

            // Bottom content overlay (compact title when unfocused; ClearLogo + rich metadata when focused)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(
                        start = 10.dp,
                        end = 10.dp,
                        bottom = if (progress > 0.01f) 9.dp else 8.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                var logoFailed by remember(item.id, item.logoUrl) { mutableStateOf(false) }

                if (cardState.showExpandedMetadata && !item.logoUrl.isNullOrBlank() && !logoFailed) {
                    AsyncImage(
                        model = item.logoUrl,
                        contentDescription = primaryTitle,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.CenterStart,
                        onError = { logoFailed = true },
                        modifier = Modifier
                            .heightIn(max = 26.dp)
                            .widthIn(max = 176.dp),
                    )
                } else {
                    Text(
                        text = primaryTitle,
                        color = TvColors.text,
                        fontSize = if (isFocused) 13.5.sp else 12.sp,
                        fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                AnimatedVisibility(
                    visible = cardState.showExpandedMetadata,
                    enter = fadeIn(animationSpec = tween(180)),
                    exit = fadeOut(animationSpec = tween(120)),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (expandedMetaLine.isNotEmpty()) {
                            Text(
                                text = expandedMetaLine,
                                color = TvColors.textDim,
                                style = TabularNumStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        item.officialRating?.let { rating ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0x991F1F1F))
                                    .border(1.dp, TvColors.hairline, RoundedCornerShape(4.dp))
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    text = rating,
                                    color = TvColors.textDim,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                )
                            }
                        }
                        item.communityRating?.takeIf { it > 0.0 }?.let { rating ->
                            Text(
                                text = String.format(Locale.US, "★ %.1f", rating),
                                color = TvColors.warn,
                                style = TabularNumStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Bottom resume progress bar
            if (progress > 0.01f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.5.dp)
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
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .width(width)
            .wrapContentHeight(),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Surface(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
            shape = ClickableSurfaceDefaults.shape(shape = shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = TvColors.surface,
                focusedContainerColor = TvColors.surfaceRaised,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, TvColors.hairline), shape = shape),
                focusedBorder = Border(BorderStroke(2.2.dp, TvColors.accent), shape = shape),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                val imgUrl = item.posterUrl ?: item.thumbUrl ?: item.backdropUrl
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

                val progress = Formatters.playedFraction(item.playbackPositionTicks, item.runtimeTicks)
                if (progress > 0.01f && !item.played) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(3.5.dp)
                            .background(TvColors.meterTrack),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .height(3.5.dp)
                                .background(TvColors.accent),
                        )
                    }
                }
            }
        }

        Text(
            text = item.name,
            color = TvColors.text,
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val sub = buildList {
            item.productionYear?.let { add(it.toString()) }
            if (item.isEpisode) {
                Formatters.formatEpisodeCode(item.parentIndexNumber, item.indexNumber)
                    .takeIf { it.isNotEmpty() }?.let { add(it) }
            }
            if (item.isSeries) add("Series")
        }.joinToString(" · ")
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
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .width(width)
            .wrapContentHeight(),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Surface(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
            shape = ClickableSurfaceDefaults.shape(shape = shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = TvColors.surface,
                focusedContainerColor = TvColors.surfaceRaised,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, TvColors.hairline), shape = shape),
                focusedBorder = Border(BorderStroke(2.2.dp, TvColors.accent), shape = shape),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                val imgUrl = item.thumbUrl ?: item.backdropUrl ?: item.posterUrl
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

                // Remaining time badge if partially watched
                val posMs = Formatters.ticksToMs(item.playbackPositionTicks)
                val durMs = Formatters.ticksToMs(item.runtimeTicks)
                if (posMs > 0L && durMs > posMs) {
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

                val progress = Formatters.playedFraction(item.playbackPositionTicks, item.runtimeTicks)
                if (progress > 0.01f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(3.5.dp)
                            .background(TvColors.meterTrack),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .height(3.5.dp)
                                .background(TvColors.accent),
                        )
                    }
                }
            }
        }

        val primaryTitle = if (item.isEpisode && !item.seriesName.isNullOrBlank()) {
            item.seriesName
        } else {
            item.name
        }
        val secondaryLine = if (item.isEpisode) {
            val code = Formatters.formatEpisodeCode(item.parentIndexNumber, item.indexNumber)
            listOf(code, item.name).filter { it.isNotBlank() }.joinToString(" · ")
        } else {
            listOfNotNull(
                item.productionYear?.toString(),
                Formatters.formatRuntimeShort(item.runtimeTicks).takeIf { it.isNotEmpty() },
            ).joinToString(" · ")
        }
        Text(
            text = primaryTitle,
            color = TvColors.text,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.Medium,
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
