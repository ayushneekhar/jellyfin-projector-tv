package com.neekhar.jellyfinprojectortv.data.syncplay

import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

// ------------------------------------------------------------------ Exact Jellyfin SyncPlay wire DTOs

@Serializable
data class JfUtcTimeResponse(
    @SerialName("RequestReceptionTime") val requestReceptionTime: String = "",
    @SerialName("ResponseTransmissionTime") val responseTransmissionTime: String = "",
)

@Serializable
data class JfGroupInfoDto(
    @SerialName("GroupId") val groupId: String = "",
    @SerialName("GroupName") val groupName: String = "",
    @SerialName("State") val state: String = "Idle",
    @SerialName("Participants") val participants: List<String?> = emptyList(),
    @SerialName("LastUpdatedAt") val lastUpdatedAt: String = "",
) {
    fun cleanParticipants(): List<String> =
        participants.mapNotNull { it?.trim()?.takeIf { s -> s.isNotEmpty() } }

    fun toOpenGroup(): SyncPlayOpenGroup = SyncPlayOpenGroup(
        groupId = groupId.trim(),
        groupName = groupName.trim().ifBlank { "SyncPlay group" },
        state = state.ifBlank { "Idle" },
        participants = cleanParticipants(),
        lastUpdatedAt = lastUpdatedAt,
    )
}

@Serializable
data class JfNewGroupRequestDto(
    @SerialName("GroupName") val groupName: String,
)

@Serializable
data class JfJoinGroupRequestDto(
    @SerialName("GroupId") val groupId: String,
)

@Serializable
data class JfPlayRequestDto(
    @SerialName("PlayingQueue") val playingQueue: List<String>,
    @SerialName("PlayingItemPosition") val playingItemPosition: Int = 0,
    @SerialName("StartPositionTicks") val startPositionTicks: Long = 0L,
)

@Serializable
data class JfReadyRequestDto(
    @SerialName("When") val whenUtc: String,
    @SerialName("PositionTicks") val positionTicks: Long,
    @SerialName("IsPlaying") val isPlaying: Boolean,
    @SerialName("PlaylistItemId") val playlistItemId: String,
)

@Serializable
data class JfBufferRequestDto(
    @SerialName("When") val whenUtc: String,
    @SerialName("PositionTicks") val positionTicks: Long,
    @SerialName("IsPlaying") val isPlaying: Boolean,
    @SerialName("PlaylistItemId") val playlistItemId: String,
)

@Serializable
data class JfSeekRequestDto(
    @SerialName("PositionTicks") val positionTicks: Long,
)

@Serializable
data class JfPingRequestDto(
    @SerialName("Ping") val ping: Long,
)

@Serializable
data class JfQueueItem(
    @SerialName("ItemId") val itemId: String = "",
    @SerialName("PlaylistItemId") val playlistItemId: String = "",
)

@Serializable
data class JfPlayQueueUpdate(
    @SerialName("Reason") val reason: String = "",
    @SerialName("LastUpdate") val lastUpdate: String = "",
    @SerialName("Playlist") val playlist: List<JfQueueItem> = emptyList(),
    @SerialName("PlayingItemIndex") val playingItemIndex: Int = -1,
    @SerialName("StartPositionTicks") val startPositionTicks: Long = 0L,
    @SerialName("IsPlaying") val isPlaying: Boolean = false,
    @SerialName("ShuffleMode") val shuffleMode: String = "Sorted",
    @SerialName("RepeatMode") val repeatMode: String = "RepeatNone",
) {
    val currentItem: JfQueueItem?
        get() = playlist.getOrNull(playingItemIndex) ?: playlist.firstOrNull()
}

@Serializable
data class JfGroupStateUpdate(
    @SerialName("State") val state: String = "Idle",
    @SerialName("Reason") val reason: String = "",
)

@Serializable
data class JfSendCommand(
    @SerialName("GroupId") val groupId: String = "",
    @SerialName("PlaylistItemId") val playlistItemId: String = "",
    @SerialName("When") val whenUtc: String = "",
    @SerialName("PositionTicks") val positionTicks: Long? = null,
    @SerialName("Command") val command: String = "",
    @SerialName("EmittedAt") val emittedAt: String = "",
)

// ------------------------------------------------------------------ Jellyfin Remote Control DTOs

@Serializable
data class JfRemotePlayRequest(
    @SerialName("ItemIds") val itemIds: List<String> = emptyList(),
    @SerialName("StartPositionTicks") val startPositionTicks: Long? = null,
    @SerialName("PlayCommand") val playCommand: String = "PlayNow",
    @SerialName("ControllingUserId") val controllingUserId: String? = null,
    @SerialName("SubtitleStreamIndex") val subtitleStreamIndex: Int? = null,
    @SerialName("AudioStreamIndex") val audioStreamIndex: Int? = null,
    @SerialName("MediaSourceId") val mediaSourceId: String? = null,
    @SerialName("StartIndex") val startIndex: Int? = null,
    @SerialName("SyncPlayGroupId") val syncPlayGroupId: String? = null,
    @SerialName("StartSyncPlay") val startSyncPlay: Boolean? = null,
) {
    val targetItemId: String?
        get() {
            val idx = startIndex ?: 0
            return itemIds.getOrNull(idx)?.trim()?.takeIf { it.isNotEmpty() }
                ?: itemIds.firstOrNull { it.isNotBlank() }?.trim()
        }
}

@Serializable
data class JfRemotePlaystateRequest(
    @SerialName("Command") val command: String = "",
    @SerialName("SeekPositionTicks") val seekPositionTicks: Long? = null,
    @SerialName("ControllingUserId") val controllingUserId: String? = null,
)

data class JfRemoteGeneralCommand(
    val name: String = "",
    val controllingUserId: String? = null,
    val arguments: Map<String, String> = emptyMap(),
) {
    fun arg(vararg keys: String): String? {
        for (k in keys) {
            arguments[k]?.let { return it }
            val matched = arguments.entries.firstOrNull { it.key.equals(k, ignoreCase = true) }?.value
            if (matched != null) return matched
        }
        return null
    }
}

enum class RemotePlaystateAction {
    PAUSE,
    UNPAUSE,
    PLAY_PAUSE,
    SEEK,
    STOP,
    NEXT_TRACK,
    PREVIOUS_TRACK,
    REWIND,
    FAST_FORWARD,
    ;

    companion object {
        fun fromWire(raw: String?): RemotePlaystateAction? = when (raw?.trim()?.lowercase(Locale.US)) {
            "pause" -> PAUSE
            "unpause" -> UNPAUSE
            "playpause" -> PLAY_PAUSE
            "seek" -> SEEK
            "stop" -> STOP
            "nexttrack" -> NEXT_TRACK
            "previoustrack" -> PREVIOUS_TRACK
            "rewind" -> REWIND
            "fastforward" -> FAST_FORWARD
            else -> null
        }
    }
}

enum class RemoteVolumeAction {
    UP,
    DOWN,
    TOGGLE_MUTE,
    MUTE,
    UNMUTE,
    SET,
}

data class RemoteVolumeCommand(
    val action: RemoteVolumeAction,
    val level: Int? = null,
)

data class DeviceAudioState(
    val volumeLevel: Int,
    val isMuted: Boolean,
)

// ------------------------------------------------------------------ WebSocket parsed messages

sealed interface SyncPlayWsMessage {
    data object KeepAlive : SyncPlayWsMessage
    data class ForceKeepAlive(val intervalSeconds: Int) : SyncPlayWsMessage
    data class Command(val command: JfSendCommand) : SyncPlayWsMessage
    data class GroupJoined(val groupId: String, val group: JfGroupInfoDto) : SyncPlayWsMessage
    data class GroupLeft(val groupId: String) : SyncPlayWsMessage
    data class UserJoined(val groupId: String, val username: String) : SyncPlayWsMessage
    data class UserLeft(val groupId: String, val username: String) : SyncPlayWsMessage
    data class StateUpdate(val groupId: String, val state: SyncPlayGroupState, val reason: String) : SyncPlayWsMessage
    data class PlayQueue(val groupId: String, val queue: JfPlayQueueUpdate) : SyncPlayWsMessage
    data class NotInGroup(val groupId: String) : SyncPlayWsMessage
    data class GroupDoesNotExist(val groupId: String) : SyncPlayWsMessage
    data class LibraryAccessDenied(val groupId: String) : SyncPlayWsMessage
    data class RemotePlay(val request: JfRemotePlayRequest) : SyncPlayWsMessage
    data class RemotePlaystate(val request: JfRemotePlaystateRequest) : SyncPlayWsMessage
    data class RemoteGeneralCommand(val command: JfRemoteGeneralCommand) : SyncPlayWsMessage
}

object SyncPlayWireParser {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    fun parseWebSocketMessage(rawText: String): SyncPlayWsMessage? {
        val root = runCatching { json.parseToJsonElement(rawText).jsonObject }.getOrNull() ?: return null
        val msgType = root["MessageType"]?.jsonPrimitive?.contentOrNull?.trim() ?: return null
        return when (msgType) {
            "KeepAlive" -> SyncPlayWsMessage.KeepAlive
            "ForceKeepAlive" -> {
                val sec = root["Data"]?.jsonPrimitive?.intOrNull ?: 60
                SyncPlayWsMessage.ForceKeepAlive(sec)
            }
            "SyncPlayCommand" -> {
                val dataEl = root["Data"] ?: return null
                val cmd = runCatching {
                    json.decodeFromJsonElement(JfSendCommand.serializer(), dataEl)
                }.getOrNull() ?: return null
                SyncPlayWsMessage.Command(cmd)
            }
            "SyncPlayGroupUpdate" -> parseGroupUpdate(root["Data"] as? JsonObject ?: return null)
            "Play" -> {
                val dataEl = root["Data"] ?: return null
                val req = runCatching {
                    json.decodeFromJsonElement(JfRemotePlayRequest.serializer(), dataEl)
                }.getOrNull() ?: return null
                SyncPlayWsMessage.RemotePlay(req)
            }
            "Playstate" -> {
                val dataEl = root["Data"] ?: return null
                val req = runCatching {
                    json.decodeFromJsonElement(JfRemotePlaystateRequest.serializer(), dataEl)
                }.getOrNull() ?: return null
                SyncPlayWsMessage.RemotePlaystate(req)
            }
            "GeneralCommand" -> parseGeneralCommand(root["Data"] as? JsonObject ?: return null)
            else -> null
        }
    }

    private fun parseGeneralCommand(dataObj: JsonObject): SyncPlayWsMessage? {
        val name = dataObj["Name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (name.isEmpty()) return null
        val controllingUserId = dataObj["ControllingUserId"]?.jsonPrimitive?.contentOrNull?.trim()
        val argsObj = dataObj["Arguments"] as? JsonObject
        val args = buildMap {
            argsObj?.forEach { (k, v) ->
                val str = (v as? JsonPrimitive)?.contentOrNull
                if (str != null) put(k, str)
            }
        }
        return SyncPlayWsMessage.RemoteGeneralCommand(
            JfRemoteGeneralCommand(
                name = name,
                controllingUserId = controllingUserId,
                arguments = args,
            ),
        )
    }

    private fun parseGroupUpdate(dataObj: JsonObject): SyncPlayWsMessage? {
        val groupId = dataObj["GroupId"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val updateType = dataObj["Type"]?.jsonPrimitive?.contentOrNull?.trim() ?: return null
        val inner = dataObj["Data"]

        return when (updateType) {
            "GroupJoined" -> {
                val info = inner?.let {
                    runCatching { json.decodeFromJsonElement(JfGroupInfoDto.serializer(), it) }.getOrNull()
                } ?: return null
                SyncPlayWsMessage.GroupJoined(
                    groupId = groupId.ifBlank { info.groupId },
                    group = info,
                )
            }
            "GroupLeft" -> SyncPlayWsMessage.GroupLeft(groupId)
            "UserJoined" -> {
                val name = (inner as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (name.isEmpty()) null else SyncPlayWsMessage.UserJoined(groupId, name)
            }
            "UserLeft" -> {
                val name = (inner as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (name.isEmpty()) null else SyncPlayWsMessage.UserLeft(groupId, name)
            }
            "StateUpdate" -> {
                val su = inner?.let {
                    runCatching { json.decodeFromJsonElement(JfGroupStateUpdate.serializer(), it) }.getOrNull()
                } ?: return null
                SyncPlayWsMessage.StateUpdate(
                    groupId = groupId,
                    state = SyncPlayGroupState.fromWire(su.state),
                    reason = su.reason,
                )
            }
            "PlayQueue" -> {
                val pq = inner?.let {
                    runCatching { json.decodeFromJsonElement(JfPlayQueueUpdate.serializer(), it) }.getOrNull()
                } ?: return null
                SyncPlayWsMessage.PlayQueue(groupId = groupId, queue = pq)
            }
            "NotInGroup" -> SyncPlayWsMessage.NotInGroup(groupId)
            "GroupDoesNotExist" -> SyncPlayWsMessage.GroupDoesNotExist(groupId)
            "LibraryAccessDenied" -> SyncPlayWsMessage.LibraryAccessDenied(groupId)
            else -> null
        }
    }
}

// ------------------------------------------------------------------ Domain & UI state

data class SyncPlayOpenGroup(
    val groupId: String = "",
    val groupName: String = "",
    val state: String = "Idle",
    val participants: List<String> = emptyList(),
    val lastUpdatedAt: String = "",
    val nowPlayingItemId: String? = null,
    val nowPlayingSeriesId: String? = null,
    val nowPlayingTitle: String? = null,
    val nowPlayingEpisodeLabel: String? = null,
) {
    val parsedState: SyncPlayGroupState
        get() = SyncPlayGroupState.fromWire(state)
}

enum class SyncPlayGroupState {
    IDLE,
    WAITING,
    PAUSED,
    PLAYING;

    companion object {
        fun fromWire(raw: String?): SyncPlayGroupState = when (raw?.trim()?.lowercase(Locale.US)) {
            "playing" -> PLAYING
            "paused" -> PAUSED
            "waiting" -> WAITING
            else -> IDLE
        }
    }
}

enum class SyncPlayConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
}

enum class SyncPlayChipTone {
    OK,
    WARN,
    NEUTRAL,
    BAD,
}

data class SyncPlayStatusChip(
    val label: String,
    val tone: SyncPlayChipTone,
)

data class SyncPlayUiState(
    val joined: Boolean = false,
    val busy: Boolean = false,
    val connectionStatus: SyncPlayConnectionStatus = SyncPlayConnectionStatus.DISCONNECTED,
    val groupId: String? = null,
    val groupName: String? = null,
    val groupState: SyncPlayGroupState = SyncPlayGroupState.IDLE,
    val stateReason: String? = null,
    val participants: List<String> = emptyList(),
    val selfUserName: String = "",
    val currentPlaylistItemId: String? = null,
    val currentQueueItemId: String? = null,
    val pingMs: Long? = null,
    val timeOffsetMs: Long? = null,
    val driftMs: Long = 0L,
    val driftSpeed: Float = 1.0f,
    val isLocalBuffering: Boolean = false,
    val openGroups: List<SyncPlayOpenGroup> = emptyList(),
    val loadingGroups: Boolean = false,
    val error: String? = null,
    val lastEventMessage: String? = null,
) {
    val otherParticipants: List<String>
        get() = participants.filterNot { it.equals(selfUserName, ignoreCase = true) }

    val statusChip: SyncPlayStatusChip?
        get() = SyncPlayHelpers.computeStatusChip(this)
}

sealed interface SyncPlayPlayerCommand {
    data class SwitchItem(
        val jellyfinItemId: String,
        val startPositionMs: Long,
        val autoPlay: Boolean = false,
        val mediaSourceId: String? = null,
        val audioStreamIndex: Int? = null,
        val subtitleStreamIndex: Int? = null,
    ) : SyncPlayPlayerCommand

    data class ScheduleUnpause(
        val positionMs: Long,
        val delayMs: Long,
    ) : SyncPlayPlayerCommand

    data class PauseAt(
        val positionMs: Long?,
    ) : SyncPlayPlayerCommand

    data class SeekAndPause(
        val positionMs: Long,
    ) : SyncPlayPlayerCommand

    data class LocalCatchUpSeek(
        val positionMs: Long,
    ) : SyncPlayPlayerCommand

    data class SetDriftSpeed(
        val speed: Float,
    ) : SyncPlayPlayerCommand

    data class RemotePlaystate(
        val action: RemotePlaystateAction,
        val seekPositionMs: Long? = null,
    ) : SyncPlayPlayerCommand

    data class RemoteSetAudioStream(
        val streamIndex: Int,
    ) : SyncPlayPlayerCommand

    data class RemoteSetSubtitleStream(
        val streamIndex: Int,
        val reload: Boolean = false,
        val version: String? = null,
    ) : SyncPlayPlayerCommand

    data class RemoteSetPlaybackRate(
        val rate: Float,
    ) : SyncPlayPlayerCommand
}

sealed interface SyncPlayNavigationEvent {
    data class OpenPlayer(
        val itemId: String,
        val startPositionMs: Long,
        val autoPlay: Boolean = false,
        val mediaSourceId: String? = null,
        val audioStreamIndex: Int? = null,
        val subtitleStreamIndex: Int? = null,
    ) : SyncPlayNavigationEvent

    data class OpenDetail(
        val itemId: String,
    ) : SyncPlayNavigationEvent
}

object SyncPlayHelpers {
    fun formatDisplayName(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return "Someone"
        return clean.replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(Locale.ENGLISH) else ch.toString()
        }
    }

    fun normalizeItemId(raw: String?): String =
        raw?.trim()?.replace("-", "")?.lowercase(Locale.US).orEmpty()

    fun ensureParticipantIncluded(
        participants: List<String>,
        selfUserName: String,
    ): List<String> {
        val result = ArrayList<String>(participants.size + 1)
        val seen = HashSet<String>(participants.size + 1)
        for (raw in participants) {
            val clean = raw.trim()
            if (clean.isEmpty()) continue
            if (seen.add(clean.lowercase(Locale.US))) {
                result.add(clean)
            }
        }
        val cleanSelf = selfUserName.trim()
        if (cleanSelf.isNotEmpty() && seen.add(cleanSelf.lowercase(Locale.US))) {
            result.add(cleanSelf)
        }
        return result
    }

    fun addParticipant(
        participants: List<String>,
        username: String,
    ): List<String> = ensureParticipantIncluded(participants, username)

    fun removeParticipant(
        participants: List<String>,
        username: String,
    ): List<String> {
        val clean = username.trim()
        if (clean.isEmpty()) return participants
        return participants.filterNot { it.trim().equals(clean, ignoreCase = true) }
    }

    fun computeStatusChip(state: SyncPlayUiState): SyncPlayStatusChip? {
        if (!state.joined) return null
        if (state.connectionStatus == SyncPlayConnectionStatus.RECONNECTING) {
            return SyncPlayStatusChip(label = "Reconnecting…", tone = SyncPlayChipTone.WARN)
        }
        if (state.connectionStatus == SyncPlayConnectionStatus.CONNECTING) {
            return SyncPlayStatusChip(label = "Connecting…", tone = SyncPlayChipTone.NEUTRAL)
        }
        if (state.isLocalBuffering) {
            return SyncPlayStatusChip(label = "Buffering…", tone = SyncPlayChipTone.WARN)
        }
        val others = state.otherParticipants
        val waitingTarget = when {
            others.size == 1 -> formatDisplayName(others.first())
            others.size > 1 -> "${others.size} others"
            else -> null
        }
        return when (state.groupState) {
            SyncPlayGroupState.WAITING -> {
                val lbl = if (waitingTarget != null) "Waiting for $waitingTarget" else "Syncing…"
                SyncPlayStatusChip(label = lbl, tone = SyncPlayChipTone.WARN)
            }
            SyncPlayGroupState.PAUSED -> {
                SyncPlayStatusChip(
                    label = "Paused · ${state.participants.size.coerceAtLeast(1)}",
                    tone = SyncPlayChipTone.NEUTRAL,
                )
            }
            SyncPlayGroupState.PLAYING -> {
                val absDrift = kotlin.math.abs(state.driftMs)
                if (absDrift >= SyncPlayDriftController.SPEED_SYNC_ENTER_MS) {
                    SyncPlayStatusChip(label = "Syncing…", tone = SyncPlayChipTone.OK)
                } else if (others.size == 1) {
                    SyncPlayStatusChip(
                        label = "Synced · ${formatDisplayName(others.first())}",
                        tone = SyncPlayChipTone.OK,
                    )
                } else if (others.size > 1) {
                    SyncPlayStatusChip(
                        label = "Synced · ${state.participants.size}",
                        tone = SyncPlayChipTone.OK,
                    )
                } else {
                    SyncPlayStatusChip(label = "Synced", tone = SyncPlayChipTone.OK)
                }
            }
            SyncPlayGroupState.IDLE -> {
                val lbl = if (waitingTarget != null) "With $waitingTarget" else "Group ready"
                SyncPlayStatusChip(label = lbl, tone = SyncPlayChipTone.NEUTRAL)
            }
        }
    }

    fun matchingGroupsForItem(
        groups: List<SyncPlayOpenGroup>,
        item: MediaItem?,
        episodes: List<MediaItem> = emptyList(),
    ): List<SyncPlayOpenGroup> {
        if (groups.isEmpty() || item == null) return emptyList()
        val itemIds = buildSet {
            normalizeItemId(item.id).takeIf { it.isNotEmpty() }?.let { add(it) }
            episodes.forEach { ep ->
                normalizeItemId(ep.id).takeIf { it.isNotEmpty() }?.let { add(it) }
            }
        }
        val seriesIds = buildSet {
            if (item.isSeries) normalizeItemId(item.id).takeIf { it.isNotEmpty() }?.let { add(it) }
            normalizeItemId(item.seriesId).takeIf { it.isNotEmpty() }?.let { add(it) }
        }
        val normTitle = item.name.trim().lowercase(Locale.US)
        return groups.filter { g ->
            val npItem = normalizeItemId(g.nowPlayingItemId)
            val npSeries = normalizeItemId(g.nowPlayingSeriesId)
            val npTitle = g.nowPlayingTitle?.trim()?.lowercase(Locale.US).orEmpty()
            when {
                npItem.isNotEmpty() && npItem in itemIds -> true
                npSeries.isNotEmpty() && npSeries in seriesIds -> true
                normTitle.isNotEmpty() && npTitle.isNotEmpty() && npTitle == normTitle -> true
                else -> false
            }
        }
    }

    fun formatGroupSubtitle(group: SyncPlayOpenGroup, selfUserName: String = ""): String {
        val parts = mutableListOf<String>()
        val people = group.participants.map { p ->
            if (selfUserName.isNotBlank() && p.equals(selfUserName, ignoreCase = true)) {
                "${formatDisplayName(p)} (you)"
            } else {
                formatDisplayName(p)
            }
        }
        if (people.isNotEmpty()) {
            parts.add(people.joinToString(", "))
        }
        val watching = buildList {
            group.nowPlayingTitle?.takeIf { it.isNotBlank() }?.let { add(it) }
            group.nowPlayingEpisodeLabel?.takeIf { it.isNotBlank() }?.let { add(it) }
        }.joinToString(" · ")
        if (watching.isNotBlank()) {
            parts.add(watching)
        }
        return parts.joinToString(" · ").ifBlank { group.state }
    }
}
