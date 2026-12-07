package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R540OperationTimingTest {
    @Test fun longAttemptIncludesFailedStageAndPriorStages(){
        var now=100L
        val timer=R540OperationTiming("PREPARATION"){now}
        timer.step("INSTALL_LINUX_RUNTIME")
        now+=60000L
        timer.step("INSTALL_ANDROID_CORE")
        now+=7200123L
        val report=timer.decorate("APPFORGE_R540_FAILURE_V1\nACTIVATION=NO\n")
        assertTrue(report.contains("R540_ELAPSED_MS=7260123\n"))
        assertTrue(report.contains("R540_ELAPSED_HMS=02:01:00\n"))
        assertTrue(report.contains("R540_STAGE_ELAPSED_MS=INSTALL_LINUX_RUNTIME 60000 00:01:00"))
        assertTrue(report.contains("R540_STAGE_ELAPSED_MS=INSTALL_ANDROID_CORE 7200123 02:00:00"))
        assertTrue(report.contains("ACTIVATION=NO"))
    }
    @Test fun offlineEvidenceEndAndFixtureTimesPreserved(){
        var now=0L
        val timer=R540OperationTiming("OFFLINE_MATRIX"){now}
        timer.step("OFFLINE_MATRIX")
        now=123456L
        val raw="APPFORGE_R540_CANDIDATE_EVIDENCE_V1\nR99_FIXTURE_ELAPSED_MS=FAST_HTML 42\nAPPFORGE_R540_CANDIDATE_EVIDENCE_END\n"
        val report=timer.decorate(raw)
        assertTrue(report.startsWith("APPFORGE_R540_CANDIDATE_EVIDENCE_V1\n"))
        assertTrue(report.contains("R99_FIXTURE_ELAPSED_MS=FAST_HTML 42"))
        assertTrue(report.contains("R540_ELAPSED_HMS=00:02:03"))
        assertTrue(report.endsWith("APPFORGE_R540_CANDIDATE_EVIDENCE_END\n"))
    }
    @Test fun repeatedStageAndFreshAttemptAreNotDoubleCounted(){
        var now=0L
        val first=R540OperationTiming("PREPARATION"){now}
        first.step("SIGNED_APT")
        now=500L
        first.step("SIGNED_APT")
        now=1000L
        assertTrue(first.decorate("FAIL").contains("SIGNED_APT 1000 00:00:01"))
        val next=R540OperationTiming("PREPARATION"){now}
        now=3000L
        assertTrue(next.decorate("PASS").contains("R540_ELAPSED_MS=2000\n"))
        assertEquals("100:00:01",R540OperationTiming.format(360001000L))
    }
}
