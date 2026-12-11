package com.neekhar.jellyfinprojectortv.ui.syncplay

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import com.neekhar.jellyfinprojectortv.core.theme.TabularNumStyle
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import com.neekhar.jellyfinprojectortv.core.ui.RequestInitialFocus
import com.neekhar.jellyfinprojectortv.core.ui.SyncPlayStatusBadge
import com.neekhar.jellyfinprojectortv.core.ui.TvButton
import com.neekhar.jellyfinprojectortv.core.ui.TvButtonVariant
import com.neekhar.jellyfinprojectortv.core.ui.rememberTvVerticalPaddedBringIntoViewSpec
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayGroupState
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayHelpers
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayUiState

/**
 * Full TV-friendly SyncPlay side panel usable from Home, Detail, and Player.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SyncPlaySidePanel(
    syncPlayState: SyncPlayUiState,
    currentItemId: String? = null,
    currentItemTitle: String? = null,
    onRefreshGroups: () -> Unit,
    onCreateGroup: () -> Unit,
    onJoinGroup: (String) -> Unit,
    onQueueCurrentItem: (() -> Unit)? = null,
    onLeaveGroup: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primaryFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }
    var panelHasFocus by remember { mutableStateOf(false) }
    val canQueueCurrent = syncPlayState.joined && onQueueCurrentItem != null && !currentItemId.isNullOrBlank()
    val useCloseFallback = !syncPlayState.joined && syncPlayState.busy

    LaunchedEffect(Unit) {
        onRefreshGroups()
    }

    RequestInitialFocus(
        focusRequester = if (useCloseFallback) closeFocus else primaryFocus,
        enabled = true,
        key1 = syncPlayState.joined,
        key2 = syncPlayState.busy,
        key3 = canQueueCurrent,
        isTargetFocused = { panelHasFocus },
    )

    val listBringIntoViewSpec = rememberTvVerticalPaddedBringIntoViewSpec(
        topClearance = 14.dp,
        bottomClearance = 18.dp,
    )
    val panelShape = RoundedCornerShape(18.dp)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TvColors.overlay)
            .padding(horizontal = 28.dp, vertical = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(460.dp)
                .clip(panelShape)
                .background(TvColors.surface)
                .border(1.dp, TvColors.hairline, panelShape)
                .focusGroup()
                .onFocusChanged { panelHasFocus = it.hasFocus }
                .padding(top = 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Group,
                        contentDescription = null,
                        tint = TvColors.accent,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = "SyncPlay",
                        color = TvColors.text,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvButton(
                        label = "Refresh",
                        onClick = onRefreshGroups,
                        variant = TvButtonVariant.Ghost,
                        icon = Icons.Rounded.Refresh,
                        compact = true,
                    )
                    TvButton(
                        label = "Close",
                        onClick = onClose,
                        variant = TvButtonVariant.Secondary,
                        icon = Icons.Rounded.Close,
                        compact = true,
                        modifier = Modifier.focusRequester(closeFocus),
                    )
                }
            }

            if (!syncPlayState.error.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(TvColors.badSoft)
                        .border(1.dp, TvColors.bad.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    Text(
                        text = syncPlayState.error,
                        color = TvColors.bad,
                        fontSize = 12.5.sp,
                    )
                }
            }

            if (syncPlayState.joined) {
                // Active group card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(TvColors.surfaceRaised)
                        .border(1.dp, TvColors.hairline, RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = syncPlayState.groupName.orEmpty().ifBlank { "SyncPlay group" },
                            color = TvColors.text,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        syncPlayState.statusChip?.let { chip ->
                            SyncPlayStatusBadge(chip = chip)
                        }
                    }

                    val telemetry = buildList {
                        syncPlayState.pingMs?.let { add("Ping ${it}ms") }
                        if (syncPlayState.groupState == SyncPlayGroupState.PLAYING) {
                            add("Drift ${syncPlayState.driftMs}ms")
                            if (kotlin.math.abs(syncPlayState.driftSpeed - 1.0f) >= 0.005f) {
                                add(String.format(java.util.Locale.US, "%.2fx", syncPlayState.driftSpeed))
                            }
                        }
                    }.joinToString(" · ")
                    if (telemetry.isNotEmpty()) {
                        Text(
                            text = telemetry,
                            color = TvColors.textDim,
                            style = TabularNumStyle.copy(fontSize = 12.5.sp),
                        )
                    }
                }

                val displayParticipants = remember(syncPlayState.participants, syncPlayState.selfUserName) {
                    SyncPlayHelpers.ensureParticipantIncluded(
                        participants = syncPlayState.participants,
                        selfUserName = syncPlayState.selfUserName,
                    )
                }

                Text(
                    text = "PARTICIPANTS (${displayParticipants.size})",
                    color = TvColors.textFaint,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 20.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(TvColors.surfaceRaised),
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    itemsIndexed(
                        items = displayParticipants,
                        key = { idx, name -> "${idx}_$name" },
                    ) { idx, member ->
                        val isSelf = syncPlayState.selfUserName.isNotBlank() &&
                            member.equals(syncPlayState.selfUserName, ignoreCase = true)
                        val displayName = SyncPlayHelpers.formatDisplayName(member)
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Person,
                                    contentDescription = null,
                                    tint = if (isSelf) TvColors.accent else TvColors.textDim,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = if (isSelf) "$displayName (you)" else displayName,
                                    color = TvColors.text,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                val roleLabel = when {
                                    isSelf && syncPlayState.isLocalBuffering -> "Buffering"
                                    syncPlayState.groupState == SyncPlayGroupState.PLAYING -> "Synced"
                                    syncPlayState.groupState == SyncPlayGroupState.WAITING -> "Waiting"
                                    syncPlayState.groupState == SyncPlayGroupState.PAUSED -> "Paused"
                                    else -> "Ready"
                                }
                                Text(
                                    text = roleLabel,
                                    color = if (roleLabel == "Synced") TvColors.accent else TvColors.textFaint,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            if (idx < displayParticipants.lastIndex) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp)
                                        .height(1.dp)
                                        .background(TvColors.hairline),
                                )
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (canQueueCurrent && onQueueCurrentItem != null) {
                        TvButton(
                            label = if (!currentItemTitle.isNullOrBlank()) {
                                "Play \"$currentItemTitle\" in group"
                            } else {
                                "Play current video in group"
                            },
                            onClick = onQueueCurrentItem,
                            variant = TvButtonVariant.Primary,
                            icon = Icons.Rounded.PlayArrow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(primaryFocus),
                        )
                    }
                    TvButton(
                        label = "Leave SyncPlay group",
                        onClick = onLeaveGroup,
                        variant = TvButtonVariant.Danger,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (!canQueueCurrent) Modifier.focusRequester(primaryFocus) else Modifier),
                    )
                }
            } else {
                // Not joined yet
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 2.dp),
                ) {
                    TvButton(
                        label = if (!currentItemId.isNullOrBlank()) {
                            "Start SyncPlay for this video"
                        } else {
                            "Create SyncPlay group"
                        },
                        onClick = onCreateGroup,
                        variant = TvButtonVariant.Primary,
                        icon = Icons.Rounded.Add,
                        busy = syncPlayState.busy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(primaryFocus),
                    )
                }

                Text(
                    text = "OPEN GROUPS",
                    color = TvColors.textFaint,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )

                when {
                    syncPlayState.loadingGroups && syncPlayState.openGroups.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(horizontal = 20.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                color = TvColors.accent,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                    syncPlayState.openGroups.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(horizontal = 20.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "No open groups right now.\nStart one here or join from Watch Together / PC Control.",
                                color = TvColors.textFaint,
                                fontSize = 13.5.sp,
                                lineHeight = 20.sp,
                            )
                        }
                    }
                    else -> {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides listBringIntoViewSpec) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(syncPlayState.openGroups, key = { it.groupId }) { grp ->
                                val stateTone = when (grp.parsedState) {
                                    SyncPlayGroupState.PLAYING -> TvColors.accent
                                    SyncPlayGroupState.WAITING -> TvColors.warn
                                    else -> TvColors.textDim
                                }
                                val shape = RoundedCornerShape(12.dp)
                                Surface(
                                    onClick = { onJoinGroup(grp.groupId) },
                                    enabled = !syncPlayState.busy,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = ClickableSurfaceDefaults.shape(shape = shape),
                                    colors = ClickableSurfaceDefaults.colors(
                                        containerColor = TvColors.surfaceRaised,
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
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Group,
                                            contentDescription = null,
                                            tint = TvColors.textDim,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = grp.groupName.ifBlank { "SyncPlay group" },
                                                    color = TvColors.text,
                                                    fontSize = 14.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false),
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .size(6.dp)
                                                        .clip(CircleShape)
                                                        .background(stateTone),
                                                )
                                                Text(
                                                    text = grp.state,
                                                    color = stateTone,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Medium,
                                                )
                                            }
                                            Text(
                                                text = SyncPlayHelpers.formatGroupSubtitle(grp, syncPlayState.selfUserName),
                                                color = TvColors.textDim,
                                                fontSize = 12.5.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Text(
                                            text = "Join",
                                            color = TvColors.accent,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = TvColors.textFaint,
                                            modifier = Modifier.size(16.dp),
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
}
