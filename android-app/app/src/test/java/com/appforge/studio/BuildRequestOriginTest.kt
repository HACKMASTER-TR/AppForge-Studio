package com.appforge.studio

import org.junit.Assert.*
import org.junit.Test

class BuildRequestOriginTest {
    @Test fun explicitBuildAuthorizesOnlyItsOwnSourceExecution() {
        assertTrue(BuildRequestOrigin.USER_BUILD.allowsSourceExecution)
        assertFalse(BuildRequestOrigin.AUTOMATIC_CONVERSION.allowsSourceExecution)
    }

    @Test fun actualRustPreflightReasonIsNotHidden() {
        assertEquals("Rust modülü doğrulanamadı.", RustBuildErrorSummary.reason(
            "Hata: Rust hazırlığı engellendi [RUST_PREFLIGHT / ProjectDependencyPreparation.kt:180]: Rust modülü doğrulanamadı."))
    }

    @Test fun ordinaryStageLabelsHaveNoErrorReason() {
        assertNull(RustBuildErrorSummary.reason("Rust derleniyor"))
        assertNull(RustBuildErrorSummary.reason("Gradle tamamlandı"))
    }
}
