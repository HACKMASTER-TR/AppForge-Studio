package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.util.Random
import org.junit.Assert.*
import org.junit.Test

class R99CodecTest {
    @Test fun singlePackedObjectPreservesOriginalAndRestores() {
        val dir=Files.createTempDirectory("r99-single").toFile()
        try {
            val data=ByteArray(512*1024){(it%23).toByte()}
            val src=File(dir,"source").apply{writeBytes(data)}
            val sha=VerifiedModuleDownload.sha(src)
            val obj=File(dir,"object")
            assertTrue(R99Codec.storeSmaller(src,obj,data.size.toLong(),sha)>0)
            assertArrayEquals(data,src.readBytes())
            val restored=File(dir,"restored")
            R91PackedObject.materialize(obj,restored,data.size.toLong(),sha)
            assertArrayEquals(data,restored.readBytes())
        } finally {dir.deleteRecursively()}
    }
    @Test fun incompressibleContentIsNotPublished() {
        val dir=Files.createTempDirectory("r99-random").toFile()
        try {
            val bytes=ByteArray(512*1024);Random(42).nextBytes(bytes)
            val src=File(dir,"source").apply{writeBytes(bytes)}
            val dest=File(dir,"object")
            assertEquals(0L,R99Codec.storeSmaller(src,dest,src.length(),VerifiedModuleDownload.sha(src)))
            assertFalse(dest.exists())
            assertArrayEquals(bytes,src.readBytes())
        } finally {dir.deleteRecursively()}
    }
    @Test fun canceledCandidateLeavesOriginalAndNoObject() {
        val dir=Files.createTempDirectory("r99-cancel").toFile()
        try {
            val src=File(dir,"source").apply{writeBytes(ByteArray(512*1024))}
            val sha=VerifiedModuleDownload.sha(src);val dest=File(dir,"object")
            assertThrows(IllegalStateException::class.java){R99Codec.storeSmaller(src,dest,src.length(),sha){error("stop")}}
            assertFalse(dest.exists());assertEquals(sha,VerifiedModuleDownload.sha(src));assertEquals(1,dir.listFiles()!!.size)
        } finally {dir.deleteRecursively()}
    }
    @Test fun bzipEncodingIsDecodedAndHashChecked() {
        val dir=Files.createTempDirectory("r99-bzip").toFile()
        try {
            val bytes=ByteArray(512*1024){(it%7).toByte()}
            val src=File(dir,"source").apply{writeBytes(bytes)}
            val dest=File(dir,"object")
            org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream(dest.outputStream(),9).use{it.write(bytes)}
            val sha=VerifiedModuleDownload.sha(src)
            assertTrue(R99Codec.isBzip(dest))
            assertTrue(R91PackedObject.valid(dest,bytes.size.toLong(),sha))
            assertFalse(R91PackedObject.valid(dest,bytes.size.toLong(),"a".repeat(64)))
            val restored=File(dir,"restored")
            R91PackedObject.materialize(dest,restored,bytes.size.toLong(),sha)
            assertArrayEquals(bytes,restored.readBytes())
        } finally {dir.deleteRecursively()}
    }
}
