package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R492BuildEntryTest {
    @Test fun explicitBuildActionAllowsSourceExecutionRequest() {
        R492BuildEntry.requireExplicitRustRequest(true)
    }
    @Test fun implicitConversionCannotAuthorizeRustSourceExecution() {
        assertThrows(IllegalArgumentException::class.java) {
            R492BuildEntry.requireExplicitRustRequest(false)
        }
    }
    @Test fun actualPreflightReasonIsNotHidden() {
        assertEquals("Rust modülü doğrulanamadı.",
            R492BuildEntry.failureReason("Hata: Rust hazırlığı engellendi [RUST_PREFLIGHT / ProjectDependencyPreparation.kt:180]: Rust modülü doğrulanamadı."))
    }
    @Test fun preciseCompilerReasonTakesPrecedence() {
        assertEquals("ValueError: Cargo offline build failed",
            R492BuildEntry.failureReason("Rust hazırlığı engellendi [RUST_CARGO_PLAN / Test.kt:1]: hazırlık başarısız\nValueError: Cargo offline build failed"))
        assertNull(R492BuildEntry.failureReason("Derleniyor"))
    }
}
