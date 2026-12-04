package com.neekhar.jellyfinprojectortv.ui.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import coil3.compose.AsyncImage
import com.neekhar.jellyfinprojectortv.core.storage.AudioBoostMode
import com.neekhar.jellyfinprojectortv.core.storage.PlayerPreferences
import com.neekhar.jellyfinprojectortv.core.storage.SubtitleBgStyle
import com.neekhar.jellyfinprojectortv.core.theme.TabularNumStyle
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.core.ui.TvButton
import com.neekhar.jellyfinprojectortv.core.ui.TvButtonVariant
import com.neekhar.jellyfinprojectortv.core.ui.TvNavPill
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaChapter
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaSourceInfo
import com.neekhar.jellyfinprojectortv.data.jellyfin.RemoteSubtitleResult
import java.util.Locale

private val SUBTITLE_SIZE_PRESETS = listOf(
    "Small" to 0.78f,
    "Medium" to 1.0f,
    "Large" to 1.25f,
    "XL" to 1.5f,
)

private val SUBTITLE_MARGIN_PRESETS = listOf(4, 8, 12, 16)

private val PLAYBACK_SPEED_PRESETS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

private val REMOTE_SUB_LANGUAGES = listOf(
    "eng" to "English",
    "hin" to "Hindi",
    "jpn" to "Japanese",
    "kor" to "Korean",
    "spa" to "Spanish",
    "fre" to "French",
)

@Composable
internal fun AudioSettingsDrawer(
    audioTracks: List<PlayerAudioTrack>,
    selectedAudioIndex: Int?,
    prefs: PlayerPreferences,
    playbackRate: Float,
    syncPlayJoined: Boolean,
    onSelectTrack: (Int) -> Unit,
    onSelectBoost: (AudioBoostMode) -> Unit,
    onAdjustDelay: (Long) -> Unit,
    onResetDelay: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onClose: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    DrawerScaffold(title = "Audio & Playback", widthDp = 420, onClose = onClose) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (audioTracks.isNotEmpty()) {
                item(key = "audio_tracks_hdr") {
                    DrawerSectionLabel("Audio track")
                }
                itemsIndexed(audioTracks, key = { _, tr -> "aud_${tr.streamIndex}" }) { idx, tr ->
                    SelectableRow(
                        label = tr.label,
                        selected = tr.streamIndex == selectedAudioIndex,
                        onClick = { onSelectTrack(tr.streamIndex) },
                        modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    )
                }
            }

            item(key = "boost_section") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DrawerSectionLabel("Projector audio boost")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AudioBoostMode.entries.forEachIndexed { idx, mode ->
                            TvNavPill(
                                label = mode.label,
                                selected = prefs.audioBoostMode == mode,
                                highlightAccent = prefs.audioBoostMode == mode,
                                onClick = { onSelectBoost(mode) },
                                modifier = if (audioTracks.isEmpty() && idx == 0) {
                                    Modifier.focusRequester(firstFocus)
                                } else {
                                    Modifier
                                },
                            )
                        }
                    }
                }
            }

            item(key = "delay_section") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val sign = if (prefs.audioDelayMs > 0L) "+" else ""
                    DrawerSectionLabel("Audio delay offset (Bluetooth lip-sync)")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TvButton(
                            label = "-25ms",
                            onClick = { onAdjustDelay(-25L) },
                            variant = TvButtonVariant.Secondary,
                            icon = Icons.Rounded.Remove,
                            compact = true,
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(TvColors.surfaceRaised)
                                .border(1.dp, TvColors.hairline, RoundedCornerShape(8.dp))
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${sign}${prefs.audioDelayMs} ms",
                                color = if (prefs.audioDelayMs != 0L) TvColors.accent else TvColors.text,
                                style = TabularNumStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                            )
                        }
                        TvButton(
                            label = "+25ms",
                            onClick = { onAdjustDelay(25L) },
                            variant = TvButtonVariant.Secondary,
                            icon = Icons.Rounded.Add,
                            compact = true,
                        )
                        if (prefs.audioDelayMs != 0L) {
                            TvButton(
                                label = "0",
                                onClick = onResetDelay,
                                variant = TvButtonVariant.Ghost,
                                compact = true,
                            )
                        }
                    }
                    Text(
                        text = "Negative values compensate for Bluetooth speaker / soundbar lag.",
                        color = TvColors.textFaint,
                        fontSize = 11.5.sp,
                    )
                }
            }

            if (!syncPlayJoined) {
                item(key = "speed_section") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DrawerSectionLabel("Playback speed")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(PLAYBACK_SPEED_PRESETS) { spd ->
                                val label = if (spd == spd.toInt().toFloat()) "${spd.toInt()}x" else "${spd}x"
                                val active = kotlin.math.abs(playbackRate - spd) < 0.02f
                                TvNavPill(
                                    label = label,
                                    selected = active,
                                    highlightAccent = active,
                                    onClick = { onSelectSpeed(spd) },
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
internal fun SubtitlesSettingsDrawer(
    subtitleTracks: List<PlayerSubtitleTrack>,
    selectedSubtitleId: String?,
    subtitleOffsetMs: Long,
    applyingOffset: Boolean,
    prefs: PlayerPreferences,
    onSelectTrack: (String?) -> Unit,
    onAdjustOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onSelectSize: (Float) -> Unit,
    onSelectBgStyle: (SubtitleBgStyle) -> Unit,
    onSelectMarginPct: (Int) -> Unit,
    onOpenRemoteSearch: () -> Unit,
    onClose: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
    val selectedTrack = subtitleTracks.firstOrNull { it.id == selectedSubtitleId }

    DrawerScaffold(title = "Subtitles", widthDp = 430, onClose = onClose) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "sub_search_cta") {
                TvButton(
                    label = "Search & Download Online Subtitles",
                    onClick = onOpenRemoteSearch,
                    variant = TvButtonVariant.Primary,
                    icon = Icons.Rounded.Search,
                    compact = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(firstFocus),
                )
            }

            item(key = "sub_tracks_hdr") {
                DrawerSectionLabel("Track")
            }

            item(key = "sub_off") {
                SelectableRow(
                    label = "Off",
                    selected = selectedSubtitleId == null,
                    onClick = { onSelectTrack(null) },
                )
            }

            items(subtitleTracks, key = { it.id }) { sub ->
                SelectableRow(
                    label = sub.label,
                    selected = sub.id == selectedSubtitleId,
                    onClick = { onSelectTrack(sub.id) },
                )
            }

            item(key = "sub_offset_section") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DrawerSectionLabel("Subtitle timing offset")
                    val sign = if (subtitleOffsetMs > 0L) "+" else ""
                    val formatted = String.format(Locale.US, "%s%.2fs", sign, subtitleOffsetMs / 1000.0)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TvButton(
                            label = "-0.25s",
                            onClick = { onAdjustOffset(-250L) },
                            variant = TvButtonVariant.Secondary,
                            enabled = selectedTrack != null && !selectedTrack.isBitmapSubtitle,
                            compact = true,
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(TvColors.surfaceRaised)
                                .border(1.dp, TvColors.hairline, RoundedCornerShape(8.dp))
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (applyingOffset) "Applying…" else formatted,
                                color = if (subtitleOffsetMs != 0L) TvColors.accent else TvColors.text,
                                style = TabularNumStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                            )
                        }
                        TvButton(
                            label = "+0.25s",
                            onClick = { onAdjustOffset(250L) },
                            variant = TvButtonVariant.Secondary,
                            enabled = selectedTrack != null && !selectedTrack.isBitmapSubtitle,
                            compact = true,
                        )
                        if (subtitleOffsetMs != 0L) {
                            TvButton(
                                label = "0",
                                onClick = onResetOffset,
                                variant = TvButtonVariant.Ghost,
                                compact = true,
                            )
                        }
                    }
                    if (selectedTrack?.isBitmapSubtitle == true) {
                        Text(
                            text = "Timing offset applies to text subtitles (SRT / ASS / VTT).",
                            color = TvColors.textFaint,
                            fontSize = 11.5.sp,
                        )
                    }
                }
            }

            item(key = "sub_size_section") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DrawerSectionLabel("Text size")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SUBTITLE_SIZE_PRESETS.forEach { (label, scale) ->
                            val active = kotlin.math.abs(prefs.subtitleSizeScale - scale) < 0.08f
                            TvNavPill(
                                label = label,
                                selected = active,
                                highlightAccent = active,
                                onClick = { onSelectSize(scale) },
                            )
                        }
                    }
                }
            }

            item(key = "sub_bg_section") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DrawerSectionLabel("Background")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(SubtitleBgStyle.entries) { style ->
                            val active = prefs.subtitleBgStyle == style
                            TvNavPill(
                                label = style.label,
                                selected = active,
                                highlightAccent = active,
                                onClick = { onSelectBgStyle(style) },
                            )
                        }
                    }
                }
            }

            item(key = "sub_margin_section") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DrawerSectionLabel("Bottom margin")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SUBTITLE_MARGIN_PRESETS.forEach { pct ->
                            val active = prefs.subtitleBottomMarginPct == pct
                            TvNavPill(
                                label = "$pct%",
                                selected = active,
                                highlightAccent = active,
                                onClick = { onSelectMarginPct(pct) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RemoteSubtitleSearchDrawer(
    language: String,
    searching: Boolean,
    results: List<RemoteSubtitleResult>,
    error: String?,
    downloadingId: String?,
    onSelectLanguage: (String) -> Unit,
    onDownload: (RemoteSubtitleResult) -> Unit,
    onBackToSubtitles: () -> Unit,
    onClose: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    DrawerScaffold(title = "Download Subtitles", widthDp = 460, onClose = onClose) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(REMOTE_SUB_LANGUAGES) { idx, (code, label) ->
                    val active = language.equals(code, ignoreCase = true)
                    TvNavPill(
                        label = label,
                        selected = active,
                        highlightAccent = active,
                        onClick = { onSelectLanguage(code) },
                        modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    )
                }
            }

            when {
                searching -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            color = TvColors.accent,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
                !error.isNullOrBlank() && results.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = error, color = TvColors.textDim, fontSize = 13.5.sp)
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(results, key = { it.id }) { sub ->
                            val isDownloading = downloadingId == sub.id
                            val shape = RoundedCornerShape(10.dp)
                            Surface(
                                onClick = { if (downloadingId == null) onDownload(sub) },
                                enabled = downloadingId == null,
                                modifier = Modifier.fillMaxWidth(),
                                shape = ClickableSurfaceDefaults.shape(shape = shape),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = TvColors.surfaceRaised,
                                    focusedContainerColor = TvColors.surfaceFocused,
                                ),
                                border = ClickableSurfaceDefaults.border(
                                    border = Border(
                                        BorderStroke(
                                            1.dp,
                                            if (sub.isHashMatch) TvColors.accent.copy(alpha = 0.5f) else TvColors.hairline,
                                        ),
                                        shape = shape,
                                    ),
                                    focusedBorder = Border(BorderStroke(2.dp, TvColors.accent), shape = shape),
                                ),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = sub.name,
                                            color = TvColors.text,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val meta = buildList {
                                            if (sub.isHashMatch) add("Hash match")
                                            if (sub.format.isNotBlank()) add(sub.format.uppercase(Locale.US))
                                            sub.downloadCount?.let { add("$it dl") }
                                            if (sub.isHearingImpaired) add("HI")
                                            if (sub.providerName.isNotBlank()) add(sub.providerName)
                                        }.joinToString(" · ")
                                        if (meta.isNotEmpty()) {
                                            Text(
                                                text = meta,
                                                color = if (sub.isHashMatch) TvColors.accent else TvColors.textDim,
                                                style = TabularNumStyle.copy(fontSize = 11.5.sp),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                    if (isDownloading) {
                                        CircularProgressIndicator(
                                            color = TvColors.accent,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Download,
                                            contentDescription = "Download",
                                            tint = TvColors.textDim,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            TvButton(
                label = "Back to Subtitles",
                onClick = onBackToSubtitles,
                variant = TvButtonVariant.Secondary,
                compact = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun ChaptersDrawer(
    chapters: List<MediaChapter>,
    activeChapterIndex: Int,
    onJumpToChapter: (MediaChapter) -> Unit,
    onClose: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    DrawerScaffold(title = "Chapters", widthDp = 420, onClose = onClose) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(chapters, key = { idx, ch -> "ch_${idx}_${ch.startMs}" }) { idx, ch ->
                val isCurrent = idx == activeChapterIndex
                val shape = RoundedCornerShape(10.dp)
                Surface(
                    onClick = { onJumpToChapter(ch) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier),
                    shape = ClickableSurfaceDefaults.shape(shape = shape),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (isCurrent) TvColors.accentSoft else TvColors.surfaceRaised,
                        focusedContainerColor = TvColors.surfaceFocused,
                    ),
                    border = ClickableSurfaceDefaults.border(
                        border = Border(
                            BorderStroke(
                                1.dp,
                                if (isCurrent) TvColors.accent.copy(alpha = 0.6f) else TvColors.hairline,
                            ),
                            shape = shape,
                        ),
                        focusedBorder = Border(BorderStroke(2.dp, TvColors.accent), shape = shape),
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (!ch.imageUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = ch.imageUrl,
                                contentDescription = ch.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .width(88.dp)
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(TvColors.bg),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = ch.name,
                                color = if (isCurrent) TvColors.accent else TvColors.text,
                                fontSize = 14.sp,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = Formatters.formatDurationMs(ch.startMs),
                                color = TvColors.textDim,
                                style = TabularNumStyle.copy(fontSize = 12.sp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun VersionsDrawer(
    sources: List<MediaSourceInfo>,
    selectedSourceId: String,
    onSelectSource: (MediaSourceInfo) -> Unit,
    onClose: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    DrawerScaffold(title = "Video Version", widthDp = 420, onClose = onClose) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(sources, key = { _, src -> src.id }) { idx, src ->
                val selected = src.id.equals(selectedSourceId, ignoreCase = true)
                SelectableRow(
                    label = src.label,
                    subtitle = src.name.takeIf { it.isNotBlank() && it != src.label },
                    selected = selected,
                    onClick = { onSelectSource(src) },
                    modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun DrawerScaffold(
    title: String,
    widthDp: Int,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.overlay),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(widthDp.dp)
                .background(TvColors.surface)
                .border(1.dp, TvColors.hairline)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    color = TvColors.text,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                TvButton(
                    label = "Close",
                    onClick = onClose,
                    variant = TvButtonVariant.Secondary,
                    icon = Icons.Rounded.Close,
                    compact = true,
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                content()
            }
        }
    }
}

@Composable
private fun DrawerSectionLabel(text: String) {
    Text(
        text = text,
        color = TvColors.textDim,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.Medium,
    )
}

@Composable
private fun SelectableRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val shape = RoundedCornerShape(10.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) TvColors.accentSoft else TvColors.surfaceRaised,
            focusedContainerColor = TvColors.surfaceFocused,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                BorderStroke(
                    1.dp,
                    if (selected) TvColors.accent.copy(alpha = 0.6f) else TvColors.hairline,
                ),
                shape = shape,
            ),
            focusedBorder = Border(BorderStroke(2.dp, TvColors.accent), shape = shape),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = label,
                    color = if (selected) TvColors.accent else TvColors.text,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = TvColors.textFaint,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (selected) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Selected",
                    tint = TvColors.accent,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
