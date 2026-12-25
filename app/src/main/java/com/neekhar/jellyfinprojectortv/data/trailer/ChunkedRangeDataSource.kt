package com.neekhar.jellyfinprojectortv.data.trailer

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.util.Locale
import kotlin.math.min

/** 1 MiB bounded HTTP ranges: googlevideo.com accepts these while it 403s open-ended `bytes=N-`. */
internal const val YOUTUBE_RANGE_CHUNK_BYTES = 1L * 1024L * 1024L

/** True for YouTube CDN media URLs, which reject open-ended range requests with HTTP 403. */
fun isYouTubeMediaHost(host: String?): Boolean {
    val h = host?.lowercase(Locale.US)?.trim().orEmpty()
    return h == "googlevideo.com" || h.endsWith(".googlevideo.com")
}

/**
 * Parses the total byte length (`clen`) embedded in YouTube adaptive stream URLs.
 * Returns null when absent or invalid.
 */
fun parseYouTubeContentLength(rawQuery: String?): Long? {
    if (rawQuery.isNullOrBlank()) return null
    for (part in rawQuery.split('&')) {
        val eq = part.indexOf('=')
        if (eq <= 0) continue
        if (part.substring(0, eq) == "clen") {
            return part.substring(eq + 1).toLongOrNull()?.takeIf { it > 0L }
        }
    }
    return null
}

/**
 * Plans the next bounded byte range for a chunked read.
 * Returns the chunk length to request, or 0 when the resource is fully consumed.
 */
fun planNextRangeChunk(
    absolutePosition: Long,
    totalLength: Long,
    chunkSize: Long = YOUTUBE_RANGE_CHUNK_BYTES,
): Long {
    if (chunkSize <= 0L) return 0L
    val remaining = totalLength - absolutePosition
    return if (remaining <= 0L) 0L else min(chunkSize, remaining)
}

/**
 * Wraps an HTTP [DataSource] so ExoPlayer's open-ended reads of YouTube adaptive streams
 * (`Range: bytes=N-`, which googlevideo.com answers with HTTP 403) are split into
 * sequential bounded 1 MiB ranges. Non-YouTube URLs, bounded reads, and URLs without a
 * `clen` content length pass straight through to [upstream].
 */
@OptIn(UnstableApi::class)
internal class ChunkedRangeDataSource(
    private val upstream: DataSource,
    private val chunkSize: Long = YOUTUBE_RANGE_CHUNK_BYTES,
) : DataSource {

    class Factory(
        private val upstreamFactory: DataSource.Factory,
        private val chunkSize: Long = YOUTUBE_RANGE_CHUNK_BYTES,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            ChunkedRangeDataSource(upstreamFactory.createDataSource(), chunkSize)
    }

    private var baseSpec: DataSpec? = null
    private var chunking = false
    private var totalLength = 0L // absolute resource length (clen)
    private var nextAbsolutePosition = 0L
    private var bytesLeftInChunk = 0L
    private var upstreamOpen = false
    private var bytesReadInChunk = 0L

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val clen = if (dataSpec.length == C.LENGTH_UNSET.toLong() && isYouTubeMediaHost(dataSpec.uri.host)) {
            parseYouTubeContentLength(dataSpec.uri.encodedQuery)
        } else {
            null
        }
        if (clen == null) {
            chunking = false
            upstreamOpen = true
            return upstream.open(dataSpec)
        }

        chunking = true
        baseSpec = dataSpec
        totalLength = clen
        nextAbsolutePosition = dataSpec.position
        bytesLeftInChunk = 0L
        openNextChunk()
        return (totalLength - dataSpec.position).coerceAtLeast(0L)
    }

    private fun openNextChunk(): Boolean {
        val spec = baseSpec ?: return false
        val len = planNextRangeChunk(nextAbsolutePosition, totalLength, chunkSize)
        if (len <= 0L) return false
        val opened = upstream.open(spec.subrange(nextAbsolutePosition - spec.position, len))
        upstreamOpen = true
        bytesLeftInChunk = if (opened == C.LENGTH_UNSET.toLong()) len else min(opened, len)
        bytesReadInChunk = 0L
        return true
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (!chunking) return upstream.read(buffer, offset, length)
        if (length == 0) return 0
        while (true) {
            if (bytesLeftInChunk <= 0L) {
                if (upstreamOpen) {
                    upstream.close()
                    upstreamOpen = false
                }
                if (!openNextChunk()) return C.RESULT_END_OF_INPUT
                continue
            }
            val toRead = min(length.toLong(), bytesLeftInChunk).toInt()
            val read = upstream.read(buffer, offset, toRead)
            if (read == C.RESULT_END_OF_INPUT) {
                // A fresh range that yields nothing means the server has no more data; stop instead of spinning.
                if (bytesReadInChunk == 0L) return C.RESULT_END_OF_INPUT
                // Server ended this range early; resume exactly where it stopped.
                bytesLeftInChunk = 0L
                continue
            }
            bytesReadInChunk += read
            bytesLeftInChunk -= read
            nextAbsolutePosition += read
            return read
        }
    }

    override fun getUri(): Uri? = if (chunking) baseSpec?.uri else upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        try {
            if (upstreamOpen) upstream.close()
        } finally {
            upstreamOpen = false
            chunking = false
            baseSpec = null
            bytesLeftInChunk = 0L
        }
    }
}
