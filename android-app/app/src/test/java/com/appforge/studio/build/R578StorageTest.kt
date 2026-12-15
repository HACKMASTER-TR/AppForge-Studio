package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class R578StorageTest {
    @Test fun smallObjectCompressionPreservesExactContent(){
        val root=Files.createTempDirectory("r578-cas").toFile().canonicalFile
        try{
            val original=ByteArray(32768){(it%7).toByte()}
            val sha=R525Digest.hex(java.security.MessageDigest.getInstance("SHA-256").digest(original))
            val obj=File(root,sha).apply{writeBytes(original)}
            assertTrue(R91PackedObject.compressSmallCandidate(obj,original.size.toLong(),sha)>4096)
            assertTrue(R91PackedObject.valid(obj,original.size.toLong(),sha))
            assertArrayEquals(original,R91PackedObject.decodedInput(obj,original.size.toLong()).use{it.readBytes()})
        }finally{root.deleteRecursively()}
    }
    @Test fun cleanStorageSlotRequiresCompletedRetirementAndReserve(){
        val empty=R540SelectionStore.State(0,null,null)
        val intent=R576FinalRetirement.Intent("a".repeat(64),"b".repeat(64),"c".repeat(64),7)
        val retired=R576FinalRetirement.Progress(intent,2,true)
        val ids=listOf(R564StorageAudit.STAGE)
        val bytes=10000000000L
        val free=R557StorageMigration.requiredFreeBytes(bytes)
        R557StorageMigration.requireRetiredPairSlot(ids,listOf(true),empty,empty,retired,bytes,free)
        assertThrows(IllegalArgumentException::class.java){
            R557StorageMigration.requireRetiredPairSlot(ids,listOf(true),empty,empty,retired.copy(complete=false),bytes,free)
        }
        assertThrows(IllegalArgumentException::class.java){
            R557StorageMigration.requireRetiredPairSlot(ids,listOf(true),empty,empty,retired,bytes,free-1)
        }
    }
}
