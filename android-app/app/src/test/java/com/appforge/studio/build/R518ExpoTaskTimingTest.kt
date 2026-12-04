package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R518ExpoTaskTimingTest {
    @Test fun preservesOnlyTimingMarkers() {
        assertEquals(listOf("R518_TASK_START=app:compile AT_MS=4", "R518_HEARTBEAT AT_MS=30 ACTIVE=app:compile:26 COUNT=1"),
            R518ExpoTaskTiming.recent(listOf("ordinary warning", "R518_TASK_START=app:compile AT_MS=4",
                "R518_HEARTBEAT AT_MS=30 ACTIVE=app:compile:26 COUNT=1")))
    }
    @Test fun keepsLatestThirtyBoundedMarkers() {
        val lines = (1..50).map { "R518_TASK_END=task$it MS=1 RESULT=DONE" }
        assertEquals(lines.takeLast(30), R518ExpoTaskTiming.recent(lines))
        assertTrue(R518ExpoTaskTiming.recent(listOf("R518_HEARTBEAT " + "x".repeat(2000))).single().length <= 700)
    }
    @Test fun retainsExistingCredentialFilter() {
        assertFalse(R518ExpoTaskTiming.recent(listOf("R518_TASK_START=token=secretvalue")).single().contains("secretvalue"))
    }
}
