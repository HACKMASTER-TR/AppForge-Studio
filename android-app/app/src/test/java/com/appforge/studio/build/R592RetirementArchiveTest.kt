package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R592RetirementArchiveTest {
    @Test fun recoveryUsesExactApprovedBytesNotLatestArchive(){
        val dir=Files.createTempDirectory("r592").toFile().canonicalFile
        try{
            val approved=File(dir,"approved.zip").apply{writeText("approved")}
            val newer=File(dir,"newer.zip").apply{writeText("newer")}
            val sha=R525Digest.FileHasher().sha(approved)
            assertEquals(newer,R573CurrentAcceptance.selectArchive(listOf(newer,approved),null))
            assertEquals(approved,R573CurrentAcceptance.selectArchive(listOf(newer,approved),sha))
            val duplicate=File(dir,"duplicate.zip").apply{writeText("approved")}
            assertThrows(IllegalStateException::class.java){
                R573CurrentAcceptance.selectArchive(listOf(approved,duplicate),sha)
            }
            approved.writeText("changed")
            assertThrows(IllegalStateException::class.java){
                R573CurrentAcceptance.selectArchive(listOf(newer,approved),sha)
            }
        }finally{dir.deleteRecursively()}
    }
}
