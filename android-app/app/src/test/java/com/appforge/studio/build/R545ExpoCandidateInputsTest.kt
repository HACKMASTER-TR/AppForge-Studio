package com.appforge.studio.build
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class R545ExpoCandidateInputsTest {
    private val pin=R545ExpoCandidateInputs.Pin("test",3,"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    @Test fun exactStreamAndCopy(){
        val out=ByteArrayOutputStream()
        R545ExpoCandidateInputs.checkStream(ByteArrayInputStream("abc".toByteArray()),pin,out)
        assertEquals("abc",out.toString("UTF-8"))
    }
    @Test fun changedTruncatedAndOversizedReject(){
        for(s in listOf("abd","ab","abcd")){
            assertThrows(IllegalArgumentException::class.java){
                R545ExpoCandidateInputs.checkStream(ByteArrayInputStream(s.toByteArray()),pin)
            }
        }
    }
    @Test fun exactSevenUniquePins(){
        val pins=R545ExpoCandidateInputs.pins
        assertEquals(7,pins.size)
        assertEquals(7,pins.map{it.path}.toSet().size)
        assertEquals(4221362L,pins.sumOf{it.bytes})
        assertTrue(pins.all{it.sha.matches(Regex("[0-9a-f]{64}")) && !it.path.contains("..")})
    }
}
