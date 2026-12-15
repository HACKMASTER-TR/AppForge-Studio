package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R566BatchTest {
    private val row=R566QuarantineCleanup.Row("r545-expo-quarantine-00000000-0000-0000-0000-000000000001",
        OfflineModuleId.EXPO_REACT_NATIVE,"a".repeat(64),100,"c".repeat(64))
    @Test fun planExactRoundTripAndDuplicateRejected(){
        val p=R566QuarantineCleanup.Plan("b".repeat(64),7,listOf(row))
        assertEquals(p,R566QuarantineCleanup.decode(R566QuarantineCleanup.encode(p)))
        assertThrows(IllegalArgumentException::class.java){R566QuarantineCleanup.encode(p.copy(rows=listOf(row,row)))}
        assertThrows(IllegalArgumentException::class.java){R566QuarantineCleanup.encode(p.copy(rows=listOf(row.copy(name="../outside"))))}
    }
    @Test fun sameOrUnknownBootNeverAdmits(){
        assertThrows(IllegalArgumentException::class.java){R566QuarantineCleanup.requireLaterBoot(7,7)}
        assertThrows(IllegalArgumentException::class.java){R566QuarantineCleanup.requireLaterBoot(7,-1)}
        R566QuarantineCleanup.requireLaterBoot(7,8)
    }
    @Test fun actualIntervalOverlapIsNotSequential(){
        assertTrue(R566ParallelProbe.overlap(1L to 5L,2L to 6L))
        assertFalse(R566ParallelProbe.overlap(1L to 5L,5L to 6L))
        assertFalse(R566ParallelProbe.overlap(5L to 5L,1L to 6L))
    }
}
