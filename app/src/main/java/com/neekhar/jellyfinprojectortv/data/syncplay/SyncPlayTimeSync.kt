package com.neekhar.jellyfinprojectortv.data.syncplay

import java.time.Instant
import java.time.OffsetDateTime
import kotlin.math.ceil

/**
 * Single NTP-style server time measurement from Jellyfin's `GET /GetUtcTime`.
 * Uses monotonic client timestamps so wall-clock jumps never skew scheduled SyncPlay playback.
 */
data class TimeSyncSample(
    val t0MonoMs: Long,
    val t1ServerMs: Long,
    val t2ServerMs: Long,
    val t3MonoMs: Long,
) {
    val roundTripMs: Long
        get() = ((t3MonoMs - t0MonoMs) - (t2ServerMs - t1ServerMs)).coerceAtLeast(0L)

    val pingMs: Long
        get() = roundTripMs / 2L

    val offsetMs: Long
        get() = ((t1ServerMs - t0MonoMs) + (t2ServerMs - t3MonoMs)) / 2L
}

class SyncPlayTimeSyncEstimator(
    private val maxSamples: Int = DEFAULT_MAX_SAMPLES,
    private val monoClockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val lock = Any()
    private val samples = ArrayDeque<TimeSyncSample>(maxSamples.coerceAtLeast(1))

    @Volatile
    private var cachedOffsetMs: Long = 0L

    @Volatile
    private var cachedPingMs: Long = 0L

    @Volatile
    private var cachedRoundTripMs: Long = 0L

    @Volatile
    private var synced: Boolean = false

    val hasSync: Boolean get() = synced
    val offsetMs: Long get() = cachedOffsetMs
    val pingMs: Long get() = cachedPingMs
    val roundTripMs: Long get() = cachedRoundTripMs
    val sampleCount: Int get() = synchronized(lock) { samples.size }

    fun recordMeasurement(
        t0MonoMs: Long,
        requestReceptionIso: String,
        responseTransmissionIso: String,
        t3MonoMs: Long,
    ): TimeSyncSample? {
        val t1 = parseServerIsoToEpochMs(requestReceptionIso) ?: return null
        val t2 = parseServerIsoToEpochMs(responseTransmissionIso) ?: return null
        return recordSample(
            TimeSyncSample(
                t0MonoMs = t0MonoMs,
                t1ServerMs = t1,
                t2ServerMs = t2,
                t3MonoMs = t3MonoMs.coerceAtLeast(t0MonoMs),
            ),
        )
    }

    fun recordSample(sample: TimeSyncSample): TimeSyncSample {
        synchronized(lock) {
            val cap = maxSamples.coerceAtLeast(1)
            while (samples.size >= cap) {
                samples.removeFirst()
            }
            samples.addLast(sample)
            recomputeLocked()
        }
        return sample
    }

    private fun recomputeLocked() {
        if (samples.isEmpty()) {
            synced = false
            cachedOffsetMs = 0L
            cachedPingMs = 0L
            cachedRoundTripMs = 0L
            return
        }
        val sortedByRtt = samples.sortedBy { it.roundTripMs }
        val keepCount = ceil(sortedByRtt.size / 2.0).toInt().coerceAtLeast(1)
        val best = sortedByRtt.take(keepCount)

        val baseOffset = best[0].offsetMs
        var deltaSum = 0L
        var rttSum = 0L
        for (s in best) {
            deltaSum += (s.offsetMs - baseOffset)
            rttSum += s.roundTripMs
        }
        cachedOffsetMs = baseOffset + (deltaSum / best.size)
        cachedRoundTripMs = (rttSum / best.size).coerceAtLeast(0L)
        cachedPingMs = cachedRoundTripMs / 2L
        synced = true
    }

    fun nowServerEpochMs(): Long = if (synced) monoClockMs() + cachedOffsetMs else wallClockMs()

    fun nowServerIso(): String = formatEpochMsToServerIso(nowServerEpochMs())

    fun delayUntilServerMs(targetServerEpochMs: Long): Long = targetServerEpochMs - nowServerEpochMs()

    fun delayUntilServerIso(targetServerIso: String): Long? {
        val targetMs = parseServerIsoToEpochMs(targetServerIso) ?: return null
        return delayUntilServerMs(targetMs)
    }

    fun reset() {
        synchronized(lock) {
            samples.clear()
            recomputeLocked()
        }
    }

    companion object {
        const val DEFAULT_MAX_SAMPLES = 8

        fun parseServerIsoToEpochMs(raw: String?): Long? {
            val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            runCatching { Instant.parse(trimmed).toEpochMilli() }.getOrNull()?.let { return it }
            runCatching { OffsetDateTime.parse(trimmed).toInstant().toEpochMilli() }.getOrNull()?.let { return it }
            if (!trimmed.endsWith("Z", ignoreCase = true) && !trimmed.contains("+")) {
                runCatching { Instant.parse("${trimmed}Z").toEpochMilli() }.getOrNull()?.let { return it }
            }
            return null
        }

        fun formatEpochMsToServerIso(epochMs: Long): String = Instant.ofEpochMilli(epochMs).toString()
    }
}
