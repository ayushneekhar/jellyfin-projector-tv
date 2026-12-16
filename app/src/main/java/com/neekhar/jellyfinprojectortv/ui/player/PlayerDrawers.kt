package com.neekhar.jellyfinprojectortv.ui.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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
import com.neekhar.jellyfinprojectortv.core.storage.SubtitleEdgeStyle
import com.neekhar.jellyfinprojectortv.core.storage.SubtitleTextColor
import com.neekhar.jellyfinprojectortv.core.theme.TabularNumStyle
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.core.ui.RequestInitialFocus
import com.neekhar.jellyfinprojectortv.core.ui.TvButton
import com.neekhar.jellyfinprojectortv.core.ui.TvButtonVariant
import com.neekhar.jellyfinprojectortv.core.ui.TvNavPill
import com.neekhar.jellyfinprojectortv.core.ui.rememberTvVerticalPaddedBringIntoViewSpec
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaChapter
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaSourceInfo
import com.neekhar.jellyfinprojectortv.data.jellyfin.QualityPreset
import com.neekhar.jellyfinprojectortv.data.jellyfin.RemoteSubtitleResult
import java.util.Locale
import kotlin.math.abs

private val SUBTITLE_SIZE_PRESETS = listOf(
    "Small" to 0.78f,
    "Medium" to 1.0f,
    "Large" to 1.25f,
    "XL" to 1.5f,
)

private val SUBTITLE_MARGIN_PRESETS = listOf(4, 8, 12, 16)

private val PLAYBACK_SPEED_PRESETS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

private val REMOTE_SUB_LANGUAGES = listOf(
    "eng" to "English",
    "hin" to "Hindi",
    "jpn" to "Japanese",
    "kor" to "Korean",
    "spa" to "Spanish",
    "fre" to "French",
)

/**
 * Unified Netflix TV-style 2-column Audio & Subtitles overlay:
 * Left column: Audio tracks | Right column: Subtitles (Off + tracks)
 * Footer: Search Subtitles & Subtitle Timing/Style.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AudioSubtitlesOverlay(
    audioTracks: List<PlayerAudioTrack>,
    selectedAudioIndex: Int?,
    subtitleTracks: List<PlayerSubtitleTrack>,
    selectedSubtitleId: String?,
    subtitleOffsetMs: Long,
    onSelectAudioTrack: (Int) -> Unit,
    onSelectSubtitleTrack: (String?) -> Unit,
    onOpenRemoteSearch: () -> Unit,
    onOpenSubtitleStyle: () -> Unit,
    onClose: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    var overlayHasFocus by remember { mutableStateOf(false) }
    val initialAudioIndex = remember(audioTracks, selectedAudioIndex) {
        audioTracks.indexOfFirst { it.streamIndex == selectedAudioIndex }.coerceAtLeast(0)
    }
    val initialSubIndex = remember(subtitleTracks, selectedSubtitleId) {
        if (selectedSubtitleId == null) {
            0
        } else {
            val found = subtitleTracks.indexOfFirst { it.id == selectedSubtitleId }
            if (found >= 0) found + 1 else 0
        }
    }
    val audioListState = rememberLazyListState(initialFirstVisibleItemIndex = initialAudioIndex)
    val subListState = rememberLazyListState(initialFirstVisibleItemIndex = initialSubIndex)
    val drawerBringIntoViewSpec = rememberTvVerticalPaddedBringIntoViewSpec(
        topClearance = 14.dp,
        bottomClearance = 18.dp,
    )

    RequestInitialFocus(
        focusRequester = firstFocus,
        enabled = true,
        key1 = audioTracks.size,
        key2 = subtitleTracks.size,
        isTargetFocused = { overlayHasFocus },
    )

    val panelShape = RoundedCornerShape(18.dp)

    CompositionLocalProvider(LocalBringIntoViewSpec provides drawerBringIntoViewSpec) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.overlay)
            .padding(horizontal = 32.dp, vertical = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(0.88f)
                .widthIn(max = 820.dp)
                .fillMaxHeight(0.88f)
                .clip(panelShape)
                .background(TvColors.surface)
                .border(1.dp, TvColors.hairline, panelShape)
                .focusGroup()
                .onFocusChanged { overlayHasFocus = it.hasFocus }
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Audio & Subtitles",
                    color = TvColors.text,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                TvButton(
                    label = "Done",
                    onClick = onClose,
                    variant = TvButtonVariant.Secondary,
                    icon = Icons.Rounded.Close,
                    compact = true,
                )
            }

            // 2-Column Audio | Subtitles body
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Left column: Audio
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    DrawerColumnHeader(
                        text = "AUDIO",
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                    if (audioTracks.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(
                                text = "Default audio track",
                                color = TvColors.textFaint,
                                fontSize = 14.sp,
                            )
                        }
                    } else {
                        LazyColumn(
                            state = audioListState,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(audioTracks, key = { _, tr -> "aud_${tr.streamIndex}" }) { idx, tr ->
                                SelectableRow(
                                    label = tr.label,
                                    selected = tr.streamIndex == selectedAudioIndex,
                                    onClick = { onSelectAudioTrack(tr.streamIndex) },
                                    modifier = if (idx == initialAudioIndex) {
                                        Modifier.focusRequester(firstFocus)
                                    } else {
                                        Modifier
                                    },
                                )
                            }
                        }
                    }
                }

                // Vertical hairline divider
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(1.dp)
                        .background(TvColors.hairline),
                )

                // Right column: Subtitles
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    DrawerColumnHeader(
                        text = "SUBTITLES",
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                    LazyColumn(
                        state = subListState,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item(key = "sub_off") {
                            SelectableRow(
                                label = "Off",
                                selected = selectedSubtitleId == null,
                                onClick = { onSelectSubtitleTrack(null) },
                                modifier = if (audioTracks.isEmpty() && initialSubIndex == 0) {
                                    Modifier.focusRequester(firstFocus)
                                } else {
                                    Modifier
                                },
                            )
                        }
                        itemsIndexed(subtitleTracks, key = { _, sub -> sub.id }) { idx, sub ->
                            SelectableRow(
                                label = sub.label,
                                selected = sub.id == selectedSubtitleId,
                                onClick = { onSelectSubtitleTrack(sub.id) },
                                modifier = if (audioTracks.isEmpty() && idx + 1 == initialSubIndex) {
                                    Modifier.focusRequester(firstFocus)
                                } else {
                                    Modifier
                                },
                            )
                        }
                    }
                }
            }

            DrawerDivider(modifier = Modifier.padding(horizontal = 12.dp))

            // Footer secondary actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TvButton(
                    label = "Search Subtitles",
                    onClick = onOpenRemoteSearch,
                    variant = TvButtonVariant.Secondary,
                    icon = Icons.Rounded.Search,
                    compact = true,
                )
                val styleLabel = if (subtitleOffsetMs != 0L) {
                    "Sync & Style · ${WebVttShifter.formatOffsetLabel(subtitleOffsetMs)}"
                } else {
                    "Sync & Style"
                }
                TvButton(
                    label = styleLabel,
                    onClick = onOpenSubtitleStyle,
                    variant = TvButtonVariant.Secondary,
                    icon = Icons.Rounded.Tune,
                    compact = true,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "Back to close",
                    color = TvColors.textFaint,
                    fontSize = 12.sp,
                )
            }
        }
    }
    }
}

internal data class SubtitleServerFileOpsCapability(
    val canRunAutoSync: Boolean,
    val canRunSaveToSrt: Boolean,
) {
    val canRunAny: Boolean get() = canRunAutoSync || canRunSaveToSrt
}

internal fun resolveSubtitleServerFileOpsCapability(
    offsetEnabled: Boolean,
    syncServerConfigured: Boolean,
    capabilitiesProbed: Boolean,
    canWriteFile: Boolean,
    canShiftFile: Boolean,
    canAutoSync: Boolean,
    isExternalTrack: Boolean,
): SubtitleServerFileOpsCapability {
    if (!offsetEnabled || !syncServerConfigured) {
        return SubtitleServerFileOpsCapability(canRunAutoSync = false, canRunSaveToSrt = false)
    }
    if (capabilitiesProbed) {
        return SubtitleServerFileOpsCapability(
            canRunAutoSync = canAutoSync,
            canRunSaveToSrt = canShiftFile,
        )
    }
    val optimistic = canWriteFile || isExternalTrack
    return SubtitleServerFileOpsCapability(
        canRunAutoSync = canAutoSync || optimistic,
        canRunSaveToSrt = canShiftFile || optimistic,
    )
}

/**
 * Subtitle Sync (Auto-Sync, Coarse/Fine live nudges, Save to .srt, Undo .orig) +
 * Text Size / Background / Margin drawer opened from Audio & Subtitles.
 */
@Composable
internal fun SubtitleStyleDrawer(
    selectedSubtitleTrack: PlayerSubtitleTrack?,
    subtitleOffsetMs: Long,
    applyingOffset: Boolean,
    nearbyCues: List<SubtitleDialogueCue> = emptyList(),
    loadingNearbyCues: Boolean = false,
    syncServerConfigured: Boolean,
    capabilitiesProbed: Boolean = false,
    canWriteFile: Boolean,
    canShiftFile: Boolean = canWriteFile,
    canAutoSync: Boolean = canWriteFile,
    hasBackup: Boolean,
    autoSyncBusy: Boolean,
    saveBusy: Boolean,
    restoreBusy: Boolean,
    syncStatusMessage: String?,
    syncError: String?,
    prefs: PlayerPreferences,
    onAdjustOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onRefreshNearbyCues: () -> Unit = {},
    onApplyHeardItNowCue: (SubtitleDialogueCue) -> Unit = {},
    onAutoSync: () -> Unit,
    onSaveToSrt: () -> Unit,
    onRestoreBackup: () -> Unit,
    onSelectSize: (Float) -> Unit,
    onSelectBgStyle: (SubtitleBgStyle) -> Unit,
    onSelectEdgeStyle: (SubtitleEdgeStyle) -> Unit = {},
    onSelectTextColor: (SubtitleTextColor) -> Unit = {},
    onSelectMarginPct: (Int) -> Unit,
    onBackToAudioSubtitles: () -> Unit,
    onClose: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    val closeButtonFocus = remember { FocusRequester() }
    val minusFineFocus = remember { FocusRequester() }
    val backButtonFocus = remember { FocusRequester() }
    var drawerHasFocus by remember { mutableStateOf(false) }
    var autoSyncFocused by remember { mutableStateOf(false) }
    var resetFocused by remember { mutableStateOf(false) }
    var saveFocused by remember { mutableStateOf(false) }
    var restoreFocused by remember { mutableStateOf(false) }

    val offsetEnabled = selectedSubtitleTrack != null && !selectedSubtitleTrack.isBitmapSubtitle
    val anyFileOpBusy = autoSyncBusy || saveBusy || restoreBusy
    val fileOps = resolveSubtitleServerFileOpsCapability(
        offsetEnabled = offsetEnabled,
        syncServerConfigured = syncServerConfigured,
        capabilitiesProbed = capabilitiesProbed,
        canWriteFile = canWriteFile,
        canShiftFile = canShiftFile,
        canAutoSync = canAutoSync,
        isExternalTrack = selectedSubtitleTrack?.isExternal == true,
    )
    val canRunAutoSync = fileOps.canRunAutoSync
    val canRunSaveToSrt = fileOps.canRunSaveToSrt
    val activeSizeIdx = remember(prefs.subtitleSizeScale) {
        SUBTITLE_SIZE_PRESETS.indexOfFirst { (_, scale) ->
            abs(prefs.subtitleSizeScale - scale) < 0.08f
        }.coerceAtLeast(0)
    }

    RequestInitialFocus(
        focusRequester = firstFocus,
        enabled = true,
        key1 = offsetEnabled,
        key2 = canRunAutoSync,
        isTargetFocused = { drawerHasFocus },
    )

    // Guard against async probe/state updates disabling whichever button currently holds D-pad focus
    LaunchedEffect(canRunAutoSync, canRunSaveToSrt, hasBackup, subtitleOffsetMs, anyFileOpBusy, offsetEnabled) {
        when {
            autoSyncFocused && (!canRunAutoSync || anyFileOpBusy) -> {
                if (offsetEnabled && !anyFileOpBusy) {
                    runCatching { minusFineFocus.requestFocus() }
                } else {
                    runCatching { closeButtonFocus.requestFocus() }
                }
            }
            resetFocused && (!offsetEnabled || subtitleOffsetMs == 0L || anyFileOpBusy) -> {
                if (offsetEnabled && !anyFileOpBusy) {
                    runCatching { minusFineFocus.requestFocus() }
                } else {
                    runCatching { backButtonFocus.requestFocus() }
                }
            }
            saveFocused && (!canRunSaveToSrt || subtitleOffsetMs == 0L || anyFileOpBusy) -> {
                if (offsetEnabled && !anyFileOpBusy) {
                    runCatching { minusFineFocus.requestFocus() }
                } else {
                    runCatching { backButtonFocus.requestFocus() }
                }
            }
            restoreFocused && (!hasBackup || anyFileOpBusy) -> {
                runCatching { backButtonFocus.requestFocus() }
            }
        }
    }

    DrawerScaffold(
        title = "Sync & Style",
        widthDp = 520,
        onClose = onClose,
        closeButtonFocusRequester = closeButtonFocus,
        onDrawerFocusChanged = { drawerHasFocus = it },
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // 1. Auto-Sync with Audio (ffsubsync via pc-api)
                item(key = "sub_autosync_section") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(TvColors.bg)
                            .border(1.dp, TvColors.hairline, RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = selectedSubtitleTrack?.label ?: "No subtitle selected",
                                color = TvColors.text,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when {
                                    selectedSubtitleTrack == null -> "Off"
                                    selectedSubtitleTrack.isBitmapSubtitle -> "Bitmap"
                                    selectedSubtitleTrack.isExternal -> "External"
                                    else -> "Live sync"
                                },
                                color = if (selectedSubtitleTrack?.isExternal == true) TvColors.accent else TvColors.textFaint,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }

                        TvButton(
                            label = if (autoSyncBusy) "Syncing with audio…" else "Auto-Sync with Audio",
                            onClick = {
                                runCatching { closeButtonFocus.requestFocus() }
                                onAutoSync()
                            },
                            variant = if (canRunAutoSync) TvButtonVariant.Primary else TvButtonVariant.Secondary,
                            icon = Icons.Rounded.GraphicEq,
                            enabled = canRunAutoSync && !anyFileOpBusy,
                            busy = autoSyncBusy,
                            compact = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { autoSyncFocused = it.isFocused }
                                .then(if (canRunAutoSync) Modifier.focusRequester(firstFocus) else Modifier),
                        )

                        when {
                            !syncServerConfigured -> {
                                Text(
                                    text = "Configure pc-api in Account to enable Auto-Sync and Save to .srt.",
                                    color = TvColors.textFaint,
                                    fontSize = 11.5.sp,
                                )
                            }
                            selectedSubtitleTrack != null && !selectedSubtitleTrack.isExternal && !selectedSubtitleTrack.isBitmapSubtitle -> {
                                Text(
                                    text = "Auto-Sync & Save to .srt require an external subtitle file. Live nudges work below.",
                                    color = TvColors.textFaint,
                                    fontSize = 11.5.sp,
                                )
                            }
                            capabilitiesProbed && selectedSubtitleTrack?.isExternal == true && !fileOps.canRunAny -> {
                                Text(
                                    text = "Subtitle file is read-only or unsupported for server writing. Live nudges work below.",
                                    color = TvColors.textFaint,
                                    fontSize = 11.5.sp,
                                )
                            }
                        }

                        if (!syncStatusMessage.isNullOrBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = TvColors.accent,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = syncStatusMessage,
                                    color = TvColors.accent,
                                    style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                )
                            }
                        }

                        if (!syncError.isNullOrBlank()) {
                            Text(
                                text = syncError,
                                color = TvColors.bad,
                                fontSize = 12.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // 2. Coarse & Fine live offset nudges (zero video reload) + Save to .srt / Undo (.orig)
                item(key = "sub_offset_section") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            DrawerSectionLabel("Live timing offset")
                            Text(
                                text = if (applyingOffset) {
                                    "Loading cues…"
                                } else {
                                    WebVttShifter.formatOffsetDetailed(subtitleOffsetMs)
                                },
                                color = if (subtitleOffsetMs != 0L) TvColors.accent else TvColors.textDim,
                                style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                            )
                        }

                        // Coarse row: -5s, -0.5s, +0.5s, +5s
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TvButton(
                                label = "-5s",
                                onClick = { onAdjustOffset(-5_000L) },
                                variant = TvButtonVariant.Secondary,
                                enabled = offsetEnabled && !anyFileOpBusy,
                                compact = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .then(if (offsetEnabled && !canRunAutoSync) Modifier.focusRequester(firstFocus) else Modifier),
                            )
                            TvButton(
                                label = "-0.5s",
                                onClick = { onAdjustOffset(-500L) },
                                variant = TvButtonVariant.Secondary,
                                enabled = offsetEnabled && !anyFileOpBusy,
                                compact = true,
                                modifier = Modifier.weight(1f),
                            )
                            TvButton(
                                label = "+0.5s",
                                onClick = { onAdjustOffset(500L) },
                                variant = TvButtonVariant.Secondary,
                                enabled = offsetEnabled && !anyFileOpBusy,
                                compact = true,
                                modifier = Modifier.weight(1f),
                            )
                            TvButton(
                                label = "+5s",
                                onClick = { onAdjustOffset(5_000L) },
                                variant = TvButtonVariant.Secondary,
                                enabled = offsetEnabled && !anyFileOpBusy,
                                compact = true,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        // Fine row: -0.1s, Reset, +0.1s
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TvButton(
                                label = "-0.1s",
                                onClick = { onAdjustOffset(-100L) },
                                variant = TvButtonVariant.Secondary,
                                enabled = offsetEnabled && !anyFileOpBusy,
                                compact = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(minusFineFocus),
                            )
                            TvButton(
                                label = "Reset",
                                onClick = {
                                    runCatching { minusFineFocus.requestFocus() }
                                    onResetOffset()
                                },
                                variant = if (subtitleOffsetMs != 0L) TvButtonVariant.Primary else TvButtonVariant.Secondary,
                                enabled = offsetEnabled && subtitleOffsetMs != 0L && !anyFileOpBusy,
                                compact = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .onFocusChanged { resetFocused = it.isFocused },
                            )
                            TvButton(
                                label = "+0.1s",
                                onClick = { onAdjustOffset(100L) },
                                variant = TvButtonVariant.Secondary,
                                enabled = offsetEnabled && !anyFileOpBusy,
                                compact = true,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        // Persist / Restore row: Save to .srt + Undo (.orig)
                        if (canRunSaveToSrt || hasBackup) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (canRunSaveToSrt) {
                                    TvButton(
                                        label = if (saveBusy) "Saving…" else "Save to .srt",
                                        onClick = {
                                            runCatching { backButtonFocus.requestFocus() }
                                            onSaveToSrt()
                                        },
                                        variant = if (subtitleOffsetMs != 0L) TvButtonVariant.Primary else TvButtonVariant.Secondary,
                                        icon = Icons.Rounded.Save,
                                        enabled = subtitleOffsetMs != 0L && !anyFileOpBusy,
                                        busy = saveBusy,
                                        compact = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .onFocusChanged { saveFocused = it.isFocused },
                                    )
                                }
                                if (hasBackup) {
                                    TvButton(
                                        label = if (restoreBusy) "Restoring…" else "Undo (.orig)",
                                        onClick = {
                                            runCatching { backButtonFocus.requestFocus() }
                                            onRestoreBackup()
                                        },
                                        variant = TvButtonVariant.Danger,
                                        icon = Icons.Rounded.History,
                                        enabled = !anyFileOpBusy,
                                        busy = restoreBusy,
                                        compact = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .onFocusChanged { restoreFocused = it.isFocused },
                                    )
                                }
                            }
                        }

                        when {
                            selectedSubtitleTrack == null -> {
                                Text(
                                    text = "Select a subtitle track first to adjust timing.",
                                    color = TvColors.textFaint,
                                    fontSize = 11.5.sp,
                                )
                            }
                            selectedSubtitleTrack.isBitmapSubtitle -> {
                                Text(
                                    text = "Timing offset applies to text subtitles (SRT / ASS / VTT).",
                                    color = TvColors.textFaint,
                                    fontSize = 11.5.sp,
                                )
                            }
                            else -> {
                                Text(
                                    text = "Live nudges apply immediately without reloading video.",
                                    color = TvColors.textFaint,
                                    fontSize = 11.5.sp,
                                )
                            }
                        }
                    }
                }

                // 3. Heard It Now — 1-click alignment to spoken dialogue
                if (offsetEnabled) {
                    item(key = "sub_heard_it_now_section") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Hearing,
                                        contentDescription = null,
                                        tint = TvColors.accent,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    DrawerSectionLabel("Heard it now — tap line you just heard")
                                }
                                TvButton(
                                    label = "Refresh",
                                    onClick = onRefreshNearbyCues,
                                    variant = TvButtonVariant.Ghost,
                                    icon = Icons.Rounded.Refresh,
                                    compact = true,
                                    enabled = !loadingNearbyCues && !anyFileOpBusy,
                                )
                            }

                            when {
                                loadingNearbyCues -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.padding(vertical = 6.dp),
                                    ) {
                                        CircularProgressIndicator(
                                            color = TvColors.accent,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = "Loading nearby dialogue lines…",
                                            color = TvColors.textFaint,
                                            fontSize = 12.sp,
                                        )
                                    }
                                }
                                nearbyCues.isEmpty() -> {
                                    Text(
                                        text = "No dialogue lines within ±20s. Press Refresh during speech.",
                                        color = TvColors.textFaint,
                                        fontSize = 11.5.sp,
                                    )
                                }
                                else -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        nearbyCues.forEach { cue ->
                                            val cueShape = RoundedCornerShape(9.dp)
                                            Surface(
                                                onClick = { onApplyHeardItNowCue(cue) },
                                                enabled = !anyFileOpBusy,
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = ClickableSurfaceDefaults.shape(shape = cueShape),
                                                colors = ClickableSurfaceDefaults.colors(
                                                    containerColor = TvColors.surfaceRaised,
                                                    focusedContainerColor = TvColors.surfaceFocused,
                                                ),
                                                border = ClickableSurfaceDefaults.border(
                                                    border = Border(BorderStroke(1.dp, TvColors.hairline), shape = cueShape),
                                                    focusedBorder = Border(BorderStroke(2.dp, TvColors.accent), shape = cueShape),
                                                ),
                                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    Text(
                                                        text = Formatters.formatDurationMs(cue.startMs),
                                                        color = TvColors.accent,
                                                        style = TabularNumStyle.copy(
                                                            fontSize = 11.5.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                        ),
                                                    )
                                                    Text(
                                                        text = cue.text,
                                                        color = TvColors.text,
                                                        fontSize = 12.5.sp,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f),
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

                item(key = "sub_divider_1") {
                    DrawerDivider(modifier = Modifier.padding(horizontal = 20.dp))
                }

                item(key = "sub_size_section") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DrawerSectionLabel("Text size")
                        Row(
                            modifier = Modifier.padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SUBTITLE_SIZE_PRESETS.forEachIndexed { idx, (label, scale) ->
                                val active = abs(prefs.subtitleSizeScale - scale) < 0.08f
                                TvNavPill(
                                    label = label,
                                    selected = active,
                                    highlightAccent = active,
                                    onClick = { onSelectSize(scale) },
                                    modifier = if (!offsetEnabled && idx == activeSizeIdx) {
                                        Modifier.focusRequester(firstFocus)
                                    } else {
                                        Modifier
                                    },
                                )
                            }
                        }
                    }
                }

                item(key = "sub_bg_section") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        DrawerSectionLabel(
                            text = "Background",
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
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
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DrawerSectionLabel("Bottom margin")
                        Row(
                            modifier = Modifier.padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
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

                item(key = "sub_edge_section") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DrawerSectionLabel("Text edge")
                        Row(
                            modifier = Modifier.padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SubtitleEdgeStyle.entries.forEach { edge ->
                                val active = prefs.subtitleEdgeStyle == edge
                                TvNavPill(
                                    label = edge.label,
                                    selected = active,
                                    highlightAccent = active,
                                    onClick = { onSelectEdgeStyle(edge) },
                                )
                            }
                        }
                    }
                }

                item(key = "sub_color_section") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DrawerSectionLabel("Text color")
                        Row(
                            modifier = Modifier.padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SubtitleTextColor.entries.forEach { colorOpt ->
                                val active = prefs.subtitleTextColor == colorOpt
                                TvNavPill(
                                    label = colorOpt.label,
                                    selected = active,
                                    highlightAccent = active,
                                    onClick = { onSelectTextColor(colorOpt) },
                                )
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
            ) {
                TvButton(
                    label = "Back to Audio & Subtitles",
                    onClick = onBackToAudioSubtitles,
                    variant = TvButtonVariant.Secondary,
                    compact = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(backButtonFocus),
                )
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
    val langFocus = remember { FocusRequester() }
    val firstResultFocus = remember { FocusRequester() }
    val activeLangIdx = remember(language) {
        REMOTE_SUB_LANGUAGES.indexOfFirst { (code, _) ->
            language.equals(code, ignoreCase = true)
        }.coerceAtLeast(0)
    }
    val langListState = rememberLazyListState(initialFirstVisibleItemIndex = activeLangIdx)

    RequestInitialFocus(
        focusRequester = langFocus,
        enabled = searching || results.isEmpty(),
        key1 = "remote_sub_lang",
        key2 = activeLangIdx,
    )
    RequestInitialFocus(
        focusRequester = firstResultFocus,
        enabled = !searching && results.isNotEmpty(),
        key1 = "remote_sub_results",
        key2 = results.firstOrNull()?.id,
    )

    DrawerScaffold(title = "Search Subtitles", widthDp = 480, onClose = onClose) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LazyRow(
                state = langListState,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(REMOTE_SUB_LANGUAGES) { idx, (code, label) ->
                    val active = language.equals(code, ignoreCase = true)
                    TvNavPill(
                        label = label,
                        selected = active,
                        highlightAccent = active,
                        onClick = { onSelectLanguage(code) },
                        modifier = if (idx == activeLangIdx) Modifier.focusRequester(langFocus) else Modifier,
                    )
                }
            }

            when {
                searching -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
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
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = error, color = TvColors.textDim, fontSize = 13.5.sp)
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(results, key = { _, it -> it.id }) { idx, sub ->
                            val isDownloading = downloadingId == sub.id
                            val isBestMatch = sub.isHashMatch || sub.releaseMatchScore >= 6
                            val shape = RoundedCornerShape(10.dp)
                            Surface(
                                onClick = { if (downloadingId == null) onDownload(sub) },
                                enabled = downloadingId == null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (idx == 0) Modifier.focusRequester(firstResultFocus) else Modifier),
                                shape = ClickableSurfaceDefaults.shape(shape = shape),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = TvColors.surfaceRaised,
                                    focusedContainerColor = TvColors.surfaceFocused,
                                ),
                                border = ClickableSurfaceDefaults.border(
                                    border = Border(
                                        BorderStroke(
                                            1.dp,
                                            if (isBestMatch) TvColors.accent.copy(alpha = 0.55f) else TvColors.hairline,
                                        ),
                                        shape = shape,
                                    ),
                                    focusedBorder = Border(BorderStroke(2.dp, TvColors.accent), shape = shape),
                                ),
                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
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
                                            when {
                                                sub.isHashMatch -> add("Exact hash")
                                                sub.releaseMatchScore >= 6 -> add("Exact release")
                                                sub.releaseMatchScore >= 4 -> add("Release match")
                                            }
                                            if (sub.format.isNotBlank()) add(sub.format.uppercase(Locale.US))
                                            sub.communityRating?.takeIf { it > 0.0 }?.let { r ->
                                                add(String.format(Locale.US, "★ %.1f", r))
                                            }
                                            Formatters.formatDownloadCount(sub.downloadCount)?.let { dl ->
                                                add("$dl dl")
                                            }
                                            if (sub.isHearingImpaired) add("HI")
                                            if (sub.providerName.isNotBlank()) add(sub.providerName)
                                        }.joinToString(" · ")
                                        if (meta.isNotEmpty()) {
                                            Text(
                                                text = meta,
                                                color = if (isBestMatch) TvColors.accent else TvColors.textDim,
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

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
            ) {
                TvButton(
                    label = "Back to Audio & Subtitles",
                    onClick = onBackToSubtitles,
                    variant = TvButtonVariant.Secondary,
                    compact = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
internal fun ChaptersDrawer(
    chapters: List<MediaChapter>,
    activeChapterIndex: Int,
    nextEpisode: MediaItem?,
    onJumpToChapter: (MediaChapter) -> Unit,
    onPlayNextEpisode: () -> Unit,
    onClose: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    var drawerHasFocus by remember { mutableStateOf(false) }
    val initialIdx = remember(chapters, activeChapterIndex) {
        if (chapters.isEmpty()) 0 else activeChapterIndex.coerceIn(0, chapters.lastIndex)
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIdx)

    RequestInitialFocus(
        focusRequester = firstFocus,
        enabled = true,
        key1 = chapters.size,
        key2 = nextEpisode != null,
        isTargetFocused = { drawerHasFocus },
    )

    DrawerScaffold(
        title = "Chapters",
        widthDp = 460,
        onClose = onClose,
        closeButtonFocusRequester = if (chapters.isEmpty() && nextEpisode == null) firstFocus else null,
        onDrawerFocusChanged = { drawerHasFocus = it },
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(chapters, key = { idx, ch -> "ch_${idx}_${ch.startMs}" }) { idx, ch ->
                    val isCurrent = idx == activeChapterIndex
                    val shape = RoundedCornerShape(10.dp)
                    Surface(
                        onClick = { onJumpToChapter(ch) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (idx == initialIdx) Modifier.focusRequester(firstFocus) else Modifier),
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
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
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

            if (nextEpisode != null) {
                DrawerDivider(modifier = Modifier.padding(horizontal = 20.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                ) {
                    TvButton(
                        label = "Next: ${nextEpisode.name}",
                        onClick = onPlayNextEpisode,
                        variant = TvButtonVariant.Secondary,
                        icon = Icons.Rounded.SkipNext,
                        compact = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (chapters.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier),
                    )
                }
            }
        }
    }
}

/**
 * Single tidy Settings drawer housing all infrequent playback tweaks cleanly grouped:
 * Aspect/Zoom, Playback Speed, Audio Boost, Bluetooth Audio Sync, and Stream / Version.
 */
@Composable
internal fun PlaybackSettingsDrawer(
    aspectMode: AspectMode,
    playbackRate: Float,
    syncPlayJoined: Boolean,
    prefs: PlayerPreferences,
    qualityPreset: QualityPreset,
    sleepTimerPreset: SleepTimerPreset,
    sleepTimerRemainingMs: Long?,
    statsForNerdsVisible: Boolean,
    streamSpecsSummary: String,
    sources: List<MediaSourceInfo>,
    selectedSourceId: String,
    onSelectAspect: (AspectMode) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectSleepTimer: (SleepTimerPreset) -> Unit,
    onToggleStatsForNerds: () -> Unit,
    onSelectBoost: (AudioBoostMode) -> Unit,
    onAdjustAudioDelay: (Long) -> Unit,
    onResetAudioDelay: () -> Unit,
    onSelectQualityPreset: (QualityPreset) -> Unit,
    onSelectSource: (MediaSourceInfo) -> Unit,
    onClose: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    var drawerHasFocus by remember { mutableStateOf(false) }
    RequestInitialFocus(
        focusRequester = firstFocus,
        isTargetFocused = { drawerHasFocus },
    )

    DrawerScaffold(
        title = "Settings",
        widthDp = 480,
        onClose = onClose,
        onDrawerFocusChanged = { drawerHasFocus = it },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. Aspect / Zoom
            item(key = "settings_aspect") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DrawerSectionLabel("Aspect / Zoom")
                    Row(
                        modifier = Modifier.padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AspectMode.entries.forEach { mode ->
                            val active = aspectMode == mode
                            TvNavPill(
                                label = mode.label,
                                selected = active,
                                highlightAccent = active,
                                onClick = { onSelectAspect(mode) },
                                modifier = if (active) Modifier.focusRequester(firstFocus) else Modifier,
                            )
                        }
                    }
                }
            }

            // 2. Playback Speed
            item(key = "settings_speed") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    DrawerSectionLabel(
                        text = "Playback speed",
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                    if (syncPlayJoined) {
                        Text(
                            text = "Locked to group speed during SyncPlay.",
                            color = TvColors.textFaint,
                            fontSize = 12.5.sp,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                    } else {
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(PLAYBACK_SPEED_PRESETS) { spd ->
                                val label = if (spd == spd.toInt().toFloat()) "${spd.toInt()}x" else "${spd}x"
                                val active = abs(playbackRate - spd) < 0.02f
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

            item(key = "settings_div_1") {
                DrawerDivider(modifier = Modifier.padding(horizontal = 20.dp))
            }

            // 3. Audio Boost
            item(key = "settings_boost") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    DrawerSectionLabel(
                        text = "Audio boost",
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(AudioBoostMode.entries) { mode ->
                            val active = prefs.audioBoostMode == mode
                            TvNavPill(
                                label = mode.label,
                                selected = active,
                                highlightAccent = active,
                                onClick = { onSelectBoost(mode) },
                            )
                        }
                    }
                }
            }

            // 4. Bluetooth Audio Sync
            item(key = "settings_bt_sync") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val sign = if (prefs.audioDelayMs > 0L) "+" else ""
                    DrawerSectionLabel("Bluetooth audio sync")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TvButton(
                            label = "-25ms",
                            onClick = { onAdjustAudioDelay(-25L) },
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
                            onClick = { onAdjustAudioDelay(25L) },
                            variant = TvButtonVariant.Secondary,
                            icon = Icons.Rounded.Add,
                            compact = true,
                        )
                        if (prefs.audioDelayMs != 0L) {
                            TvButton(
                                label = "0",
                                onClick = onResetAudioDelay,
                                variant = TvButtonVariant.Ghost,
                                compact = true,
                            )
                        }
                    }
                    Text(
                        text = "Negative values compensate for Bluetooth speaker or soundbar lag.",
                        color = TvColors.textFaint,
                        fontSize = 11.5.sp,
                    )
                }
            }

            // 5. Sleep Timer & Stats for Nerds
            item(key = "settings_sleep_timer") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        DrawerSectionLabel("Sleep timer")
                        if (sleepTimerPreset != SleepTimerPreset.OFF) {
                            val badge = sleepTimerRemainingMs?.let { formatSleepTimerRemainingShort(it) }
                                ?: sleepTimerPreset.label
                            Text(
                                text = badge,
                                color = TvColors.accent,
                                style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                            )
                        }
                    }
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(SleepTimerPreset.entries) { preset ->
                            val active = sleepTimerPreset == preset
                            TvNavPill(
                                label = preset.label,
                                selected = active,
                                highlightAccent = active,
                                onClick = { onSelectSleepTimer(preset) },
                            )
                        }
                    }
                }
            }

            item(key = "settings_stats_for_nerds") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    DrawerSectionLabel("Stats for Nerds")
                    TvButton(
                        label = if (statsForNerdsVisible) "Visible" else "Hidden",
                        onClick = onToggleStatsForNerds,
                        variant = if (statsForNerdsVisible) TvButtonVariant.Primary else TvButtonVariant.Secondary,
                        icon = Icons.Rounded.Info,
                        compact = true,
                    )
                }
            }

            item(key = "settings_div_2") {
                DrawerDivider(modifier = Modifier.padding(horizontal = 20.dp))
            }

            // 6. Stream Quality & Version
            item(key = "settings_stream_mode") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        DrawerSectionLabel("Quality / Stream")
                        if (streamSpecsSummary.isNotBlank()) {
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = streamSpecsSummary,
                                color = TvColors.textFaint,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                    }
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(QualityPreset.entries) { preset ->
                            val active = qualityPreset == preset
                            TvNavPill(
                                label = preset.shortLabel,
                                selected = active,
                                highlightAccent = active,
                                onClick = { onSelectQualityPreset(preset) },
                            )
                        }
                    }
                }
            }

            if (sources.size > 1) {
                item(key = "settings_versions_hdr") {
                    DrawerSectionLabel(
                        text = "Video version",
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
                items(sources, key = { "ver_${it.id}" }) { src ->
                    val selected = src.id.equals(selectedSourceId, ignoreCase = true)
                    SelectableRow(
                        label = src.label,
                        subtitle = src.name.takeIf { it.isNotBlank() && it != src.label },
                        selected = selected,
                        onClick = { onSelectSource(src) },
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerScaffold(
    title: String,
    widthDp: Int,
    onClose: () -> Unit,
    closeButtonFocusRequester: FocusRequester? = null,
    onDrawerFocusChanged: (Boolean) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val panelShape = RoundedCornerShape(18.dp)
    val drawerBringIntoViewSpec = rememberTvVerticalPaddedBringIntoViewSpec(
        topClearance = 14.dp,
        bottomClearance = 18.dp,
    )
    CompositionLocalProvider(LocalBringIntoViewSpec provides drawerBringIntoViewSpec) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.overlay)
            .padding(horizontal = 28.dp, vertical = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(widthDp.dp)
                .clip(panelShape)
                .background(TvColors.surface)
                .border(1.dp, TvColors.hairline, panelShape)
                .focusGroup()
                .onFocusChanged { onDrawerFocusChanged(it.hasFocus) }
                .padding(top = 18.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    color = TvColors.text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                TvButton(
                    label = "Close",
                    onClick = onClose,
                    variant = TvButtonVariant.Secondary,
                    icon = Icons.Rounded.Close,
                    compact = true,
                    modifier = if (closeButtonFocusRequester != null) {
                        Modifier.focusRequester(closeButtonFocusRequester)
                    } else {
                        Modifier
                    },
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                content()
            }
        }
    }
    }
}

@Composable
private fun DrawerColumnHeader(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        color = TvColors.textFaint,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp,
        modifier = modifier,
    )
}

@Composable
private fun DrawerSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        color = TvColors.textDim,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.Medium,
        modifier = modifier,
    )
}

@Composable
private fun DrawerDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(TvColors.hairline),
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
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = label,
                    color = if (selected) TvColors.accent else TvColors.text,
                    fontSize = 13.5.sp,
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
