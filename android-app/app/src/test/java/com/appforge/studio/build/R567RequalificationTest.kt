package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R567RequalificationTest {
    private val old=R540BuildEvidenceBinding.keys.associateWith{
        if(it=="STUDIO_APK")R564StorageAudit.APK else "a".repeat(64)
    }
    @Test fun newApkChangesOnlyApkAndPreservesOriginal(){
        val current=R567Requalification.currentInputs(old,"b".repeat(64))
        assertEquals("b".repeat(64),current["STUDIO_APK"])
        assertEquals(R564StorageAudit.APK,old["STUDIO_APK"])
        assertEquals(old-R540BuildEvidenceBinding.keys.single{it=="STUDIO_APK"},current-"STUDIO_APK")
        assertEquals(R553EngineContentIdentity.lines(old),R553EngineContentIdentity.lines(current))
    }
    @Test fun malformedOrSameApkFailsClosed(){
        assertThrows(IllegalArgumentException::class.java){R567Requalification.currentInputs(old,R564StorageAudit.APK)}
        assertThrows(IllegalArgumentException::class.java){R567Requalification.currentInputs(old,"bad")}
        assertThrows(IllegalArgumentException::class.java){R567Requalification.currentInputs(old-"ROOT_RUST","b".repeat(64))}
    }
}
