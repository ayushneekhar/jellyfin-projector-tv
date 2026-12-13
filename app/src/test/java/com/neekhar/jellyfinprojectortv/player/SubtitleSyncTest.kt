package com.neekhar.jellyfinprojectortv.player

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.neekhar.jellyfinprojectortv.core.storage.PcApiConfig
import com.neekhar.jellyfinprojectortv.core.storage.SessionStore
import com.neekhar.jellyfinprojectortv.data.subsync.PcApiSubsyncClient
import com.neekhar.jellyfinprojectortv.data.subsync.SubsyncResult
import com.neekhar.jellyfinprojectortv.ui.player.WebVttShifter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SubtitleSyncTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val sampleVtt = """
        WEBVTT
        Kind: captions

        NOTE Header comment should be ignored

        cue-1
        00:01.500 --> 00:04.000 align:start
        <i>Hello</i> there!

        00:00:10.000 --> 00:00:13.250
        General Kenobi.
        You are a <b>bold</b> one.

        00:00:11.000 --> 00:00:14.000
        Overlapping line &amp; check.
    """.trimIndent()

    @Test
    fun `WebVttShifter parses cues, strips tags, and performs zero-reload offset lookup`() {
        val cues = WebVttShifter.parseCues(sampleVtt)
        assertEquals(3, cues.size)
        assertEquals(1_500L, cues[0].startMs)
        assertEquals(4_000L, cues[0].endMs)
        assertEquals("Hello there!", cues[0].text)
        assertEquals("General Kenobi.\nYou are a bold one.", cues[1].text)
        assertEquals("Overlapping line & check.", cues[2].text)

        // With +2000ms delay (subtitles appear later), playback at 3500ms -> sourcePos 1500ms -> cue 1 active
        val delayed = WebVttShifter.activeCuesAt(cues, sourcePositionMs = 3_500L - 2_000L)
        assertEquals(1, delayed.size)
        assertEquals("Hello there!", delayed[0].text)

        // Before first cue or negative source position returns empty
        assertTrue(WebVttShifter.activeCuesAt(cues, sourcePositionMs = -500L).isEmpty())
        assertTrue(WebVttShifter.activeCuesAt(cues, sourcePositionMs = 1_499L).isEmpty())

        // Overlapping cues at 12000ms both returned in chronological order
        val overlap = WebVttShifter.activeCuesAt(cues, sourcePositionMs = 12_000L)
        assertEquals(2, overlap.size)
        assertEquals(10_000L, overlap[0].startMs)
        assertEquals(11_000L, overlap[1].startMs)
    }

    @Test
    fun `WebVttShifter handles edge cases - whitespace blank lines, Note IDs, entities, plain angle brackets, long cues, and dropped shifted cues`() {
        val trickyVtt =
            "WEBVTT\r\n   \r\nNOTE actual comment block\r\nignored line\r\n\t \r\n" +
                "Note1\r" +
                "00:00:01.000 --> 00:00:03.000\r" +
                "<c.yellow><i>&apos;Hi&apos; &#x2014; &#8230;</i></c> <sighs>\r\n" +
                "   \r\n" +
                "00:00:03.000 --> 00:00:05.000\n" +
                "<v Speaker>Adjacent cue</v>\n" +
                "  \t \n" +
                "00:00:10.000 --> 00:05:10.000\n" +
                "Long sign lasting 5 minutes"

        val cues = WebVttShifter.parseCues(trickyVtt)
        assertEquals(3, cues.size)
        // Note1 cue ID must NOT be dropped, numeric entities & &apos; decoded, <sighs> preserved
        assertEquals("'Hi' \u2014 \u2026 <sighs>", cues[0].text)
        assertEquals("Adjacent cue", cues[1].text)
        assertEquals("Long sign lasting 5 minutes", cues[2].text)

        // Half-open [startMs, endMs): at exact boundary 3000ms, ONLY cue 1 is active (no double-stack)
        val atBoundary = WebVttShifter.activeCuesAt(cues, sourcePositionMs = 3_000L)
        assertEquals(1, atBoundary.size)
        assertEquals("Adjacent cue", atBoundary[0].text)

        // Long 5-minute cue is still found past the old 60s cutoff (e.g. at 4m00s = 240_000ms)
        val atLongCue = WebVttShifter.activeCuesAt(cues, sourcePositionMs = 240_000L)
        assertEquals(1, atLongCue.size)
        assertEquals("Long sign lasting 5 minutes", atLongCue[0].text)

        // shiftVtt with -3000ms drops cue 0 (endMs = 3000 -> 0 <= 0) completely instead of clamping to 0..1ms
        val shifted = WebVttShifter.shiftVtt(trickyVtt, -3_000L)
        assertFalse(shifted.contains("Note1"))
        assertFalse(shifted.contains("<sighs>"))
        assertFalse(shifted.contains("00:00:00.001"))
        assertTrue(shifted.contains("00:00:00.000 --> 00:00:02.000"))
        assertTrue(shifted.contains("00:00:07.000 --> 00:05:07.000"))
    }

    @Test
    fun `WebVttShifter formats offset labels and cache-bust URLs cleanly`() {
        assertEquals("0.0s", WebVttShifter.formatOffsetLabel(0L))
        assertEquals("+0.1s", WebVttShifter.formatOffsetLabel(100L))
        assertEquals("-5.0s", WebVttShifter.formatOffsetLabel(-5_000L))
        assertEquals("+1.25s", WebVttShifter.formatOffsetLabel(1_250L))
        assertEquals("0.0s (0 ms)", WebVttShifter.formatOffsetDetailed(0L))
        assertEquals("-0.50s (-500 ms)", WebVttShifter.formatOffsetDetailed(-500L))

        assertEquals(
            "http://192.168.0.7:8096/sub.vtt?_cb=12345",
            WebVttShifter.withCacheBustQueryParam("http://192.168.0.7:8096/sub.vtt", 12345L),
        )
        assertEquals(
            "http://192.168.0.7:8096/sub.vtt?api_key=abc&_cb=999",
            WebVttShifter.withCacheBustQueryParam("http://192.168.0.7:8096/sub.vtt?api_key=abc&_cb=111", 999L),
        )
    }

    @Test
    fun `PcApiSubsyncClient normalizes URLs, attaches auth headers, and parses sync endpoints`() = runBlocking {
        assertEquals("https://api.neekhar.dev", PcApiSubsyncClient.normalizeBaseUrl("https://api.neekhar.dev/"))
        assertEquals("https://api.neekhar.dev", PcApiSubsyncClient.normalizeBaseUrl("https://api.neekhar.dev/pc"))
        assertEquals("https://api.neekhar.dev", PcApiSubsyncClient.normalizeBaseUrl("api.neekhar.dev/pc/api/"))
        assertEquals("", PcApiSubsyncClient.normalizeBaseUrl("   "))

        val seenHeaders = mutableListOf<String?>()
        val seenPaths = mutableListOf<String>()
        val okHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                seenPaths.add("${req.method} ${req.url.encodedPath}")
                seenHeaders.add(req.header("Authorization"))
                when {
                    req.url.encodedPath.endsWith("/subtitles/cues") -> jsonResponse(
                        chain,
                        200,
                        """{"ok":true,"itemId":"m1","subtitleIndex":3,"isExternal":true,"canWrite":true,"hasBackup":true}""",
                    )
                    req.url.encodedPath.endsWith("/subtitles/auto-sync") -> jsonResponse(
                        chain,
                        200,
                        """{"ok":true,"itemId":"m1","subtitleIndex":3,"offsetMs":1420,"offsetSeconds":1.42,"hasBackup":true}""",
                    )
                    req.url.encodedPath.endsWith("/subtitles/shift") -> jsonResponse(
                        chain,
                        200,
                        """{"ok":true,"itemId":"m1","subtitleIndex":3,"offsetMs":-500,"cuesShifted":120,"hasBackup":true}""",
                    )
                    req.url.encodedPath.endsWith("/subtitles/restore") -> jsonResponse(
                        chain,
                        200,
                        """{"ok":true,"itemId":"m1","subtitleIndex":3,"restored":true,"hasBackup":false}""",
                    )
                    else -> jsonResponse(chain, 404, """{"error":"not found"}""")
                }
            }
            .build()

        val client = PcApiSubsyncClient(okHttp)
        assertFalse(client.isConfigured)
        client.updateConfig(
            PcApiConfig(
                baseUrl = "https://api.neekhar.dev/pc",
                apiToken = "secret-tok",
                cfClientId = "cf-id",
                cfClientSecret = "cf-sec",
            ),
        )
        assertTrue(client.isConfigured)

        val status = client.probeSubtitleStatus("m1", 3, 10_000L)
        assertTrue(status is SubsyncResult.Ok)
        assertTrue((status as SubsyncResult.Ok).data.canWrite)
        assertTrue(status.data.effectiveCanShiftFile)
        assertTrue(status.data.effectiveCanAutoSync)
        assertTrue(status.data.hasBackup)

        val splitPayload = client.json.decodeFromString(
            com.neekhar.jellyfinprojectortv.data.subsync.PcApiSubtitleStatusResponse.serializer(),
            """{"ok":true,"itemId":"m1","subtitleIndex":3,"isExternal":true,"canWrite":true,"canShiftFile":false,"canAutoSync":true,"hasBackup":false}""",
        )
        assertTrue(splitPayload.canWrite)
        assertFalse(splitPayload.effectiveCanShiftFile)
        assertTrue(splitPayload.effectiveCanAutoSync)

        val auto = client.autoSyncSubtitle("m1", 3)
        assertTrue(auto is SubsyncResult.Ok)
        assertEquals(1420L, (auto as SubsyncResult.Ok).data.offsetMs)

        val shift = client.shiftSubtitleFile("m1", 3, -500L)
        assertTrue(shift is SubsyncResult.Ok)
        assertEquals(120, (shift as SubsyncResult.Ok).data.cuesShifted)

        val restore = client.restoreSubtitleFile("m1", 3)
        assertTrue(restore is SubsyncResult.Ok)
        assertTrue((restore as SubsyncResult.Ok).data.restored)
        assertFalse(restore.data.hasBackup)

        assertEquals(4, seenPaths.size)
        assertTrue(seenHeaders.all { it == "Bearer secret-tok" })
    }

    @Test
    fun `SessionStore persists and clears PcApiConfig cleanly`() = runBlocking {
        val dsScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val prefsFile = File(tempFolder.newFolder(), "jptv_pcapi.preferences_pb")
            val store = SessionStore(
                PreferenceDataStoreFactory.create(
                    scope = dsScope,
                    produceFile = { prefsFile },
                ),
            )
            assertFalse(store.loadPcApiConfig().isConfigured)

            val saved = store.savePcApiConfig(
                PcApiConfig(
                    baseUrl = "https://api.neekhar.dev/",
                    apiToken = " tok123 ",
                    cfClientId = " cid ",
                    cfClientSecret = " csec ",
                ),
            )
            assertEquals("https://api.neekhar.dev", saved.baseUrl)
            assertEquals("tok123", saved.apiToken)
            assertEquals("cid", saved.cfClientId)
            assertEquals("csec", saved.cfClientSecret)
            assertEquals(saved, store.loadPcApiConfig())

            val cleared = store.savePcApiConfig(PcApiConfig())
            assertFalse(cleared.isConfigured)
            assertFalse(store.loadPcApiConfig().isConfigured)
        } finally {
            dsScope.cancel()
        }
    }

    private fun jsonResponse(chain: Interceptor.Chain, code: Int, body: String): Response =
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
}
