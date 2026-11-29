package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking

class R78BSealDiagnosisTest {
    private fun sealed(active:File):RuntimeGenerationStore {
        File(active,"valid").writeText("original")
        return RuntimeGenerationStore(active).also {store->
            store.prepare(OfflineModuleId.NODE_WEB).use{it.commit(verify={})}
        }
    }
    @Test fun diagnosisDoesNotBlessModifiedContent() {
        val home=Files.createTempDirectory("r78b-diagnosis").toFile()
        try {
            val active=File(home,"rootfs").apply{mkdir()}
            val store=sealed(active)
            val seal=File(home,".v3-active-generation.json");val original=seal.readText()
            assertTrue(store.diagnoseSeal().matches)
            File(active,"valid").writeText("changed")
            val d=store.diagnoseSeal()
            assertFalse(d.matches);assertNotEquals(d.expected,d.actual)
            assertEquals(original,seal.readText());assertEquals("changed",File(active,"valid").readText())
        } finally {home.deleteRecursively()}
    }
    @Test fun nativeCloneMutationsNeverTouchOriginal() {
        val home=Files.createTempDirectory("r78b-clone").toFile()
        try {
            val parent=File(home,"runtime").apply{mkdir()}
            val active=File(parent,"rootfs").apply{mkdir()}
            val scratch=File(home,"scratch").apply{mkdir()}
            val store=sealed(active)
            runBlocking {
                store.withDiagnosticClone(scratch){clone->
                    assertFalse(Files.isSameFile(File(clone,"valid").toPath(),File(active,"valid").toPath()))
                    File(clone,"valid").writeText("native side effect")
                    Files.createSymbolicLink(File(clone,"outside").toPath(),File(active,"valid").toPath())
                }
            }
            assertEquals("original",File(active,"valid").readText())
            assertTrue(store.diagnoseSeal().matches);assertTrue(scratch.listFiles()!!.isEmpty())
        } finally {home.deleteRecursively()}
    }
    @Test fun dirtyRootCannotLaunchCloneProbe() {
        val home=Files.createTempDirectory("r78b-dirty").toFile()
        try {
            val parent=File(home,"runtime").apply{mkdir()}
            val active=File(parent,"rootfs").apply{mkdir()}
            val scratch=File(home,"scratch").apply{mkdir()}
            val store=sealed(active);File(active,"valid").writeText("changed")
            var ran=false
            assertThrows(IllegalArgumentException::class.java){runBlocking{store.withDiagnosticClone(scratch){ran=true}}}
            assertFalse(ran);assertTrue(scratch.listFiles()!!.isEmpty())
        } finally {home.deleteRecursively()}
    }
    @Test fun failedProbeStillCleansIndependentCopy() {
        val home=Files.createTempDirectory("r78b-failure").toFile()
        try {
            val parent=File(home,"runtime").apply{mkdir()}
            val active=File(parent,"rootfs").apply{mkdir()}
            val scratch=File(home,"scratch").apply{mkdir()}
            val store=sealed(active)
            assertThrows(IllegalStateException::class.java){runBlocking{store.withDiagnosticClone(scratch){error("probe failure")}}}
            assertTrue(store.diagnoseSeal().matches);assertTrue(scratch.listFiles()!!.isEmpty())
        } finally {home.deleteRecursively()}
    }
}
