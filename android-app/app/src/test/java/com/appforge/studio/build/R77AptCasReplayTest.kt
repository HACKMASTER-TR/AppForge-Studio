package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R77AptCasReplayTest {
    @Test fun sameBytesStoredOnceAndReplayedAsIndependentCopies() {
        val home=Files.createTempDirectory("r77-test").toFile()
        try {
            val source=File(home,"source").apply{writeText("package")}
            val cas=File(home,"cas").apply{mkdir()}
            val a=File(home,"a").apply{mkdir()}
            val b=File(home,"b").apply{mkdir()}
            val copy=R76AptStorageReview.ObjectCopy("DEB",VerifiedModuleDownload.sha(source),source.length(),"1","package.deb")
            assertTrue(R77AptCasReplay.putObject(cas,source,copy))
            assertFalse(R77AptCasReplay.putObject(cas,source,copy))
            R77AptCasReplay.replayObject(cas,a,copy)
            R77AptCasReplay.replayObject(cas,b,copy)
            val x=File(a,copy.name);val y=File(b,copy.name)
            assertFalse(Files.isSameFile(x.toPath(),y.toPath()))
            x.writeText("changed")
            assertEquals("package",y.readText())
            assertEquals("package",File(cas,copy.sha).readText())
            assertEquals("package",source.readText())
        } finally {home.deleteRecursively()}
    }
    @Test fun emptyIndexReplaysAndDamagedObjectFailsClosed() {
        val home=Files.createTempDirectory("r77-empty").toFile()
        try {
            val source=File(home,"source").apply{writeBytes(byteArrayOf())}
            val cas=File(home,"cas").apply{mkdir()}
            val dest=File(home,"dest").apply{mkdir()}
            val copy=R76AptStorageReview.ObjectCopy("INDEX",VerifiedModuleDownload.sha(source),0L,"1","Packages")
            assertTrue(R77AptCasReplay.putObject(cas,source,copy))
            R77AptCasReplay.replayObject(cas,dest,copy)
            assertEquals(0L,File(dest,"Packages").length())
            File(cas,copy.sha).writeText("corrupt")
            assertThrows(IllegalArgumentException::class.java){R77AptCasReplay.replayObject(cas,dest,copy.copy(name="Other"))}
            assertFalse(File(dest,"Other").exists())
        } finally {home.deleteRecursively()}
    }
    @Test fun cancellationAndTraversalDoNotPublishDestination() {
        val home=Files.createTempDirectory("r77-cancel").toFile()
        try {
            val source=File(home,"source").apply{writeText("package")}
            val cas=File(home,"cas").apply{mkdir()}
            val dest=File(home,"dest").apply{mkdir()}
            val copy=R76AptStorageReview.ObjectCopy("DEB",VerifiedModuleDownload.sha(source),source.length(),"1","package.deb")
            assertThrows(java.util.concurrent.CancellationException::class.java){
                R77AptCasReplay.putObject(cas,source,copy){throw java.util.concurrent.CancellationException()}
            }
            assertTrue(cas.listFiles()!!.isEmpty())
            R77AptCasReplay.putObject(cas,source,copy)
            assertThrows(IllegalArgumentException::class.java){R77AptCasReplay.replayObject(cas,dest,copy.copy(name="../source"))}
            assertEquals("package",source.readText())
        } finally {home.deleteRecursively()}
    }
}
