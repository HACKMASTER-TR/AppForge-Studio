package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R548VerifiedArchiveReuseTest {
    @Test fun verifiedArchiveImportHasIndependentInodeAndPreservesSource(){
        val home=Files.createTempDirectory("r548-import").toFile().canonicalFile
        try{
            val bytes=ByteArray(2*1024*1024){(it%251).toByte()}
            val sha=R525Digest.hex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes))
            val root=File(home,"source").apply{mkdir()}
            val source=File(root,sha+".archive").apply{writeBytes(bytes)}
            val target=File(home,"destination/archive")
            assertTrue(VerifiedArtifactCache.reuseFrom(listOf(root),target,sha,bytes.size.toLong(),3L*1024*1024))
            assertFalse(Files.isSameFile(source.toPath(),target.toPath()))
            assertArrayEquals(bytes,target.readBytes())
            target.writeText("private edit")
            assertArrayEquals(bytes,source.readBytes())
            assertFalse(VerifiedArtifactCache.reuseFrom(listOf(root),target,sha,bytes.size.toLong(),3L*1024*1024))
            assertEquals("private edit",target.readText())
        }finally{home.deleteRecursively()}
    }
    @Test fun wrongLengthAndDamagedSourceNeverPublish(){
        val home=Files.createTempDirectory("r548-import-invalid").toFile().canonicalFile
        try{
            val root=File(home,"source").apply{mkdir()}
            val sha=R525Digest.hex(java.security.MessageDigest.getInstance("SHA-256").digest("valid".toByteArray()))
            val source=File(root,sha+".archive").apply{writeText("valid")}
            val target=File(home,"destination/archive")
            assertFalse(VerifiedArtifactCache.reuseFrom(listOf(root),target,sha,6,100))
            assertFalse(target.exists())
            source.writeText("wrong")
            assertFalse(VerifiedArtifactCache.reuseFrom(listOf(root),target,sha,5,100))
            assertFalse(target.exists())
        }finally{home.deleteRecursively()}
    }
}
