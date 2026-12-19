package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class R606ProfileTest {
    @Test fun orderIsReversedForEachOwner(){
        for(owner in 0..7){
            val first=R606Profile.order(owner,1)
            assertEquals(R606Backend.values().toSet(),first.toSet())
            assertEquals(4,first.size)
            assertEquals(first.reversed(),R606Profile.order(owner,2))
        }
        assertEquals(4,(0..3).map{R606Profile.order(it,1).first()}.distinct().size)
    }
    @Test fun countersAreSeparate(){
        var t=0L
        val p=R606Profile(R606Backend.JVM1){t}
        assertEquals("abc",p.fileHash{t+=2000000L;"abc"})
        t+=1000000L;p.mark("SCAN_JVM")
        t+=5000000L;p.mark("SEAL_SHA")
        assertEquals("SCAN_JVM_MS=3 SEAL_SHA_MS=5 FILE_READ_SHA_WORKER_SUM_MS=2",p.report())
        assertTrue(runCatching{p.mark("SEAL_SHA")}.isFailure)
    }
    @Test fun profileEnvelopeIsStrict(){
        val raw=ByteBuffer.allocate(42).putInt(0x41465031).putLong(123L).putInt(0x41464931).putInt(1).array()
        val p=R606Profile(R606Backend.RUST4)
        assertEquals("directory",R605CInventoryWire.decodeProfile(raw,p){}.getValue("").kind)
        assertEquals(123L,p.hashNs)
        raw[4]=(-1).toByte()
        assertTrue(runCatching{R605CInventoryWire.decodeProfile(raw,p){}}.isFailure)
        raw[4]=0;raw[0]=0
        assertTrue(runCatching{R605CInventoryWire.decodeProfile(raw,p){}}.isFailure)
    }
}
