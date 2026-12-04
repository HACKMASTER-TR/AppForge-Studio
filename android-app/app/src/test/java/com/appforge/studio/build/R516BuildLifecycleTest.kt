package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R516BuildLifecycleTest {
    private val id="local-1234567890abcdef1234"
    @Test fun cleanupPreservesExternalArtifactAndOtherJob() {
        val tmp=Files.createTempDirectory("r516").toFile().canonicalFile
        try {
            val job=File(tmp,"device-build/$id").apply{mkdirs()}
            File(job,"temporary").writeText("data")
            val sibling=File(tmp,"device-build/local-aaaaaaaaaaaaaaaaaaaa").apply{mkdirs()}
            val apk=File(tmp,"published.apk").apply{writeText("verified")}
            assertTrue(R516WorkspaceCleanup.clean(tmp,id,listOf(apk)))
            assertFalse(job.exists());assertTrue(sibling.isDirectory);assertEquals("verified",apk.readText())
        }finally{tmp.deleteRecursively()}
    }
    @Test fun cleanupNeverFollowsLinks() {
        val tmp=Files.createTempDirectory("r516").toFile().canonicalFile
        try {
            val job=File(tmp,"device-build/$id").apply{mkdirs()}
            val external=File(tmp,"keep").apply{writeText("keep")}
            Files.createSymbolicLink(File(job,"link").toPath(),external.toPath())
            assertTrue(R516WorkspaceCleanup.clean(tmp,id,emptyList()))
            assertEquals("keep",external.readText())
        }finally{tmp.deleteRecursively()}
    }
    @Test fun artifactInsideWorkspacePreventsDeletion() {
        val tmp=Files.createTempDirectory("r516").toFile().canonicalFile
        try {
            val job=File(tmp,"device-build/$id").apply{mkdirs()}
            val apk=File(job,"output.apk").apply{writeText("keep")}
            assertFalse(R516WorkspaceCleanup.clean(tmp,id,listOf(apk)))
            assertTrue(apk.isFile)
        }finally{tmp.deleteRecursively()}
    }
    @Test fun priorProcessUnfinishedIsNotSuccessOrFailure() {
        assertEquals("INTERRUPTED_UNKNOWN",R516BuildJournal.visibleStatus("running",false))
        assertEquals("running",R516BuildJournal.visibleStatus("running",true))
        assertEquals("success",R516BuildJournal.visibleStatus("success",false))
        assertEquals("failed",R516BuildJournal.visibleStatus("failed",false))
    }
}
