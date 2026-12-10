package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class R527TaskCacheTest {
    private val key = "a".repeat(32)
    private val scope = "b".repeat(64)
    private fun fixture(action:(File,File,File)->Unit) {
        val root=Files.createTempDirectory("r527-test").toFile()
        try {
            val from=File(root,"from").apply { mkdir() }
            val to=File(root,"to").apply { mkdir() }
            action(from,to,File(root,"slot.bin"))
        } finally {root.deleteRecursively()}
    }
    @Test fun sameScopeRoundTrip() = fixture { from,to,slot ->
        File(from,key).writeText("task output")
        File(from,"cache.lock").writeText("not an entry")
        assertTrue(R527TaskCache.publish(R527TaskCache.Session(slot,scope,from)).startsWith("STORED"))
        assertTrue(R527TaskCache.restore(R527TaskCache.Session(slot,scope,to)).startsWith("HIT"))
        assertEquals(listOf(key),to.listFiles()!!.map{it.name})
        assertEquals("task output",File(to,key).readText())
    }
    @Test fun differentScopeCannotRestore() = fixture { from,to,slot ->
        File(from,key).writeText("private task")
        R527TaskCache.publish(R527TaskCache.Session(slot,scope,from))
        assertEquals("SCOPE_MISS",R527TaskCache.restore(R527TaskCache.Session(slot,"c".repeat(64),to)))
        assertTrue(to.listFiles()!!.isEmpty())
    }
    @Test fun corruptPayloadCannotRestore() = fixture { from,to,slot ->
        File(from,key).writeText("task output")
        R527TaskCache.publish(R527TaskCache.Session(slot,scope,from))
        java.io.RandomAccessFile(slot,"rw").use { it.seek(it.length()-1);it.write(0) }
        assertEquals("INVALID",R527TaskCache.restore(R527TaskCache.Session(slot,scope,to)))
        assertTrue(to.listFiles()!!.isEmpty())
    }
    @Test fun canceledRestoreRemovesPartialButPreservesSlot() = fixture { from,to,slot ->
        File(from,key).writeBytes(ByteArray(256*1024){42})
        R527TaskCache.publish(R527TaskCache.Session(slot,scope,from))
        val before=slot.readBytes()
        var checks=0
        assertThrows(java.util.concurrent.CancellationException::class.java){
            R527TaskCache.restore(R527TaskCache.Session(slot,scope,to)){
                if(++checks==3)throw java.util.concurrent.CancellationException("cancel")
            }
        }
        assertTrue(to.listFiles()!!.isEmpty())
        assertArrayEquals(before,slot.readBytes())
        assertTrue(R527TaskCache.restore(R527TaskCache.Session(slot,scope,to)).startsWith("HIT"))
    }
    @Test fun failedPublicationPreservesPriorCache() = fixture { from,to,slot ->
        File(from,key).writeText("old")
        R527TaskCache.publish(R527TaskCache.Session(slot,scope,from))
        File(from,key).writeText("new")
        assertTrue(runCatching {R527TaskCache.publish(R527TaskCache.Session(slot,scope,from)){error("cancel")}}.isFailure)
        assertTrue(R527TaskCache.restore(R527TaskCache.Session(slot,scope,to)).startsWith("HIT"))
        assertEquals("old",File(to,key).readText())
    }
    @Test fun candidateSlotsNeverSeedLegacyAndRequireExactScope() = fixture { from,to,slot ->
        val home=slot.parentFile!!.canonicalFile
        val (candidate,miss)=R527TaskCache.prepareCandidate(home,from,"node-web",scope)
        assertEquals("MISS",miss)
        File(candidate.directory,key).writeText("candidate task")
        assertTrue(R527TaskCache.publish(candidate).startsWith("STORED"))
        val (legacy,legacyMiss)=R527TaskCache.prepare(home,to,"node-web",scope)
        assertEquals("MISS",legacyMiss)
        assertNotEquals(candidate.slot,legacy.slot)
        val third=File(home,"third").apply{mkdir()}
        val (_,hit)=R527TaskCache.prepareCandidate(home,third,"node-web",scope)
        assertTrue(hit.startsWith("HIT"))
        val fourth=File(home,"fourth").apply{mkdir()}
        val (changed,changedMiss)=R527TaskCache.prepareCandidate(home,fourth,"node-web","c".repeat(64))
        assertEquals("SCOPE_MISS",changedMiss)
        assertTrue(changed.directory.listFiles()!!.isEmpty())
    }
    @Test fun candidateNativeCacheNeverSeedsLegacyOrChangedSource() = fixture { from,to,slot ->
        val home=slot.parentFile!!.canonicalFile
        val (candidate,miss)=R527TaskCache.prepareCandidateNative(home,from,scope)
        assertEquals("MISS",miss)
        File(candidate.directory,key).writeText("native object")
        assertTrue(R527TaskCache.publish(candidate).startsWith("STORED"))
        val (legacy,legacyMiss)=R527TaskCache.prepareNative(home,to,scope)
        assertEquals("MISS",legacyMiss)
        assertNotEquals(candidate.slot,legacy.slot)
        val third=File(home,"third").apply{mkdir()}
        val (warm,hit)=R527TaskCache.prepareCandidateNative(home,third,scope)
        assertTrue(hit.startsWith("HIT"))
        assertEquals("native object",File(warm.directory,key).readText())
        val fourth=File(home,"fourth").apply{mkdir()}
        val (changed,status)=R527TaskCache.prepareCandidateNative(home,fourth,"c".repeat(64))
        assertEquals("SCOPE_MISS",status)
        assertTrue(changed.directory.listFiles()!!.isEmpty())
    }
    @Test fun oversizedEntryNotPublished() = fixture { from,_,slot ->
        java.io.RandomAccessFile(File(from,key),"rw").use {it.setLength(R527TaskCache.LIMIT+1)}
        assertEquals("EMPTY",R527TaskCache.publish(R527TaskCache.Session(slot,scope,from)))
        assertFalse(slot.exists())
    }
}
