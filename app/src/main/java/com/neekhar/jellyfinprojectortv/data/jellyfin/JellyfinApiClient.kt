package com.neekhar.jellyfinprojectortv.data.jellyfin

import com.neekhar.jellyfinprojectortv.BuildConfig
import com.neekhar.jellyfinprojectortv.core.storage.SessionStore
import com.neekhar.jellyfinprojectortv.core.storage.StoredSession
import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlin.math.abs
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class JellyfinApiClient(
    baseOkHttpClient: OkHttpClient,
    private val monoClockMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    val httpClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private data class CacheEntry<T>(val value: T, val storedAtMs: Long)

    private val cacheLock = Any()
    private val itemCache = LinkedHashMap<String, CacheEntry<MediaItem>>()
    private val segmentsCache = LinkedHashMap<String, CacheEntry<List<MediaSegment>>>()
    private val inFlightItems = HashMap<String, CompletableDeferred<JfResult<MediaItem>>>()
    private val inFlightSegments = HashMap<String, CompletableDeferred<List<MediaSegment>>>()
    private val pendingPlaybackStates = HashMap<String, PlaybackStateSyncEvent>()

    private val _playbackStateEvents = MutableSharedFlow<PlaybackStateSyncEvent>(extraBufferCapacity = 32)
    val playbackStateEvents: SharedFlow<PlaybackStateSyncEvent> = _playbackStateEvents.asSharedFlow()

    @Volatile
    var currentSession: StoredSession = StoredSession()
        private set

    fun updateSession(session: StoredSession) {
        val changed = currentSession.serverUrl != session.serverUrl ||
            currentSession.userId != session.userId ||
            currentSession.accessToken != session.accessToken
        currentSession = session
        if (changed) {
            clearPlaybackCache()
        }
    }

    private fun cacheKey(itemId: String): String {
        val s = currentSession
        return "${s.serverUrl.trimEnd('/')}|${s.userId.trim()}|${itemId.trim()}"
    }

    fun invalidateItemCache(itemId: String) {
        val clean = itemId.trim()
        if (clean.isEmpty()) return
        synchronized(cacheLock) {
            itemCache.keys.removeAll { it.endsWith("|$clean") }
        }
    }

    fun clearPlaybackCache() {
        synchronized(cacheLock) {
            itemCache.clear()
            segmentsCache.clear()
            pendingPlaybackStates.clear()
        }
    }

    fun publishPlaybackState(event: PlaybackStateSyncEvent) {
        val cleanId = event.itemId.trim()
        if (cleanId.isEmpty()) return
        invalidateItemCache(cleanId)
        event.seriesId?.trim()?.takeIf { it.isNotEmpty() }?.let { invalidateItemCache(it) }
        synchronized(cacheLock) {
            when (event.phase) {
                PlaybackStateSyncPhase.OPTIMISTIC -> {
                    pendingPlaybackStates[cleanId.lowercase()] = event
                }
                PlaybackStateSyncPhase.COMMITTED -> {
                    val existing = pendingPlaybackStates[cleanId.lowercase()]
                    if (existing == null || existing.updatedAtMonoMs <= event.updatedAtMonoMs) {
                        pendingPlaybackStates.remove(cleanId.lowercase())
                    }
                }
            }
        }
        _playbackStateEvents.tryEmit(event)
    }

    fun applyPendingPlaybackState(item: MediaItem): MediaItem {
        val cleanId = item.id.trim().lowercase()
        val pending = synchronized(cacheLock) { pendingPlaybackStates[cleanId] } ?: return item
        return item.copy(
            played = pending.played,
            playbackPositionTicks = pending.playbackPositionTicks,
        )
    }

    fun hasPendingPlaybackSync(): Boolean = synchronized(cacheLock) {
        pendingPlaybackStates.isNotEmpty()
    }

    private fun <T> getFreshCached(map: LinkedHashMap<String, CacheEntry<T>>, key: String): T? {
        val now = monoClockMs()
        synchronized(cacheLock) {
            val entry = map[key] ?: return null
            if (now - entry.storedAtMs <= PLAYBACK_CACHE_TTL_MS) {
                return entry.value
            }
            map.remove(key)
            return null
        }
    }

    private fun <T> putCached(map: LinkedHashMap<String, CacheEntry<T>>, key: String, value: T) {
        val now = monoClockMs()
        synchronized(cacheLock) {
            map.remove(key)
            map[key] = CacheEntry(value, now)
            while (map.size > PLAYBACK_CACHE_MAX_ENTRIES) {
                val eldest = map.entries.firstOrNull()?.key ?: break
                map.remove(eldest)
            }
        }
    }

    internal suspend fun <T> dedupeInFlight(
        inFlightMap: MutableMap<String, CompletableDeferred<T>>,
        key: String,
        loader: suspend () -> T,
    ): T {
        // Completion can resume a waiter inline. Retire this request before it retries.
        fun removeIfCurrent(deferred: CompletableDeferred<T>) {
            synchronized(cacheLock) {
                if (inFlightMap[key] === deferred) inFlightMap.remove(key)
            }
        }

        while (true) {
            var isCreator = false
            val deferred = synchronized(cacheLock) {
                val existing = inFlightMap[key]
                if (existing != null && !existing.isCancelled) {
                    existing
                } else {
                    isCreator = true
                    CompletableDeferred<T>().also { inFlightMap[key] = it }
                }
            }
            if (!isCreator) {
                try {
                    return deferred.await()
                } catch (ce: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }
            try {
                val value = loader()
                removeIfCurrent(deferred)
                deferred.complete(value)
                return value
            } catch (ce: CancellationException) {
                removeIfCurrent(deferred)
                deferred.cancel(ce)
                throw ce
            } catch (t: Throwable) {
                removeIfCurrent(deferred)
                deferred.completeExceptionally(t)
                throw t
            } finally {
                removeIfCurrent(deferred)
            }
        }
    }

    /**
     * Quietly prefetches item metadata & media segments (intro/recap/credits) in parallel
     * so hitting Play from Detail or advancing to the Next Episode starts immediately.
     */
    suspend fun prefetchPlaybackContext(itemId: String) {
        val clean = itemId.trim()
        if (clean.isEmpty() || !currentSession.isSignedIn) return
        coroutineScope {
            launch { runCatching { getItem(clean, useCache = true) } }
            launch { runCatching { getMediaSegments(clean, useCache = true) } }
        }
    }

    fun buildAuthHeader(
        deviceId: String = currentSession.deviceId,
        token: String? = currentSession.accessToken,
        deviceName: String = SessionStore.deviceName(),
    ): String {
        val safeDevice = deviceName.replace("\"", " ").trim().ifBlank { "Android TV" }
        val safeId = deviceId.replace("\"", " ").trim().ifBlank { "jellyfin-projector-tv" }
        val ver = BuildConfig.VERSION_NAME.ifBlank { "1.0.0" }
        return buildString {
            append("MediaBrowser Client=\"$CLIENT_NAME\"")
            append(", Device=\"").append(safeDevice).append("\"")
            append(", DeviceId=\"").append(safeId).append("\"")
            append(", Version=\"").append(ver).append("\"")
            if (!token.isNullOrBlank()) {
                append(", Token=\"").append(token.trim()).append("\"")
            }
        }
    }

    // ------------------------------------------------------------------ Auth & Server

    suspend fun getPublicInfo(serverUrl: String, deviceId: String): JfResult<JfPublicSystemInfo> =
        executeJson(
            baseUrl = SessionStore.normalizeServerUrl(serverUrl),
            method = "GET",
            path = "/System/Info/Public",
            bodyJson = null,
            includeToken = false,
            deviceId = deviceId,
            serializer = JfPublicSystemInfo.serializer(),
        )

    suspend fun initiateQuickConnect(serverUrl: String, deviceId: String): JfResult<JfQuickConnectResult> =
        executeJson(
            baseUrl = SessionStore.normalizeServerUrl(serverUrl),
            method = "POST",
            path = "/QuickConnect/Initiate",
            bodyJson = null,
            includeToken = false,
            deviceId = deviceId,
            serializer = JfQuickConnectResult.serializer(),
        )

    suspend fun pollQuickConnect(serverUrl: String, deviceId: String, secret: String): JfResult<JfQuickConnectResult> =
        executeJson(
            baseUrl = SessionStore.normalizeServerUrl(serverUrl),
            method = "GET",
            path = "/QuickConnect/Connect?secret=${enc(secret)}",
            bodyJson = null,
            includeToken = false,
            deviceId = deviceId,
            serializer = JfQuickConnectResult.serializer(),
        )

    suspend fun authenticateWithQuickConnect(
        serverUrl: String,
        deviceId: String,
        secret: String,
    ): JfResult<JfAuthResponse> =
        executeJson(
            baseUrl = SessionStore.normalizeServerUrl(serverUrl),
            method = "POST",
            path = "/Users/AuthenticateWithQuickConnect",
            bodyJson = json.encodeToString(
                JfAuthByQuickConnectRequest.serializer(),
                JfAuthByQuickConnectRequest(secret = secret),
            ),
            includeToken = false,
            deviceId = deviceId,
            serializer = JfAuthResponse.serializer(),
        )

    suspend fun authenticateByName(
        serverUrl: String,
        deviceId: String,
        username: String,
        password: String,
    ): JfResult<JfAuthResponse> =
        executeJson(
            baseUrl = SessionStore.normalizeServerUrl(serverUrl),
            method = "POST",
            path = "/Users/AuthenticateByName",
            bodyJson = json.encodeToString(
                JfAuthByNameRequest.serializer(),
                JfAuthByNameRequest(username = username.trim(), pw = password),
            ),
            includeToken = false,
            deviceId = deviceId,
            serializer = JfAuthResponse.serializer(),
        )

    suspend fun getMe(): JfResult<JfUserDto> =
        executeJson(
            method = "GET",
            path = "/Users/Me",
            serializer = JfUserDto.serializer(),
        )

    suspend fun reportCapabilities(): JfResult<Unit> =
        executeEmpty(
            method = "POST",
            path = "/Sessions/Capabilities/Full",
            bodyJson = json.encodeToString(
                JfSessionCapabilitiesRequest.serializer(),
                JfSessionCapabilitiesRequest(),
            ),
        )

    // ------------------------------------------------------------------ Home, Library, Detail, Search

    suspend fun getHomeFeed(): JfResult<HomeFeed> = coroutineScope {
        val uid = currentSession.userId
        if (uid.isBlank()) return@coroutineScope JfResult.Err(401, "Not signed in")

        val resumeDef = async {
            executeJson(
                method = "GET",
                path = "/Users/${enc(uid)}/Items/Resume?Limit=16&Recursive=true&MediaTypes=Video&Fields=$HOME_ITEM_FIELDS",
                serializer = JfItemsResponse.serializer(),
            )
        }
        val nextUpDef = async {
            executeJson(
                method = "GET",
                path = "/Shows/NextUp?UserId=${enc(uid)}&Limit=16&Fields=$HOME_ITEM_FIELDS",
                serializer = JfItemsResponse.serializer(),
            )
        }
        val latestDef = async {
            executeJson(
                method = "GET",
                path = "/Users/${enc(uid)}/Items/Latest?Limit=24&Fields=$HOME_ITEM_FIELDS&IncludeItemTypes=Movie,Series",
                serializer = ListSerializer(JfBaseItemDto.serializer()),
            )
        }
        val viewsDef = async {
            executeJson(
                method = "GET",
                path = "/Users/${enc(uid)}/Views",
                serializer = JfItemsResponse.serializer(),
            )
        }

        // Discovery rails: Jellyfin "Suggested For You" + "Because You Watched X" recommendations,
        // plus a curated Top Rated row used whenever the server has no personal recommendations yet.
        val suggestionsDef = async {
            executeJson(
                method = "GET",
                path = "/Users/${enc(uid)}/Suggestions?Limit=16&Type=Movie,Series&Fields=$HOME_ITEM_FIELDS",
                serializer = JfItemsResponse.serializer(),
            )
        }
        val recommendationsDef = async {
            executeJson(
                method = "GET",
                path = "/Movies/Recommendations?UserId=${enc(uid)}&CategoryLimit=3&ItemLimit=12&Fields=$HOME_ITEM_FIELDS",
                serializer = ListSerializer(JfRecommendationDto.serializer()),
            )
        }
        val topRatedDef = async {
            executeJson(
                method = "GET",
                path = "/Users/${enc(uid)}/Items?Recursive=true&IncludeItemTypes=Movie,Series" +
                    "&SortBy=CommunityRating,Random&SortOrder=Descending&Limit=16&Fields=$HOME_ITEM_FIELDS",
                serializer = JfItemsResponse.serializer(),
            )
        }

        val resumeRes = resumeDef.await()
        val nextUpRes = nextUpDef.await()
        val latestRes = latestDef.await()
        val viewsRes = viewsDef.await()
        val suggestionsRes = suggestionsDef.await()
        val recommendationsRes = recommendationsDef.await()
        val topRatedRes = topRatedDef.await()

        val firstErr = listOf(resumeRes, nextUpRes, latestRes, viewsRes)
            .filterIsInstance<JfResult.Err>()
            .firstOrNull()
        val allFailed = listOf(resumeRes, nextUpRes, latestRes, viewsRes).all { it is JfResult.Err }
        if (allFailed && firstErr != null) {
            return@coroutineScope firstErr
        }

        val resumeItems = (resumeRes as? JfResult.Ok)?.data?.items.orEmpty().map { mapItem(it) }
        val nextUpItems = (nextUpRes as? JfResult.Ok)?.data?.items.orEmpty().map { mapItem(it) }
        val latestItems = (latestRes as? JfResult.Ok)?.data.orEmpty().map { mapItem(it) }
        val libraries = (viewsRes as? JfResult.Ok)?.data?.items.orEmpty()
            .filter { dto ->
                val ct = dto.collectionType?.lowercase().orEmpty()
                ct.isEmpty() || ct in setOf("movies", "tvshows", "homevideos", "boxsets", "mixed")
            }
            .map { dto ->
                LibraryView(
                    id = dto.id,
                    name = dto.name.ifBlank { "Library" },
                    collectionType = dto.collectionType.orEmpty(),
                    thumbUrl = dto.imageTags["Primary"]?.let { imageUrl(dto.id, "Primary", it, 480) },
                    itemCount = dto.childCount ?: dto.recursiveItemCount,
                )
            }

        val suggestedItems = (suggestionsRes as? JfResult.Ok)?.data?.items.orEmpty().map { mapItem(it) }
        val recommendationRows = buildRecommendationRows(
            (recommendationsRes as? JfResult.Ok)?.data.orEmpty().map { dto ->
                RawRecommendationCategory(
                    recommendationType = dto.recommendationType,
                    baselineItemName = dto.baselineItemName,
                    categoryId = dto.categoryId,
                    items = dto.items.map { mapItem(it) },
                )
            },
        )
        val topRatedItems = (topRatedRes as? JfResult.Ok)?.data?.items.orEmpty().map { mapItem(it) }

        JfResult.Ok(
            HomeFeed(
                continueWatching = resumeItems,
                nextUp = nextUpItems,
                recentlyAdded = latestItems,
                libraries = libraries,
                suggested = suggestedItems.distinctBy { it.id },
                recommendations = recommendationRows,
                topRated = selectTopRatedDiscoveryRow(recommendationRows, topRatedItems),
            ),
        )
    }

    suspend fun getLibraryItems(
        parentId: String?,
        sort: LibrarySort = LibrarySort.RECENT,
        limit: Int = 120,
    ): JfResult<List<MediaItem>> {
        val uid = currentSession.userId
        if (uid.isBlank()) return JfResult.Err(401, "Not signed in")
        val parentQuery = parentId?.takeIf { it.isNotBlank() }?.let { "&ParentId=${enc(it)}" }.orEmpty()
        val path = "/Users/${enc(uid)}/Items?Recursive=true$parentQuery" +
            "&IncludeItemTypes=Movie,Series&SortBy=${enc(sort.sortBy)}&SortOrder=${sort.sortOrder}" +
            "&Limit=$limit&Fields=Overview,MediaSources,Genres"
        return when (val res = executeJson("GET", path, serializer = JfItemsResponse.serializer())) {
            is JfResult.Ok -> JfResult.Ok(res.data.items.map { mapItem(it) }, res.statusCode)
            is JfResult.Err -> res
        }
    }

    suspend fun getPersonDetails(personId: String): JfResult<PersonDetails> {
        val uid = currentSession.userId
        if (uid.isBlank()) return JfResult.Err(401, "Not signed in")
        val path = "/Users/${enc(uid)}/Items/${enc(personId)}?Fields=Overview,ProductionLocations"
        return when (val res = executeJson("GET", path, serializer = PersonDto.serializer())) {
            is JfResult.Ok -> JfResult.Ok(
                res.data.toDetails(personImageUrl(personId, res.data.imageTags?.get("Primary"))),
                res.statusCode,
            )
            is JfResult.Err -> res
        }
    }

    suspend fun getPersonFilmography(personId: String): JfResult<List<FilmographyRail>> {
        val uid = currentSession.userId
        if (uid.isBlank()) return JfResult.Err(401, "Not signed in")
        val path = "/Users/${enc(uid)}/Items?PersonIds=${enc(personId)}&Recursive=true" +
            "&IncludeItemTypes=Movie,Series&Fields=$DETAIL_ITEM_FIELDS" +
            "&SortBy=ProductionYear,SortName&SortOrder=Descending&Limit=60"
        return when (val res = executeJson("GET", path, serializer = JfItemsResponse.serializer())) {
            is JfResult.Ok -> JfResult.Ok(
                groupFilmography(res.data.items).map { (title, items) ->
                    FilmographyRail(title, items.map { mapItem(it) })
                },
                res.statusCode,
            )
            is JfResult.Err -> res
        }
    }

    suspend fun getItem(itemId: String, useCache: Boolean = false): JfResult<MediaItem> {
        val uid = currentSession.userId
        if (uid.isBlank()) return JfResult.Err(401, "Not signed in")
        val key = cacheKey(itemId)
        if (useCache) {
            getFreshCached(itemCache, key)?.let { cached ->
                return JfResult.Ok(cached, 200)
            }
        }
        return dedupeInFlight(inFlightItems, key) {
            when (
                val res = executeJson(
                    method = "GET",
                    path = "/Users/${enc(uid)}/Items/${enc(itemId)}?Fields=$DETAIL_ITEM_FIELDS",
                    serializer = JfBaseItemDto.serializer(),
                )
            ) {
                is JfResult.Ok -> {
                    val mapped = mapItem(res.data)
                    putCached(itemCache, key, mapped)
                    JfResult.Ok(mapped, res.statusCode)
                }
                is JfResult.Err -> res
            }
        }
    }

    /**
     * Fetches live MediaSources (including freshly indexed external subtitle sidecars) from
     * Jellyfin's `/Items/{id}/PlaybackInfo` endpoint.
     */
    suspend fun getPlaybackInfo(itemId: String): JfResult<List<MediaSourceInfo>> {
        val uid = currentSession.userId
        if (uid.isBlank()) return JfResult.Err(401, "Not signed in")
        val cleanId = itemId.trim()
        if (cleanId.isEmpty()) return JfResult.Err(400, "Missing item ID")

        val path = "/Items/${enc(cleanId)}/PlaybackInfo?UserId=${enc(uid)}"
        val getRes = executeJson(
            method = "GET",
            path = path,
            serializer = JfPlaybackInfoResponse.serializer(),
        )
        val finalRes = when (getRes) {
            is JfResult.Ok -> getRes
            is JfResult.Err -> {
                if (getRes.statusCode == 405 || getRes.statusCode == 404) {
                    executeJson(
                        method = "POST",
                        path = path,
                        bodyJson = "{}",
                        serializer = JfPlaybackInfoResponse.serializer(),
                    )
                } else {
                    getRes
                }
            }
        }
        return when (finalRes) {
            is JfResult.Ok -> JfResult.Ok(
                finalRes.data.mediaSources.map { mapMediaSource(it, cleanId) },
                finalRes.statusCode,
            )
            is JfResult.Err -> finalRes
        }
    }

    suspend fun getSimilarItems(itemId: String, limit: Int = 12): JfResult<List<MediaItem>> {
        val uid = currentSession.userId
        if (uid.isBlank()) return JfResult.Err(401, "Not signed in")
        val cleanId = itemId.trim()
        if (cleanId.isEmpty()) return JfResult.Ok(emptyList())
        val path = "/Items/${enc(cleanId)}/Similar?UserId=${enc(uid)}&Limit=$limit" +
            "&Fields=Overview,Genres,OfficialRating,CommunityRating,ProductionYear,RunTimeTicks"
        return when (val res = executeJson("GET", path, serializer = JfItemsResponse.serializer())) {
            is JfResult.Ok -> JfResult.Ok(res.data.items.map { mapItem(it) }, res.statusCode)
            is JfResult.Err -> res
        }
    }

    suspend fun getLocalTrailers(itemId: String): JfResult<List<MediaItem>> {
        val uid = currentSession.userId
        if (uid.isBlank()) return JfResult.Err(401, "Not signed in")
        val cleanId = itemId.trim()
        if (cleanId.isEmpty()) return JfResult.Ok(emptyList())
        val path = "/Users/${enc(uid)}/Items/${enc(cleanId)}/LocalTrailers?Fields=MediaSources"
        return when (val res = executeJson("GET", path, serializer = ListSerializer(JfBaseItemDto.serializer()))) {
            is JfResult.Ok -> JfResult.Ok(res.data.map { mapItem(it) }, res.statusCode)
            is JfResult.Err -> res
        }
    }

    suspend fun setPlayed(itemId: String, played: Boolean): JfResult<Unit> {
        val uid = currentSession.userId
        if (uid.isBlank()) return JfResult.Err(401, "Not signed in")
        val cleanId = itemId.trim()
        if (cleanId.isEmpty()) return JfResult.Err(400, "Missing item ID")
        invalidateItemCache(cleanId)
        return executeEmpty(
            method = if (played) "POST" else "DELETE",
            path = "/Users/${enc(uid)}/PlayedItems/${enc(cleanId)}",
            bodyJson = null,
        )
    }

    /**
     * Persists Jellyfin `UserData` directly (in addition to `/Sessions/Playing*`) so
     * Continue Watching and resume timestamps stay rock-solid even if session state drops.
     */
    suspend fun updateUserData(
        itemId: String,
        played: Boolean,
        positionTicks: Long,
    ): JfResult<Unit> {
        val uid = currentSession.userId
        if (uid.isBlank()) return JfResult.Err(401, "Not signed in")
        val cleanId = itemId.trim()
        if (cleanId.isEmpty()) return JfResult.Err(400, "Missing item ID")
        invalidateItemCache(cleanId)
        val body = json.encodeToString(
            JfUserDataUpdateRequest.serializer(),
            JfUserDataUpdateRequest(
                played = played,
                playbackPositionTicks = positionTicks.coerceAtLeast(0L),
            ),
        )
        return executeEmpty(
            method = "POST",
            path = "/Users/${enc(uid)}/Items/${enc(cleanId)}/UserData",
            bodyJson = body,
        )
    }

    suspend fun getMediaSegments(itemId: String, useCache: Boolean = false): List<MediaSegment> {
        val cleanId = itemId.trim()
        if (cleanId.isEmpty() || !currentSession.isSignedIn) return emptyList()
        val key = cacheKey(cleanId)
        if (useCache) {
            getFreshCached(segmentsCache, key)?.let { return it }
        }
        return dedupeInFlight(inFlightSegments, key) {
            val raw = executeRaw(
                baseUrl = currentSession.serverUrl,
                method = "GET",
                path = "/MediaSegments/${enc(cleanId)}",
                bodyJson = null,
                includeToken = true,
                deviceId = currentSession.deviceId,
            )
            if (raw !is JfResult.Ok) return@dedupeInFlight emptyList()
            val parsed = parseMediaSegmentsJson(raw.data)
            putCached(segmentsCache, key, parsed)
            parsed
        }
    }

    fun parseMediaSegmentsJson(body: String): List<MediaSegment> {
        val el = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return emptyList()
        val dtos: List<JfMediaSegmentDto> = when (el) {
            is JsonObject -> runCatching {
                json.decodeFromJsonElement(JfMediaSegmentsResponse.serializer(), el).items
            }.getOrDefault(emptyList())
            is JsonArray -> runCatching {
                json.decodeFromJsonElement(ListSerializer(JfMediaSegmentDto.serializer()), el)
            }.getOrDefault(emptyList())
            else -> emptyList()
        }
        return dtos.mapNotNull { dto ->
            val segType = MediaSegmentType.fromWire(dto.type) ?: return@mapNotNull null
            if (dto.startTicks < 0L || dto.endTicks <= dto.startTicks) return@mapNotNull null
            MediaSegment(
                type = segType,
                startMs = Formatters.ticksToMs(dto.startTicks),
                endMs = Formatters.ticksToMs(dto.endTicks),
            )
        }.sortedWith(compareBy<MediaSegment>({ it.startMs }, { it.endMs }))
    }

    suspend fun searchRemoteSubtitles(
        itemId: String,
        language: String = "eng",
    ): JfResult<List<RemoteSubtitleResult>> {
        val cleanId = itemId.trim()
        if (cleanId.isEmpty()) return JfResult.Err(400, "Missing item ID")
        val lang = language.trim().lowercase().takeIf { it.matches(Regex("[a-z]{2,3}")) } ?: "eng"
        return when (
            val res = executeJson(
                method = "GET",
                path = "/Items/${enc(cleanId)}/RemoteSearch/Subtitles/${enc(lang)}",
                serializer = ListSerializer(JfRemoteSubtitleDto.serializer()),
            )
        ) {
            is JfResult.Err -> res
            is JfResult.Ok -> {
                val mapped = res.data.mapNotNull { dto ->
                    val sid = dto.id.trim()
                    if (sid.isEmpty()) return@mapNotNull null
                    RemoteSubtitleResult(
                        id = sid,
                        name = dto.name?.trim()?.takeIf { it.isNotEmpty() } ?: "Subtitle",
                        format = dto.format?.trim()?.lowercase().orEmpty(),
                        language = (dto.threeLetterIsoLanguageName ?: dto.language ?: lang).trim().lowercase(),
                        downloadCount = dto.downloadCount,
                        communityRating = dto.communityRating,
                        isHashMatch = dto.isHashMatch == true,
                        isHearingImpaired = dto.isHearingImpaired == true,
                        providerName = dto.providerName?.trim().orEmpty(),
                    )
                }.sortedWith(
                    compareBy<RemoteSubtitleResult>(
                        { if (it.isHashMatch) 0 else 1 },
                        { -(it.downloadCount ?: 0) },
                        { -(it.communityRating ?: 0.0) },
                        { it.name.lowercase() },
                    ),
                ).take(30)
                JfResult.Ok(mapped, res.statusCode)
            }
        }
    }

    suspend fun downloadRemoteSubtitle(itemId: String, subtitleId: String): JfResult<Unit> {
        val cleanId = itemId.trim()
        val cleanSub = subtitleId.trim()
        if (cleanId.isEmpty() || cleanSub.isEmpty()) return JfResult.Err(400, "Missing item or subtitle ID")
        invalidateItemCache(cleanId)
        return executeEmpty(
            method = "POST",
            path = "/Items/${enc(cleanId)}/RemoteSearch/Subtitles/${enc(cleanSub)}",
            bodyJson = null,
        )
    }

    suspend fun refreshItemMetadata(itemId: String): JfResult<Unit> {
        val cleanId = itemId.trim()
        if (cleanId.isEmpty()) return JfResult.Err(400, "Missing item ID")
        invalidateItemCache(cleanId)
        return executeEmpty(
            method = "POST",
            path = "/Items/${enc(cleanId)}/Refresh?MetadataRefreshMode=Default",
            bodyJson = null,
        )
    }

    suspend fun fetchSubtitleVttText(vttUrl: String): JfResult<String> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(vttUrl)
            .header("Authorization", buildAuthHeader())
            .get()
            .build()
        try {
            httpClient.newCall(req).awaitResponse().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    JfResult.Ok(text, resp.code)
                } else {
                    JfResult.Err(resp.code, "Subtitle fetch failed (HTTP ${resp.code})")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            JfResult.Err(0, e.message ?: "Subtitle fetch failed")
        }
    }

    suspend fun getSeasons(seriesId: String): JfResult<List<MediaItem>> {
        val uid = currentSession.userId
        if (uid.isBlank()) return JfResult.Err(401, "Not signed in")
        return when (
            val res = executeJson(
                method = "GET",
                path = "/Shows/${enc(seriesId)}/Seasons?UserId=${enc(uid)}&Fields=Overview",
                serializer = JfItemsResponse.serializer(),
            )
        ) {
            is JfResult.Ok -> JfResult.Ok(res.data.items.map { mapItem(it) }, res.statusCode)
            is JfResult.Err -> res
        }
    }

    suspend fun getEpisodes(seriesId: String, seasonId: String? = null): JfResult<List<MediaItem>> {
        val uid = currentSession.userId
        if (uid.isBlank()) return JfResult.Err(401, "Not signed in")
        val seasonPart = seasonId?.takeIf { it.isNotBlank() }?.let { "&SeasonId=${enc(it)}" }.orEmpty()
        return when (
            val res = executeJson(
                method = "GET",
                path = "/Shows/${enc(seriesId)}/Episodes?UserId=${enc(uid)}$seasonPart&Fields=Overview,MediaSources",
                serializer = JfItemsResponse.serializer(),
            )
        ) {
            is JfResult.Ok -> JfResult.Ok(res.data.items.map { mapItem(it) }, res.statusCode)
            is JfResult.Err -> res
        }
    }

    suspend fun searchItems(query: String): JfResult<List<MediaItem>> {
        val uid = currentSession.userId
        if (uid.isBlank()) return JfResult.Err(401, "Not signed in")
        val clean = query.trim()
        if (clean.isEmpty()) return JfResult.Ok(emptyList())
        return when (
            val res = executeJson(
                method = "GET",
                path = "/Users/${enc(uid)}/Items?Recursive=true&IncludeItemTypes=Movie,Series,Episode&SearchTerm=${enc(clean)}&Limit=40&Fields=Overview,MediaSources,Genres",
                serializer = JfItemsResponse.serializer(),
            )
        ) {
            is JfResult.Ok -> JfResult.Ok(res.data.items.map { mapItem(it) }, res.statusCode)
            is JfResult.Err -> res
        }
    }

    suspend fun getSessionsBestEffort(): List<JfSessionInfoDto> {
        val res = executeJson(
            method = "GET",
            path = "/Sessions",
            serializer = ListSerializer(JfSessionInfoDto.serializer()),
        )
        return (res as? JfResult.Ok)?.data.orEmpty()
    }

    // ------------------------------------------------------------------ Playback Reporting & Encoding Cleanup

    suspend fun reportPlaybackStart(request: JfPlaybackStartRequest): JfResult<Unit> =
        executeEmpty(
            method = "POST",
            path = "/Sessions/Playing",
            bodyJson = json.encodeToString(JfPlaybackStartRequest.serializer(), request),
        )

    suspend fun reportPlaybackProgress(request: JfPlaybackProgressRequest): JfResult<Unit> =
        executeEmpty(
            method = "POST",
            path = "/Sessions/Playing/Progress",
            bodyJson = json.encodeToString(JfPlaybackProgressRequest.serializer(), request),
        )

    suspend fun reportPlaybackStopped(request: JfPlaybackStopRequest): JfResult<Unit> {
        invalidateItemCache(request.itemId)
        return executeEmpty(
            method = "POST",
            path = "/Sessions/Playing/Stopped",
            bodyJson = json.encodeToString(JfPlaybackStopRequest.serializer(), request),
        )
    }

    suspend fun stopActiveEncodings(playSessionId: String): JfResult<Unit> {
        val devId = currentSession.deviceId
        if (devId.isBlank() || playSessionId.isBlank()) return JfResult.Ok(Unit)
        return executeEmpty(
            method = "DELETE",
            path = "/Videos/ActiveEncodings?DeviceId=${enc(devId)}&PlaySessionId=${enc(playSessionId)}",
            bodyJson = null,
        )
    }

    // ------------------------------------------------------------------ Stream & Image URL Builders

    fun directPlayUrl(itemId: String, mediaSourceId: String): String =
        buildDirectPlayUrl(
            serverUrl = currentSession.serverUrl,
            itemId = itemId,
            mediaSourceId = mediaSourceId,
            accessToken = currentSession.accessToken,
        )

    fun hlsFallbackUrl(
        itemId: String,
        mediaSourceId: String,
        playSessionId: String,
        audioStreamIndex: Int? = null,
        maxBitrate: Long = 20_000_000L,
        maxWidth: Int? = null,
        audioBitrate: Long = 384_000L,
    ): String = buildHlsFallbackUrl(
        serverUrl = currentSession.serverUrl,
        itemId = itemId,
        mediaSourceId = mediaSourceId,
        playSessionId = playSessionId,
        deviceId = currentSession.deviceId,
        accessToken = currentSession.accessToken,
        audioStreamIndex = audioStreamIndex,
        maxBitrate = maxBitrate,
        maxWidth = maxWidth,
        audioBitrate = audioBitrate,
    )

    fun hlsUrlForPreset(
        itemId: String,
        mediaSourceId: String,
        playSessionId: String,
        preset: QualityPreset,
        audioStreamIndex: Int? = null,
    ): String = hlsFallbackUrl(
        itemId = itemId,
        mediaSourceId = mediaSourceId,
        playSessionId = playSessionId,
        audioStreamIndex = audioStreamIndex,
        maxBitrate = preset.maxBitrate ?: 8_000_000L,
        maxWidth = preset.maxWidth,
        audioBitrate = preset.audioBitrate ?: 256_000L,
    )

    fun subtitleVttUrl(itemId: String, mediaSourceId: String, stream: MediaStreamInfo): String =
        buildSubtitleVttUrl(
            serverUrl = currentSession.serverUrl,
            itemId = itemId,
            mediaSourceId = mediaSourceId,
            streamIndex = stream.index,
            accessToken = currentSession.accessToken,
        )

    fun imageUrl(itemId: String, type: String, tag: String?, maxWidth: Int): String {
        val base = currentSession.serverUrl.trimEnd('/')
        val tagPart = tag?.takeIf { it.isNotBlank() }?.let { "&tag=${enc(it)}" }.orEmpty()
        return "$base/Items/${enc(itemId)}/Images/$type?maxWidth=$maxWidth&quality=85$tagPart"
    }

    fun personImageUrl(personId: String, tag: String? = null): String =
        buildPersonImageUrl(
            serverUrl = currentSession.serverUrl,
            personId = personId,
            tag = tag,
        )

    fun chapterImageUrl(itemId: String, chapterIndex: Int, tag: String?): String {
        val base = currentSession.serverUrl.trimEnd('/')
        val tagPart = tag?.takeIf { it.isNotBlank() }?.let { "&tag=${enc(it)}" }.orEmpty()
        return "$base/Items/${enc(itemId)}/Images/Chapter/$chapterIndex?maxWidth=320&quality=85$tagPart"
    }

    fun trickplayTileUrl(
        itemId: String,
        mediaSourceId: String,
        width: Int,
        tileIndex: Int,
    ): String = buildTrickplayTileUrl(
        serverUrl = currentSession.serverUrl,
        itemId = itemId,
        mediaSourceId = mediaSourceId,
        width = width,
        tileIndex = tileIndex,
        accessToken = currentSession.accessToken,
    )

    internal fun mapMediaStream(s: JfMediaStreamDto): MediaStreamInfo = MediaStreamInfo(
        index = s.index,
        type = s.type,
        codec = s.codec.orEmpty(),
        language = s.language.orEmpty(),
        displayTitle = s.displayTitle.orEmpty(),
        isDefault = s.isDefault,
        isForced = s.isForced,
        isExternal = s.isExternal,
        isTextSubtitle = s.isTextSubtitleStream,
        deliveryUrl = s.deliveryUrl,
        width = s.width,
        height = s.height,
        channels = s.channels,
        channelLayout = s.channelLayout,
        videoRange = s.videoRange,
        videoRangeType = s.videoRangeType,
        profile = s.profile,
    )

    internal fun mapMediaSource(dto: JfMediaSourceDto, fallbackId: String): MediaSourceInfo {
        val videoStream = dto.mediaStreams.firstOrNull { it.type.equals("Video", ignoreCase = true) }
        val audioStream = dto.mediaStreams.firstOrNull {
            it.type.equals("Audio", ignoreCase = true) && it.isDefault
        } ?: dto.mediaStreams.firstOrNull { it.type.equals("Audio", ignoreCase = true) }

        val mappedStreams = dto.mediaStreams.map { mapMediaStream(it) }
        return MediaSourceInfo(
            id = dto.id?.takeIf { it.isNotBlank() } ?: fallbackId,
            name = dto.name?.trim().orEmpty(),
            container = dto.container,
            sizeBytes = dto.size,
            runtimeTicks = dto.runTimeTicks,
            bitrate = dto.bitrate,
            videoCodec = videoStream?.codec,
            audioCodec = audioStream?.codec,
            width = videoStream?.width,
            height = videoStream?.height,
            streams = mappedStreams,
        )
    }

    private fun mapTrickplay(
        raw: JfBaseItemDto,
        preferredMediaSourceId: String,
        preferredWidth: Int = 320,
    ): TrickplayInfo? {
        if (raw.trickplay.isEmpty() || raw.id.isBlank()) return null
        val entry = raw.trickplay[preferredMediaSourceId]?.takeIf { it.isNotEmpty() }?.let {
            preferredMediaSourceId to it
        } ?: raw.trickplay[raw.id]?.takeIf { it.isNotEmpty() }?.let {
            raw.id to it
        } ?: raw.trickplay.entries.firstOrNull { it.key.isNotBlank() && it.value.isNotEmpty() }?.let {
            it.key to it.value
        } ?: return null

        val (chosenMsId, widthsMap) = entry
        val candidates = widthsMap.mapNotNull { (key, meta) ->
            val w = meta.width.takeIf { it > 0 } ?: key.toIntOrNull() ?: return@mapNotNull null
            if (meta.height <= 0 || meta.tileWidth <= 0 || meta.tileHeight <= 0 ||
                meta.thumbnailCount <= 0 || meta.interval <= 0
            ) {
                return@mapNotNull null
            }
            meta.copy(width = w)
        }
        val best = candidates.minWithOrNull(
            compareBy<JfTrickplayResolutionDto>({ abs(it.width - preferredWidth) }, { -it.width }),
        ) ?: return null

        val itemId = raw.id
        val msId = chosenMsId.trim().ifBlank { preferredMediaSourceId }
        return TrickplayInfo(
            itemId = itemId,
            mediaSourceId = msId,
            width = best.width,
            height = best.height,
            tileWidth = best.tileWidth,
            tileHeight = best.tileHeight,
            thumbnailCount = best.thumbnailCount,
            intervalMs = best.interval,
            tileUrlBuilder = { tileIdx -> trickplayTileUrl(itemId, msId, best.width, tileIdx) },
        )
    }

    internal fun mapItem(raw: JfBaseItemDto): MediaItem {
        val mappedSources = raw.mediaSources.map { mapMediaSource(it, raw.id) }
        val primarySource = mappedSources.firstOrNull()
        val chosenMsId = primarySource?.id ?: raw.id
        val fallbackStreams = if (primarySource == null && raw.mediaStreams.isNotEmpty()) {
            raw.mediaStreams.map { mapMediaStream(it) }
        } else {
            emptyList()
        }
        val effectiveStreams = primarySource?.streams?.ifEmpty { fallbackStreams } ?: fallbackStreams
        val fallbackVideo = effectiveStreams.firstOrNull { it.type.equals("Video", ignoreCase = true) }
        val fallbackAudio = effectiveStreams.firstOrNull {
            it.type.equals("Audio", ignoreCase = true) && it.isDefault
        } ?: effectiveStreams.firstOrNull { it.type.equals("Audio", ignoreCase = true) }

        val chapters = raw.chapters.mapIndexedNotNull { idx, ch ->
            if (ch.startPositionTicks < 0L) return@mapIndexedNotNull null
            val imgUrl = ch.imageTag?.takeIf { it.isNotBlank() }?.let { tag ->
                chapterImageUrl(raw.id, idx, tag)
            }
            MediaChapter(
                index = idx,
                name = ch.name?.trim()?.takeIf { it.isNotEmpty() } ?: "Chapter ${idx + 1}",
                startMs = Formatters.ticksToMs(ch.startPositionTicks),
                imageUrl = imgUrl,
            )
        }.sortedBy { it.startMs }

        val trickplay = mapTrickplay(raw, chosenMsId)

        val posterUrl = when {
            raw.imageTags["Primary"] != null -> imageUrl(raw.id, "Primary", raw.imageTags["Primary"], 360)
            !raw.seriesId.isNullOrBlank() && !raw.seriesPrimaryImageTag.isNullOrBlank() ->
                imageUrl(raw.seriesId, "Primary", raw.seriesPrimaryImageTag, 360)
            else -> null
        }

        val backdropUrl = when {
            raw.backdropImageTags.isNotEmpty() -> imageUrl(raw.id, "Backdrop", raw.backdropImageTags.first(), 960)
            !raw.parentBackdropItemId.isNullOrBlank() && raw.parentBackdropImageTags.isNotEmpty() ->
                imageUrl(raw.parentBackdropItemId, "Backdrop", raw.parentBackdropImageTags.first(), 960)
            raw.imageTags["Primary"] != null -> imageUrl(raw.id, "Primary", raw.imageTags["Primary"], 960)
            else -> null
        }

        val thumbUrl = when {
            raw.imageTags["Thumb"] != null -> imageUrl(raw.id, "Thumb", raw.imageTags["Thumb"], 480)
            raw.type.equals("Episode", ignoreCase = true) && raw.imageTags["Primary"] != null ->
                imageUrl(raw.id, "Primary", raw.imageTags["Primary"], 480)
            else -> backdropUrl ?: posterUrl
        }

        val logoUrl = resolveLogoUrl(
            serverUrl = currentSession.serverUrl,
            itemId = raw.id,
            itemType = raw.type,
            imageTags = raw.imageTags,
            parentLogoItemId = raw.parentLogoItemId,
            parentLogoImageTag = raw.parentLogoImageTag,
            seriesId = raw.seriesId,
        )

        val people = raw.people.mapNotNull { person ->
            val cleanName = person.name.trim()
            if (cleanName.isEmpty()) return@mapNotNull null
            val cleanId = person.id.trim()
            val photoUrl = if (cleanId.isNotEmpty() && currentSession.serverUrl.isNotBlank()) {
                personImageUrl(cleanId, person.primaryImageTag)
            } else {
                null
            }
            PersonCredit(
                id = cleanId,
                name = cleanName,
                role = person.role?.trim()?.takeIf { it.isNotEmpty() },
                type = person.type.trim().ifEmpty { "Actor" },
                imageUrl = photoUrl,
            )
        }

        val studios = raw.studios
            .map { it.name.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        val taglines = raw.taglines
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val remoteTrailerUrls = raw.remoteTrailers
            .mapNotNull { it.url?.trim()?.takeIf { u -> u.isNotEmpty() } }
            .distinct()

        return MediaItem(
            id = raw.id,
            name = raw.name.ifBlank { "Untitled" },
            type = raw.type,
            overview = raw.overview?.trim()?.takeIf { it.isNotEmpty() },
            productionYear = raw.productionYear,
            communityRating = raw.communityRating,
            officialRating = raw.officialRating?.trim()?.takeIf { it.isNotEmpty() },
            runtimeTicks = raw.runTimeTicks ?: primarySource?.runtimeTicks,
            playbackPositionTicks = raw.userData?.playbackPositionTicks ?: 0L,
            played = raw.userData?.played ?: false,
            seriesId = raw.seriesId,
            seriesName = raw.seriesName,
            seasonId = raw.seasonId,
            seasonName = raw.seasonName,
            parentIndexNumber = raw.parentIndexNumber,
            indexNumber = raw.indexNumber,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            thumbUrl = thumbUrl,
            logoUrl = logoUrl,
            mediaSourceId = chosenMsId,
            container = primarySource?.container,
            videoCodec = primarySource?.videoCodec ?: fallbackVideo?.codec?.takeIf { it.isNotBlank() },
            audioCodec = primarySource?.audioCodec ?: fallbackAudio?.codec?.takeIf { it.isNotBlank() },
            width = primarySource?.width ?: fallbackVideo?.width,
            height = primarySource?.height ?: fallbackVideo?.height,
            genres = raw.genres,
            streams = effectiveStreams,
            mediaSources = mappedSources,
            chapters = chapters,
            trickplay = trickplay,
            criticRating = raw.criticRating,
            taglines = taglines,
            people = people,
            studios = studios,
            childCount = raw.childCount,
            recursiveItemCount = raw.recursiveItemCount,
            sizeBytes = primarySource?.sizeBytes,
            remoteTrailerUrls = remoteTrailerUrls,
            filePath = raw.path?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    // ------------------------------------------------------------------ Internal HTTP

    private suspend fun <T> executeJson(
        method: String,
        path: String,
        bodyJson: String? = null,
        baseUrl: String = currentSession.serverUrl,
        includeToken: Boolean = true,
        deviceId: String = currentSession.deviceId,
        serializer: KSerializer<T>,
    ): JfResult<T> {
        return when (val raw = executeRaw(baseUrl, method, path, bodyJson, includeToken, deviceId)) {
            is JfResult.Err -> raw
            is JfResult.Ok -> {
                runCatching { json.decodeFromString(serializer, raw.data) }.fold(
                    onSuccess = { JfResult.Ok(it, raw.statusCode) },
                    onFailure = { JfResult.Err(raw.statusCode, "Invalid Jellyfin JSON: ${it.message}") },
                )
            }
        }
    }

    private suspend fun executeEmpty(
        method: String,
        path: String,
        bodyJson: String? = null,
    ): JfResult<Unit> {
        return when (
            val raw = executeRaw(
                baseUrl = currentSession.serverUrl,
                method = method,
                path = path,
                bodyJson = bodyJson,
                includeToken = true,
                deviceId = currentSession.deviceId,
            )
        ) {
            is JfResult.Err -> raw
            is JfResult.Ok -> JfResult.Ok(Unit, raw.statusCode)
        }
    }

    private suspend fun executeRaw(
        baseUrl: String,
        method: String,
        path: String,
        bodyJson: String?,
        includeToken: Boolean,
        deviceId: String,
    ): JfResult<String> = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        if (cleanBase.isEmpty()) {
            return@withContext JfResult.Err(0, "Missing Jellyfin server URL")
        }
        val url = "$cleanBase$path"
        val reqBody = when {
            bodyJson != null -> bodyJson.toRequestBody(JSON_MEDIA_TYPE)
            method == "POST" || method == "PUT" -> ByteArray(0).toRequestBody(null)
            else -> null
        }
        val token = if (includeToken) currentSession.accessToken else null
        val req = Request.Builder()
            .url(url)
            .header("Authorization", buildAuthHeader(deviceId = deviceId, token = token))
            .header("Accept", "application/json")
            .method(method, reqBody)
            .build()

        try {
            val response = httpClient.newCall(req).awaitResponse()
            response.use { resp ->
                val text = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    JfResult.Ok(text, resp.code)
                } else {
                    JfResult.Err(
                        statusCode = resp.code,
                        message = text.trim().take(200).ifBlank { "Jellyfin HTTP ${resp.code}" },
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            JfResult.Err(0, e.message ?: "Cannot reach Jellyfin server")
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
        const val CLIENT_NAME = "Jellyfin Projector TV"
        internal const val PLAYBACK_CACHE_TTL_MS = 60_000L
        private const val PLAYBACK_CACHE_MAX_ENTRIES = 24
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        internal const val HOME_ITEM_FIELDS =
            "Overview,MediaSources,MediaStreams,Genres,OfficialRating,CommunityRating,CriticRating,Taglines,RemoteTrailers"

        internal const val DETAIL_ITEM_FIELDS =
            "Overview,People,Genres,Studios,Taglines,MediaSources,MediaStreams," +
                "OfficialRating,CommunityRating,CriticRating,ProductionYear," +
                "RunTimeTicks,Path,DateCreated,ChildCount,RecursiveItemCount,Chapters,Trickplay,RemoteTrailers"

        private fun enc(raw: String): String = URLEncoder.encode(raw, "UTF-8")

        fun buildPersonImageUrl(
            serverUrl: String,
            personId: String,
            tag: String? = null,
            fillWidth: Int = 240,
            quality: Int = 85,
        ): String {
            val base = serverUrl.trim().trimEnd('/')
            val tagPart = tag?.trim()?.takeIf { it.isNotEmpty() }?.let { "&tag=${enc(it)}" }.orEmpty()
            return "$base/Items/${enc(personId)}/Images/Primary?fillWidth=$fillWidth&quality=$quality$tagPart"
        }

        /**
         * Query-string auth for URLs handed to ExoPlayer / Coil. Jellyfin 10.9+ (and 12.x, which
         * rejects the legacy `api_key` with HTTP 401 on HLS/Trickplay) reads `ApiKey`; older servers
         * read `api_key`, so both are sent.
         */
        fun authQuery(accessToken: String): String {
            val tok = enc(accessToken)
            return "ApiKey=$tok&api_key=$tok"
        }

        fun buildDirectPlayUrl(
            serverUrl: String,
            itemId: String,
            mediaSourceId: String,
            accessToken: String,
        ): String {
            val base = serverUrl.trim().trimEnd('/')
            return "$base/Videos/${enc(itemId)}/stream?Static=true&MediaSourceId=${enc(mediaSourceId)}&${authQuery(accessToken)}"
        }

        fun buildHlsFallbackUrl(
            serverUrl: String,
            itemId: String,
            mediaSourceId: String,
            playSessionId: String,
            deviceId: String,
            accessToken: String,
            audioStreamIndex: Int? = null,
            maxBitrate: Long = 20_000_000L,
            maxWidth: Int? = null,
            audioBitrate: Long = 384_000L,
        ): String {
            val base = serverUrl.trim().trimEnd('/')
            val safeMaxBitrate = maxBitrate.coerceAtLeast(500_000L)
            val effAudioBitrate = audioBitrate.coerceAtLeast(64_000L).coerceAtMost((safeMaxBitrate / 4L).coerceAtLeast(64_000L))
            val videoBitrate = (safeMaxBitrate - effAudioBitrate).coerceAtLeast(300_000L)
            return buildString {
                append("$base/Videos/${enc(itemId)}/master.m3u8")
                append("?MediaSourceId=").append(enc(mediaSourceId))
                append("&VideoCodec=h264")
                append("&AudioCodec=aac")
                append("&VideoBitrate=").append(videoBitrate)
                append("&AudioBitrate=").append(effAudioBitrate)
                append("&TranscodingMaxAudioChannels=2")
                append("&SegmentContainer=ts")
                append("&SegmentLength=6")
                append("&MinSegments=2")
                append("&PlaySessionId=").append(enc(playSessionId))
                append("&DeviceId=").append(enc(deviceId))
                append("&RequireAvc=false")
                append("&EnableAudioVbrEncoding=true")
                if (maxWidth != null && maxWidth > 0) {
                    append("&MaxWidth=").append(maxWidth)
                }
                if (audioStreamIndex != null) {
                    append("&AudioStreamIndex=").append(audioStreamIndex)
                }
                append("&").append(authQuery(accessToken))
            }
        }

        fun buildSubtitleVttUrl(
            serverUrl: String,
            itemId: String,
            mediaSourceId: String,
            streamIndex: Int,
            accessToken: String,
        ): String {
            val base = serverUrl.trim().trimEnd('/')
            return "$base/Videos/${enc(itemId)}/${enc(mediaSourceId)}/Subtitles/$streamIndex/0/Stream.vtt?${authQuery(accessToken)}"
        }

        fun buildTrickplayTileUrl(
            serverUrl: String,
            itemId: String,
            mediaSourceId: String,
            width: Int,
            tileIndex: Int,
            accessToken: String,
        ): String {
            val base = serverUrl.trim().trimEnd('/')
            return "$base/Videos/${enc(itemId)}/Trickplay/$width/$tileIndex.jpg?mediaSourceId=${enc(mediaSourceId)}&${authQuery(accessToken)}"
        }

        fun resolveLogoUrl(
            serverUrl: String,
            itemId: String,
            itemType: String,
            imageTags: Map<String, String>,
            parentLogoItemId: String?,
            parentLogoImageTag: String?,
            seriesId: String?,
            maxWidth: Int = 600,
            quality: Int = 90,
        ): String? {
            val base = serverUrl.trim().trimEnd('/')
            if (base.isEmpty()) return null

            fun logoEndpoint(targetId: String, tag: String?): String {
                val tagPart = tag?.trim()?.takeIf { it.isNotEmpty() }?.let { "tag=${enc(it)}&" }.orEmpty()
                return "$base/Items/${enc(targetId)}/Images/Logo?${tagPart}maxWidth=$maxWidth&quality=$quality"
            }

            val ownLogoTag = imageTags["Logo"]?.trim()?.takeIf { it.isNotEmpty() }
            if (ownLogoTag != null && itemId.isNotBlank()) {
                return logoEndpoint(itemId, ownLogoTag)
            }

            val parentId = parentLogoItemId?.trim()?.takeIf { it.isNotEmpty() }
            val parentTag = parentLogoImageTag?.trim()?.takeIf { it.isNotEmpty() }
            if (parentId != null && parentTag != null) {
                return logoEndpoint(parentId, parentTag)
            }

            val cleanSeriesId = seriesId?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanSeriesId != null && parentTag != null) {
                return logoEndpoint(cleanSeriesId, parentTag)
            }

            if (itemType.equals("Episode", ignoreCase = true) && cleanSeriesId != null) {
                return logoEndpoint(cleanSeriesId, null)
            }

            return null
        }
    }
}

/** One `/Movies/Recommendations` category after item mapping (kept free of serialization for unit tests). */
internal data class RawRecommendationCategory(
    val recommendationType: String?,
    val baselineItemName: String?,
    val categoryId: String?,
    val items: List<MediaItem>,
)

/**
 * Human titles for Jellyfin `RecommendationType` values, matching jellyfin-web wording.
 */
internal fun buildRecommendationRowTitle(recommendationType: String?, baselineItemName: String?): String {
    val baseline = baselineItemName?.trim().orEmpty()
    if (baseline.isEmpty()) return "Recommended For You"
    return when (recommendationType?.trim()) {
        "SimilarToRecentlyPlayed" -> "Because You Watched $baseline"
        "SimilarToLikedItem" -> "Because You Liked $baseline"
        "HasDirectorFromRecentlyPlayed", "HasLikedDirector" -> "Directed by $baseline"
        "HasActorFromRecentlyPlayed", "HasLikedActor" -> "Starring $baseline"
        else -> "Recommended: $baseline"
    }
}

/**
 * Maps Jellyfin recommendation categories into Home rows: drops empty categories, de-duplicates
 * items inside each row, and de-duplicates identical row titles.
 */
internal fun buildRecommendationRows(categories: List<RawRecommendationCategory>): List<HomeRecommendationRow> {
    val seenTitles = HashSet<String>()
    return categories.mapIndexedNotNull { idx, cat ->
        val items = cat.items.distinctBy { it.id }
        if (items.isEmpty()) return@mapIndexedNotNull null
        val title = buildRecommendationRowTitle(cat.recommendationType, cat.baselineItemName)
        if (!seenTitles.add(title.lowercase())) return@mapIndexedNotNull null
        val id = cat.categoryId?.trim()?.takeIf { it.isNotEmpty() } ?: "rec$idx"
        HomeRecommendationRow(id = "${cat.recommendationType.orEmpty()}_$id", title = title, items = items)
    }
}

/**
 * The curated Top Rated row is a fallback: it is shown only when Jellyfin returned no
 * personal recommendations (e.g. a fresh account with little watch history).
 */
internal fun selectTopRatedDiscoveryRow(
    recommendations: List<HomeRecommendationRow>,
    topRated: List<MediaItem>,
): List<MediaItem> =
    if (recommendations.isEmpty()) topRated.distinctBy { it.id } else emptyList()
