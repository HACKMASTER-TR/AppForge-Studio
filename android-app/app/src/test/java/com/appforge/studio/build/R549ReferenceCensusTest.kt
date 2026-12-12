package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R549ReferenceCensusTest {
    @Test fun observesSharedAndMissingObjectsWithoutDeletingUnknowns(){
        val dir=Files.createTempDirectory("r549-refs").toFile()
        try{
            val a="a".repeat(64);val b="b".repeat(64);val c="c".repeat(64)
            File(dir,a).writeText("shared")
            File(dir,c).writeText("old")
            File(dir,"unknown.part").writeText("unknown")
            val refs=listOf(R549ReferenceCensus.Ref(a,6),R549ReferenceCensus.Ref(a,6),R549ReferenceCensus.Ref(b,9))
            val result=R549ReferenceCensus.inspect(dir,refs,"")
            assertEquals(R549ReferenceCensus.Census(1,3,1,6,1,3,1),result)
            assertEquals(3,dir.listFiles()!!.size)
            assertTrue(runCatching{R549ReferenceCensus.inspect(dir,refs+R549ReferenceCensus.Ref(a,7),"")}.isFailure)
        }finally{dir.deleteRecursively()}
    }
    @Test fun archiveNamespaceDoesNotFollowSymlinks(){
        val dir=Files.createTempDirectory("r549-ref-archive").toFile()
        try{
            val sha="a".repeat(64)
            val outside=File(dir,"ordinary").apply{writeText("safe")}
            Files.createSymbolicLink(File(dir,sha+".archive").toPath(),outside.toPath())
            val result=R549ReferenceCensus.inspect(dir,listOf(R549ReferenceCensus.Ref(sha,4)),".archive")
            assertEquals(1,result.missing);assertEquals(2,result.unknown)
            assertEquals("safe",outside.readText())
        }finally{dir.deleteRecursively()}
    }
}
