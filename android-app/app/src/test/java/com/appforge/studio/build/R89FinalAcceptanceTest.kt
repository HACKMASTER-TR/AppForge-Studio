package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R89FinalAcceptanceTest {
    private fun candidate(owner:OfflineModuleId,path:String,sha:String,inode:String)=
        R79R86Integrated.Candidate(owner,"opt/appforge-device/jdk-17/"+path,sha,65536L,inode,"JDK")
    private val a=candidate(OfflineModuleId.ANDROID_CORE,"a","a".repeat(64),"one")
    private val b=candidate(OfflineModuleId.PYTHON_ANDROID,"b","a".repeat(64),"two")
    @Test fun newObjectRequiresIndependentCopies() {
        assertTrue(R89FinalAcceptance.select(listOf(a,b.copy(inode="one")),emptyMap(),emptyMap()).isEmpty())
        assertEquals(65536L,R89FinalAcceptance.select(listOf(a,b),emptyMap(),emptyMap()).single().gain)
    }
    @Test fun existingVerifiedObjectAllowsOneAdditionalCopy() {
        val group=R89FinalAcceptance.select(listOf(a),mapOf(a.sha to a.bytes),emptyMap()).single()
        assertTrue(group.reuse);assertEquals(a.bytes,group.gain)
    }
    @Test fun budgetsNeverSplitOrOverflowGroup() {
        assertTrue(R89FinalAcceptance.select(listOf(a,b),emptyMap(),emptyMap(),maxPaths=1).isEmpty())
        assertTrue(R89FinalAcceptance.select(listOf(a,b),emptyMap(),mapOf(a.owner to 8192)).isEmpty())
        assertTrue(R89FinalAcceptance.select(listOf(a,b),emptyMap(),emptyMap(),maxNewObjects=0).isEmpty())
    }
    @Test fun exactTargetAndIncompleteScanAreDistinct() {
        assertEquals("PASS",R89FinalAcceptance.storageGate(12_000_000_000L,false,false))
        assertEquals("ABOVE_TARGET",R89FinalAcceptance.storageGate(12_000_000_001L,false,false))
        assertEquals("UNKNOWN",R89FinalAcceptance.storageGate(1,true,false))
        assertEquals("UNKNOWN",R89FinalAcceptance.storageGate(1,false,true))
    }
    @Test fun summaryAloneCannotAuthorizeProjectGate() {
        val summary="R88=PASS PROJECTS=7/7 PACKED_AVAILABLE=7/7"
        assertFalse(R89FinalAcceptance.projectGate(summary))
        val rows=R76AptStorageReview.owners.joinToString("\n"){it.name+" PROJECT=PASS PACKED_ORIGINAL=PASS ARTIFACT=fixture"}
        assertTrue(R89FinalAcceptance.projectGate(rows+"\n"+summary))
        assertFalse(R89FinalAcceptance.projectGate(rows+"\n"+summary+"\n"+summary))
    }
}
