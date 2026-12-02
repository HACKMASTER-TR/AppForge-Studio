package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class R455LocalArtifactTest {
    @get:Rule val temp=TemporaryFolder()
    @Test fun choosesVerifiedLocalAlternativeWithoutMutatingInputs() {
        val dir=temp.newFolder().canonicalFile
        val bad=File(dir,"bad").apply{writeText("unverified")}
        val good=File(dir,"good").apply{writeText("pinned")}
        assertEquals(good,R455LocalArtifact.select(listOf(File(dir,"missing"),bad,good),VerifiedModuleDownload.sha(good),1024))
        assertEquals("unverified",bad.readText())
        assertEquals("pinned",good.readText())
    }
    @Test fun rejectsSymlinkEvenWhenTargetMatches() {
        val dir=temp.newFolder().canonicalFile
        val good=File(dir,"good").apply{writeText("pinned")}
        val link=File(dir,"link")
        Files.createSymbolicLink(link.toPath(),good.toPath())
        assertNull(R455LocalArtifact.select(listOf(link),VerifiedModuleDownload.sha(good),1024))
        assertEquals("pinned",good.readText())
    }
    @Test fun absentOrOversizedArtifactCannotBecomeReady() {
        val dir=temp.newFolder().canonicalFile
        val good=File(dir,"good").apply{writeText("pinned")}
        val sha=VerifiedModuleDownload.sha(good)
        assertNull(R455LocalArtifact.select(listOf(File(dir,"missing"),good),sha,2))
        assertNull(R455LocalArtifact.select(listOf(good),"a".repeat(64),1024))
    }
}
