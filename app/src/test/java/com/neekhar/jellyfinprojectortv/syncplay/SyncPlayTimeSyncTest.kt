package com.neekhar.jellyfinprojectortv.syncplay

import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayTimeSyncEstimator
import com.neekhar.jellyfinprojectortv.data.syncplay.TimeSyncSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPlayTimeSyncTest {

    @Test
    fun `computes NTP offset and ping accurately`() {
        val sample = TimeSyncSample(
            t0MonoMs = 1_000L,
            t1ServerMs = 1_700_000_001_020L,
            t2ServerMs = 1_700_000_001_024L,
            t3MonoMs = 1_044L,
        )
        assertEquals(40L, sample.roundTripMs)
        assertEquals(20L, sample.pingMs)
        assertEquals(1_700_000_000_000L, sample.offsetMs)
    }

    @Test
    fun `filters high-RTT outlier spikes using lowest-RTT half`() {
        var mono = 5_000L
        val est = SyncPlayTimeSyncEstimator(monoClockMs = { mono })

        // 2 fast samples with true offset +10_000ms and RTT 20ms
        est.recordSample(TimeSyncSample(1000, 11010, 11012, 1022))
        est.recordSample(TimeSyncSample(2000, 12010, 12012, 2022))
        // 2 slow tail-latency spikes with asymmetric delay
        est.recordSample(TimeSyncSample(3000, 13400, 13402, 3602))
        est.recordSample(TimeSyncSample(4000, 14500, 14502, 4802))

        assertTrue(est.hasSync)
        assertEquals(10_000L, est.offsetMs)
        assertEquals(10L, est.pingMs)
        assertEquals(15_000L, est.nowServerEpochMs())
    }

    @Test
    fun `parses 7-digit dot-NET UTC ISO timestamps from Jellyfin`() {
        val ms = SyncPlayTimeSyncEstimator.parseServerIsoToEpochMs("2026-12-01T15:56:47.9967851Z")
        assertNotNull(ms)
        val iso = SyncPlayTimeSyncEstimator.formatEpochMsToServerIso(ms!!)
        assertTrue(iso.startsWith("2026-12-01T15:56:47.996"))
    }
}
