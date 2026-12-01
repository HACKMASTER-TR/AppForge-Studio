package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R249RootfsCacheTest {
    private fun legacy(dir:File,sha:String,n:Int)=File(dir,sha+"-"+n.toString(16).padStart(16,'0')+".tar.gz")
    @Test fun identicalLegacyArchivesConsolidateAndReuse(){
        val home=Files.createTempDirectory("r249").toFile()
        try{
            val dir=File(home,"verified-rootfs-downloads").apply{mkdir()}
            val data=ByteArray(128*1024){(it%17).toByte()}
            val sample=File(home,"sample").apply{writeBytes(data)}
            val sha=VerifiedModuleDownload.sha(sample)
            repeat(3){legacy(dir,sha,it).writeBytes(data)}
            val partial=File(dir,legacy(dir,sha,4).name+".part").apply{writeText("partial")}
            val invalid=legacy(dir,sha,5).apply{writeText("invalid")}
            val result=R249RootfsCache.compact(home,sha,1024L*1024)
            assertTrue(result.migrated);assertEquals(2,result.removed);assertEquals(2L*data.size,result.saved)
            assertEquals(1,result.preserved);assertArrayEquals(data,result.file.readBytes())
            assertEquals("partial",partial.readText());assertEquals("invalid",invalid.readText())
            val second=R249RootfsCache.compact(home,sha,1024L*1024)
            assertEquals(result.file,second.file);assertEquals(0L,second.saved)
        }finally{home.deleteRecursively()}
    }
    @Test fun damagedCanonicalPreservesVerifiedLegacy(){
        val home=Files.createTempDirectory("r249-invalid").toFile()
        try{
            val dir=File(home,"verified-rootfs-downloads").apply{mkdir()}
            val sample=File(home,"sample").apply{writeText("trusted")}
            val sha=VerifiedModuleDownload.sha(sample)
            val old=legacy(dir,sha,1).apply{writeText("trusted")}
            R249RootfsCache.canonical(home,sha).writeText("damaged")
            assertThrows(IllegalArgumentException::class.java){R249RootfsCache.compact(home,sha,1024L)}
            assertEquals("trusted",old.readText())
        }finally{home.deleteRecursively()}
    }
    @Test fun cancellationLeavesLegacyCopy(){
        val home=Files.createTempDirectory("r249-cancel").toFile()
        try{
            val dir=File(home,"verified-rootfs-downloads").apply{mkdir()}
            val sample=File(home,"sample").apply{writeText("trusted")}
            val sha=VerifiedModuleDownload.sha(sample)
            val old=legacy(dir,sha,1).apply{writeText("trusted")}
            assertThrows(IllegalStateException::class.java){R249RootfsCache.compact(home,sha,1024L){error("stop")}}
            assertEquals("trusted",old.readText());assertFalse(R249RootfsCache.canonical(home,sha).exists())
        }finally{home.deleteRecursively()}
    }
}
