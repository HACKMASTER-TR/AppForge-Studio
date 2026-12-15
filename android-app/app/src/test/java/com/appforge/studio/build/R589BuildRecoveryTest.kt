package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R589BuildRecoveryTest {
    private val id="local-"+"a".repeat(20)
    @Test fun exactCompletedBytesRecoverWithoutHistoryAndTamperingFails(){
        val base=Files.createTempDirectory("r589").toFile().canonicalFile
        try{
            val files=File(base,"files").apply{mkdir()}
            val cache=File(base,"cache").apply{mkdir()}
            val apk=File(files,"device-build/artifacts/"+id+"/test-1.apk").apply{parentFile!!.mkdirs();writeBytes(ByteArray(8192){7})}
            val rows=R589BuildRecovery.capture(files,cache,id,mapOf("apk" to apk))
            assertEquals(rows,R589BuildRecovery.decode(R589BuildRecovery.encode(rows)))
            assertEquals(apk,R589BuildRecovery.resolve(files,cache,id,rows.single()))
            apk.writeBytes(ByteArray(8192){8})
            assertNull(R589BuildRecovery.resolve(files,cache,id,rows.single()))
        }finally{base.deleteRecursively()}
    }
    @Test fun pathsAndWrongKindAreRejected(){
        val row=R589BuildRecovery.Row("apk","private","../evil.apk",42,"a".repeat(64))
        assertThrows(IllegalArgumentException::class.java){R589BuildRecovery.encode(listOf(row))}
        assertThrows(IllegalArgumentException::class.java){R589BuildRecovery.encode(listOf(row.copy(name="test.exe")))}
        assertEquals("INTERRUPTED_UNKNOWN",R516BuildJournal.visibleStatus("running",false))
    }
}
