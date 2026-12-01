package com.appforge.studio

import org.junit.Assert.*
import org.junit.Test

class WizardInlineErrorsTest {
    @Test fun onlyCurrentStepErrorsAreProjected() {
        val errors=wizardErrorsForStep(1,listOf("Adım 1 • appName: Uygulama adı gerekli.","Adım 2 • camera: İzin hatası."))
        assertEquals(mapOf("appName" to "Uygulama adı gerekli."),errors)
    }
    @Test fun stepTenDoesNotMatchStepOneAndMessagesAreDeduplicated() {
        val row="Adım 10 • buildOutput: Çıktı geçersiz."
        assertEquals(mapOf("buildOutput" to "Çıktı geçersiz."),wizardErrorsForStep(10,listOf(row,row,"Adım 1 • appName: Hata.")))
    }
    @Test fun unknownDiagnosticShapeCannotSilentlyHideBlockedStep() {
        assertTrue(wizardErrorsForStep(3,listOf("unknown")).containsKey("_step"))
    }
}
