package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class R525DigestTest {
    private fun old(bytes: ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)}
    @Test fun allByteValuesMatchLegacyHex() {
        val bytes=ByteArray(256){it.toByte()}
        assertEquals(bytes.joinToString(""){"%02x".format(it)},R525Digest.hex(bytes))
    }
    @Test fun streamingSealMatchesLegacyIncludingUnicode() {
        for(lines in listOf(emptyList(),listOf(""),listOf("a","","Türkçe 😀","z"))) {
            assertEquals(old(lines.joinToString("\n").toByteArray()),R525Digest.linesSha(lines.asSequence()))
        }
    }
    @Test fun reusableHasherPreservesAllFileBytes() {
        val f=File.createTempFile("r525",".bin")
        try {
            val h=R525Digest.FileHasher()
            for(n in listOf(0,1,65535,65536,65537,1000000)) {
                val bytes=ByteArray(n){(it*31).toByte()}
                f.writeBytes(bytes)
                assertEquals(old(bytes),h.sha(f))
            }
        } finally { f.delete() }
    }
    @Test fun cancellationDoesNotPoisonSubsequentDigest() {
        val f=File.createTempFile("r525",".bin")
        try {
            f.writeBytes(ByteArray(100000){it.toByte()})
            val h=R525Digest.FileHasher()
            var calls=0
            assertTrue(runCatching { h.sha(f){ if(++calls==2) error("cancel") } }.isFailure)
            assertEquals(old(f.readBytes()),h.sha(f))
        } finally { f.delete() }
    }
}
