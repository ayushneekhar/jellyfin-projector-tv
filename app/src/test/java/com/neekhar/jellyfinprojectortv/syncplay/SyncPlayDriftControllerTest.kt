package com.neekhar.jellyfinprojectortv.syncplay

import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayAnchor
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayDriftAction
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayDriftController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPlayDriftControllerTest {

    @Test
    fun `stays in sync within deadband and applies hysteresis on exit`() {
        val ctrl = SyncPlayDriftController()
        val anchor = SyncPlayAnchor(serverEpochMs = 10_000L, positionMs = 0L, isPlaying = true)

        // Expected at 15_000ms = 5_000ms. Drift = +80ms (< 120ms enter threshold) -> InSync
        val a1 = ctrl.evaluate(anchor, nowServerEpochMs = 15_000L, actualPositionMs = 4_920L, nowMonoMs = 1_000L)
        assertTrue(a1 is SyncPlayDriftAction.InSync)

        // Drift = +300ms (>= 120ms) -> AdjustSpeed > 1.0f
        val a2 = ctrl.evaluate(anchor, nowServerEpochMs = 15_000L, actualPositionMs = 4_700L, nowMonoMs = 1_500L)
        assertTrue(a2 is SyncPlayDriftAction.AdjustSpeed)
        assertTrue((a2 as SyncPlayDriftAction.AdjustSpeed).speed > 1.0f)

        // Hysteresis: drift drops to +80ms (> 60ms exit) -> still nudging
        val a3 = ctrl.evaluate(anchor, nowServerEpochMs = 15_000L, actualPositionMs = 4_920L, nowMonoMs = 2_000L)
        assertTrue(a3 is SyncPlayDriftAction.AdjustSpeed)

        // Drift drops to +40ms (<= 60ms exit) -> InSync
        val a4 = ctrl.evaluate(anchor, nowServerEpochMs = 15_000L, actualPositionMs = 4_960L, nowMonoMs = 2_500L)
        assertTrue(a4 is SyncPlayDriftAction.InSync)
    }

    @Test
    fun `triggers hard seek on large drift and respects cooldown`() {
        val ctrl = SyncPlayDriftController()
        val anchor = SyncPlayAnchor(serverEpochMs = 10_000L, positionMs = 0L, isPlaying = true)

        // Drift = +2500ms (>= 1500ms) -> HardSeek
        val a1 = ctrl.evaluate(anchor, nowServerEpochMs = 20_000L, actualPositionMs = 7_500L, nowMonoMs = 1_000L)
        assertTrue(a1 is SyncPlayDriftAction.HardSeek)
        assertEquals(10_000L, (a1 as SyncPlayDriftAction.HardSeek).targetPositionMs)

        // Within 3000ms cooldown -> clamps to maxSpeed instead of thrashing seeks
        val a2 = ctrl.evaluate(anchor, nowServerEpochMs = 21_000L, actualPositionMs = 8_500L, nowMonoMs = 2_000L)
        assertTrue(a2 is SyncPlayDriftAction.AdjustSpeed)
        assertEquals(SyncPlayDriftController.MAX_SPEED, (a2 as SyncPlayDriftAction.AdjustSpeed).speed, 0.001f)

        // After 3000ms cooldown -> HardSeek allowed again
        val a3 = ctrl.evaluate(anchor, nowServerEpochMs = 24_000L, actualPositionMs = 11_000L, nowMonoMs = 4_500L)
        assertTrue(a3 is SyncPlayDriftAction.HardSeek)
    }

    @Test
    fun `does not drift-correct before scheduled unpause timestamp`() {
        val ctrl = SyncPlayDriftController()
        val anchor = SyncPlayAnchor(serverEpochMs = 20_000L, positionMs = 5_000L, isPlaying = true)
        val act = ctrl.evaluate(anchor, nowServerEpochMs = 19_500L, actualPositionMs = 5_000L, nowMonoMs = 1_000L)
        assertTrue(act is SyncPlayDriftAction.InSync)
    }
}
