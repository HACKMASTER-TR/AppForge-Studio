package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R501BuildIdentityTest {
    @Test fun reservationVisibleBeforeWorkerExists() {
        assertTrue(R501BuildIdentity.showNumber(1028L, null))
        assertFalse(R501BuildIdentity.showNumber(null, null))
        assertTrue(R501BuildIdentity.showNumber(null, "local-legacy"))
    }
    @Test fun handoffNeverAllocatesAnotherNumber() {
        var allocations = 0
        val actual = R501BuildIdentity.engineNumber(1028L) { allocations++; 1029L }
        assertEquals(1028L, actual)
        assertEquals(0, allocations)
    }
    @Test fun legacyWorkerAllocatesOnce() {
        var allocations = 0
        assertEquals(1029L, R501BuildIdentity.engineNumber(null) { allocations++; 1029L })
        assertEquals(1, allocations)
    }
    @Test fun snapshotCannotEraseOrReplaceAttemptIdentity() {
        assertEquals(1028L, R501BuildIdentity.stableNumber(1028L, null))
        assertEquals(1028L, R501BuildIdentity.stableNumber(1028L, 1029L))
        assertEquals(1028L, R501BuildIdentity.stableNumber(null, 1028L))
        assertNull(R501BuildIdentity.stableNumber(null, null))
    }
}
