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
    @SerialName("Name") val name: String? = null,
    @SerialName("Container") val container: String? = null,
    @SerialName("Size") val size: Long? = null,
    @SerialName("Bitrate") val bitrate: Long? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("MediaStreams") val mediaStreams: List<JfMediaStreamDto> = emptyList(),
)

@Serializable
data class JfChapterDto(
    @SerialName("Name") val name: String? = null,
    @SerialName("StartPositionTicks") val startPositionTicks: Long = 0L,
    @SerialName("ImageTag") val imageTag: String? = null,
)

@Serializable
data class JfTrickplayResolutionDto(
    @SerialName("Width") val width: Int = 0,
    @SerialName("Height") val height: Int = 0,
    @SerialName("TileWidth") val tileWidth: Int = 0,
    @SerialName("TileHeight") val tileHeight: Int = 0,
    @SerialName("ThumbnailCount") val thumbnailCount: Int = 0,
    @SerialName("Interval") val interval: Int = 0,
)

@Serializable
data class JfMediaSegmentDto(
    @SerialName("Id") val id: String? = null,
    @SerialName("ItemId") val itemId: String? = null,
    @SerialName("Type") val type: String = "",
    @SerialName("StartTicks") val startTicks: Long = 0L,
    @SerialName("EndTicks") val endTicks: Long = 0L,
)

@Serializable
data class JfMediaSegmentsResponse(
    @SerialName("Items") val items: List<JfMediaSegmentDto> = emptyList(),
)

@Serializable
data class JfRemoteSubtitleDto(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String? = null,
    @SerialName("Format") val format: String? = null,
    @SerialName("ThreeLetterISOLanguageName") val threeLetterIsoLanguageName: String? = null,
    @SerialName("Language") val language: String? = null,
    @SerialName("DownloadCount") val downloadCount: Int? = null,
    @SerialName("CommunityRating") val communityRating: Double? = null,
    @SerialName("IsHashMatch") val isHashMatch: Boolean? = null,
    @SerialName("IsHearingImpaired") val isHearingImpaired: Boolean? = null,
    @SerialName("ProviderName") val providerName: String? = null,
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
    @SerialName("ParentLogoItemId") val parentLogoItemId: String? = null,
    @SerialName("ParentLogoImageTag") val parentLogoImageTag: String? = null,
    @SerialName("ParentBackdropItemId") val parentBackdropItemId: String? = null,
    @SerialName("ParentBackdropImageTags") val parentBackdropImageTags: List<String> = emptyList(),
    @SerialName("SeriesPrimaryImageTag") val seriesPrimaryImageTag: String? = null,
    @SerialName("Genres") val genres: List<String> = emptyList(),
    @SerialName("UserData") val userData: JfUserDataDto? = null,
    @SerialName("MediaSources") val mediaSources: List<JfMediaSourceDto> = emptyList(),
    @SerialName("Chapters") val chapters: List<JfChapterDto> = emptyList(),
    @SerialName("Trickplay") val trickplay: Map<String, Map<String, JfTrickplayResolutionDto>> = emptyMap(),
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
    @SerialName("IsMuted") val isMuted: Boolean = false,
    @SerialName("VolumeLevel") val volumeLevel: Int? = null,
    @SerialName("PlaybackRate") val playbackRate: Double? = null,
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
    @SerialName("IsMuted") val isMuted: Boolean = false,
    @SerialName("VolumeLevel") val volumeLevel: Int? = null,
    @SerialName("PlaybackRate") val playbackRate: Double? = null,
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
    @SerialName("SupportedCommands") val supportedCommands: List<String> = listOf(
        "PlayState",
        "Play",
        "DisplayContent",
        "DisplayMessage",
        "SendString",
        "SetAudioStreamIndex",
        "SetSubtitleStreamIndex",
        "VolumeUp",
        "VolumeDown",
        "ToggleMute",
        "Mute",
        "Unmute",
        "SetVolume",
    ),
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

data class MediaSourceInfo(
    val id: String,
    val name: String,
    val container: String?,
    val sizeBytes: Long?,
    val runtimeTicks: Long?,
    val bitrate: Long?,
    val videoCodec: String?,
    val audioCodec: String?,
    val width: Int?,
    val height: Int?,
    val streams: List<MediaStreamInfo>,
) {
    val label: String
        get() {
            val res = Formatters.formatResolution(width, height).takeIf { it.isNotEmpty() }
            val vCodec = videoCodec?.uppercase()?.takeIf { it.isNotBlank() }
            val aCodec = audioCodec?.uppercase()?.takeIf { it.isNotBlank() }
            val size = Formatters.formatFileSize(sizeBytes).takeIf { it.isNotEmpty() }
            val tech = listOfNotNull(res, vCodec, aCodec, size).joinToString(" · ")
            return tech.ifBlank { name.ifBlank { container?.uppercase() ?: "Version" } }
        }
}

enum class MediaSegmentType(val skipLabel: String, val shortName: String) {
    INTRO("Skip Intro", "Intro"),
    RECAP("Skip Recap", "Recap"),
    OUTRO("Skip Credits", "Credits"),
    PREVIEW("Skip Preview", "Preview"),
    COMMERCIAL("Skip Ad", "Ad"),
    ;

    companion object {
        fun fromWire(raw: String?): MediaSegmentType? = when (raw?.trim()?.lowercase()) {
            "intro" -> INTRO
            "recap" -> RECAP
            "outro", "credits" -> OUTRO
            "preview" -> PREVIEW
            "commercial" -> COMMERCIAL
            else -> null
        }
    }
}

data class MediaSegment(
    val type: MediaSegmentType,
    val startMs: Long,
    val endMs: Long,
)

data class MediaChapter(
    val index: Int,
    val name: String,
    val startMs: Long,
    val imageUrl: String?,
)

data class TrickplayFrame(
    val tileIndex: Int,
    val row: Int,
    val col: Int,
    val tileUrl: String,
)

data class TrickplayInfo(
    val itemId: String,
    val mediaSourceId: String,
    val width: Int,
    val height: Int,
    val tileWidth: Int,
    val tileHeight: Int,
    val thumbnailCount: Int,
    val intervalMs: Int,
    val tileUrlBuilder: (tileIndex: Int) -> String,
) {
    fun frameForPosition(positionMs: Long): TrickplayFrame? {
        if (intervalMs <= 0 || tileWidth <= 0 || tileHeight <= 0 || thumbnailCount <= 0) return null
        val safePos = positionMs.coerceAtLeast(0L)
        val thumbIdx = ((safePos / intervalMs.toLong()).toInt()).coerceIn(0, thumbnailCount - 1)
        val perTile = tileWidth * tileHeight
        if (perTile <= 0) return null
        val tileIndex = thumbIdx / perTile
        val inTile = thumbIdx % perTile
        val row = inTile / tileWidth
        val col = inTile % tileWidth
        return TrickplayFrame(
            tileIndex = tileIndex,
            row = row,
            col = col,
            tileUrl = tileUrlBuilder(tileIndex),
        )
    }
}

data class RemoteSubtitleResult(
    val id: String,
    val name: String,
    val format: String,
    val language: String,
    val downloadCount: Int?,
    val communityRating: Double?,
    val isHashMatch: Boolean,
    val isHearingImpaired: Boolean,
    val providerName: String,
)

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
    val logoUrl: String? = null,
    val mediaSourceId: String,
    val container: String?,
    val videoCodec: String?,
    val audioCodec: String?,
    val width: Int?,
    val height: Int?,
    val genres: List<String>,
    val streams: List<MediaStreamInfo>,
    val mediaSources: List<MediaSourceInfo> = emptyList(),
    val chapters: List<MediaChapter> = emptyList(),
    val trickplay: TrickplayInfo? = null,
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

    fun withMediaSource(sourceId: String?): MediaItem {
        if (sourceId.isNullOrBlank() || mediaSources.isEmpty()) return this
        val target = mediaSources.firstOrNull { it.id.equals(sourceId, ignoreCase = true) } ?: return this
        return copy(
            mediaSourceId = target.id,
            container = target.container,
            videoCodec = target.videoCodec,
            audioCodec = target.audioCodec,
            width = target.width,
            height = target.height,
            runtimeTicks = target.runtimeTicks ?: runtimeTicks,
            streams = target.streams,
        )
    }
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
