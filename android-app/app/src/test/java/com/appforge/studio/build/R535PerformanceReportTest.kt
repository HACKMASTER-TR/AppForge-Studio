package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R535PerformanceReportTest {
    @Test fun candidateAndCargoTelemetryIsBounded(){
        val good=listOf("R544_CANDIDATE_CACHE_RESTORE=HIT FILES=3 BYTES=120",
            "R544_CANDIDATE_NATIVE_CACHE_PUBLISH=STORED FILES=2 BYTES=80",
            "R535_CACHE_PUBLISH_MS R544_CANDIDATE_NATIVE=14",
            "R531_CARGO_TASKS FRESH=1 COMPILED=0")
        org.junit.Assert.assertEquals(good,R535PerformanceReport.evidence(good+listOf(
            "R531_CARGO_TASKS FRESH=1 COMPILED=0 /private/source",
            "R544_CANDIDATE_NATIVE_CACHE_PUBLISH=STORED token=secret",
            "R535_CACHE_PUBLISH_MS R544_CANDIDATE_NATIVE=-1")))
    }
    @Test fun acceptsOnlyExactBoundedMetrics() {
        val valid=listOf("R527_TASK_CACHE_RESTORE=MISS","R528_NATIVE_CACHE_RESTORE=SCOPE_MISS","R527_TASK_CACHE_RESTORE=INVALID","R535_CACHE_PUBLISH_MS R528_NATIVE_CACHE=43",
            "R528_NATIVE_CACHE_OBSERVED HIT=0 MISS=2 STORED=2","R522_JOB_TOTAL_MS=534000 STATUS=success OFFLINE=true PREPARATION=false")
        assertEquals(valid,R535PerformanceReport.evidence(valid+listOf("password=secret","R527_TASK_CACHE_RESTORE=MISS /private/path","arbitrary user output")))
        assertEquals(512,R535PerformanceReport.evidence(List(600){valid[0]}).size)
    }
    @Test fun nodeMetricsAndBoundedTailPreserveOrder(){
        val valid=listOf("R525_NODE_NPM_WALL_SEC=12","R525_NODE_BUILD_WALL_SEC=3")
        assertEquals(valid,R535PerformanceReport.evidence(valid+listOf("R525_NODE_NPM_WALL_SEC=-1","R525_NODE_BUILD_WALL_SEC=3 private-path")))
        val all=(0..600).map{"R525_NODE_BUILD_WALL_SEC=$it"}
        assertEquals(all.takeLast(512),R535PerformanceReport.evidence(all))
    }
    @Test fun successfulGradleSummaryAndCoreTiming() {
        val lines=listOf("R518_TASK_END=Rust_Turbo_Test:expo-modules-core:buildCMakeDebug[arm64-v8a] MS=181735 RESULT=DONE",
            "97 actionable tasks: 88 executed, 9 from cache")
        assertEquals(listOf("R535_CORE_CMAKE_MS=181735 RESULT=DONE","R535_GRADLE_TASKS TOTAL=97 EXECUTED=88 FROM_CACHE=9 UP_TO_DATE=0"),R535PerformanceReport.gradleEvidence(lines))
        assertTrue(R535PerformanceReport.gradleEvidence(listOf("97 actionable tasks: 88 executed")).isEmpty())
    }
    @Test fun unavailableIsExplicitAndNoSecrets() {
        val payload=R535PerformanceReport.payload(1058,listOf("api_key=secret"))
        assertTrue(payload.contains("BUILD_NO=1058"))
        assertTrue(payload.contains("R535_EVIDENCE=UNAVAILABLE"))
        assertFalse(payload.contains("secret"))
    }
}
