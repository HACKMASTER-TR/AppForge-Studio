package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R480BuildProgressTest {
    @Test fun rustStagesStayBelowHandoffAndAdvanceInOrder() {
        val checkpoints=listOf("RUST_PREFLIGHT","RUST_TARGET_ADMISSION","RUST_SOURCE_ANALYSIS","RUST_SOURCE_COPY",
            "RUST_RUNTIME_RESTORE","RUST_RUNTIME_EVIDENCE","RUST_RUNTIME_STAGE","RUST_BINDING_CHECK",
            "RUST_CARGO_PLAN","RUST_TARGET_CACHE","RUST_VENDOR","RUST_COMPILER_PREPARE","RUST_OFFLINE_BUILD","RUST_RECEIPT_PUBLISH")
        val values=checkpoints.map(R480BuildProgress::rustStage)
        assertTrue(values.zipWithNext().all{(a,b)->b>a})
        assertTrue(values.all{it in 1 until R480BuildProgress.RUST_HANDOFF})
    }
    @Test fun rustHandoffNeverResetsPercentage() {
        assertEquals(45,R480BuildProgress.engineProgress(0,true,false))
        assertEquals(45,R480BuildProgress.engineProgress(1,true,false))
        val values=(0..99).map{R480BuildProgress.engineProgress(it,true,false)}
        assertTrue(values.zipWithNext().all{(a,b)->b>=a})
        assertEquals(99,values.last())
    }
    @Test fun nonRustPreservesEngineMilestones() {
        for(raw in 0..99)assertEquals(raw,R480BuildProgress.engineProgress(raw,false,false))
    }
    @Test fun onlySuccessReportsOneHundred() {
        for(rust in listOf(false,true)) {
            assertEquals(99,R480BuildProgress.engineProgress(100,rust,false))
            assertEquals(100,R480BuildProgress.engineProgress(99,rust,true))
        }
    }
}
