package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R209XzCodecTest {
    @Test fun xzRoundTripAndTamperingFailsClosed(){
        val dir=Files.createTempDirectory("r209-xz").toFile()
        try{
            val data=ByteArray(512*1024){(it%19).toByte()}
            val raw=File(dir,"raw").apply{writeBytes(data)}
            val sha=VerifiedModuleDownload.sha(raw)
            val f=File(dir,sha);raw.copyTo(f)
            assertTrue(R209XzCodec.recompress(f,data.size.toLong(),sha)>0)
            assertTrue(R209XzCodec.isXz(f))
            val out=File(dir,"restored")
            R91PackedObject.materialize(f,out,data.size.toLong(),sha)
            assertArrayEquals(data,out.readBytes())
            val encoded=f.readBytes()
            encoded[encoded.size/2]=(encoded[encoded.size/2].toInt() xor 0xff).toByte()
            f.writeBytes(encoded)
            assertFalse(R91PackedObject.valid(f,data.size.toLong(),sha))
        }finally{dir.deleteRecursively()}
    }
    @Test fun cancellationDoesNotPublishEncodedObject(){
        val dir=Files.createTempDirectory("r209-cancel").toFile()
        try{
            val data=ByteArray(512*1024){(it%11).toByte()}
            val f=File(dir,"raw").apply{writeBytes(data)}
            val sha=VerifiedModuleDownload.sha(f)
            assertThrows(IllegalArgumentException::class.java){
                R209XzCodec.recompress(f,data.size.toLong(),sha){throw IllegalStateException("stop")}
            }
            assertArrayEquals(data,f.readBytes())
        }finally{dir.deleteRecursively()}
    }
    @Test fun tarXzReadOnlyMatch(){
        val dir=Files.createTempDirectory("r209-tar").toFile()
        try{
            val data=ByteArray(128*1024){(it%17).toByte()}
            val raw=File(dir,"raw").apply{writeBytes(data)}
            val sha=VerifiedModuleDownload.sha(raw)
            val f=File(dir,"source.tar.xz")
            org.tukaani.xz.XZOutputStream(f.outputStream(),org.tukaani.xz.LZMA2Options(1)).use{out->
                org.apache.commons.compress.archivers.tar.TarArchiveOutputStream(out).use{tar->
                    val entry=org.apache.commons.compress.archivers.tar.TarArchiveEntry("sdk/test")
                    entry.size=data.size.toLong()
                    tar.putArchiveEntry(entry);tar.write(data);tar.closeArchiveEntry();tar.finish()
                }
            }
            val before=VerifiedModuleDownload.sha(f)
            val result=R139TarReview.compare(f,f.name,mapOf(sha to data.size.toLong()),1024L*1024)
            assertEquals(setOf(sha),result.matches)
            assertFalse(result.unavailable);assertFalse(result.partial)
            assertEquals(before,VerifiedModuleDownload.sha(f))
        }finally{dir.deleteRecursively()}
    }
}
