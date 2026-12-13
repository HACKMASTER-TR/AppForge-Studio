package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R553StorageOptimizationTest {
    @Test fun reencodePreservesOriginalBytesAndUnknownObjects(){
        val dir=Files.createTempDirectory("r553-compression").toFile()
        try{
            val payload=ByteArray(2*1024*1024){(it%16).toByte()}
            val tmp=File(dir,"input").apply{writeBytes(payload)}
            val digest=R525Digest.FileHasher().sha(tmp)
            val objectFile=File(dir,digest)
            Files.move(tmp.toPath(),objectFile.toPath())
            val unknown=File(dir,"unobserved").apply{writeText("keep")}
            val ref=R553StorageOptimization.ObjectRef(digest,payload.size.toLong())
            val result=R553StorageOptimization.reencode(dir,listOf(ref,ref))
            assertEquals(1,result.examined)
            assertTrue(R91PackedObject.valid(objectFile,ref.size,digest))
            assertTrue(result.storedAfter<=result.storedBefore)
            val restored=File(dir,"restored")
            R91PackedObject.materialize(objectFile,restored,ref.size,digest)
            assertArrayEquals(payload,restored.readBytes())
            assertEquals("keep",unknown.readText())
        }finally{dir.deleteRecursively()}
    }
    @Test fun alreadyCompressedObjectsRemainUnchangedAndTamperedEncodingFails(){
        val dir=Files.createTempDirectory("r553-existing-gzip").toFile()
        try{
            val payload=ByteArray(256*1024){(it%11).toByte()}
            val f=File(dir,"input").apply{writeBytes(payload)}
            val digest=R525Digest.FileHasher().sha(f)
            val obj=File(dir,digest)
            Files.move(f.toPath(),obj.toPath())
            assertTrue(R91PackedObject.compressCandidate(obj,payload.size.toLong(),digest)>0)
            val original=obj.readBytes()
            val ref=R553StorageOptimization.ObjectRef(digest,payload.size.toLong())
            val report=R553StorageOptimization.reencode(dir,listOf(ref,ref))
            assertEquals(1,report.examined);assertEquals(0,report.compressed)
            assertArrayEquals(original,obj.readBytes())
            obj.writeBytes(original.copyOf(original.size-1))
            assertTrue(runCatching{R553StorageOptimization.reencode(dir,listOf(ref))}.isFailure)
        }finally{dir.deleteRecursively()}
    }
    @Test fun rejectsConflictingSizesAndBadContent(){
        val dir=Files.createTempDirectory("r553-conflict").toFile()
        try{
            val ref=R553StorageOptimization.ObjectRef("a".repeat(64),1)
            assertTrue(runCatching{R553StorageOptimization.reencode(dir,listOf(ref,ref.copy(size=2)))}.isFailure)
            File(dir,ref.digest).writeText("x")
            assertTrue(runCatching{R553StorageOptimization.reencode(dir,listOf(ref))}.isFailure)
            assertEquals("x",File(dir,ref.digest).readText())
        }finally{dir.deleteRecursively()}
    }
}
