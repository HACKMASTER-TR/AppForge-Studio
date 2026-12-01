package com.appforge.studio.ai

import org.junit.Assert.*
import org.junit.Test

class R319BuildDiagnosisTest {
    @Test fun offlineNpmFailureWinsOverSuccessfulNativeProbes() {
        val diagnosis = AppForgeBuildErrorAdvisor.diagnose(listOf("R149_NINJA_NAMESPACE=PASS", "R179_AAPT2_DAEMON=PASS", "npm error code ENOTCACHED"), emptyList(), "failed")
        assertEquals("npm önbelleği", diagnosis.category)
    }
    @Test fun recoveryPathErrorIsNotNamespaceFailure() {
        val diagnosis = AppForgeBuildErrorAdvisor.diagnose(listOf("R149_NINJA_NAMESPACE=PASS", "Recovery yolu symlink içeremez"), emptyList(), "failed")
        assertEquals("Çalışma alanı", diagnosis.category)
    }
}
