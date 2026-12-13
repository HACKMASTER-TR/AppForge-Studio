package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R553VerityProbeTest {
    @Test fun unsupportedAndFailedProbesNeverClaimProtection(){
        assertEquals("FILE_CONTENT_PROTECTION_OBSERVED",R553VerityProbe.status(0))
        for(code in listOf(-1,-2,-3,-4,-5,1,13,25,95))
            assertNotEquals("FILE_CONTENT_PROTECTION_OBSERVED",R553VerityProbe.status(code))
    }
}
