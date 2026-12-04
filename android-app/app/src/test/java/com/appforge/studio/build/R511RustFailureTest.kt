package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R511RustFailureTest {
    @Test fun actualErrorSurvivesLongPathTail() {
        val status=R511RustFailure.summarize("ld.lld: error: unable to find library -lc\nPATH="+ "a".repeat(9000))
        assertTrue(status.startsWith("R511_ROOT_CAUSE: ld.lld: error: unable to find library -lc"))
        assertFalse(status.contains("PATH="))
    }
    @Test fun probeExceptionAndEvidencePreserved() {
        val status=R511RustFailure.summarize("R509_HOST_STD_PROBE=PASS\nValueError: R510_HOST_LINK_PROBE_FAILED: host-exec | ld.lld: error: cannot open crt1.o")
        assertTrue(status.contains("R511_HOST_STD=PASS"))
        assertTrue(status.contains("R511_HOST_LINK=NOT_CONFIRMED"))
        assertTrue(R492BuildEntry.failureReason(status)!!.contains("cannot open crt1.o"))
    }
    @Test fun missingEvidenceIsNotReportedAsSuccess() {
        val status=R511RustFailure.summarize("PATH="+ "x".repeat(3000))
        assertTrue(status.contains("Gerçek derleyici hatası yakalanamadı"))
        assertTrue(status.contains("R511_HOST_LINK=NOT_CONFIRMED"))
        assertTrue(status.contains("R511_HOST_STD=NOT_CONFIRMED"))
    }
}
