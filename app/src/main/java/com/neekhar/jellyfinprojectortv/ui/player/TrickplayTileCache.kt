package com.neekhar.jellyfinprojectortv.ui.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.neekhar.jellyfinprojectortv.data.jellyfin.TrickplayInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Bounded LRU capacity tuned for Lumio Arc 7 (Mali-G52 / modest TV RAM): 4 preloaded + 1 hysteresis slot. */
internal const val TRICKPLAY_DEFAULT_MAX_TILES = 5

/**
 * Computes the priority-ordered Trickplay sprite sheet indices to eagerly preload around [anchorTileIndex]:
 * current sheet first (instant ±10s seek), then +1 (forward playback/seek), -1 (backward seek),
 * and +2 (ahead of forward scrubbing). Clamped to `[0, tileCount)`.
 */
internal fun computeTrickplayPreloadIndices(
    anchorTileIndex: Int,
    tileCount: Int,
): List<Int> {
    if (tileCount <= 0) return emptyList()
    val clamped = anchorTileIndex.coerceIn(0, tileCount - 1)
    return listOf(clamped, clamped + 1, clamped - 1, clamped + 2)
        .filter { it in 0 until tileCount }
        .distinct()
}

/**
 * Pure-JVM bounded access-order LRU store with concurrent in-flight deduplication and
 * priority sliding-window preloading. Shared by [TrickplayTileCache] and unit tests.
 */
internal class TrickplayTileStore<T : Any>(
    private val maxTiles: Int = TRICKPLAY_DEFAULT_MAX_TILES,
    private val isEntryValid: (T) -> Boolean = { true },
    private val fetcher: suspend (tileIndex: Int, url: String) -> T?,
) {
    private val lock = Any()
    private val cache = LinkedHashMap<Int, T>(maxTiles + 1, 0.75f, true)
    private val inFlight = mutableMapOf<Int, CompletableDeferred<T?>>()

    fun getCached(tileIndex: Int): T? = synchronized(lock) {
        val value = cache[tileIndex] ?: return@synchronized null
        if (isEntryValid(value)) {
            value
        } else {
            cache.remove(tileIndex)
            null
        }
    }

    internal fun cachedTileIndices(): Set<Int> = synchronized(lock) {
        cache.keys.toSet()
    }

    suspend fun loadTile(tileIndex: Int, url: String): T? {
        while (true) {
            getCached(tileIndex)?.let { return it }

            val existing: CompletableDeferred<T?>?
            val created: CompletableDeferred<T?>?
            synchronized(lock) {
                val cached = cache[tileIndex]
                if (cached != null) {
                    if (isEntryValid(cached)) {
                        return cached
                    } else {
                        cache.remove(tileIndex)
                    }
                }
                existing = inFlight[tileIndex]
                if (existing != null) {
                    created = null
                } else {
                    created = CompletableDeferred()
                    inFlight[tileIndex] = created
                }
            }

            if (existing != null) {
                try {
                    return existing.await()
                } catch (_: CancellationException) {
                    // If our own coroutine was cancelled, propagate; if only the original loader
                    // was cancelled (e.g. preload window shifted), retry cleanly.
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }

            val deferred = created!!
            return try {
                val decoded = fetcher(tileIndex, url)
                synchronized(lock) {
                    if (decoded != null && isEntryValid(decoded)) {
                        cache[tileIndex] = decoded
                        evictOverflowLocked()
                    }
                    if (inFlight[tileIndex] === deferred) {
                        inFlight.remove(tileIndex)
                    }
                }
                deferred.complete(decoded)
                decoded
            } catch (e: CancellationException) {
                synchronized(lock) {
                    if (inFlight[tileIndex] === deferred) {
                        inFlight.remove(tileIndex)
                    }
                }
                deferred.cancel()
                throw e
            } catch (_: Exception) {
                synchronized(lock) {
                    if (inFlight[tileIndex] === deferred) {
                        inFlight.remove(tileIndex)
                    }
                }
                deferred.complete(null)
                null
            }
        }
    }

    /**
     * Eagerly preloads the sliding window of sprite sheets around [anchorTileIndex] in priority order.
     * Already-cached tiles are touched in the LRU without hitting the network.
     */
    suspend fun preloadWindow(trickplay: TrickplayInfo, anchorTileIndex: Int) {
        val indices = computeTrickplayPreloadIndices(anchorTileIndex, trickplay.tileCount)
        for (idx in indices) {
            currentCoroutineContext().ensureActive()
            if (getCached(idx) != null) continue
            val url = trickplay.tileUrl(idx) ?: continue
            loadTile(idx, url)
        }
    }

    fun clear() {
        synchronized(lock) {
            cache.clear()
            inFlight.values.forEach { it.cancel() }
            inFlight.clear()
        }
    }

    private fun evictOverflowLocked() {
        val limit = maxTiles.coerceAtLeast(1)
        val iter = cache.entries.iterator()
        while (cache.size > limit && iter.hasNext()) {
            iter.next()
            iter.remove()
        }
    }
}

/**
 * Memory-safe LRU cache for Jellyfin Trickplay sprite sheet tiles.
 * Eagerly preloads and decodes (RGB_565) a bounded sliding window around the current playback
 * position so ±10s seeks and scrubbing render preview frames synchronously (0 ms wait).
 */
class TrickplayTileCache(
    private val httpClient: OkHttpClient,
    private val authHeaderProvider: () -> String,
    maxTiles: Int = TRICKPLAY_DEFAULT_MAX_TILES,
) {
    private val store = TrickplayTileStore<Bitmap>(
        maxTiles = maxTiles,
        isEntryValid = { !it.isRecycled },
        fetcher = { _, url ->
            withContext(Dispatchers.IO) {
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", authHeaderProvider())
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val bytes = resp.body?.bytes() ?: return@withContext null
                    val opts = BitmapFactory.Options().apply {
                        // Trickplay sprites are opaque JPEGs; RGB_565 halves RAM and speeds up Mali-G52 uploads.
                        inPreferredConfig = Bitmap.Config.RGB_565
                    }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                }
            }
        },
    )

    fun getCached(tileIndex: Int): Bitmap? = store.getCached(tileIndex)

    suspend fun loadTile(tileIndex: Int, url: String): Bitmap? = store.loadTile(tileIndex, url)

    suspend fun preloadWindow(trickplay: TrickplayInfo, anchorTileIndex: Int) {
        store.preloadWindow(trickplay, anchorTileIndex)
    }

    fun clear() = store.clear()
}
