package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest

class R78CTmpProofTest {
    private val dir=RuntimeGenerationStore.Entry("directory",0,"",true,"OWNER_READ")
    private val file=RuntimeGenerationStore.Entry("file",5,"fixture",false,"OWNER_READ")
    private fun digest(m:Map<String,RuntimeGenerationStore.Entry>)=MessageDigest.getInstance("SHA-256")
        .digest(m.toSortedMap().entries.joinToString("\n"){it.key+"\t"+it.value}.toByteArray()).joinToString(""){"%02x".format(it)}
    @Test fun exactOriginalSealRequiresOnlyAddedSubtrees() {
        val original=mapOf("" to dir,"tmp" to dir,"tmp/keep" to file,"usr" to dir,"usr/tool" to file)
        val current=original+mapOf("tmp/a" to dir,"tmp/a/child" to file,"tmp/b" to file)
        val r=R78CTmpProof.search(current,digest(original),listOf("tmp/a","tmp/b","tmp/keep"),::digest)
        assertEquals("EXACT_ORIGINAL_SEAL",r.status);assertEquals(1,r.matches)
        assertEquals(listOf("tmp/a","tmp/b"),r.selected);assertEquals(3,r.entries);assertEquals(10L,r.bytes)
        assertEquals(8,current.size)
    }
    @Test fun unrelatedDriftDoesNotAuthorizeAnyQuarantine() {
        val original=mapOf("" to dir,"tmp" to dir,"usr/tool" to file)
        val current=original+mapOf("tmp/a" to file,"usr/tool" to file.copy(digest="changed"))
        val r=R78CTmpProof.search(current,digest(original),listOf("tmp/a"),::digest)
        assertEquals("NO_UNIQUE_EXACT_PROOF",r.status);assertTrue(r.selected.isEmpty())
    }
    @Test fun searchBoundAndPathValidationFailClosed() {
        val current=(1..9).associate{"tmp/"+it to file}
        val r=R78CTmpProof.search(current,digest(emptyMap()),current.keys.toList(),::digest)
        assertEquals("BOUNDED_SEARCH_UNAVAILABLE",r.status);assertEquals(0,r.attempts)
        assertThrows(IllegalArgumentException::class.java){R78CTmpProof.search(current,digest(emptyMap()),listOf("usr/tool"),::digest)}
    }
}
