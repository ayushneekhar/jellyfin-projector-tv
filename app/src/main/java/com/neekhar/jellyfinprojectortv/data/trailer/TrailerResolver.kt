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
) {
    val isClipFallback: Boolean get() = source == TrailerSource.MEDIA_PREVIEW_CLIP
}

sealed interface TrailerCandidate {
    data class Direct(val url: String, val isLocal: Boolean) : TrailerCandidate
    data class YouTube(val videoId: String, val originalUrl: String) : TrailerCandidate
}

internal const val MEDIA_PREVIEW_CLIP_DURATION_MS = 25_000L
private const val MEDIA_PREVIEW_MIN_RUNTIME_MS = 180_000L // 3 min
private const val MEDIA_PREVIEW_MIN_START_MS = 90_000L // 1m 30s (skips studio logos)
private const val MEDIA_PREVIEW_MAX_START_MS = 600_000L // 10m cap

private val YOUTUBE_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
private val DIRECT_MEDIA_EXTENSIONS = setOf(".mp4", ".m3u8", ".mkv", ".webm", ".mov", ".ts")

/**
 * Computes a clean preview-clip start offset (~12% into a movie or episode, clamped to
 * 1m30s..10m00s so studio logos & opening credits are skipped cleanly).
 */
fun computePreviewClipStartMs(runtimeTicks: Long?): Long {
    val runtimeMs = Formatters.ticksToMs(runtimeTicks)
    if (runtimeMs < MEDIA_PREVIEW_MIN_RUNTIME_MS) return 0L
    val twelvePct = (runtimeMs * 12L) / 100L
    val maxSafeStart = (runtimeMs - MEDIA_PREVIEW_CLIP_DURATION_MS - 15_000L).coerceAtLeast(0L)
    return twelvePct
        .coerceIn(MEDIA_PREVIEW_MIN_START_MS, MEDIA_PREVIEW_MAX_START_MS)
        .coerceAtMost(maxSafeStart)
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

internal val DEFAULT_TRAILER_JSON: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

/**
 * Resolves playable hero preview / trailer streams directly on the projector:
 * 1. Jellyfin `/Users/{uid}/Items/{id}/LocalTrailers` (LAN direct play)
 * 2. Jellyfin `RemoteTrailers` (direct video URL or YouTube InnerTube IOS -> ANDROID_VR)
 * 3. Direct media preview clip fallback (~25s starting 12% into the movie/episode via Jellyfin LAN stream)
 *
 * Results are cached in memory (30 min positive, 5 min negative) and all failures degrade silently.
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

    suspend fun resolveTrailer(
        item: MediaItem,
        knownItems: List<MediaItem> = emptyList(),
    ): ResolvedTrailerStream? {
        val targetId = if (item.isEpisode && !item.seriesId.isNullOrBlank()) {
            item.seriesId.trim()
        } else {
            item.id.trim()
        }
        if (targetId.isEmpty()) return null

        val cacheKey = "${item.id.trim()}|$targetId"
        val now = clockMs()
        itemCache[cacheKey]?.let { cached ->
            if (cached.expiresAtMs > now) return cached.stream
        }

        // 1. Prefer local Jellyfin trailers (zero external network calls)
        val localTrailerUrl = runCatching {
            val res = jellyfinApi.getLocalTrailers(targetId)
            val first = (res as? JfResult.Ok)?.data?.firstOrNull()
            first?.let { trailer ->
                jellyfinApi.directPlayUrl(
                    itemId = trailer.id,
                    mediaSourceId = trailer.mediaSourceId.ifBlank { trailer.id },
                )
            }
        }.getOrNull()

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

        // 3. Guaranteed fallback: muted 25s preview clip starting ~12% into the real Jellyfin item
        val resolved = trailerResolved ?: resolveMediaPreviewClip(item, knownItems)

        val ttl = if (resolved != null) positiveCacheTtlMs else negativeCacheTtlMs
        itemCache[cacheKey] = CacheEntry(stream = resolved, expiresAtMs = clockMs() + ttl)
        return resolved
    }

    private suspend fun resolveMediaPreviewClip(
        item: MediaItem,
        knownItems: List<MediaItem>,
    ): ResolvedTrailerStream? {
        if (!jellyfinApi.currentSession.isSignedIn) return null
        val playable: MediaItem = when {
            item.isPlayable -> item
            item.isSeries -> {
                val knownEp = knownItems.firstOrNull {
                    it.isEpisode && it.seriesId.equals(item.id, ignoreCase = true)
                }
                knownEp ?: runCatching {
                    val eps = (jellyfinApi.getEpisodes(item.id) as? JfResult.Ok)?.data.orEmpty()
                    eps.firstOrNull { !it.played } ?: eps.firstOrNull()
                }.getOrNull() ?: return null
            }
            else -> return null
        }

        val msId = playable.mediaSourceId.ifBlank { playable.id }
        val url = jellyfinApi.directPlayUrl(itemId = playable.id, mediaSourceId = msId)
        val startMs = computePreviewClipStartMs(playable.runtimeTicks)
        return ResolvedTrailerStream(
            url = url,
            source = TrailerSource.MEDIA_PREVIEW_CLIP,
            isHls = false,
            userAgent = null,
            startPositionMs = startMs,
            maxDurationMs = MEDIA_PREVIEW_CLIP_DURATION_MS,
        )
    }

    private suspend fun resolveYouTubeVideo(videoId: String): ResolvedTrailerStream? {
        val now = clockMs()
        youtubeCache[videoId]?.let { cached ->
            if (cached.expiresAtMs > now) return cached.stream
        }

        // IOS client currently returns direct HTTP 206 adaptive H.264/M4A without login challenge;
        // ANDROID_VR remains as secondary fallback.
        val resolved = fetchInnerTube(videoId, InnerTubeClient.IOS)
            ?: fetchInnerTube(videoId, InnerTubeClient.ANDROID_VR)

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
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@withContext null
                selectBestInnerTubeStream(
                    responseJson = body,
                    userAgent = client.userAgent,
                    videoId = videoId,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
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
