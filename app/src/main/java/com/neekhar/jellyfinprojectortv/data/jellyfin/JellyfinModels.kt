package com.neekhar.jellyfinprojectortv.data.jellyfin

import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ------------------------------------------------------------------ Result wrapper

sealed interface JfResult<out T> {
    data class Ok<T>(val data: T, val statusCode: Int = 200) : JfResult<T>
    data class Err(val statusCode: Int, val message: String) : JfResult<Nothing>
}

// ------------------------------------------------------------------ Wire DTOs

@Serializable
data class JfPublicSystemInfo(
    @SerialName("ServerName") val serverName: String = "Jellyfin",
    @SerialName("Version") val version: String = "",
    @SerialName("Id") val id: String = "",
)

@Serializable
data class JfQuickConnectResult(
    @SerialName("Secret") val secret: String = "",
    @SerialName("Code") val code: String = "",
    @SerialName("Authenticated") val authenticated: Boolean = false,
)

@Serializable
data class JfAuthByNameRequest(
    @SerialName("Username") val username: String,
    @SerialName("Pw") val pw: String,
)

@Serializable
data class JfAuthByQuickConnectRequest(
    @SerialName("Secret") val secret: String,
)

@Serializable
data class JfUserDto(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String = "",
)

@Serializable
data class JfAuthResponse(
    @SerialName("AccessToken") val accessToken: String = "",
    @SerialName("User") val user: JfUserDto = JfUserDto(),
)

@Serializable
data class JfUserDataDto(
    @SerialName("PlaybackPositionTicks") val playbackPositionTicks: Long = 0L,
    @SerialName("Played") val played: Boolean = false,
    @SerialName("PlayedPercentage") val playedPercentage: Double? = null,
)

@Serializable
data class JfMediaStreamDto(
    @SerialName("Index") val index: Int = 0,
    @SerialName("Type") val type: String = "",
    @SerialName("Codec") val codec: String? = null,
    @SerialName("Language") val language: String? = null,
    @SerialName("DisplayTitle") val displayTitle: String? = null,
    @SerialName("Title") val title: String? = null,
    @SerialName("IsDefault") val isDefault: Boolean = false,
    @SerialName("IsForced") val isForced: Boolean = false,
    @SerialName("IsExternal") val isExternal: Boolean = false,
    @SerialName("IsTextSubtitleStream") val isTextSubtitleStream: Boolean = false,
    @SerialName("DeliveryUrl") val deliveryUrl: String? = null,
    @SerialName("Width") val width: Int? = null,
    @SerialName("Height") val height: Int? = null,
    @SerialName("Channels") val channels: Int? = null,
)

@Serializable
data class JfMediaSourceDto(
    @SerialName("Id") val id: String? = null,
    @SerialName("Container") val container: String? = null,
    @SerialName("Size") val size: Long? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("MediaStreams") val mediaStreams: List<JfMediaStreamDto> = emptyList(),
)

@Serializable
data class JfBaseItemDto(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String = "",
    @SerialName("Type") val type: String = "",
    @SerialName("CollectionType") val collectionType: String? = null,
    @SerialName("Overview") val overview: String? = null,
    @SerialName("ProductionYear") val productionYear: Int? = null,
    @SerialName("CommunityRating") val communityRating: Double? = null,
    @SerialName("OfficialRating") val officialRating: String? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("SeriesId") val seriesId: String? = null,
    @SerialName("SeriesName") val seriesName: String? = null,
    @SerialName("SeasonId") val seasonId: String? = null,
    @SerialName("SeasonName") val seasonName: String? = null,
    @SerialName("ParentIndexNumber") val parentIndexNumber: Int? = null,
    @SerialName("IndexNumber") val indexNumber: Int? = null,
    @SerialName("ImageTags") val imageTags: Map<String, String> = emptyMap(),
    @SerialName("BackdropImageTags") val backdropImageTags: List<String> = emptyList(),
    @SerialName("ParentBackdropItemId") val parentBackdropItemId: String? = null,
    @SerialName("ParentBackdropImageTags") val parentBackdropImageTags: List<String> = emptyList(),
    @SerialName("SeriesPrimaryImageTag") val seriesPrimaryImageTag: String? = null,
    @SerialName("Genres") val genres: List<String> = emptyList(),
    @SerialName("UserData") val userData: JfUserDataDto? = null,
    @SerialName("MediaSources") val mediaSources: List<JfMediaSourceDto> = emptyList(),
)

@Serializable
data class JfItemsResponse(
    @SerialName("Items") val items: List<JfBaseItemDto> = emptyList(),
    @SerialName("TotalRecordCount") val totalRecordCount: Int = 0,
)

@Serializable
data class JfPlaybackStartRequest(
    @SerialName("ItemId") val itemId: String,
    @SerialName("MediaSourceId") val mediaSourceId: String,
    @SerialName("PlaySessionId") val playSessionId: String,
    @SerialName("PositionTicks") val positionTicks: Long = 0L,
    @SerialName("IsPaused") val isPaused: Boolean = false,
    @SerialName("CanSeek") val canSeek: Boolean = true,
    @SerialName("PlayMethod") val playMethod: String = "DirectPlay",
    @SerialName("AudioStreamIndex") val audioStreamIndex: Int? = null,
    @SerialName("SubtitleStreamIndex") val subtitleStreamIndex: Int? = null,
)

@Serializable
data class JfPlaybackProgressRequest(
    @SerialName("ItemId") val itemId: String,
    @SerialName("MediaSourceId") val mediaSourceId: String,
    @SerialName("PlaySessionId") val playSessionId: String,
    @SerialName("PositionTicks") val positionTicks: Long = 0L,
    @SerialName("IsPaused") val isPaused: Boolean = false,
    @SerialName("CanSeek") val canSeek: Boolean = true,
    @SerialName("PlayMethod") val playMethod: String = "DirectPlay",
    @SerialName("EventName") val eventName: String = "timeupdate",
    @SerialName("AudioStreamIndex") val audioStreamIndex: Int? = null,
    @SerialName("SubtitleStreamIndex") val subtitleStreamIndex: Int? = null,
)

@Serializable
data class JfPlaybackStopRequest(
    @SerialName("ItemId") val itemId: String,
    @SerialName("MediaSourceId") val mediaSourceId: String,
    @SerialName("PlaySessionId") val playSessionId: String,
    @SerialName("PositionTicks") val positionTicks: Long = 0L,
)

@Serializable
data class JfSessionCapabilitiesRequest(
    @SerialName("PlayableMediaTypes") val playableMediaTypes: List<String> = listOf("Video"),
    @SerialName("SupportedCommands") val supportedCommands: List<String> = listOf("PlayState", "Play"),
    @SerialName("SupportsMediaControl") val supportsMediaControl: Boolean = true,
    @SerialName("SupportsPersistentIdentifier") val supportsPersistentIdentifier: Boolean = true,
)

@Serializable
data class JfSessionPlayStateDto(
    @SerialName("PositionTicks") val positionTicks: Long? = null,
    @SerialName("IsPaused") val isPaused: Boolean = false,
)

@Serializable
data class JfSessionInfoDto(
    @SerialName("UserName") val userName: String? = null,
    @SerialName("NowPlayingItem") val nowPlayingItem: JfBaseItemDto? = null,
    @SerialName("PlayState") val playState: JfSessionPlayStateDto? = null,
)

// ------------------------------------------------------------------ Domain Models

data class MediaStreamInfo(
    val index: Int,
    val type: String,
    val codec: String,
    val language: String,
    val displayTitle: String,
    val isDefault: Boolean,
    val isForced: Boolean,
    val isExternal: Boolean,
    val isTextSubtitle: Boolean,
    val deliveryUrl: String?,
    val width: Int? = null,
    val height: Int? = null,
    val channels: Int? = null,
) {
    val label: String
        get() = displayTitle.ifBlank {
            val lang = Formatters.displayLanguageName(language)
            val codecTag = codec.uppercase().takeIf { it.isNotBlank() }
            listOfNotNull(
                lang.takeIf { it.isNotBlank() },
                codecTag,
                if (isForced) "Forced" else null,
            ).joinToString(" · ").ifBlank { "Track $index" }
        }
}

data class MediaItem(
    val id: String,
    val name: String,
    val type: String,
    val overview: String?,
    val productionYear: Int?,
    val communityRating: Double?,
    val officialRating: String?,
    val runtimeTicks: Long?,
    val playbackPositionTicks: Long,
    val played: Boolean,
    val seriesId: String?,
    val seriesName: String?,
    val seasonId: String?,
    val seasonName: String?,
    val parentIndexNumber: Int?,
    val indexNumber: Int?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val thumbUrl: String?,
    val mediaSourceId: String,
    val container: String?,
    val videoCodec: String?,
    val audioCodec: String?,
    val width: Int?,
    val height: Int?,
    val genres: List<String>,
    val streams: List<MediaStreamInfo>,
) {
    val isMovie: Boolean get() = type.equals("Movie", ignoreCase = true)
    val isSeries: Boolean get() = type.equals("Series", ignoreCase = true)
    val isEpisode: Boolean get() = type.equals("Episode", ignoreCase = true)
    val isPlayable: Boolean get() = isMovie || isEpisode || type.equals("Video", ignoreCase = true)

    val displayTitle: String
        get() = if (isEpisode && !seriesName.isNullOrBlank()) {
            val code = Formatters.formatEpisodeCode(parentIndexNumber, indexNumber)
            if (code.isNotEmpty()) "$seriesName · $code · $name" else "$seriesName · $name"
        } else {
            name
        }

    val audioStreams: List<MediaStreamInfo>
        get() = streams.filter { it.type.equals("Audio", ignoreCase = true) }

    val subtitleStreams: List<MediaStreamInfo>
        get() = streams.filter { it.type.equals("Subtitle", ignoreCase = true) }
}

data class LibraryView(
    val id: String,
    val name: String,
    val collectionType: String,
    val thumbUrl: String?,
)

data class HomeFeed(
    val continueWatching: List<MediaItem> = emptyList(),
    val nextUp: List<MediaItem> = emptyList(),
    val recentlyAdded: List<MediaItem> = emptyList(),
    val libraries: List<LibraryView> = emptyList(),
)

enum class LibrarySort(val label: String, val sortBy: String, val sortOrder: String) {
    RECENT("Recently Added", "DateCreated,SortName", "Descending"),
    TITLE("Name A–Z", "SortName", "Ascending"),
    YEAR("Release Year", "ProductionYear,SortName", "Descending"),
    RATING("Rating", "CommunityRating,SortName", "Descending"),
}
