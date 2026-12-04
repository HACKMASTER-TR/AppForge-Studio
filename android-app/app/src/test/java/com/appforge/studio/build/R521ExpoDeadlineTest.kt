package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R521ExpoDeadlineTest {
    private val start = 10_000_000_000L
    private val deadline = R521ExpoDeadline(start)
    private fun at(ms: Long) = start + ms * 1_000_000L

    @Test fun packedCloneReservesThreeMinutes() {
        assertEquals(720_000L, deadline.shellTimeout(1_800_000L, at(0), true))
        assertEquals(540_000L, deadline.shellTimeout(1_800_000L, at(180_000), true))
    }
    @Test fun ordinaryExpoSharesOneFifteenMinuteBudget() {
        assertEquals(600_000L, deadline.shellTimeout(1_800_000L, at(300_000), false))
        assertEquals(60_000L, deadline.shellTimeout(60_000L, at(300_000), false))
    }
    @Test fun rejectsExpiredOrTooSmallShellBudget() {
        for (ms in listOf(719_001L,720_000L,900_000L)) {
            assertTrue(runCatching { deadline.shellTimeout(1_800_000L,at(ms),true) }.isFailure)
        }
    }
    @Test fun cleanupCanCompleteWithinRemainingTotalBudget() {
        deadline.requireRemaining(at(850_000),false)
        assertTrue(runCatching { deadline.requireRemaining(at(900_000),false) }.isFailure)
    }
}
