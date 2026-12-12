package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R549CandidateObjectGcTest{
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
