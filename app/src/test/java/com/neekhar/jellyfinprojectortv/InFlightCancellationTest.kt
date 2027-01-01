package com.neekhar.jellyfinprojectortv

import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

class InFlightCancellationTest {
    // Force nested resumes on the cancelling stack, even when Unconfined would queue them.
    private val inlineDispatcher = object : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
    }

    @Test(timeout = 3000)
    fun activeWaiterRetriesInlineWhenPlayerLeaves() = runBlocking {
        val client = JellyfinApiClient(OkHttpClient())
        val requests = object : HashMap<String, CompletableDeferred<String>>() {
            override fun get(key: String): CompletableDeferred<String>? {
                // Fail immediately on a stale lookup instead of spinning on the test thread.
                return super.get(key)?.also { check(!it.isCancelled) }
            }
        }
        val player = launch(inlineDispatcher) {
            client.dedupeInFlight(requests, "episode") { awaitCancellation() }
        }
        val response = CompletableDeferred<String>()
        var loads = 0
        val detail = async(inlineDispatcher) {
            client.dedupeInFlight(requests, "episode") {
                loads++
                response.await()
            }
        }
        assertEquals(0, loads)
        player.cancel()
        assertEquals(1, loads)
        // The original creator's finally must leave the replacement registered.
        assertTrue(requests.containsKey("episode"))
        response.complete("fresh")
        assertEquals("fresh", detail.await())
        assertTrue(requests.isEmpty())
    }

    @Test(timeout = 3000)
    fun cancelledEntryIsReplacedOnLookup() = runBlocking {
        val client = JellyfinApiClient(OkHttpClient())
        val stale = CompletableDeferred<String>().apply { cancel() }
        val requests = object : HashMap<String, CompletableDeferred<String>>() {
            var sawStale = false
            override fun get(key: String): CompletableDeferred<String>? = super.get(key).also {
                if (it === stale) {
                    check(!sawStale) { "Retried the same cancelled request" }
                    sawStale = true
                }
            }
        }
        requests["episode"] = stale
        assertEquals("fresh", client.dedupeInFlight(requests, "episode") { "fresh" })
        assertTrue(requests.isEmpty())
    }
}
