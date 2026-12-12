package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R549CandidateObjectGcTest{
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
