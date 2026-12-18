package com.neekhar.jellyfinprojectortv.data.subsync

import com.neekhar.jellyfinprojectortv.core.storage.PcApiConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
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

sealed interface SubsyncResult<out T> {
    data class Ok<T>(val data: T, val statusCode: Int = 200) : SubsyncResult<T>
    data class Err(val message: String, val statusCode: Int = 0) : SubsyncResult<Nothing>
}

@Serializable
data class PcApiErrorPayload(
    val error: String? = null,
)

@Serializable
data class PcApiSubtitleCueDto(
    val startMs: Long = 0L,
    val endMs: Long = 0L,
    val text: String = "",
)

@Serializable
data class PcApiSubtitleStatusResponse(
    val ok: Boolean = false,
    val itemId: String = "",
    val subtitleIndex: Int = -1,
    val isExternal: Boolean = false,
    val canWrite: Boolean = false,
    val canShiftFile: Boolean? = null,
    val canAutoSync: Boolean? = null,
    val hasBackup: Boolean = false,
    val cues: List<PcApiSubtitleCueDto> = emptyList(),
    val error: String? = null,
) {
    val effectiveCanShiftFile: Boolean get() = canShiftFile ?: canWrite
    val effectiveCanAutoSync: Boolean get() = canAutoSync ?: canWrite
}

@Serializable
data class PcApiAutoSyncRequest(
    val itemId: String,
    val subtitleIndex: Int,
    val mediaSourceId: String? = null,
    val reloadTv: Boolean = false,
)

@Serializable
data class PcApiAutoSyncResponse(
    val ok: Boolean = false,
    val itemId: String = "",
    val subtitleIndex: Int = -1,
    val offsetMs: Long = 0L,
    val offsetSeconds: Double = 0.0,
    val framerateScale: Double? = null,
    val score: Double? = null,
    val hasBackup: Boolean = false,
    val error: String? = null,
)

@Serializable
data class PcApiShiftRequest(
    val itemId: String,
    val subtitleIndex: Int,
    val offsetMs: Long,
    val mediaSourceId: String? = null,
    val reloadTv: Boolean = false,
)

@Serializable
data class PcApiShiftResponse(
    val ok: Boolean = false,
    val itemId: String = "",
    val subtitleIndex: Int = -1,
    val offsetMs: Long = 0L,
    val cuesShifted: Int = 0,
    val hasBackup: Boolean = false,
    val error: String? = null,
)

@Serializable
data class PcApiRestoreRequest(
    val itemId: String,
    val subtitleIndex: Int,
    val mediaSourceId: String? = null,
    val reloadTv: Boolean = false,
)

@Serializable
data class PcApiRestoreResponse(
    val ok: Boolean = false,
    val itemId: String = "",
    val subtitleIndex: Int = -1,
    val restored: Boolean = false,
    val hasBackup: Boolean = false,
    val error: String? = null,
)

/**
 * Optional client for PC Control's `pc-api` subtitle sync endpoints:
 * - `GET  /pc/api/watch/subtitles/cues` (probing external/writable/backup status)
 * - `POST /pc/api/watch/subtitles/auto-sync` (`ffsubsync` audio alignment)
 * - `POST /pc/api/watch/subtitles/shift` (save offset permanently to `.srt`/`.vtt`)
 * - `POST /pc/api/watch/subtitles/restore` (undo via `.orig` backup)
 *
 * Notice `reloadTv = false` is always sent because the projector TV app itself handles
 * reloading its own active subtitle track cleanly without round-tripping through Jellyfin Sessions.
 */
class PcApiSubsyncClient(
    baseOkHttpClient: OkHttpClient,
) {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    private val shortClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val autoSyncClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(310, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    @Volatile
    var currentConfig: PcApiConfig = PcApiConfig()
        private set

    fun updateConfig(config: PcApiConfig) {
        currentConfig = config
    }

    val isConfigured: Boolean
        get() = normalizeBaseUrl(currentConfig.baseUrl).isNotEmpty()

    suspend fun probeSubtitleStatus(
        itemId: String,
        subtitleIndex: Int,
        positionMs: Long = 0L,
        mediaSourceId: String? = null,
        windowMs: Long = 20_000L,
    ): SubsyncResult<PcApiSubtitleStatusResponse> {
        val base = normalizeBaseUrl(currentConfig.baseUrl)
        if (base.isEmpty()) return SubsyncResult.Err("pc-api URL not configured")
        val encId = URLEncoder.encode(itemId.trim(), "UTF-8")
        val msPart = mediaSourceId?.trim()?.takeIf { it.isNotEmpty() }?.let {
            "&mediaSourceId=${URLEncoder.encode(it, "UTF-8")}"
        }.orEmpty()
        val safeWindow = windowMs.coerceIn(5_000L, 60_000L)
        val path = "/pc/api/watch/subtitles/cues?itemId=$encId&subtitleIndex=$subtitleIndex&positionMs=${positionMs.coerceAtLeast(0L)}&windowMs=$safeWindow$msPart"
        return executeJson(
            client = shortClient,
            baseUrl = base,
            method = "GET",
            path = path,
            bodyJson = null,
            serializer = PcApiSubtitleStatusResponse.serializer(),
        )
    }

    suspend fun autoSyncSubtitle(
        itemId: String,
        subtitleIndex: Int,
        mediaSourceId: String? = null,
    ): SubsyncResult<PcApiAutoSyncResponse> {
        val base = normalizeBaseUrl(currentConfig.baseUrl)
        if (base.isEmpty()) return SubsyncResult.Err("Configure pc-api in Account to use Auto-Sync")
        val body = json.encodeToString(
            PcApiAutoSyncRequest.serializer(),
            PcApiAutoSyncRequest(
                itemId = itemId.trim(),
                subtitleIndex = subtitleIndex,
                mediaSourceId = mediaSourceId?.trim()?.takeIf { it.isNotEmpty() },
                reloadTv = false,
            ),
        )
        return executeJson(
            client = autoSyncClient,
            baseUrl = base,
            method = "POST",
            path = "/pc/api/watch/subtitles/auto-sync",
            bodyJson = body,
            serializer = PcApiAutoSyncResponse.serializer(),
        )
    }

    suspend fun shiftSubtitleFile(
        itemId: String,
        subtitleIndex: Int,
        offsetMs: Long,
        mediaSourceId: String? = null,
    ): SubsyncResult<PcApiShiftResponse> {
        val base = normalizeBaseUrl(currentConfig.baseUrl)
        if (base.isEmpty()) return SubsyncResult.Err("Configure pc-api in Account to Save to .srt")
        val body = json.encodeToString(
            PcApiShiftRequest.serializer(),
            PcApiShiftRequest(
                itemId = itemId.trim(),
                subtitleIndex = subtitleIndex,
                offsetMs = offsetMs,
                mediaSourceId = mediaSourceId?.trim()?.takeIf { it.isNotEmpty() },
                reloadTv = false,
            ),
        )
        return executeJson(
            client = shortClient,
            baseUrl = base,
            method = "POST",
            path = "/pc/api/watch/subtitles/shift",
            bodyJson = body,
            serializer = PcApiShiftResponse.serializer(),
        )
    }

    suspend fun restoreSubtitleFile(
        itemId: String,
        subtitleIndex: Int,
        mediaSourceId: String? = null,
    ): SubsyncResult<PcApiRestoreResponse> {
        val base = normalizeBaseUrl(currentConfig.baseUrl)
        if (base.isEmpty()) return SubsyncResult.Err("Configure pc-api in Account to Undo (.orig)")
        val body = json.encodeToString(
            PcApiRestoreRequest.serializer(),
            PcApiRestoreRequest(
                itemId = itemId.trim(),
                subtitleIndex = subtitleIndex,
                mediaSourceId = mediaSourceId?.trim()?.takeIf { it.isNotEmpty() },
                reloadTv = false,
            ),
        )
        return executeJson(
            client = shortClient,
            baseUrl = base,
            method = "POST",
            path = "/pc/api/watch/subtitles/restore",
            bodyJson = body,
            serializer = PcApiRestoreResponse.serializer(),
        )
    }

    suspend fun testConnection(config: PcApiConfig = currentConfig): SubsyncResult<String> = withContext(Dispatchers.IO) {
        val base = normalizeBaseUrl(config.baseUrl)
        if (base.isEmpty()) return@withContext SubsyncResult.Err("Enter a pc-api server URL first")
        val req = buildRequest(
            baseUrl = base,
            method = "GET",
            path = "/pc/api/health",
            bodyJson = null,
            config = config,
        )
        try {
            shortClient.newCall(req).awaitResponse().use { resp ->
                if (resp.isSuccessful) {
                    SubsyncResult.Ok("Connected to pc-api", resp.code)
                } else {
                    val errText = parseErrorMessage(resp.body?.string().orEmpty(), resp.code)
                    SubsyncResult.Err(errText, resp.code)
                }
            }
        } catch (e: IOException) {
            SubsyncResult.Err(e.message?.takeIf { it.isNotBlank() } ?: "Could not reach pc-api")
        }
    }

    private suspend fun <T> executeJson(
        client: OkHttpClient,
        baseUrl: String,
        method: String,
        path: String,
        bodyJson: String?,
        serializer: KSerializer<T>,
    ): SubsyncResult<T> = withContext(Dispatchers.IO) {
        val req = buildRequest(
            baseUrl = baseUrl,
            method = method,
            path = path,
            bodyJson = bodyJson,
            config = currentConfig,
        )
        try {
            client.newCall(req).awaitResponse().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext SubsyncResult.Err(parseErrorMessage(raw, resp.code), resp.code)
                }
                val parsed = runCatching { json.decodeFromString(serializer, raw) }
                parsed.fold(
                    onSuccess = { SubsyncResult.Ok(it, resp.code) },
                    onFailure = { SubsyncResult.Err("Invalid server response", resp.code) },
                )
            }
        } catch (e: IOException) {
            SubsyncResult.Err(e.message?.takeIf { it.isNotBlank() } ?: "pc-api unreachable")
        }
    }

    private fun buildRequest(
        baseUrl: String,
        method: String,
        path: String,
        bodyJson: String?,
        config: PcApiConfig,
    ): Request {
        val builder = Request.Builder()
            .url(buildEndpointUrl(baseUrl, path))
            .header("Accept", "application/json")
        config.apiToken.trim().takeIf { it.isNotEmpty() }?.let { tok ->
            builder.header("Authorization", "Bearer $tok")
        }
        config.cfClientId.trim().takeIf { it.isNotEmpty() }?.let { cid ->
            builder.header("CF-Access-Client-Id", cid)
        }
        config.cfClientSecret.trim().takeIf { it.isNotEmpty() }?.let { sec ->
            builder.header("CF-Access-Client-Secret", sec)
        }
        if (method == "POST") {
            val reqBody = (bodyJson ?: "{}").toRequestBody(JSON_MEDIA_TYPE)
            builder.post(reqBody)
        } else {
            builder.get()
        }
        return builder.build()
    }

    private fun parseErrorMessage(rawBody: String, statusCode: Int): String {
        val parsed = runCatching {
            json.decodeFromString(PcApiErrorPayload.serializer(), rawBody).error?.trim()
        }.getOrNull()
        if (!parsed.isNullOrBlank()) return parsed
        return when (statusCode) {
            401, 403 -> "Authentication failed (HTTP $statusCode) — check API token"
            404 -> "Endpoint or backup not found (HTTP 404)"
            504 -> "Auto-sync timed out on server"
            else -> "pc-api error (HTTP $statusCode)"
        }
    }

    private suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { runCatching { cancel() } }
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
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun normalizeBaseUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return ""
            val withScheme = if (
                trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed
            } else {
                "https://$trimmed"
            }
            return when {
                withScheme.endsWith("/pc/api", ignoreCase = true) ->
                    withScheme.dropLast("/pc/api".length).trimEnd('/')
                withScheme.endsWith("/pc", ignoreCase = true) ->
                    withScheme.dropLast("/pc".length).trimEnd('/')
                else -> withScheme
            }
        }

        fun buildEndpointUrl(baseUrl: String, path: String): String {
            val cleanBase = normalizeBaseUrl(baseUrl)
            val cleanPath = if (path.startsWith("/")) path else "/$path"
            return "$cleanBase$cleanPath"
        }
    }
}
