package com.appforge.studio.build

import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class R610TrialTest {
    @Test fun pressureChangesOnlyAtBoundaries(){
        fun route(t:Int,p:Long)=R610Trial.choose(4,t,6L*1024*1024*1024,false,p)
        assertEquals(R606Backend.RUST4,route(0,300000))
        assertEquals(R606Backend.RUST2,route(2,300000))
        assertEquals(R606Backend.RUST2,route(0,400000))
        assertEquals(R606Backend.RUST1,route(0,550000))
        assertEquals(R606Backend.RUST1,route(3,300000))
        assertEquals(R606Backend.RUST1,route(-1,300000))
        assertEquals(R606Backend.RUST1,R610Trial.choose(4,0,null,null,1000))
    }
    @Test fun overlayChecksShapeAndPayload(){
        val e=RuntimeGenerationStore.Entry("directory",0L,"",false,"")
        val base=mapOf("" to e,"a" to e)
        val add=mapOf("b" to e)
        val replace=mapOf("a" to e.copy(executable=true))
        assertTrue(R610Layers.matches(base,add,base+add,false){})
        assertTrue(R610Layers.matches(base,replace,base+replace,true){})
        assertFalse(R610Layers.matches(base,replace,base,true){})
        assertFalse(R610Layers.matches(base,add,base,true){})
        assertFalse(R610Layers.matches(base,add,base+mapOf("c" to e),false){})
        assertTrue(runCatching{R610Layers.matches(base,add,base+add,false){error("cancel")}}.isFailure)
    }
    @Test fun synchronousViewDoesNotConsumeCallerBuffer(){
        val b=ByteBuffer.allocateDirect(40)
        b.putInt(0x41465031).putLong(123L).putInt(0x41464932).putInt(1)
        b.position(0)
        val p=R606Profile(R606Backend.RUST2)
        assertEquals("directory",R605CInventoryWire.decodeBuffer(b,p){}.getValue("").kind)
        assertEquals(0,b.position())
        b.limit(39)
        assertTrue(runCatching{R605CInventoryWire.decodeBuffer(b,p){}}.isFailure)
    }
    @Test fun guestTimesArePartial(){
        assertEquals("GRADLE_MS=1234 CHILD_CPU_MS=62000",R610Guest.parse(listOf(
            "GRADLE_BEGIN 1000","GRADLE_END 2234","0m0.00s 0m0.00s","1m1.50s 0m0.50s")))
        assertEquals("CHILD_CPU_MS=UNAVAILABLE",R610Guest.parse(emptyList()))
    }
    @Test fun payloadIgnoresSignaturesButDetectsChanges(){
        val f=Files.createTempFile("r610",".apk").toFile()
        try{
            fun fingerprint(sig:Int,data:Int):String{
                ZipOutputStream(f.outputStream()).use{z->
                    z.putNextEntry(ZipEntry("META-INF/CERT.RSA"))
                    z.write(sig)
                    z.closeEntry()
                    z.putNextEntry(ZipEntry("classes.dex"))
                    z.write(data)
                    z.closeEntry()
                }
                return R610Trial.payload(f,""){}
            }
            val a=fingerprint(1,2)
            assertEquals(a,fingerprint(2,2))
            assertNotEquals(a,fingerprint(2,3))
        }finally{f.delete()}
    }
}
