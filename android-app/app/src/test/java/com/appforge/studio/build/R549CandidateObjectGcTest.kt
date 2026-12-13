package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R549CandidateObjectGcTest{
    @Test fun freshLocalSealRequiredForEveryDonorClaim(){
        val origin=R549CandidateObjectGc.RootIdentity("stage-a",OfflineModuleId.ANDROID_CORE)
        val other=R549CandidateObjectGc.RootIdentity("stage-a",OfflineModuleId.PYTHON_ANDROID)
        val seal="a".repeat(64)
        val claim=R549CandidateObjectGc.DonorClaim(origin,seal)
        R549CandidateObjectGc.requireDonorClaims(mapOf(origin to seal),listOf(claim,claim))
        assertTrue(runCatching{R549CandidateObjectGc.requireDonorClaims(emptyMap(),listOf(claim))}.isFailure)
        assertTrue(runCatching{R549CandidateObjectGc.requireDonorClaims(mapOf(other to seal),listOf(claim))}.isFailure)
        assertTrue(runCatching{R549CandidateObjectGc.requireDonorClaims(mapOf(origin to "b".repeat(64)),listOf(claim))}.isFailure)
        assertTrue(runCatching{R549CandidateObjectGc.requireDonorClaims(mapOf(origin to "bad"),listOf(claim.copy(seal="bad")))}.isFailure)
    }
    @Test fun quarantineBlocksBeforeContentInspectionWithoutDeletion(){
        val dir=Files.createTempDirectory("r553-quarantine").toFile()
        try{
            val stage=File(dir,"stage-test").apply{mkdir()}
            val quarantine=File(stage,"r545-expo-quarantine-test").apply{mkdir()}
            val retained=File(quarantine,"opaque").apply{writeText("keep")}
            Files.createSymbolicLink(File(stage,"r545-expo-quarantine-link").toPath(),quarantine.toPath())
            val blocked=runCatching{R549CandidateObjectGc.requireNoQuarantine(listOf(stage))}.exceptionOrNull()
            assertTrue(blocked is R549CandidateObjectGc.QuarantineBlocked)
            assertEquals(2,(blocked as R549CandidateObjectGc.QuarantineBlocked).count)
            assertTrue(blocked.report().contains("R549_GC_REVIEW=BLOCKED"))
            assertTrue(blocked.report().contains("DELETE=NO"))
            assertEquals("keep",retained.readText())
            assertTrue(Files.isSymbolicLink(File(stage,"r545-expo-quarantine-link").toPath()))
            val clean=File(dir,"clean").apply{mkdir()}
            R549CandidateObjectGc.requireNoQuarantine(listOf(clean))
        }finally{dir.deleteRecursively()}
    }
    @Test fun exactApprovedBatchOnlyAndStaleOrDeniedLeavesBytesIntact(){
        val dir=Files.createTempDirectory("r549-gc-apply").toFile()
        try{
            fun put(text:String):String{
                val tmp=File(dir,"tmp").apply{writeText(text)}
                val sha=R525Digest.FileHasher().sha(tmp)
                Files.move(tmp.toPath(),File(dir,sha).toPath())
                return sha
            }
            val retained=put("retained")
            val orphan=put("orphan")
            val refs=setOf(retained)
            val p=R549CandidateObjectGc.plan(dir,refs)
            assertTrue(runCatching{R549CandidateObjectGc.removeReviewed(dir,refs,p,false)}.isFailure)
            assertTrue(File(dir,orphan).isFile)
            val extra=put("extra")
            assertTrue(runCatching{R549CandidateObjectGc.removeReviewed(dir,refs,p,true)}.isFailure)
            assertTrue(File(dir,orphan).isFile && File(dir,extra).isFile)
            val fresh=R549CandidateObjectGc.plan(dir,refs)
            val removed=mutableListOf<String>()
            val result=R549CandidateObjectGc.removeReviewed(dir,refs,fresh,true,removed={removed.add(it.sha)})
            assertEquals(R549CandidateObjectGc.Removal(2,11),result)
            assertEquals(setOf(orphan,extra),removed.toSet())
            assertEquals("retained",File(dir,retained).readText())
            assertEquals(listOf(retained),dir.list()!!.toList())
        }finally{dir.deleteRecursively()}
    }
    @Test fun exactRawUnreferencedOnlyAndNeverDeletes(){
        val dir=Files.createTempDirectory("r549-gc").toFile()
        try{
            fun put(text:String):String{
                val tmp=File(dir,"tmp").apply{writeText(text)}
                val sha=R525Digest.FileHasher().sha(tmp)
                Files.move(tmp.toPath(),File(dir,sha).toPath())
                return sha
            }
            val retained=put("retained")
            val orphan=put("orphan")
            File(dir,"a".repeat(64)).writeText("unknown or corrupt")
            File(dir,"unknown.part").writeText("unknown")
            Files.createSymbolicLink(File(dir,"b".repeat(64)).toPath(),File(dir,orphan).toPath())
            val plan=R549CandidateObjectGc.plan(dir,setOf(retained))
            assertEquals(listOf(R549CandidateObjectGc.ObjectRow(orphan,6)),plan.candidates)
            assertEquals(1,plan.protected)
            assertEquals(3,plan.unknown)
            assertEquals(5,dir.listFiles()!!.size)
            assertTrue(runCatching{R549CandidateObjectGc.plan(dir,setOf("c".repeat(64)))}.isFailure)
        }finally{dir.deleteRecursively()}
    }
}
