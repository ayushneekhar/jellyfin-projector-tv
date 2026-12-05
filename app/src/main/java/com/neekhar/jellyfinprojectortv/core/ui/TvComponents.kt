package com.neekhar.jellyfinprojectortv.core.ui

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
    val shape = RoundedCornerShape(9.dp)
    val pad = contentPadding ?: if (compact) {
        PaddingValues(horizontal = 14.dp, vertical = 8.dp)
    } else {
        PaddingValues(horizontal = 18.dp, vertical = 10.dp)
    }

    Surface(
        onClick = { if (enabled && !busy) onClick() },
        enabled = enabled && !busy,
        modifier = modifier,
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
        Box(contentAlignment = Alignment.Center) {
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
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                } else if (icon != null) {
                    TvIcon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = fgColor,
                        modifier = Modifier.size(if (compact) 16.dp else 18.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                }
                TvText(
                    text = label,
                    color = fgColor,
                    fontSize = if (compact) 13.5.sp else 14.sp,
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
        modifier = modifier,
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
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            val fgColor = TvLocalContentColor.current
            if (icon != null) {
                TvIcon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(16.dp),
                )
            }
            TvText(
                text = label,
                color = fgColor,
                fontSize = 13.5.sp,
                fontWeight = if (selected || highlightAccent) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
            )
            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(TvColors.accent)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = badgeCount.toString(),
                        color = TvColors.onAccent,
                        style = TabularNumStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    )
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
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(1.dp, border.copy(alpha = 0.6f), RoundedCornerShape(999.dp))
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Group,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = chip.label,
            color = fg,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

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
        modifier = modifier.width(width),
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
                focusedBorder = Border(BorderStroke(2.5.dp, TvColors.accent), shape = shape),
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
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }

                if (item.played) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(TvColors.accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Watched",
                            tint = TvColors.onAccent,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                val progress = Formatters.playedFraction(item.playbackPositionTicks, item.runtimeTicks)
                if (progress > 0.01f && !item.played) {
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
                                .height(4.dp)
                                .background(TvColors.accent),
                        )
                    }
                }
            }
        }

        Text(
            text = item.name,
            color = TvColors.text,
            fontSize = 13.sp,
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
                style = TabularNumStyle.copy(fontSize = 11.5.sp),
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
    width: Dp = 248.dp,
    focusRequester: FocusRequester? = null,
) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier.width(width),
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
                focusedBorder = Border(BorderStroke(2.5.dp, TvColors.accent), shape = shape),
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
                            modifier = Modifier.size(32.dp),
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
                            .height(4.dp)
                            .background(TvColors.meterTrack),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .height(4.dp)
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
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (secondaryLine.isNotEmpty()) {
            Text(
                text = secondaryLine,
                color = TvColors.textDim,
                fontSize = 12.sp,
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
            fontSize = 15.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                color = TvColors.textFaint,
                fontSize = 12.sp,
            )
        }
    }
}
