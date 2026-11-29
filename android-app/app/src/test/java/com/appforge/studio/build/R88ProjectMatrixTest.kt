package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R88ProjectMatrixTest {
    @Test fun diagnosticTailIsBoundedAndRedactsCredentials() {
        val text=(1..40).joinToString("\n"){"line "+it}+"\npassword=secret\n"+"x".repeat(900)
        val lines=R88ProjectMatrix.diagnosticTail(text)
        assertEquals(24,lines.size)
        assertFalse(lines.any{it.contains("secret")})
        assertTrue(lines.all{it.length<=520})
        assertEquals(500,lines.last().length)
    }
    @Test fun mapsAllSevenOwnersToExpectedArtifactTypes() {
        assertEquals(7,R76AptStorageReview.owners.size)
        assertEquals(3,R76AptStorageReview.owners.count{R88ProjectMatrix.outputName(it)=="r88-output.apk"})
        assertEquals("r88-output.wasm",R88ProjectMatrix.outputName(OfflineModuleId.RUST))
        assertEquals("r88-output.so",R88ProjectMatrix.outputName(OfflineModuleId.RUST_ANDROID_NDK))
        assertEquals("r88-output.exe",R88ProjectMatrix.outputName(OfflineModuleId.WINDOWS_NATIVE))
    }
    @Test fun rejectsMissingWrongAndLinkedArtifacts() {
        val home=Files.createTempDirectory("r88-output").toFile()
        try {
            val f=File(home,"output")
            assertFalse(R88ProjectMatrix.validOutput(f,OfflineModuleId.RUST))
            f.writeText("fake")
            assertFalse(R88ProjectMatrix.validOutput(f,OfflineModuleId.RUST))
            f.writeBytes(byteArrayOf(0,97,115,109,1,0,0,0))
            assertTrue(R88ProjectMatrix.validOutput(f,OfflineModuleId.RUST))
            val link=File(home,"link")
            Files.createSymbolicLink(link.toPath(),f.toPath())
            assertFalse(R88ProjectMatrix.validOutput(link,OfflineModuleId.RUST))
        } finally{home.deleteRecursively()}
    }
}
