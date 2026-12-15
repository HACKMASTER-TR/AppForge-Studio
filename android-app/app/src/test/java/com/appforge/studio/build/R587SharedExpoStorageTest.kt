package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class R587SharedExpoStorageTest {
    private fun digest(data:ByteArray,algorithm:String)=R525Digest.hex(MessageDigest.getInstance(algorithm).digest(data))
    private fun entry(bytes:Long,sha:String)=RuntimeGenerationStore.Entry("file",bytes,sha,false,"OWNER_READ")
    @Test fun reuseAndDuplicateCandidatesPrioritizedWithinBound(){
        val shared=entry(8192,"a".repeat(64))
        val duplicate=entry(16384,"b".repeat(64))
        val large=entry(1048576,"c".repeat(64))
        val input=linkedMapOf("large" to large,"duplicate2" to duplicate,"duplicate1" to duplicate,"shared" to shared)
        val selected=R549ToolProjection.selectEntries(input,3){it==shared}
        assertEquals(listOf("shared","duplicate1","duplicate2"),selected.keys.toList())
        assertEquals(listOf("large"),R549ToolProjection.selectEntries(mapOf("large" to large),1){false}.keys.toList())
    }
    @Test fun expoMavenArchiveSharesWithAndroidAndRestoresIndependently(){
        val outer=Files.createTempDirectory("r587-expo").toFile()
        try{
            val data=ByteArray(65536){(it%31).toByte()}
            val address=digest(data,"SHA-1")
            val suffix="caches/modules-2/files-2.1/com.example/library/1.0/"+address+"/library.jar"
            val paths=listOf("root/.gradle-appforge/"+suffix,"opt/appforge-device/r545-expo-candidate/gradle-home/"+suffix)
            val cas=File(outer,"cas").apply{mkdir()}
            for((i,relative) in paths.withIndex()){
                val root=File(outer,"root"+i).apply{mkdir()}
                val payload=File(root,relative).apply{parentFile!!.mkdirs();writeBytes(data)}
                val state=File(root,"opt/appforge-device/r545-expo-candidate/gradle-home/caches/9.4.1/transforms/state.jar").apply{parentFile!!.mkdirs();writeBytes(data)}
                val result=R549ToolProjection.compact(root,cas,emptySet())
                assertEquals(1,result.files)
                if(i==1)assertEquals(0L,result.newBytes)
                assertFalse(payload.exists());assertTrue(state.exists())
                assertEquals(1,R549ToolProjection.restore(root,cas).files)
                assertArrayEquals(data,payload.readBytes())
                assertFalse(Files.isSameFile(payload.toPath(),cas.listFiles()!!.single().toPath()))
            }
            assertEquals(1,cas.listFiles()!!.size)
        }finally{outer.deleteRecursively()}
    }
    @Test fun wrongExpoCacheAddressDoesNotProject(){
        val outer=Files.createTempDirectory("r587-bad").toFile()
        try{
            val root=File(outer,"root").apply{mkdir()}
            val cas=File(outer,"cas").apply{mkdir()}
            val relative="opt/appforge-device/r545-expo-candidate/gradle-home/caches/modules-2/files-2.1/com.example/lib/1.0/"+"a".repeat(40)+"/lib.jar"
            val file=File(root,relative).apply{parentFile!!.mkdirs();writeBytes(ByteArray(8192))}
            assertThrows(IllegalArgumentException::class.java){R549ToolProjection.compact(root,cas,emptySet())}
            assertTrue(file.exists());assertNull(R549ToolProjection.read(root));assertTrue(cas.listFiles()!!.isEmpty())
        }finally{outer.deleteRecursively()}
    }
}
