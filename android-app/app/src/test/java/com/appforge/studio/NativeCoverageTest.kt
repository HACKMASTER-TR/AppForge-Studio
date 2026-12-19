package com.appforge.studio

import com.appforge.studio.model.ProjectDraft
import org.junit.Assert.*
import org.junit.Test

class NativeCoverageTest {
    @Test fun hardwareDoesNotGrantAccess(){
        val draft=ProjectDraft(normalHtmlEngine=true,nfc=true)
        val original=draft.copy()
        val rows=NativeCoverage.rows(draft){true}
        assertTrue(rows.any{it.startsWith("NFC")&&it.contains("Yalnız izin")})
        assertTrue(rows.any{it.startsWith("Bluetooth")&&it.contains("kullanılamıyor")})
        assertEquals(original,draft)
    }
    @Test fun missingHardwareAndNoPermissionAreDifferent(){
        val rows=NativeCoverage.rows(ProjectDraft(qrScanner=true)){false}
        assertTrue(rows.any{it.startsWith("QR")&&it.contains("donanım yok")})
        val unknown=NativeCoverage.rows(ProjectDraft()){null}
        assertTrue(unknown.any{it.startsWith("QR")&&it.contains("N/A")})
        assertEquals(NativeCoverage.entries.size,unknown.distinct().size)
    }
}
