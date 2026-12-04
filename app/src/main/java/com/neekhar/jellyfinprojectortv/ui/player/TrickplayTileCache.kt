package com.neekhar.jellyfinprojectortv.ui.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Memory-safe LRU cache for Jellyfin Trickplay sprite sheet tiles.
 * Deduplicates concurrent requests for the same tile index and evicts cleanly on item change.
 */
class TrickplayTileCache(
    private val httpClient: OkHttpClient,
    private val authHeaderProvider: () -> String,
    maxTiles: Int = 12,
) {
    private val lock = Any()
    private val cache = object : LruCache<Int, Bitmap>(maxTiles) {}
    private val inFlight = mutableMapOf<Int, CompletableDeferred<Bitmap?>>()

    fun getCached(tileIndex: Int): Bitmap? = synchronized(lock) {
        val bmp = cache.get(tileIndex)
        if (bmp != null && !bmp.isRecycled) bmp else null
    }

    suspend fun loadTile(tileIndex: Int, url: String): Bitmap? {
        getCached(tileIndex)?.let { return it }

        val existing: CompletableDeferred<Bitmap?>?
        val created: CompletableDeferred<Bitmap?>?
        synchronized(lock) {
            val cached = cache.get(tileIndex)
            if (cached != null && !cached.isRecycled) return cached
            existing = inFlight[tileIndex]
            if (existing != null) {
                created = null
            } else {
                created = CompletableDeferred()
                inFlight[tileIndex] = created
            }
        }

        if (existing != null) {
            return runCatching { existing.await() }.getOrNull()
        }

        val deferred = created!!
        return try {
            val decoded = withContext(Dispatchers.IO) {
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", authHeaderProvider())
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val bytes = resp.body?.bytes() ?: return@withContext null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }
            synchronized(lock) {
                if (decoded != null) {
                    cache.put(tileIndex, decoded)
                }
                inFlight.remove(tileIndex)
            }
            deferred.complete(decoded)
            decoded
        } catch (e: CancellationException) {
            synchronized(lock) { inFlight.remove(tileIndex) }
            deferred.cancel()
            throw e
        } catch (_: Exception) {
            synchronized(lock) { inFlight.remove(tileIndex) }
            deferred.complete(null)
            null
        }
    }

    fun clear() {
        synchronized(lock) {
            cache.evictAll()
            inFlight.values.forEach { it.cancel() }
            inFlight.clear()
        }
    }
}
