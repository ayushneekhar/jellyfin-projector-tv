package com.neekhar.jellyfinprojectortv.data.trailer

import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfResult
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class TrailerSource {
    LOCAL_JELLYFIN,
    REMOTE_DIRECT,
    YOUTUBE_INNERTUBE,
    MEDIA_PREVIEW_CLIP,
}

data class ResolvedTrailerStream(
    val url: String,
    val source: TrailerSource,
    val isHls: Boolean = false,
    val userAgent: String? = null,
    val videoId: String? = null,
    val audioUrl: String? = null,
    val startPositionMs: Long = 0L,
    val maxDurationMs: Long? = null,
    /** Jellyfin item the stream belongs to (preview clips only). */
    val itemId: String? = null,
    /** Set for server-side HLS transcodes so the encoding can be stopped when the preview ends. */
    val playSessionId: String? = null,
    /** How many times this YouTube preview was re-resolved with fresh URLs after a mid-play 403. */
    val refreshAttempt: Int = 0,
) {
    val isClipFallback: Boolean get() = source == TrailerSource.MEDIA_PREVIEW_CLIP
    val isServerTranscode: Boolean get() = !playSessionId.isNullOrBlank()

    /** Log-safe description (never includes tokens or signed URLs). */
    fun describe(): String = buildString {
        append(source.name)
        if (!videoId.isNullOrBlank()) append(" yt=").append(videoId)
        if (!itemId.isNullOrBlank()) append(" item=").append(itemId)
        append(if (isHls) " hls" else " progressive")
        if (isServerTranscode) append(" transcode")
        if (!audioUrl.isNullOrBlank()) append(" +audio")
        if (startPositionMs > 0L) append(" start=").append(startPositionMs).append("ms")
        maxDurationMs?.let { append(" max=").append(it).append("ms") }
    }
}

/** How a Jellyfin preview clip is delivered to the projector. */
enum class PreviewClipDelivery {
    /** Static direct stream (`/Videos/{id}/stream?Static=true`): zero server CPU. */
    DIRECT,
    /** Server HLS transcode to H.264/AAC 720p: works for any source codec. */
    HLS_TRANSCODE,
}

sealed interface TrailerCandidate {
    data class Direct(val url: String, val isLocal: Boolean) : TrailerCandidate
    data class YouTube(val videoId: String, val originalUrl: String) : TrailerCandidate
}

internal const val MEDIA_PREVIEW_CLIP_DURATION_MS = 25_000L
/** YouTube streams without a PO token are only served for the first few MB, so previews stay short. */
internal const val YOUTUBE_PREVIEW_MAX_DURATION_MS = 40_000L
/** Fresh InnerTube URLs get a new byte budget; allow a few resumes within one preview. */
internal const val YOUTUBE_MAX_REFRESH_ATTEMPTS = 3
private const val YOUTUBE_MIN_REMAINING_MS = 4_000L
private const val MEDIA_PREVIEW_MIN_RUNTIME_MS = 180_000L // 3 min
private const val MEDIA_PREVIEW_MIN_START_MS = 90_000L // 1m 30s (skips studio logos)
private const val MEDIA_PREVIEW_MAX_START_MS = 1_800_000L // 30m cap
private const val MEDIA_PREVIEW_START_PERCENT = 20L
private const val PREVIEW_HLS_MAX_BITRATE = 4_000_000L
private const val PREVIEW_HLS_MAX_WIDTH = 1280
private const val PREVIEW_HLS_AUDIO_BITRATE = 128_000L

/**
 * Video codecs the Lumio Arc 7 (MStar/MediaTek m7332, `OMX.MS.*` hardware decoders) plays
 * directly. Audio is not checked: the preview player enables the FFmpeg extension renderer,
 * which decodes AC3/EAC3/DTS/TrueHD that the device has no hardware decoder for.
 */
private val DIRECT_PREVIEW_VIDEO_CODECS = setOf(
    "h264", "avc", "avc1", "hevc", "h265", "hev1", "hvc1", "vp9", "av1", "mpeg2video", "mpeg4",
)
private val DIRECT_PREVIEW_CONTAINERS = setOf(
    "mkv", "matroska", "webm", "mp4", "m4v", "mov", "ts", "mpegts", "m2ts", "avi",
)

private val YOUTUBE_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
private val DIRECT_MEDIA_EXTENSIONS = setOf(".mp4", ".m3u8", ".mkv", ".webm", ".mov", ".ts")

/**
 * Computes a clean preview-clip start offset (~20% into a movie or episode, clamped to
 * 1m30s..30m00s so studio logos & opening credits are skipped cleanly).
 */
fun computePreviewClipStartMs(runtimeTicks: Long?): Long {
    val runtimeMs = Formatters.ticksToMs(runtimeTicks)
    if (runtimeMs < MEDIA_PREVIEW_MIN_RUNTIME_MS) return 0L
    val pctStart = (runtimeMs * MEDIA_PREVIEW_START_PERCENT) / 100L
    val maxSafeStart = (runtimeMs - MEDIA_PREVIEW_CLIP_DURATION_MS - 15_000L).coerceAtLeast(0L)
    return pctStart
        .coerceIn(MEDIA_PREVIEW_MIN_START_MS, MEDIA_PREVIEW_MAX_START_MS)
        .coerceAtMost(maxSafeStart)
}

internal data class YouTubeResumePlan(val startPositionMs: Long, val remainingMs: Long)

/**
 * Plans resuming a YouTube preview with fresh URLs after a mid-play 403: null once the refresh
 * attempts are spent or too little of the [YOUTUBE_PREVIEW_MAX_DURATION_MS] window remains.
 * [resumeAtMs] is the playback position inside the trailer; [YOUTUBE_PREVIEW_MAX_DURATION_MS]
 * caps the total preview length measured from the trailer start.
 */
internal fun planYouTubeResume(refreshAttempt: Int, resumeAtMs: Long): YouTubeResumePlan? {
    if (refreshAttempt >= YOUTUBE_MAX_REFRESH_ATTEMPTS) return null
    val start = resumeAtMs.coerceAtLeast(0L)
    val remaining = YOUTUBE_PREVIEW_MAX_DURATION_MS - start
    if (remaining < YOUTUBE_MIN_REMAINING_MS) return null
    return YouTubeResumePlan(startPositionMs = start, remainingMs = remaining)
}

/**
 * Chooses direct static streaming when the source video codec & container play natively on the
 * projector, otherwise a server HLS transcode. Unknown codecs try direct first (the player
 * falls back to HLS automatically on a decoder error).
 */
fun choosePreviewClipDelivery(videoCodec: String?, container: String?): PreviewClipDelivery {
    val codec = videoCodec?.trim()?.lowercase(Locale.US).orEmpty()
    if (codec.isNotEmpty() && codec !in DIRECT_PREVIEW_VIDEO_CODECS) return PreviewClipDelivery.HLS_TRANSCODE
    val containers = container?.lowercase(Locale.US)
        ?.split(',')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        .orEmpty()
    if (containers.isNotEmpty() && containers.none { it in DIRECT_PREVIEW_CONTAINERS }) {
        return PreviewClipDelivery.HLS_TRANSCODE
    }
    return PreviewClipDelivery.DIRECT
}

/**
 * Extracts a canonical 11-character YouTube video ID from standard watch, short, embed,
 * mobile, and nocookie URLs. Returns null if the URL is not a valid YouTube video URL.
 */
fun extractYouTubeVideoId(rawUrl: String?): String? {
    val trimmed = rawUrl?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    if (YOUTUBE_ID_REGEX.matches(trimmed)) return trimmed

    val normalized = if (trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    ) {
        trimmed
    } else {
        "https://$trimmed"
    }

    val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
    val host = uri.host?.lowercase(Locale.US)?.removePrefix("www.")?.removePrefix("m.") ?: return null
    val pathSegments = uri.path.orEmpty().split('/').filter { it.isNotBlank() }

    val candidate: String? = when (host) {
        "youtu.be" -> pathSegments.firstOrNull()
        "youtube.com", "music.youtube.com", "youtube-nocookie.com" -> {
            val first = pathSegments.firstOrNull()?.lowercase(Locale.US)
            when (first) {
                "watch" -> parseQueryParam(uri.rawQuery, "v")
                "embed", "shorts", "live", "v" -> pathSegments.getOrNull(1)
                else -> parseQueryParam(uri.rawQuery, "v")
            }
        }
        else -> null
    }

    val cleanId = candidate?.substringBefore('?')?.substringBefore('&')?.substringBefore('#')?.trim()
    return cleanId?.takeIf { YOUTUBE_ID_REGEX.matches(it) }
}

private fun parseQueryParam(rawQuery: String?, key: String): String? {
    if (rawQuery.isNullOrBlank()) return null
    for (part in rawQuery.split('&')) {
        val eq = part.indexOf('=')
        if (eq <= 0) continue
        val k = part.substring(0, eq)
        if (k.equals(key, ignoreCase = true)) {
            return part.substring(eq + 1)
        }
    }
    return null
}

fun isDirectVideoStreamUrl(rawUrl: String?): Boolean {
    val trimmed = rawUrl?.trim().orEmpty()
    if (!trimmed.startsWith("http://", ignoreCase = true) &&
        !trimmed.startsWith("https://", ignoreCase = true)
    ) {
        return false
    }
    val path = runCatching { URI(trimmed).path.orEmpty().lowercase(Locale.US) }.getOrDefault("")
    return DIRECT_MEDIA_EXTENSIONS.any { ext -> path.endsWith(ext) }
}

/**
 * Resolves the highest-priority trailer candidate for a media item:
 * 1. Jellyfin local trailer stream (zero external calls, instant LAN playback)
 * 2. Direct remote video URL (MP4 / HLS)
 * 3. YouTube remote trailer URL (resolved via InnerTube)
 */
fun chooseTrailerCandidate(
    localTrailerUrl: String?,
    remoteTrailerUrls: List<String>,
): TrailerCandidate? {
    val cleanLocal = localTrailerUrl?.trim()?.takeIf { it.isNotEmpty() }
    if (cleanLocal != null) {
        return TrailerCandidate.Direct(url = cleanLocal, isLocal = true)
    }

    var firstYouTube: TrailerCandidate.YouTube? = null
    for (raw in remoteTrailerUrls) {
        val clean = raw.trim()
        if (clean.isEmpty()) continue
        if (isDirectVideoStreamUrl(clean)) {
            return TrailerCandidate.Direct(url = clean, isLocal = false)
        }
        if (firstYouTube == null) {
            val ytId = extractYouTubeVideoId(clean)
            if (ytId != null) {
                firstYouTube = TrailerCandidate.YouTube(videoId = ytId, originalUrl = clean)
            }
        }
    }
    return firstYouTube
}

/**
 * Selects the best playable stream URL from a YouTube InnerTube `/youtubei/v1/player` JSON response.
 * Priority:
 * 1. HLS manifest (adaptive + audio/video muxed)
 * 2. Best progressive MP4 in `formats` (target 720p)
 * 3. Adaptive H.264 MP4 video (480p-720p, hardware-decoded on Mali-G52/A53) + M4A audio in `adaptiveFormats`
 */
fun selectBestInnerTubeStream(
    responseJson: String,
    userAgent: String?,
    videoId: String? = null,
    json: Json = DEFAULT_TRAILER_JSON,
): ResolvedTrailerStream? {
    val root = runCatching { json.parseToJsonElement(responseJson) }.getOrNull() as? JsonObject
        ?: return null

    val status = root["playabilityStatus"]
        ?.let { it as? JsonObject }
        ?.get("status")
        ?.let { it as? JsonPrimitive }
        ?.contentOrNull
    if (!status.equals("OK", ignoreCase = true)) return null

    val streamingData = root["streamingData"] as? JsonObject ?: return null

    val hlsUrl = (streamingData["hlsManifestUrl"] as? JsonPrimitive)
        ?.contentOrNull
        ?.trim()
        ?.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
    if (hlsUrl != null) {
        return ResolvedTrailerStream(
            url = hlsUrl,
            source = TrailerSource.YOUTUBE_INNERTUBE,
            isHls = true,
            userAgent = userAgent,
            videoId = videoId,
        )
    }

    data class ScoredFormat(
        val url: String,
        val isMp4: Boolean,
        val isAvc: Boolean,
        val isVideo: Boolean,
        val isAudio: Boolean,
        val height: Int,
        val bitrate: Int,
    )

    fun parseFormats(array: JsonArray?): List<ScoredFormat> {
        if (array == null) return emptyList()
        return array.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val url = (obj["url"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
                ?: return@mapNotNull null
            val mime = (obj["mimeType"] as? JsonPrimitive)?.contentOrNull.orEmpty().lowercase(Locale.US)
            val height = (obj["height"] as? JsonPrimitive)?.intOrNull ?: 0
            val bitrate = (obj["bitrate"] as? JsonPrimitive)?.intOrNull ?: 0
            ScoredFormat(
                url = url,
                isMp4 = mime.contains("mp4"),
                isAvc = mime.contains("avc1"),
                isVideo = mime.startsWith("video/") || height > 0,
                isAudio = mime.startsWith("audio/"),
                height = height,
                bitrate = bitrate,
            )
        }
    }

    // 1. Progressive muxed formats (when present)
    val progressive = parseFormats(streamingData["formats"] as? JsonArray)
    val bestProgressive = progressive.maxWithOrNull(
        compareBy<ScoredFormat>(
            { if (it.isMp4) 1 else 0 },
            {
                when {
                    it.height in 480..720 -> 3
                    it.height in 721..1080 -> 2
                    it.height in 240..479 -> 1
                    else -> 0
                }
            },
            { it.height },
            { it.bitrate },
        ),
    )
    if (bestProgressive != null) {
        return ResolvedTrailerStream(
            url = bestProgressive.url,
            source = TrailerSource.YOUTUBE_INNERTUBE,
            isHls = bestProgressive.url.contains(".m3u8", ignoreCase = true),
            userAgent = userAgent,
            videoId = videoId,
        )
    }

    // 2. Adaptive formats (modern YouTube IOS client returns direct HTTP 206 video/mp4 + audio/mp4)
    val adaptive = parseFormats(streamingData["adaptiveFormats"] as? JsonArray)
    val bestVideo = adaptive
        .filter { it.isVideo && !it.isAudio }
        .maxWithOrNull(
            compareBy<ScoredFormat>(
                // Strongly prefer H.264 MP4 for lightweight hardware decode on Cortex-A53 / Mali-G52
                { if (it.isMp4 && it.isAvc) 2 else if (it.isMp4) 1 else 0 },
                {
                    when {
                        it.height in 480..720 -> 3
                        it.height in 721..1080 -> 2
                        it.height in 240..479 -> 1
                        else -> 0
                    }
                },
                { it.height },
                { -it.bitrate }, // prefer lean bitrate within the target height tier
            ),
        ) ?: return null

    val bestAudio = adaptive
        .filter { it.isAudio }
        .maxWithOrNull(
            compareBy<ScoredFormat>(
                { if (it.isMp4) 1 else 0 },
                { if (it.bitrate in 64_000..192_000) 1 else 0 },
                { it.bitrate },
            ),
        )

    return ResolvedTrailerStream(
        url = bestVideo.url,
        audioUrl = bestAudio?.url,
        source = TrailerSource.YOUTUBE_INNERTUBE,
        isHls = bestVideo.url.contains(".m3u8", ignoreCase = true),
        userAgent = userAgent,
        videoId = videoId,
    )
}

/** Extracts `playabilityStatus.status` + `reason` from an InnerTube response for diagnostics. */
internal fun extractInnerTubePlayability(responseJson: String, json: Json = DEFAULT_TRAILER_JSON): String {
    val root = runCatching { json.parseToJsonElement(responseJson) }.getOrNull() as? JsonObject
        ?: return "unparseable"
    val ps = root["playabilityStatus"] as? JsonObject ?: return "missing"
    val status = (ps["status"] as? JsonPrimitive)?.contentOrNull ?: "?"
    val reason = (ps["reason"] as? JsonPrimitive)?.contentOrNull
    return if (reason.isNullOrBlank()) status else "$status: $reason"
}

internal val DEFAULT_TRAILER_JSON: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

/**
 * Resolves playable hero preview / trailer streams directly on the projector:
 * 1. Jellyfin `/Users/{uid}/Items/{id}/LocalTrailers` (LAN direct play)
 * 2. Jellyfin `RemoteTrailers` (direct video URL or YouTube InnerTube IOS -> ANDROID_VR)
 * 3. Jellyfin preview clip (~25s starting ~20% into the movie/episode): direct static stream,
 *    or a server HLS transcode when the source codec can't play natively.
 *
 * When ExoPlayer fails on a resolved stream, [resolveFallback] walks down this chain
 * (YouTube/remote/local -> direct clip -> HLS clip) and remembers the failure so the
 * next hover goes straight to a working source. Every step is logged under [TrailerLog.TAG].
 */
class TrailerResolver(
    private val jellyfinApi: JellyfinApiClient,
    baseOkHttpClient: OkHttpClient,
    private val positiveCacheTtlMs: Long = 30L * 60_000L,
    private val negativeCacheTtlMs: Long = 5L * 60_000L,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private data class CacheEntry(
        val stream: ResolvedTrailerStream?,
        val expiresAtMs: Long,
    )

    private val itemCache = ConcurrentHashMap<String, CacheEntry>()
    private val youtubeCache = ConcurrentHashMap<String, CacheEntry>()

    private val httpClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    fun clearCache() {
        itemCache.clear()
        youtubeCache.clear()
    }

    private fun cacheKeyFor(item: MediaItem): String? {
        val targetId = trailerTargetId(item) ?: return null
        return "${item.id.trim()}|$targetId"
    }

    private fun trailerTargetId(item: MediaItem): String? {
        val id = if (item.isEpisode && !item.seriesId.isNullOrBlank()) item.seriesId.trim() else item.id.trim()
        return id.takeIf { it.isNotEmpty() }
    }

    suspend fun resolveTrailer(
        item: MediaItem,
        knownItems: List<MediaItem> = emptyList(),
    ): ResolvedTrailerStream? {
        val targetId = trailerTargetId(item) ?: return null
        val cacheKey = cacheKeyFor(item) ?: return null
        val now = clockMs()
        itemCache[cacheKey]?.let { cached ->
            if (cached.expiresAtMs > now) {
                TrailerLog.d("resolve '${item.name}' (${item.id}): cached -> ${cached.stream?.describe() ?: "none"}")
                return cached.stream
            }
        }

        // 1. Prefer local Jellyfin trailers (zero external network calls)
        val localTrailerUrl = try {
            when (val res = jellyfinApi.getLocalTrailers(targetId)) {
                is JfResult.Ok -> res.data.firstOrNull()?.let { trailer ->
                    jellyfinApi.directPlayUrl(
                        itemId = trailer.id,
                        mediaSourceId = trailer.mediaSourceId.ifBlank { trailer.id },
                    )
                }
                is JfResult.Err -> {
                    TrailerLog.w("LocalTrailers failed for $targetId: HTTP ${res.statusCode} ${res.message}")
                    null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TrailerLog.w("LocalTrailers error for $targetId", e)
            null
        }

        // 2. Gather RemoteTrailers (for episodes, also inspect parent series)
        val remoteUrls = if (localTrailerUrl != null) {
            emptyList()
        } else {
            val own = item.remoteTrailerUrls
            if (own.isNotEmpty()) {
                own
            } else if (item.isEpisode && !item.seriesId.isNullOrBlank()) {
                val seriesKnown = knownItems.firstOrNull { it.id == targetId && it.remoteTrailerUrls.isNotEmpty() }
                seriesKnown?.remoteTrailerUrls ?: runCatching {
                    (jellyfinApi.getItem(targetId, useCache = true) as? JfResult.Ok)?.data?.remoteTrailerUrls.orEmpty()
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
        }

        val candidate = chooseTrailerCandidate(
            localTrailerUrl = localTrailerUrl,
            remoteTrailerUrls = remoteUrls,
        )
        TrailerLog.d(
            "resolve '${item.name}' (${item.id}): local=${localTrailerUrl != null} " +
                "remote=${remoteUrls.size} candidate=${candidate?.javaClass?.simpleName ?: "none"}",
        )

        val trailerResolved: ResolvedTrailerStream? = when (candidate) {
            null -> null
            is TrailerCandidate.Direct -> ResolvedTrailerStream(
                url = candidate.url,
                source = if (candidate.isLocal) TrailerSource.LOCAL_JELLYFIN else TrailerSource.REMOTE_DIRECT,
                isHls = candidate.url.contains(".m3u8", ignoreCase = true),
                userAgent = null,
            )
            is TrailerCandidate.YouTube -> resolveYouTubeVideo(candidate.videoId)
        }

        // 3. Guaranteed fallback: 25s preview clip starting ~20% into the real Jellyfin item
        val resolved = trailerResolved ?: resolveMediaPreviewClip(item, knownItems, forceHls = false)

        TrailerLog.d("resolve '${item.name}' (${item.id}) -> ${resolved?.describe() ?: "nothing playable"}")
        val ttl = if (resolved != null) positiveCacheTtlMs else negativeCacheTtlMs
        itemCache[cacheKey] = CacheEntry(stream = resolved, expiresAtMs = clockMs() + ttl)
        return resolved
    }

    /**
     * Called when ExoPlayer could not play [failed] for [item]. Records the failure (so future
     * hovers skip the broken source) and returns the next stream in the fallback chain, or null.
     */
    suspend fun resolveFallback(
        item: MediaItem,
        failed: ResolvedTrailerStream,
        knownItems: List<MediaItem> = emptyList(),
    ): ResolvedTrailerStream? {
        failed.videoId?.let { vid ->
            youtubeCache[vid] = CacheEntry(stream = null, expiresAtMs = clockMs() + negativeCacheTtlMs)
        }
        val next: ResolvedTrailerStream? = when {
            !failed.isClipFallback -> resolveMediaPreviewClip(item, knownItems, forceHls = false)
            !failed.isServerTranscode -> resolveMediaPreviewClip(item, knownItems, forceHls = true)
            else -> null
        }
        // Never hand back the exact stream that just failed.
        val safeNext = next?.takeUnless { it.url == failed.url }
        TrailerLog.w(
            "fallback '${item.name}' (${item.id}): ${failed.describe()} failed -> " +
                (safeNext?.describe() ?: "no further fallback"),
        )
        cacheKeyFor(item)?.let { key ->
            val ttl = if (safeNext != null) positiveCacheTtlMs else negativeCacheTtlMs
            itemCache[key] = CacheEntry(stream = safeNext, expiresAtMs = clockMs() + ttl)
        }
        return safeNext
    }

    /**
     * YouTube streams fetched without a PO token are cut off with HTTP 403 after a few MB.
     * Re-fetches fresh InnerTube URLs (bypassing the cache) and resumes at [resumeAtMs] so the
     * preview continues where it stopped. Returns null when attempts or preview time are used up.
     */
    suspend fun refreshYouTubeStream(
        failed: ResolvedTrailerStream,
        resumeAtMs: Long,
    ): ResolvedTrailerStream? {
        val videoId = failed.videoId ?: return null
        if (failed.source != TrailerSource.YOUTUBE_INNERTUBE) return null
        val plan = planYouTubeResume(
            refreshAttempt = failed.refreshAttempt,
            resumeAtMs = resumeAtMs,
        ) ?: run {
            TrailerLog.d("YouTube yt=$videoId: no resume (attempt=${failed.refreshAttempt} at=${resumeAtMs}ms)")
            return null
        }
        val fresh = fetchInnerTube(videoId, InnerTubeClient.IOS)
            ?: fetchInnerTube(videoId, InnerTubeClient.ANDROID_VR)
            ?: return null
        val resumed = fresh.copy(
            startPositionMs = plan.startPositionMs,
            maxDurationMs = plan.remainingMs,
            refreshAttempt = failed.refreshAttempt + 1,
        )
        TrailerLog.d("YouTube yt=$videoId refreshed -> ${resumed.describe()}")
        return resumed
    }

    private suspend fun resolveMediaPreviewClip(
        item: MediaItem,
        knownItems: List<MediaItem>,
        forceHls: Boolean,
    ): ResolvedTrailerStream? {
        if (!jellyfinApi.currentSession.isSignedIn) {
            TrailerLog.w("preview clip skipped for ${item.id}: not signed in")
            return null
        }
        val playable: MediaItem = when {
            item.isPlayable -> item
            item.isSeries -> {
                val knownEp = knownItems.firstOrNull {
                    it.isEpisode && it.seriesId.equals(item.id, ignoreCase = true)
                }
                knownEp ?: runCatching {
                    val eps = (jellyfinApi.getEpisodes(item.id) as? JfResult.Ok)?.data.orEmpty()
                    eps.firstOrNull { !it.played } ?: eps.firstOrNull()
                }.getOrNull() ?: run {
                    TrailerLog.w("preview clip skipped for series ${item.id}: no episodes")
                    return null
                }
            }
            else -> return null
        }

        val msId = playable.mediaSourceId.ifBlank { playable.id }
        val startMs = computePreviewClipStartMs(playable.runtimeTicks)
        val delivery = if (forceHls) {
            PreviewClipDelivery.HLS_TRANSCODE
        } else {
            choosePreviewClipDelivery(playable.videoCodec, playable.container)
        }
        return when (delivery) {
            PreviewClipDelivery.DIRECT -> ResolvedTrailerStream(
                url = jellyfinApi.directPlayUrl(itemId = playable.id, mediaSourceId = msId),
                source = TrailerSource.MEDIA_PREVIEW_CLIP,
                isHls = false,
                userAgent = null,
                startPositionMs = startMs,
                maxDurationMs = MEDIA_PREVIEW_CLIP_DURATION_MS,
                itemId = playable.id,
            )
            PreviewClipDelivery.HLS_TRANSCODE -> {
                val playSessionId = "jptv-preview-" + UUID.randomUUID().toString().replace("-", "").take(16)
                ResolvedTrailerStream(
                    url = jellyfinApi.hlsFallbackUrl(
                        itemId = playable.id,
                        mediaSourceId = msId,
                        playSessionId = playSessionId,
                        maxBitrate = PREVIEW_HLS_MAX_BITRATE,
                        maxWidth = PREVIEW_HLS_MAX_WIDTH,
                        audioBitrate = PREVIEW_HLS_AUDIO_BITRATE,
                    ),
                    source = TrailerSource.MEDIA_PREVIEW_CLIP,
                    isHls = true,
                    userAgent = null,
                    startPositionMs = startMs,
                    maxDurationMs = MEDIA_PREVIEW_CLIP_DURATION_MS,
                    itemId = playable.id,
                    playSessionId = playSessionId,
                )
            }
        }
    }

    private suspend fun resolveYouTubeVideo(videoId: String): ResolvedTrailerStream? {
        val now = clockMs()
        youtubeCache[videoId]?.let { cached ->
            if (cached.expiresAtMs > now) return cached.stream
        }

        // IOS client currently returns direct adaptive H.264/M4A without login challenge
        // (ANDROID_VR now answers LOGIN_REQUIRED "confirm you're not a bot"; kept as a secondary try).
        val resolved = (
            fetchInnerTube(videoId, InnerTubeClient.IOS)
                ?: fetchInnerTube(videoId, InnerTubeClient.ANDROID_VR)
            )?.copy(maxDurationMs = YOUTUBE_PREVIEW_MAX_DURATION_MS)

        val ttl = if (resolved != null) positiveCacheTtlMs else negativeCacheTtlMs
        youtubeCache[videoId] = CacheEntry(stream = resolved, expiresAtMs = clockMs() + ttl)
        return resolved
    }

    private enum class InnerTubeClient(
        val clientName: String,
        val clientVersion: String,
        val clientHeaderId: String,
        val userAgent: String,
        val deviceMake: String,
        val deviceModel: String,
        val osName: String,
        val osVersion: String,
        val androidSdkVersion: Int? = null,
    ) {
        IOS(
            clientName = "IOS",
            clientVersion = "20.10.4",
            clientHeaderId = "5",
            userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            deviceMake = "Apple",
            deviceModel = "iPhone16,2",
            osName = "iPhone",
            osVersion = "18.3.2.22D82",
            androidSdkVersion = null,
        ),
        ANDROID_VR(
            clientName = "ANDROID_VR",
            clientVersion = "1.60.19",
            clientHeaderId = "28",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            deviceMake = "Oculus",
            deviceModel = "Quest 3",
            osName = "Android",
            osVersion = "12L",
            androidSdkVersion = 32,
        ),
    }

    private suspend fun fetchInnerTube(
        videoId: String,
        client: InnerTubeClient,
    ): ResolvedTrailerStream? = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", client.clientName)
                    put("clientVersion", client.clientVersion)
                    put("deviceMake", client.deviceMake)
                    put("deviceModel", client.deviceModel)
                    put("osName", client.osName)
                    put("osVersion", client.osVersion)
                    client.androidSdkVersion?.let { put("androidSdkVersion", it) }
                    put("userAgent", client.userAgent)
                    put("hl", "en")
                    put("gl", "US")
                }
            }
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }.toString()

        val req = Request.Builder()
            .url(INNERTUBE_PLAYER_URL)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("User-Agent", client.userAgent)
            .header("X-YouTube-Client-Name", client.clientHeaderId)
            .header("X-YouTube-Client-Version", client.clientVersion)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        try {
            httpClient.newCall(req).awaitResponse().use { resp ->
                if (!resp.isSuccessful) {
                    TrailerLog.w("InnerTube ${client.name} yt=$videoId: HTTP ${resp.code}")
                    return@withContext null
                }
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) {
                    TrailerLog.w("InnerTube ${client.name} yt=$videoId: empty body")
                    return@withContext null
                }
                val stream = selectBestInnerTubeStream(
                    responseJson = body,
                    userAgent = client.userAgent,
                    videoId = videoId,
                )
                if (stream == null) {
                    TrailerLog.w(
                        "InnerTube ${client.name} yt=$videoId: no playable stream " +
                            "(playability=${extractInnerTubePlayability(body)})",
                    )
                } else {
                    TrailerLog.d("InnerTube ${client.name} yt=$videoId -> ${stream.describe()}")
                }
                stream
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TrailerLog.w("InnerTube ${client.name} yt=$videoId request failed", e)
            null
        }
    }

    private suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    if (cont.isActive) {
                        cont.resume(response)
                    } else {
                        response.close()
                    }
                }
            },
        )
    }

    companion object {
        internal const val INNERTUBE_PLAYER_URL =
            "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
