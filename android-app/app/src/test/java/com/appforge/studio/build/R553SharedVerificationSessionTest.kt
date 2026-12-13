package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R553SharedVerificationSessionTest {
    @Test fun repeatedIdentityUsesProofOnlyWhenChangeMetadataAvailable(){
        val dir=Files.createTempDirectory("r553-shared-proof").toFile()
        try{
            val f=File(dir,"object").apply{writeText("payload")}
            val sha=R525Digest.FileHasher().sha(f)
            val s=R553SharedVerificationSession()
            var calls=0
            fun verify(session:R553SharedVerificationSession){session.verify(f,sha,7,"ARCHIVE_RAW"){calls++;assertEquals(sha,R525Digest.FileHasher().sha(f))}}
            verify(s);verify(s)
            val supported=Files.readAttributes(f.toPath(),java.nio.file.attribute.BasicFileAttributes::class.java).fileKey()!=null &&
                runCatching{Files.getAttribute(f.toPath(),"unix:ctime") is java.nio.file.attribute.FileTime}.getOrDefault(false)
            assertEquals(if(supported)1 else 2,calls)
            verify(R553SharedVerificationSession())
            assertEquals(if(supported)2 else 3,calls)
            f.writeText("changed")
            assertTrue(runCatching{verify(s)}.isFailure)
        }finally{dir.deleteRecursively()}
    }
    @Test fun failedProofDoesNotCreateReceipt(){
        val dir=Files.createTempDirectory("r553-shared-fail").toFile()
        try{
            val f=File(dir,"object").apply{writeText("payload")}
            val s=R553SharedVerificationSession()
            val sha=R525Digest.FileHasher().sha(f)
            assertTrue(runCatching{s.verify(f,sha,7,"ARCHIVE_RAW"){error("stop")}}.isFailure)
            var checked=false
            s.verify(f,sha,7,"ARCHIVE_RAW"){checked=true}
            assertTrue(checked)
        }finally{dir.deleteRecursively()}
    }
}
