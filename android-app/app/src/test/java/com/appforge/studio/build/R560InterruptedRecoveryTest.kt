package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class R560InterruptedRecoveryTest {
    private val original=R549UpdateTransaction.Identity(R560InterruptedRecovery.SOURCE_APK,
        "b".repeat(64),"c".repeat(64),1,listOf(R70SharedArchives.Pin("sample","d".repeat(64),1L)))
    private val next=original.copy(apk="e".repeat(64))
    private val prefix=R548EngineSpec.installOrder.takeWhile{it!=OfflineModuleId.RUST_ANDROID_NDK}
    @Test fun onlyExactInterruptedIdentityCanBridge(){
        val old=R549UpdateTransaction.Record(R560InterruptedRecovery.SOURCE_STAGE,original,prefix)
        R560InterruptedRecovery.requireBridge(old,next)
        assertThrows(IllegalArgumentException::class.java){R560InterruptedRecovery.requireBridge(old,next.copy(sequence=2))}
        assertThrows(IllegalArgumentException::class.java){R560InterruptedRecovery.requireBridge(old.copy(completed=R548EngineSpec.installOrder),next)}
        assertThrows(IllegalArgumentException::class.java){R560InterruptedRecovery.requireBridge(old.copy(stage="stage-00000000-0000-0000-0000-000000000001"),next)}
    }
    @Test fun completeBridgeRejectsChangedInputsAndPreservesBothJournals(){
        val outer=Files.createTempDirectory("r562-recovery").toFile()
        try{
            val family=File(outer,"r540-migration-v1").apply{mkdir()}
            val home=File(family,R560InterruptedRecovery.SOURCE_STAGE).apply{mkdir()}
            var old=R549UpdateTransaction.begin(home,original)
            for(id in prefix)old=R549UpdateTransaction.completeOwner(home,old,id)
            val oldPlan=R549EngineInputPlan.Plan(original.apk,original.manifest,original.signature,original.sequence,
                R548EngineSpec.installOrder.map{R549EngineInputPlan.Row(it,"f".repeat(64))})
            R549EngineInputPlan.record(home,original,oldPlan)
            val first=R549UpdateTransaction.rebindRecovery(home,old,next)
            var complete=first
            for(id in R548EngineSpec.installOrder.drop(prefix.size))complete=R549UpdateTransaction.completeOwner(home,complete,id)
            val files=listOf("r549-update-transaction-v1.txt","r560-recovery-transaction-v1.txt","r549-engine-inputs-v1.txt").map{File(home,it)}
            val before=files.map{it.readBytes()}
            val target=next.copy(apk="a".repeat(64))
            assertThrows(IllegalArgumentException::class.java){R549UpdateTransaction.rebindCompleteRecovery(home,complete,target.copy(sequence=2))}
            val rebound=R549UpdateTransaction.rebindCompleteRecovery(home,complete,target)
            assertEquals(R548EngineSpec.installOrder,rebound.completed)
            assertEquals(rebound,R549UpdateTransaction.requireResume(home,target))
            assertEquals(oldPlan.copy(apk=target.apk),R549EngineInputPlan.read(home,target))
            files.zip(before).forEach{(file,bytes)->assertArrayEquals(bytes,file.readBytes())}
            assertThrows(IllegalArgumentException::class.java){R549UpdateTransaction.rebindCompleteRecovery(home,rebound,target.copy(apk="9".repeat(64)))}
        }finally{outer.deleteRecursively()}
    }
    @Test fun bridgePublishesNewJournalWithoutChangingOriginalAndResumesMonotonically(){
        val outer=Files.createTempDirectory("r560-recovery").toFile()
        try{
            val family=File(outer,"r540-migration-v1").apply{mkdir()}
            val home=File(family,R560InterruptedRecovery.SOURCE_STAGE).apply{mkdir()}
            var old=R549UpdateTransaction.begin(home,original)
            for(id in prefix)old=R549UpdateTransaction.completeOwner(home,old,id)
            val oldPlan=R549EngineInputPlan.Plan(original.apk,original.manifest,original.signature,original.sequence,
                R548EngineSpec.installOrder.map{R549EngineInputPlan.Row(it,"f".repeat(64))})
            R549EngineInputPlan.record(home,original,oldPlan)
            val oldFile=File(home,"r549-update-transaction-v1.txt")
            val oldBytes=oldFile.readBytes()
            val planFile=File(home,"r549-engine-inputs-v1.txt")
            val planBytes=planFile.readBytes()
            val rebound=R549UpdateTransaction.rebindRecovery(home,old,next)
            assertEquals(rebound,R549UpdateTransaction.requireResume(home,next))
            assertEquals(old,R549UpdateTransaction.readOriginal(home))
            assertEquals(oldPlan.copy(apk=next.apk),R549EngineInputPlan.read(home,next))
            val completed=R549UpdateTransaction.completeOwner(home,rebound,OfflineModuleId.RUST_ANDROID_NDK)
            assertEquals(completed,R549UpdateTransaction.read(home))
            assertArrayEquals(oldBytes,oldFile.readBytes())
            assertArrayEquals(planBytes,planFile.readBytes())
            assertThrows(IllegalArgumentException::class.java){R549UpdateTransaction.requireResume(home,original)}
        }finally{outer.deleteRecursively()}
    }
}
