package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R91PackedObjectTest {
    @Test fun atomicCompressionRestoresExactOriginal() {
        val dir=Files.createTempDirectory("r91-pack").toFile()
        try {
            val data=ByteArray(2*1024*1024){(it%19).toByte()}
            val f=File(dir,"object").apply{writeBytes(data)}
            val sha=VerifiedModuleDownload.sha(f)
            assertTrue(R91PackedObject.compress(f,data.size.toLong(),sha)>0)
            assertTrue(R91PackedObject.valid(f,data.size.toLong(),sha))
            assertEquals(0L,R91PackedObject.compress(f,data.size.toLong(),sha))
            val restored=File(dir,"restored")
            R91PackedObject.materialize(f,restored,data.size.toLong(),sha)
            assertArrayEquals(data,restored.readBytes())
        } finally {dir.deleteRecursively()}
    }
    @Test fun explicitCandidateCompressionIncludesSmallerObjectsWithoutChangingLegacyPolicy(){
        val dir=Files.createTempDirectory("r553-small-pack").toFile()
        try{
            val data=ByteArray(256*1024){(it%17).toByte()}
            val f=File(dir,"object").apply{writeBytes(data)}
            val size=f.length();val sha=VerifiedModuleDownload.sha(f)
            assertEquals(0L,R91PackedObject.compress(f,size,sha))
            assertTrue(R91PackedObject.compressCandidate(f,size,sha)>=4096)
            assertTrue(R91PackedObject.valid(f,size,sha))
            val out=File(dir,"restored")
            R91PackedObject.materialize(f,out,size,sha)
            assertArrayEquals(data,out.readBytes())
        }finally{dir.deleteRecursively()}
    }
    @Test fun wrongDigestOrExpansionCannotPass() {
        val dir=Files.createTempDirectory("r91-bad").toFile()
        try {
            val f=File(dir,"object").apply{writeBytes(ByteArray(1024*1024))}
            val size=f.length();val sha=VerifiedModuleDownload.sha(f)
            R91PackedObject.compress(f,size,sha)
            assertFalse(R91PackedObject.valid(f,size,"a".repeat(64)))
            assertFalse(R91PackedObject.valid(f,size-1,sha))
        } finally {dir.deleteRecursively()}
    }
    @Test fun canceledSmallCandidateCompressionRetainsRawObject() {
        val dir=Files.createTempDirectory("r581-cancel").toFile()
        try {
            val f=File(dir,"object").apply{writeBytes(ByteArray(32768))}
            val size=f.length();val sha=VerifiedModuleDownload.sha(f)
            assertThrows(java.util.concurrent.CancellationException::class.java){
                R91PackedObject.compressSmallCandidate(f,size,sha){throw java.util.concurrent.CancellationException("stop")}
            }
            assertEquals(size,f.length())
            assertTrue(R91PackedObject.valid(f,size,sha))
            assertEquals(1,dir.listFiles()!!.size)
        }finally{dir.deleteRecursively()}
    }
    @Test fun canceledCompressionRetainsRawObject() {
        val dir=Files.createTempDirectory("r91-cancel").toFile()
        try {
            val f=File(dir,"object").apply{writeBytes(ByteArray(1024*1024))}
            val size=f.length();val sha=VerifiedModuleDownload.sha(f)
            assertThrows(IllegalStateException::class.java){R91PackedObject.compress(f,size,sha){error("stop")}}
            assertEquals(size,f.length())
            assertTrue(R91PackedObject.valid(f,size,sha))
            assertEquals(1,dir.listFiles()!!.size)
        } finally {dir.deleteRecursively()}
    }
}
