package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.util.Random
import org.junit.Assert.*
import org.junit.Test

class R109BlocksTest {
    @Test fun commonBlocksAreStoredOnceAndExactBytesRestore() {
        val dir=Files.createTempDirectory("r109-blocks").toFile()
        try{
            val objects=File(dir,"objects").apply{mkdir()}
            val common=ByteArray(512*1024);Random(19).nextBytes(common)
            val items=(1..3).map{i->
                val bytes=common+ByteArray(256*1024){i.toByte()}
                val src=File(dir,"src$i").apply{writeBytes(bytes)}
                val sha=VerifiedModuleDownload.sha(src)
                val dst=File(objects,sha);src.copyTo(dst)
                R109Blocks.Item(dst,bytes.size.toLong(),sha)
            }
            val report=R109Blocks.optimize(objects,items)
            assertTrue(report,report.contains("OBJECTS=3"))
            for((i,item) in items.withIndex()){
                assertTrue(R109Blocks.isManifest(item.file))
                val restored=File(dir,"out$i")
                R91PackedObject.materialize(item.file,restored,item.size,item.sha)
                assertArrayEquals(File(dir,"src"+(i+1)).readBytes(),restored.readBytes())
            }
            assertEquals(0L,R109Blocks.sweep(objects,items))
            items.forEach{assertTrue(it.file.delete())}
            assertTrue(R109Blocks.sweep(objects,emptyList())>0)
        }finally{dir.deleteRecursively()}
    }
    @Test fun randomSingleObjectIsNotReplacedWithoutSavings() {
        val dir=Files.createTempDirectory("r109-random").toFile()
        try{
            val objects=File(dir,"objects").apply{mkdir()}
            val bytes=ByteArray(768*1024);Random(29).nextBytes(bytes)
            val source=File(dir,"source").apply{writeBytes(bytes)}
            val sha=VerifiedModuleDownload.sha(source);val dest=File(objects,sha);source.copyTo(dest)
            R109Blocks.optimize(objects,listOf(R109Blocks.Item(dest,bytes.size.toLong(),sha)))
            assertFalse(R109Blocks.isManifest(dest));assertArrayEquals(bytes,dest.readBytes())
        }finally{dir.deleteRecursively()}
    }
    @Test fun corruptBlockCannotBeRestored() {
        val dir=Files.createTempDirectory("r109-corrupt").toFile()
        try{
            val objects=File(dir,"objects").apply{mkdir()}
            val source=File(dir,"source").apply{writeBytes(ByteArray(768*1024))}
            val sha=VerifiedModuleDownload.sha(source);val dest=File(objects,sha);source.copyTo(dest)
            val item=R109Blocks.Item(dest,source.length(),sha)
            R109Blocks.optimize(objects,listOf(item))
            assertTrue(R109Blocks.isManifest(dest))
            File(dir,"blocks-v1").listFiles()!!.first{it.isFile}.writeText("corrupt")
            assertFalse(R91PackedObject.valid(dest,item.size,item.sha))
        }finally{dir.deleteRecursively()}
    }
    @Test fun gradleFailureSummarySurvivesLongStacktrace() {
        val output="FAILURE: Build failed with an exception.\n* What went wrong:\nCould not resolve dependency example\n"+(1..300).joinToString("\n"){"at stack.frame"+it}
        val result=R88ProjectMatrix.diagnosticFailure(output)
        assertTrue(result.any{it.contains("Could not resolve dependency example")})
        assertTrue(result.size<=96)
    }
}
