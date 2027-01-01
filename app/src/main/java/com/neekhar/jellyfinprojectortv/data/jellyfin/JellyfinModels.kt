package com.neekhar.jellyfinprojectortv.data.jellyfin

import androidx.compose.runtime.Immutable
import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale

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
    @SerialName("ChannelLayout") val channelLayout: String? = null,
    @SerialName("VideoRange") val videoRange: String? = null,
    @SerialName("VideoRangeType") val videoRangeType: String? = null,
    @SerialName("Profile") val profile: String? = null,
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
data class JfPlaybackInfoResponse(
    @SerialName("MediaSources") val mediaSources: List<JfMediaSourceDto> = emptyList(),
    @SerialName("PlaySessionId") val playSessionId: String? = null,
)

@Serializable
data class JfPersonDto(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String = "",
    @SerialName("Role") val role: String? = null,
    @SerialName("Type") val type: String = "",
    @SerialName("PrimaryImageTag") val primaryImageTag: String? = null,
)

@Serializable
data class JfStudioDto(
    @SerialName("Id") val id: String? = null,
    @SerialName("Name") val name: String = "",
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
data class JfRemoteTrailerDto(
    @SerialName("Url") val url: String? = null,
    @SerialName("Name") val name: String? = null,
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
    @SerialName("CriticRating") val criticRating: Double? = null,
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
    @SerialName("Taglines") val taglines: List<String> = emptyList(),
    @SerialName("People") val people: List<JfPersonDto> = emptyList(),
    @SerialName("Studios") val studios: List<JfStudioDto> = emptyList(),
    @SerialName("ChildCount") val childCount: Int? = null,
    @SerialName("RecursiveItemCount") val recursiveItemCount: Int? = null,
    @SerialName("DateCreated") val dateCreated: String? = null,
    @SerialName("Path") val path: String? = null,
    @SerialName("UserData") val userData: JfUserDataDto? = null,
    @SerialName("MediaSources") val mediaSources: List<JfMediaSourceDto> = emptyList(),
    @SerialName("MediaStreams") val mediaStreams: List<JfMediaStreamDto> = emptyList(),
    @SerialName("Chapters") val chapters: List<JfChapterDto> = emptyList(),
    @SerialName("Trickplay") val trickplay: Map<String, Map<String, JfTrickplayResolutionDto>> = emptyMap(),
    @SerialName("RemoteTrailers") val remoteTrailers: List<JfRemoteTrailerDto> = emptyList(),
)

@Serializable
data class JfRecommendationDto(
    @SerialName("Items") val items: List<JfBaseItemDto> = emptyList(),
    @SerialName("RecommendationType") val recommendationType: String? = null,
    @SerialName("BaselineItemName") val baselineItemName: String? = null,
    @SerialName("CategoryId") val categoryId: String? = null,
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
data class JfUserDataUpdateRequest(
    @SerialName("Played") val played: Boolean,
    @SerialName("PlaybackPositionTicks") val playbackPositionTicks: Long,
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
        "SetPlaybackRate",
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

@Immutable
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
    val channelLayout: String? = null,
    val videoRange: String? = null,
    val videoRangeType: String? = null,
    val profile: String? = null,
) {
    val label: String
        get() = displayTitle.ifBlank {
            val lang = Formatters.displayLanguageName(language)
            val codecTag = codec.uppercase(Locale.US).takeIf { it.isNotBlank() }
            listOfNotNull(
                lang.takeIf { it.isNotBlank() },
                codecTag,
                if (isForced) "Forced" else null,
            ).joinToString(" · ").ifBlank { "Track $index" }
        }
}

@Immutable
data class PersonCredit(
    val id: String,
    val name: String,
    val role: String?,
    val type: String,
    val imageUrl: String?,
) {
    val isActor: Boolean get() = type.equals("Actor", ignoreCase = true)
    val isDirector: Boolean get() = type.equals("Director", ignoreCase = true)
    val isWriter: Boolean get() = type.equals("Writer", ignoreCase = true)

    val displaySubtitle: String?
        get() = role?.trim()?.takeIf { it.isNotEmpty() }
            ?: type.trim().takeIf { it.isNotEmpty() && !isActor }

    val initials: String
        get() = name.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .take(2)
            .mapNotNull { it.firstOrNull()?.uppercaseChar() }
            .joinToString("")
            .ifEmpty { "?" }
}

@Immutable
data class MediaTechBadges(
    val resolution: String? = null,
    val hdr: String? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val audioChannels: String? = null,
    val fileSize: String? = null,
) {
    fun toDisplayList(): List<String> = listOfNotNull(
        resolution,
        hdr,
        videoCodec,
        audioCodec,
        audioChannels,
        fileSize,
    )
}

fun extractMediaTechBadges(item: MediaItem): MediaTechBadges {
    val videoStream = item.streams.firstOrNull { it.type.equals("Video", ignoreCase = true) }
    val audioStream = item.streams.firstOrNull {
        it.type.equals("Audio", ignoreCase = true) && it.isDefault
    } ?: item.streams.firstOrNull { it.type.equals("Audio", ignoreCase = true) }

    val resolution = Formatters.formatResolution(
        width = videoStream?.width ?: item.width,
        height = videoStream?.height ?: item.height,
    ).takeIf { it.isNotEmpty() }

    val hdr = detectHdrBadge(videoStream)
    val videoCodec = normalizeVideoCodecBadge(videoStream?.codec ?: item.videoCodec)
    val audioCodec = normalizeAudioCodecBadge(
        codec = audioStream?.codec ?: item.audioCodec,
        profile = audioStream?.profile,
        displayTitle = audioStream?.displayTitle,
    )
    val audioChannels = normalizeAudioChannelsBadge(
        channelLayout = audioStream?.channelLayout,
        channels = audioStream?.channels,
    )
    val activeSource = item.mediaSources.firstOrNull {
        it.id.equals(item.mediaSourceId, ignoreCase = true)
    } ?: item.mediaSources.firstOrNull()
    val fileSize = Formatters.formatFileSize(item.sizeBytes ?: activeSource?.sizeBytes)
        .takeIf { it.isNotEmpty() }

    return MediaTechBadges(
        resolution = resolution,
        hdr = hdr,
        videoCodec = videoCodec,
        audioCodec = audioCodec,
        audioChannels = audioChannels,
        fileSize = fileSize,
    )
}

private fun detectHdrBadge(videoStream: MediaStreamInfo?): String? {
    if (videoStream == null) return null
    val rangeType = videoStream.videoRangeType?.trim()?.lowercase(Locale.US).orEmpty()
    val range = videoStream.videoRange?.trim()?.lowercase(Locale.US).orEmpty()
    val title = videoStream.displayTitle.trim().lowercase(Locale.US)

    return when {
        rangeType.contains("dovi") || rangeType.contains("dolby") -> "DV"
        rangeType.contains("hdr10plus") || rangeType.contains("hdr10+") -> "HDR10+"
        rangeType.contains("hdr10") -> "HDR10"
        rangeType.contains("hlg") -> "HLG"
        rangeType.contains("hdr") -> "HDR"
        range.contains("dovi") || range.contains("dolby") -> "DV"
        range.contains("hdr") -> "HDR"
        title.contains("dolby vision") || title.contains("dovi") -> "DV"
        title.contains("hdr10+") -> "HDR10+"
        title.contains("hdr10") -> "HDR10"
        title.contains("hdr") -> "HDR"
        else -> null
    }
}

private fun normalizeVideoCodecBadge(raw: String?): String? {
    val clean = raw?.trim()?.lowercase(Locale.US).orEmpty()
    if (clean.isEmpty()) return null
    return when (clean) {
        "hevc", "h265", "h.265", "x265" -> "HEVC"
        "h264", "avc", "h.264", "x264" -> "H.264"
        "av1", "av01" -> "AV1"
        "vp9" -> "VP9"
        "mpeg4", "mp4v" -> "MPEG-4"
        "vc1", "vc-1" -> "VC-1"
        else -> clean.uppercase(Locale.US)
    }
}

private fun normalizeAudioCodecBadge(
    codec: String?,
    profile: String?,
    displayTitle: String?,
): String? {
    val clean = codec?.trim()?.lowercase(Locale.US).orEmpty()
    val meta = listOfNotNull(profile, displayTitle).joinToString(" ").lowercase(Locale.US)
    val isAtmos = meta.contains("atmos")
    if (clean.isEmpty()) return if (isAtmos) "Atmos" else null
    return when (clean) {
        "truehd" -> if (isAtmos) "TrueHD Atmos" else "TrueHD"
        "eac3", "ec3", "e-ac-3" -> if (isAtmos) "EAC3 Atmos" else "EAC3"
        "ac3", "ac-3" -> "AC3"
        "dts" -> when {
            meta.contains("dts:x") || meta.contains("dtsx") -> "DTS:X"
            meta.contains("hd ma") || meta.contains("dts-hd") || meta.contains("ma") -> "DTS-HD"
            else -> "DTS"
        }
        "aac" -> "AAC"
        "flac" -> "FLAC"
        "opus" -> "OPUS"
        "pcm", "lpcm", "pcm_s16le", "pcm_s24le" -> "PCM"
        "mp3" -> "MP3"
        else -> clean.uppercase(Locale.US)
    }
}

private fun normalizeAudioChannelsBadge(
    channelLayout: String?,
    channels: Int?,
): String? {
    val layout = channelLayout?.trim()?.lowercase(Locale.US).orEmpty()
    if (layout.isNotEmpty()) {
        return when {
            layout.contains("7.1") -> "7.1"
            layout.contains("5.1") -> "5.1"
            layout.contains("6.1") -> "6.1"
            layout.contains("2.0") || layout == "stereo" -> "2.0"
            layout.contains("1.0") || layout == "mono" -> "1.0"
            layout.matches(Regex("\\d+\\.\\d+")) -> layout
            else -> channels?.let(::channelsIntToLabel)
        }
    }
    return channels?.let(::channelsIntToLabel)
}

private fun channelsIntToLabel(channels: Int): String? = when (channels) {
    8 -> "7.1"
    7 -> "6.1"
    6 -> "5.1"
    2 -> "2.0"
    1 -> "1.0"
    else -> if (channels > 0) "${channels}ch" else null
}

@Immutable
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

@Immutable
data class MediaSegment(
    val type: MediaSegmentType,
    val startMs: Long,
    val endMs: Long,
)

@Immutable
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

@Immutable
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
    val thumbnailsPerTile: Int
        get() = if (tileWidth > 0 && tileHeight > 0) tileWidth * tileHeight else 0

    val tileCount: Int
        get() = if (thumbnailsPerTile <= 0 || thumbnailCount <= 0) {
            0
        } else {
            (thumbnailCount + thumbnailsPerTile - 1) / thumbnailsPerTile
        }

    fun tileUrl(tileIndex: Int): String? =
        if (tileIndex in 0 until tileCount) tileUrlBuilder(tileIndex) else null

    fun tileIndexForPosition(positionMs: Long): Int? =
        frameForPosition(positionMs)?.tileIndex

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
    val releaseMatchScore: Int = 0,
)

enum class QualityPreset(
    val id: String,
    val label: String,
    val shortLabel: String,
    val maxBitrate: Long?,
    val maxWidth: Int?,
    val audioBitrate: Long?,
) {
    ORIGINAL("original", "Original · Direct Play", "Direct Play", null, null, null),
    HLS_1080P_HIGH("1080p_high", "1080p High · 15 Mbps", "1080p · 15M", 15_000_000L, 1920, 320_000L),
    HLS_1080P("1080p", "1080p · 8 Mbps", "1080p · 8M", 8_000_000L, 1920, 256_000L),
    HLS_720P("720p", "720p · 4 Mbps", "720p · 4M", 4_000_000L, 1280, 192_000L),
    HLS_480P("480p", "480p · 1.5 Mbps", "480p · 1.5M", 1_500_000L, 854, 128_000L),
    ;

    val isDirectPlay: Boolean get() = this == ORIGINAL
}

data class ReleaseTokens(
    val resolution: String? = null,
    val source: String? = null,
    val releaseGroup: String? = null,
)

object SubtitleReleaseMatcher {
    private val MEDIA_EXT_REGEX = Regex("""\.(mkv|mp4|m4v|avi|mov|ts|m2ts|webm|srt|ass|ssa|vtt|sub|idx)$""", RegexOption.IGNORE_CASE)
    private val TRAILING_SUB_TAG_REGEX = Regex(
        """(?:[.\s_-]+(?:en|eng|english|hi|sdh|cc|forced|default|offset|srt|vtt|ass)|\s*[\[(](?:en|eng|hi|sdh|cc|forced)[\])])+$""",
        RegexOption.IGNORE_CASE,
    )
    private val RES_2160_REGEX = Regex("""\b(2160p|4k|uhd)\b""", RegexOption.IGNORE_CASE)
    private val RES_1080_REGEX = Regex("""\b(1080p|1080i)\b""", RegexOption.IGNORE_CASE)
    private val RES_720_REGEX = Regex("""\b720p\b""", RegexOption.IGNORE_CASE)
    private val RES_480_REGEX = Regex("""\b(480p|576p)\b""", RegexOption.IGNORE_CASE)
    private val SRC_REMUX_REGEX = Regex("""\bremux\b""", RegexOption.IGNORE_CASE)
    private val SRC_BLURAY_REGEX = Regex("""\b(blu[\s.-]?ray|bdrip|brrip)\b""", RegexOption.IGNORE_CASE)
    private val SRC_WEBDL_REGEX = Regex("""\bweb[\s.-]?dl\b""", RegexOption.IGNORE_CASE)
    private val SRC_WEBRIP_REGEX = Regex("""\bweb[\s.-]?rip\b""", RegexOption.IGNORE_CASE)
    private val SRC_WEB_REGEX = Regex("""\bweb\b""", RegexOption.IGNORE_CASE)
    private val SRC_HDTV_REGEX = Regex("""\bhdtv\b""", RegexOption.IGNORE_CASE)
    private val SRC_DVD_REGEX = Regex("""\b(dvdrip|dvd)\b""", RegexOption.IGNORE_CASE)
    private val RELEASE_GROUP_REGEX = Regex("""-([A-Za-z0-9]{2,20})(?:\[[^\]]*\])?$""")
    private val BRACKET_GROUP_REGEX = Regex("""\[([A-Za-z0-9._-]{2,20})\]$""")
    private val HI_TAG_REGEX = Regex("""\b(sdh|hi|cc|hearing[\s._-]*impaired|closed[\s._-]*captions?)\b""", RegexOption.IGNORE_CASE)
    private val NON_GROUP_TOKENS: Set<String> = setOf(
        "dl", "rip", "ray", "hd", "ma", "hra", "264", "265", "x264", "x265", "h264", "h265",
        "hevc", "avc", "av1", "10bit", "8bit", "hdr", "hdr10", "dv", "atmos", "ddp", "ddp5",
        "aac", "ac3", "eac3", "dts", "truehd", "flac", "opus", "web", "remux", "bluray",
        "1080p", "2160p", "720p", "480p", "proper", "repack", "extended", "unrated",
        "directors", "cut", "sdh", "forced", "eng", "en", "hi", "cc",
    )

    private fun stripReleaseStem(rawName: String?): String {
        val trimmed = rawName?.trim()?.substringAfterLast('/')?.substringAfterLast('\\').orEmpty()
        if (trimmed.isEmpty()) return ""
        val noExt = MEDIA_EXT_REGEX.replace(trimmed, "")
        return TRAILING_SUB_TAG_REGEX.replace(noExt, "").trim()
    }

    fun parseReleaseTokens(rawName: String?): ReleaseTokens {
        val stem = stripReleaseStem(rawName)
        if (stem.isEmpty()) return ReleaseTokens()

        val resolution = when {
            RES_2160_REGEX.containsMatchIn(stem) -> "2160p"
            RES_1080_REGEX.containsMatchIn(stem) -> "1080p"
            RES_720_REGEX.containsMatchIn(stem) -> "720p"
            RES_480_REGEX.containsMatchIn(stem) -> "480p"
            else -> null
        }

        val source = when {
            SRC_REMUX_REGEX.containsMatchIn(stem) -> "remux"
            SRC_BLURAY_REGEX.containsMatchIn(stem) -> "bluray"
            SRC_WEBDL_REGEX.containsMatchIn(stem) -> "web-dl"
            SRC_WEBRIP_REGEX.containsMatchIn(stem) -> "webrip"
            SRC_WEB_REGEX.containsMatchIn(stem) -> "web"
            SRC_HDTV_REGEX.containsMatchIn(stem) -> "hdtv"
            SRC_DVD_REGEX.containsMatchIn(stem) -> "dvd"
            else -> null
        }

        val groupCandidate = RELEASE_GROUP_REGEX.find(stem)?.groupValues?.getOrNull(1)
            ?: BRACKET_GROUP_REGEX.find(stem)?.groupValues?.getOrNull(1)?.substringBefore('.')
        val normalizedGroup = groupCandidate
            ?.trim()
            ?.lowercase(Locale.US)
            ?.takeIf { it.length >= 2 && it !in NON_GROUP_TOKENS && !it.all(Char::isDigit) }

        return ReleaseTokens(
            resolution = resolution,
            source = source,
            releaseGroup = normalizedGroup,
        )
    }

    fun isSubtitleHearingImpaired(sub: RemoteSubtitleResult): Boolean {
        if (sub.isHearingImpaired) return true
        return HI_TAG_REGEX.containsMatchIn(sub.name)
    }

    fun isLabelHearingImpaired(label: String?): Boolean {
        if (label.isNullOrBlank()) return false
        return HI_TAG_REGEX.containsMatchIn(label)
    }

    fun computeReleaseMatchScore(
        sub: RemoteSubtitleResult,
        playingFileName: String?,
    ): Int {
        val playingStem = stripReleaseStem(playingFileName)
        val playingTokens = parseReleaseTokens(playingFileName)
        return computeReleaseMatchScoreInternal(sub, playingStem, playingTokens)
    }

    private fun computeReleaseMatchScoreInternal(
        sub: RemoteSubtitleResult,
        playingStem: String,
        playingTokens: ReleaseTokens,
    ): Int {
        var score = 0
        if (sub.isHashMatch) score += 6

        val subStem = stripReleaseStem(sub.name)
        if (playingStem.isNotEmpty() && subStem.isNotEmpty() && playingStem.equals(subStem, ignoreCase = true)) {
            score += 8
        }

        val subTokens = parseReleaseTokens(sub.name)
        val targetGroup = playingTokens.releaseGroup
        if (targetGroup != null) {
            val exactGroupMatch = subTokens.releaseGroup == targetGroup
            val tokenGroupMatch = !exactGroupMatch && Regex(
                """(?<![A-Za-z0-9])${Regex.escape(targetGroup)}(?![A-Za-z0-9])""",
                RegexOption.IGNORE_CASE,
            ).containsMatchIn(subStem)
            if (exactGroupMatch || tokenGroupMatch) {
                score += 4
            }
        }

        val targetSource = playingTokens.source
        val subSource = subTokens.source
        if (targetSource != null && subSource != null) {
            if (targetSource == subSource) {
                score += 2
            } else {
                val webSources = setOf("web-dl", "webrip", "web")
                val discSources = setOf("remux", "bluray")
                if ((targetSource in webSources && subSource in webSources) ||
                    (targetSource in discSources && subSource in discSources)
                ) {
                    score += 1
                }
            }
        }

        if (playingTokens.resolution != null && subTokens.resolution == playingTokens.resolution) {
            score += 1
        }

        return score
    }

    /**
     * Ranks remote subtitle search results so index 0 is the best match for the playing file.
     * Priority:
     * 1. Release / file match (hash, exact stem, release group, source, resolution)
     * 2. Hearing-impaired preference matching active track (when provided)
     * 3. Community rating (descending)
     * 4. Download count (descending)
     */
    fun rankRemoteSubtitles(
        results: List<RemoteSubtitleResult>,
        playingFileName: String?,
        preferHearingImpaired: Boolean? = null,
    ): List<RemoteSubtitleResult> {
        if (results.isEmpty()) return results
        val playingStem = stripReleaseStem(playingFileName)
        val playingTokens = parseReleaseTokens(playingFileName)

        val scored = results.map { sub ->
            sub.copy(releaseMatchScore = computeReleaseMatchScoreInternal(sub, playingStem, playingTokens))
        }
        if (scored.size <= 1) return scored

        return scored.sortedWith(
            compareByDescending<RemoteSubtitleResult> { it.releaseMatchScore }
                .thenByDescending { sub ->
                    if (preferHearingImpaired == null) {
                        0
                    } else if (isSubtitleHearingImpaired(sub) == preferHearingImpaired) {
                        1
                    } else {
                        0
                    }
                }
                .thenByDescending { it.communityRating ?: 0.0 }
                .thenByDescending { it.downloadCount ?: 0 }
                .thenBy { it.name.lowercase(Locale.US) }
                .thenBy { it.id },
        )
    }
}

@Immutable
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
    val criticRating: Double? = null,
    val taglines: List<String> = emptyList(),
    val people: List<PersonCredit> = emptyList(),
    val studios: List<String> = emptyList(),
    val childCount: Int? = null,
    val recursiveItemCount: Int? = null,
    val sizeBytes: Long? = null,
    val remoteTrailerUrls: List<String> = emptyList(),
    val filePath: String? = null,
) {
    val isMovie: Boolean get() = type.equals("Movie", ignoreCase = true)
    val isSeries: Boolean get() = type.equals("Series", ignoreCase = true)
    val isEpisode: Boolean get() = type.equals("Episode", ignoreCase = true)
    val isPlayable: Boolean get() = isMovie || isEpisode || type.equals("Video", ignoreCase = true)

    val tagline: String?
        get() = taglines.firstOrNull { it.isNotBlank() }?.trim()

    val directors: List<PersonCredit>
        get() = people.filter { it.isDirector }

    val writers: List<PersonCredit>
        get() = people.filter { it.isWriter }

    val actors: List<PersonCredit>
        get() = people.filter { it.isActor }

    /**
     * Ordered cast & crew rail: billed actors first, followed by directors/writers/other crew
     * deduplicated by person ID (or normalized name).
     */
    val castAndCrew: List<PersonCredit>
        get() {
            if (people.isEmpty()) return emptyList()
            val seen = LinkedHashSet<String>()
            val ordered = ArrayList<PersonCredit>(people.size)
            val prioritized = buildList {
                addAll(people.filter { it.isActor })
                addAll(people.filter { it.isDirector })
                addAll(people.filter { it.isWriter })
                addAll(people.filter { !it.isActor && !it.isDirector && !it.isWriter })
            }
            for (person in prioritized) {
                val key = person.id.trim().ifEmpty { person.name.trim().lowercase(Locale.US) }
                if (key.isNotEmpty() && seen.add(key)) {
                    ordered.add(person)
                }
            }
            return ordered
        }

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
            sizeBytes = target.sizeBytes ?: sizeBytes,
            streams = target.streams,
        )
    }

    fun withRefreshedMediaSources(
        freshSources: List<MediaSourceInfo>,
        preferredSourceId: String? = mediaSourceId,
    ): MediaItem {
        if (freshSources.isEmpty()) return this
        val target = preferredSourceId?.takeIf { it.isNotBlank() }?.let { wanted ->
            freshSources.firstOrNull { it.id.equals(wanted, ignoreCase = true) }
        } ?: freshSources.first()
        return copy(
            mediaSourceId = target.id,
            container = target.container ?: container,
            videoCodec = target.videoCodec ?: videoCodec,
            audioCodec = target.audioCodec ?: audioCodec,
            width = target.width ?: width,
            height = target.height ?: height,
            runtimeTicks = target.runtimeTicks ?: runtimeTicks,
            sizeBytes = target.sizeBytes ?: sizeBytes,
            streams = target.streams,
            mediaSources = freshSources,
        )
    }
}

@Immutable
data class LibraryView(
    val id: String,
    val name: String,
    val collectionType: String,
    val thumbUrl: String?,
    val itemCount: Int? = null,
)

enum class PlaybackStateSyncPhase {
    OPTIMISTIC,
    COMMITTED,
}

@Immutable
data class PlaybackStateSyncEvent(
    val itemId: String,
    val seriesId: String? = null,
    val played: Boolean,
    val playbackPositionTicks: Long,
    val phase: PlaybackStateSyncPhase,
    val updatedAtMonoMs: Long = System.nanoTime() / 1_000_000L,
)

@Immutable
data class HomeFeed(
    val continueWatching: List<MediaItem> = emptyList(),
    val nextUp: List<MediaItem> = emptyList(),
    val recentlyAdded: List<MediaItem> = emptyList(),
    val libraries: List<LibraryView> = emptyList(),
    /** Jellyfin `/Users/{uid}/Suggestions` ("Suggested For You"). */
    val suggested: List<MediaItem> = emptyList(),
    /** Jellyfin `/Movies/Recommendations` categories ("Because You Watched X", "Starring Y"). */
    val recommendations: List<HomeRecommendationRow> = emptyList(),
    /** Curated library "Top Rated" discovery row, used when Jellyfin has no personal recommendations yet. */
    val topRated: List<MediaItem> = emptyList(),
) {
    /** Every media item shown on Home, in rail order (used for trailer lookups & playback-state patches). */
    val allMediaItems: List<MediaItem>
        get() = continueWatching + nextUp + recentlyAdded + suggested +
            recommendations.flatMap { it.items } + topRated
}

@Immutable
data class HomeRecommendationRow(
    val id: String,
    val title: String,
    val items: List<MediaItem>,
)

enum class LibrarySort(val label: String, val sortBy: String, val sortOrder: String) {
    RECENT("Recently Added", "DateCreated,SortName", "Descending"),
    TITLE("Name A–Z", "SortName", "Ascending"),
    YEAR("Release Year", "ProductionYear,SortName", "Descending"),
    RATING("Rating", "CommunityRating,SortName", "Descending"),
}
