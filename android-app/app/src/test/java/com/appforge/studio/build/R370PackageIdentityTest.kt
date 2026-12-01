package com.appforge.studio.build

import com.appforge.studio.ai.AppForgeBuildErrorAdvisor
import org.junit.Assert.*
import org.junit.Test

class R370PackageIdentityTest {
    @Test fun reportsBothPackageNames() {
        assertEquals("APK package identity mismatch. EXPECTED=com.example.chosen ACTUAL=com.example.source",
            R370PackageIdentity.failure("com.example.chosen", "com.example.source"))
    }
    @Test fun unreadableArchiveIsNotAnIdentityPass() {
        assertTrue(R370PackageIdentity.failure("com.example.chosen", null).contains("ACTUAL=<unreadable>"))
    }
    @Test fun packageMismatchWinsOverSuccessfulKotlinTask() {
        val diagnosis=AppForgeBuildErrorAdvisor.diagnose(
            listOf("> Task :app:compileDebugKotlin", "DIAG ROOT_CAUSE: APK package identity mismatch. EXPECTED=com.a.b ACTUAL=com.c.d"),
            emptyList(), "failed")
        assertEquals("APK kimliği", diagnosis.category)
    }
    @Test fun dynamicExpoPackageConflictIsNotAKotlinError() {
        val diagnosis=AppForgeBuildErrorAdvisor.diagnose(
            listOf("APPFORGE_EXPO_PACKAGE_IDENTITY_MISMATCH EXPECTED=com.a.b ACTUAL=com.c.d"),
            emptyList(), "failed")
        assertEquals("APK kimliği", diagnosis.category)
    }
}
