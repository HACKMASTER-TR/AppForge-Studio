package com.appforge.studio.build

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class R540FailureDiagnosticTest {
    @Test fun guestExitAndFinalErrorSurviveWarnings() {
        val output=(1..100).joinToString("\n"){"update-alternatives: warning: missing manpage $it"}+
            "\nAPPFORGE_APT_LOCK_ERROR: installed package state mismatch: xz-utils"
        val e=R540FailureDiagnostic.CommandFailure(60,"install-toolchain.sh","OFFLINE_TEST",output)
        val report=R540FailureDiagnostic.report("INSTALL_ANDROID_CORE","ANDROID_CORE","INSTALLING",e)
        assertTrue(report.contains("EXIT_CODE=60"))
        assertTrue(report.contains("COMMAND=install-toolchain.sh"))
        assertTrue(report.contains("APT_PHASE=OFFLINE_TEST"))
        assertTrue(report.contains("installed package state mismatch: xz-utils"))
        assertTrue(report.length<25000)
    }
    @Test fun diagnosticRedactsNetworkAndToken() {
        val e=R540FailureDiagnostic.CommandFailure(100,"install-toolchain.sh",null,
            "error: https://example.invalid/private token=secretvalue")
        val report=R540FailureDiagnostic.report("INSTALL_ANDROID_CORE",null,null,e)
        assertFalse(report.contains("example.invalid"))
        assertFalse(report.contains("secretvalue"))
    }
}
