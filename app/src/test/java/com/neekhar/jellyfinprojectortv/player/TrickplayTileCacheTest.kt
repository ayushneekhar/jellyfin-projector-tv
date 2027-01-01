package com.neekhar.jellyfinprojectortv.player

import com.neekhar.jellyfinprojectortv.data.jellyfin.TrickplayInfo
import com.neekhar.jellyfinprojectortv.ui.player.TRICKPLAY_DEFAULT_MAX_TILES
import com.neekhar.jellyfinprojectortv.ui.player.TrickplayTileStore
import com.neekhar.jellyfinprojectortv.ui.player.computeTrickplayPreloadIndices
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class TrickplayTileCacheTest {

    private fun sampleTrickplay(thumbnailCount: Int = 750): TrickplayInfo = TrickplayInfo(
        itemId = "item1",
        mediaSourceId = "ms1",
        width = 320,
        height = 180,
        tileWidth = 10,
        tileHeight = 10,
        thumbnailCount = thumbnailCount,
        intervalMs = 10_000,
        tileUrlBuilder = { idx -> "http://jf/Videos/item1/Trickplay/320/$idx.jpg" },
    )

    @Test
    fun `TrickplayInfo computes tileCount, tileIndexForPosition, and bounded tileUrl`() {
        val info = sampleTrickplay(thumbnailCount = 250) // 3 tiles: 0, 1, 2
        assertEquals(100, info.thumbnailsPerTile)
        assertEquals(3, info.tileCount)
        assertEquals(0, info.tileIndexForPosition(0L))
        assertEquals(1, info.tileIndexForPosition(1_000_000L))
        assertEquals(2, info.tileIndexForPosition(2_490_000L))
        assertEquals("http://jf/Videos/item1/Trickplay/320/2.jpg", info.tileUrl(2))
        assertNull(info.tileUrl(-1))
        assertNull(info.tileUrl(3))
    }

    @Test
    fun `computeTrickplayPreloadIndices prioritizes current, next, prev, then next+1`() {
        assertEquals(emptyList<Int>(), computeTrickplayPreloadIndices(0, tileCount = 0))
        assertEquals(listOf(0), computeTrickplayPreloadIndices(0, tileCount = 1))
        assertEquals(listOf(0, 1, 2), computeTrickplayPreloadIndices(0, tileCount = 8))
        assertEquals(listOf(3, 4, 2, 5), computeTrickplayPreloadIndices(3, tileCount = 8))
        assertEquals(listOf(7, 6), computeTrickplayPreloadIndices(7, tileCount = 8))
        // Out-of-range anchors clamp safely
        assertEquals(listOf(0, 1, 2), computeTrickplayPreloadIndices(-5, tileCount = 8))
        assertEquals(listOf(7, 6), computeTrickplayPreloadIndices(99, tileCount = 8))
    }

    @Test
    fun `preloadWindow eagerly fetches sliding window in priority order and evicts bounded LRU`() = runBlocking {
        assertEquals(5, TRICKPLAY_DEFAULT_MAX_TILES)
        val info = sampleTrickplay(thumbnailCount = 800) // 8 tiles: 0..7
        val fetchedOrder = mutableListOf<Int>()
        val store = TrickplayTileStore<String>(
            maxTiles = TRICKPLAY_DEFAULT_MAX_TILES,
            fetcher = { idx, url ->
                fetchedOrder += idx
                "sheet-$idx@$url"
            },
        )

        // Start playback at tile 0 -> preloads 0, 1, 2 in priority order
        store.preloadWindow(info, anchorTileIndex = 0)
        assertEquals(listOf(0, 1, 2), fetchedOrder)
        // Synchronous 0ms hit for ±10s seek inside current or adjacent tile
        assertNotNull(store.getCached(0))
        assertNotNull(store.getCached(1))
        assertNotNull(store.getCached(2))

        // Advance playback to tile 1 -> tiles 1, 2, 0 already cached; only tile 3 is fetched
        fetchedOrder.clear()
        store.preloadWindow(info, anchorTileIndex = 1)
        assertEquals(listOf(3), fetchedOrder)
        assertEquals(setOf(0, 1, 2, 3), store.cachedTileIndices())

        // Scrub to tile 5 -> fetches 5, 6, 4, 7; bounded LRU caps total cached tiles to 5
        fetchedOrder.clear()
        store.preloadWindow(info, anchorTileIndex = 5)
        assertEquals(listOf(5, 6, 4, 7), fetchedOrder)
        assertTrue(store.cachedTileIndices().size <= TRICKPLAY_DEFAULT_MAX_TILES)
        assertNotNull(store.getCached(5))
        assertNotNull(store.getCached(6))
        assertNotNull(store.getCached(4))
        assertNotNull(store.getCached(7))

        // Clear on player exit releases all cached entries
        store.clear()
        assertTrue(store.cachedTileIndices().isEmpty())
        assertNull(store.getCached(5))
    }

    @Test
    fun `loadTile deduplicates concurrent requests for the same sheet`() = runBlocking {
        val calls = AtomicInteger(0)
        val store = TrickplayTileStore<String>(
            maxTiles = 4,
            fetcher = { idx, _ ->
                calls.incrementAndGet()
                delay(40)
                "sheet-$idx"
            },
        )

        val d1 = async { store.loadTile(2, "http://jf/2.jpg") }
        val d2 = async { store.loadTile(2, "http://jf/2.jpg") }
        assertEquals("sheet-2", d1.await())
        assertEquals("sheet-2", d2.await())
        assertEquals(1, calls.get())
    }
}
