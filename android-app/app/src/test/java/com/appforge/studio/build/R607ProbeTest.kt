package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.file.attribute.PosixFilePermission

class R607ProbeTest {
    @Test fun eachPositionOnce(){
        for(owner in 0..2) {
            val rows=(1..3).map{ R607Arm.order(owner,it) }
            for(i in 0..2){
                assertEquals(R607Arm.values().toSet(),rows[i].toSet())
                assertEquals(R607Arm.values().toSet(),rows.map{it[i]}.toSet())
            }
        }
    }
    @Test fun allPermissionMasksAndMalformedHeaders(){
        fun wire(mask:Int)=ByteBuffer.allocate(40).putInt(0x41465031).putLong(1)
            .putInt(0x41464932).putInt(1).putInt(0).put(0.toByte()).putLong(0)
            .putInt(0).put(0.toByte()).putShort(mask.toShort()).array()
        for(mask in 0..511){
            val p=R606Profile(R606Backend.RUST4)
            val dir=R605CInventoryWire.decodeProfile(wire(mask),p){}.getValue("")
            val expected=PosixFilePermission.values().filterIndexed{i,_->(mask and (256 shr i))!=0}
                .map{it.name}.sorted().joinToString(",")
            assertEquals(expected,dir.permissions)
            assertEquals(42L+expected.length,p.counts.legacyWireBytes)
        }
        for(bad in listOf(wire(512),wire(65535),wire(1).copyOf(39),wire(0)+byteArrayOf(0))){
            assertTrue(runCatching{R605CInventoryWire.decodeProfile(bad,R606Profile(R606Backend.RUST4)){} }.isFailure)
        }
    }
    @Test fun countersNeverReuseProofsOrMixNamespaces(){
        val counts=R607Counts()
        counts.receipt("a")
        repeat(2){
            counts.inventory(mapOf("a" to RuntimeGenerationStore.Entry("file",9L,"x",false,"")))
            counts.tool("x",3)
            counts.archive("x")
        }
        for(field in listOf("RAW_FILE_HASHES=2","RAW_REPEAT_PATH_HASHES=1","RAW_LOGICAL_BYTES=18",
            "RECEIPT_RAW_PATH_MATCHES=1","TOOL_REFS=6","TOOL_REPEAT_CHECKS=1","ARCHIVE_REPEAT_CHECKS=1")){
            assertTrue(field in counts.report().split(" "))
        }
        assertEquals(-1L,R607Probe.delta(null,10L))
        assertEquals(-1L,R607Probe.delta(9L,2L))
        assertEquals(5L,R607Probe.delta(4L,9L))
    }
}
