package com.appforge.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildRuntimeStateTest {
    @Test fun gradleCompletionDoesNotStopBuildTimer() {
        assertFalse(isTerminalBuildStatus("Gradle tamamlandı"))
    }

    @Test fun outputAndCleanupStagesRemainActive() {
        listOf("Çıktılar doğrulanıyor", "Son doğrulama ve geçici ortam temizliği",
            "Derleme kaynakları hazırlanıyor", "Hazır", "completed",
            "İptal kontrolü tamamlandı").forEach {
            assertFalse(it, isTerminalBuildStatus(it))
        }
    }

    @Test fun canonicalTerminalResultsStopBuildTimer() {
        listOf("success", "failed", "cancelled", "canceled").forEach {
            assertTrue(it, isTerminalBuildStatus(it))
        }
    }

    @Test fun terminalNormalizationIsExact() {
        assertTrue(isTerminalBuildStatus(" SUCCESS "))
        assertFalse(isTerminalBuildStatus("success pending verification"))
        assertFalse(isTerminalBuildStatus("failed dependency probe recovered"))
    }

    @Test fun detachedUiCannotStopRunningEngineClock() {
        assertTrue(buildClockActive(false, true, "Derleniyor"))
        assertTrue(buildClockActive(false, true, "success"))
    }

    @Test fun finishedCanonicalEngineStopsClock() {
        assertFalse(buildClockActive(true, false, "success"))
        assertFalse(buildClockActive(false, false, "failed"))
        assertFalse(buildClockActive(true, false, "cancelled"))
    }

    @Test fun preparationWithoutEngineUsesLocalActivity() {
        assertTrue(buildClockActive(true, null, null))
        assertFalse(buildClockActive(false, null, null))
    }

    @Test fun staleActiveSnapshotCannotResurrectCompletedBuild() {
        val state = BuildRuntimeState()
        state.buildId.value = "same"
        state.status.value = "success"
        state.progress.intValue = 100
        state.buildElapsedMs.longValue = 132000
        val stale = com.appforge.studio.build.BuildStatusResult(
            "same", 1021L, "running", 99, emptyList(), emptyList(), false, false, false)
        state.restoreFromEngine(stale, "project", 1L)
        assertEquals("success", state.status.value)
        assertEquals(100, state.progress.intValue)
        assertEquals(132000L, state.buildElapsedMs.longValue)
        assertFalse(state.buildTimerRunning.value)
    }

    @Test fun defaultsMatchExistingBuildRuntime() {
        val state = BuildRuntimeState()
        assertEquals("Hazır", state.status.value)
        assertEquals(0, state.progress.intValue)
        assertNull(state.buildStartedAtMs.value)
        assertEquals(0L, state.buildElapsedMs.longValue)
        assertFalse(state.buildTimerRunning.value)
        assertTrue(state.logs.value.isEmpty())
        assertTrue(state.preflight.value.isEmpty())
        assertNull(state.buildId.value)
        assertNull(state.buildNo.value)
        assertNull(state.apkUrl.value)
        assertNull(state.aabUrl.value)
        assertNull(state.exeUrl.value)
    }

    @Test fun stateInstancesAreIndependent() {
        val first = BuildRuntimeState()
        val second = BuildRuntimeState()
        first.status.value = "Building"
        first.progress.intValue = 72
        assertEquals(72, first.progress.intValue)
        assertEquals("Hazır", second.status.value)
        assertEquals(0, second.progress.intValue)
    }

    @Test fun userFacingBuildNumberUsesTenDigits() {
        assertEquals("AF-0000001000", AppForgeBuildNumbers.label(1_000L))
        assertEquals("AF-0000001001", AppForgeBuildNumbers.label(1_001L))
    }

    @Test fun visibleProgressOnlySuccessCanReachOneHundred() {
        assertEquals(99, AppForgeBuildProgress.visible("building", 100))
        assertEquals(65, AppForgeBuildProgress.visible("failed", 65))
        assertEquals(65, AppForgeBuildProgress.visible("cancelled", 65))
        assertEquals(100, AppForgeBuildProgress.visible("success", 65))
    }
}
