package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class R588SharedPayloadTest {
    @Test fun ndkHostPayloadDedupDoesNotMoveAliasesOrCompiler(){
        val outer=Files.createTempDirectory("r588-ndk").toFile()
        try{
            val root=File(outer,"root").apply{mkdir()}
            val cas=File(outer,"cas").apply{mkdir()}
            val base="opt/appforge-device/r543-ndk30/"
            val payload=ByteArray(65536){(it%31).toByte()}
            fun put(rel:String)=File(root,rel).apply{parentFile!!.mkdirs();writeBytes(payload)}
            val library=put(base+"llvm/usr/lib/aarch64-linux-gnu/libExample.so.21")
            val system=put(base+"system/usr/lib/aarch64-linux-gnu/libExample.so.21")
            val linked=put(base+"llvm/usr/lib/aarch64-linux-gnu/libLinked.so.21")
            Files.createSymbolicLink(File(linked.parentFile,"libLinked.so").toPath(),Paths.get(linked.name))
            val compiler=put(base+"llvm/usr/lib/llvm-21/bin/clang").apply{setExecutable(true)}
            val receipt=put(base+"assembly.json")
            assertEquals(2,R549ToolProjection.compact(root,cas,emptySet()).files)
            assertFalse(library.exists());assertFalse(system.exists())
            assertTrue(linked.isFile && compiler.isFile && receipt.isFile)
            assertEquals(1,cas.listFiles()!!.size)
            assertEquals(2,R549ToolProjection.restore(root,cas).files)
            assertArrayEquals(payload,library.readBytes());assertArrayEquals(payload,system.readBytes())
            library.writeText("private")
            assertArrayEquals(payload,system.readBytes())
        }finally{outer.deleteRecursively()}
    }
    @Test fun smallerNpmObjectsRequireExactContentAddress(){
        val outer=Files.createTempDirectory("r588-npm").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val root=File(outer,"root").apply{mkdir()}
            val data=ByteArray(20*1024){(it%31).toByte()}
            val digest=R525Digest.hex(MessageDigest.getInstance("SHA-512").digest(data))
            val relative="opt/appforge-device/r545-expo-candidate/npm-cache/_cacache/content-v2/sha512/"+digest.take(2)+"/"+digest.substring(2,4)+"/"+digest.substring(4)
            val file=File(root,relative).apply{parentFile!!.mkdirs();writeBytes(data)}
            assertEquals(1,R549ToolProjection.compact(root,cas,emptySet()).npmFiles)
            assertFalse(file.exists())
            assertEquals(1,R549ToolProjection.restore(root,cas).npmFiles)
            assertArrayEquals(data,file.readBytes())
        }finally{outer.deleteRecursively()}
    }
}
