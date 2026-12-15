package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R549EngineInputPlanTest{
    private val identity=R549UpdateTransaction.Identity("a".repeat(64),"b".repeat(64),"c".repeat(64),1,
        listOf(R70SharedArchives.Pin("test.zip","d".repeat(64),100L)))
    private fun plan()=R549EngineInputPlan.Plan(identity.apk,identity.manifest,identity.signature,identity.sequence,
        R548EngineSpec.installOrder.map{R549EngineInputPlan.Row(it,R549EngineInputPlan.fingerprint(listOf(it.name)))})
    @Test fun diffNeverConvertsMatchToReuseAuthority(){
        val old=plan()
        val next=old.copy(rows=old.rows.map{if(it.owner==OfflineModuleId.NODE_WEB)it.copy(digest="f".repeat(64)) else it})
        val diff=R549EngineInputPlan.compare(old,next)
        assertEquals(R549EngineInputPlan.Difference.OBSERVED_INPUT_CHANGED,diff[OfflineModuleId.NODE_WEB])
        assertEquals(9,diff.values.count{it==R549EngineInputPlan.Difference.OBSERVED_INPUT_MATCH_REVALIDATE})
        assertTrue(R549EngineInputPlan.compare(null,next).values.all{it==R549EngineInputPlan.Difference.NO_BASELINE})
        assertEquals(R549EngineInputPlan.fingerprint(listOf("a","b")),R549EngineInputPlan.fingerprint(listOf("b","a","a")))
    }
    @Test fun currentPlanGateRejectsMissingChangedAndMismatchedIdentity(){
        val outer=Files.createTempDirectory("r549-engine-current").toFile()
        try{
            val home=File(outer,"r540-migration-v1/stage-00000000-0000-0000-0000-000000000001").apply{mkdirs()}
            val p=plan()
            var captured=false
            assertTrue(runCatching{R549EngineInputPlan.requireCurrent(home,identity){captured=true;p}}.isFailure)
            assertFalse(captured)
            R549EngineInputPlan.record(home,identity,p)
            assertEquals(p,R549EngineInputPlan.requireCurrent(home,identity){p})
            val changed=p.copy(rows=p.rows.map{if(it.owner==OfflineModuleId.NODE_WEB)it.copy(digest="f".repeat(64)) else it})
            assertTrue(runCatching{R549EngineInputPlan.requireCurrent(home,identity){changed}}.isFailure)
            assertTrue(runCatching{R549EngineInputPlan.requireCurrent(home,identity){p.copy(apk="e".repeat(64))}}.isFailure)
            assertTrue(runCatching{R549EngineInputPlan.requireCurrent(home,identity){
                File(home,"r549-engine-inputs-v1.txt").delete()
                p
            }}.isFailure)
        }finally{outer.deleteRecursively()}
    }
    @Test fun persistedPlanBindsJournalIdentityAndRejectsReplacement(){
        val outer=Files.createTempDirectory("r549-engine-inputs").toFile()
        try{
            val home=File(outer,"r540-migration-v1/stage-00000000-0000-0000-0000-000000000001").apply{mkdirs()}
            val p=plan()
            assertNull(R549EngineInputPlan.read(home,identity))
            R549EngineInputPlan.record(home,identity,p)
            assertEquals(p,R549EngineInputPlan.read(home,identity))
            assertTrue(runCatching{R549EngineInputPlan.read(home,identity.copy(apk="e".repeat(64)))}.isFailure)
            assertTrue(runCatching{R549EngineInputPlan.record(home,identity,p)}.isFailure)
        }finally{outer.deleteRecursively()}
    }
    @Test fun historicalStoragePolicyIsPinnedAndCurrentPolicyRemainsDistinct(){
        assertEquals("R556_SHARED_PAYLOAD_V1",R549EngineInputPlan.R563_STORAGE_POLICY)
        assertEquals("R588_SHARED_PAYLOAD_V2",R557StorageMigration.POLICY)
        val common=listOf("owner=LINUX_RUNTIME","rootfs="+"d".repeat(64))
        val historical=R549EngineInputPlan.fingerprint(common+("storage-policy="+R549EngineInputPlan.R563_STORAGE_POLICY))
        val current=R549EngineInputPlan.fingerprint(common+("storage-policy="+R557StorageMigration.POLICY))
        assertNotEquals(historical,current)
    }
    @Test fun historicalRequalificationStillRejectsAnyChangedOwnerOrIdentity(){
        val prior=plan()
        R564StorageAudit.requireHistoricalEnginePlan(prior,prior)
        val changed=prior.copy(rows=prior.rows.map{
            if(it.owner==OfflineModuleId.EXPO_REACT_NATIVE)it.copy(digest="f".repeat(64)) else it
        })
        val failure=assertThrows(IllegalArgumentException::class.java){
            R564StorageAudit.requireHistoricalEnginePlan(prior,changed)
        }
        assertTrue(failure.message.orEmpty().contains("OWNERS=EXPO_REACT_NATIVE"))
        assertThrows(IllegalArgumentException::class.java){
            R564StorageAudit.requireHistoricalEnginePlan(prior,prior.copy(apk="e".repeat(64)))
        }
    }
}
