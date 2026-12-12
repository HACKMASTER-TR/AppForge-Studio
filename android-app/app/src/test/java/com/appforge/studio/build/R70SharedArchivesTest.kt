package com.appforge.studio.build

import java.nio.file.Files
import org.junit.Test
import org.junit.Assert.*

class R70SharedArchivesTest {
    @Test fun pinnedHostCopiesConvergeWithoutTouchingGuest() {
        val home=Files.createTempDirectory("r70").toFile().canonicalFile
        try {
            val a=home.resolve("isolated-modules-v1/node_web/downloads/a").apply{parentFile.mkdirs();writeText("payload")}
            val b=home.resolve("isolated-modules-v1/expo_react_native/downloads/a").apply{parentFile.mkdirs();writeText("payload")}
            val guest=home.resolve("isolated-modules-v1/node_web/rootfs/guest").apply{parentFile.mkdirs();writeText("payload")}
            val unknown=home.resolve("isolated-modules-v1/node_web/downloads/unknown").apply{writeText("payload")}
            val pin=R70SharedArchives.Pin("a",VerifiedModuleDownload.sha(a),a.length())
            val r=R70SharedArchives.migrate(home,linkedMapOf(a to pin,b to pin))
            assertEquals(1,r.moved)
            assertEquals(1,r.redundant)
            assertEquals(7L,r.logicalRemoved)
            assertFalse(a.exists())
            assertFalse(b.exists())
            assertEquals("payload",R70SharedArchives.objectFile(R70SharedArchives.directory(home),pin.sha).readText())
            assertEquals("payload",guest.readText())
            assertEquals("payload",unknown.readText())
        } finally {home.deleteRecursively()}
    }
    @Test fun pinMergeRetainsKnownLengthAndRejectsConflicts(){
        val sha="a".repeat(64)
        val a=R70SharedArchives.Pin("a.zip",sha)
        val b=R70SharedArchives.Pin("b.zip",sha,12L)
        assertEquals(listOf(a.copy(bytes=12L),b),R70SharedArchives.mergePins(listOf(a,b,a)))
        assertThrows(IllegalArgumentException::class.java){R70SharedArchives.mergePins(listOf(a,b.copy(bytes=13L),a.copy(bytes=12L)))}
        assertThrows(IllegalArgumentException::class.java){R70SharedArchives.mergePins(listOf(a,a.copy(sha="b".repeat(64))))}
    }
    @Test fun retainedSourceIsReusedWithoutMovingOrRewritingIt(){
        val home=Files.createTempDirectory("r548-retained").toFile().canonicalFile
        try{
            val a=home.resolve("isolated-modules-v1/node_web/downloads/a").apply{parentFile.mkdirs();writeText("payload")}
            val pin=R70SharedArchives.Pin("a",VerifiedModuleDownload.sha(a),a.length())
            val cas=home.resolve(R87PersistentContent.DIRECTORY)
            val retained=R129ZipSource.retainedPath(cas,pin.sha).apply{parentFile.mkdirs();writeText("payload")}
            val result=R70SharedArchives.migrate(home,mapOf(a to pin))
            assertEquals(1,result.redundant);assertFalse(a.exists())
            assertEquals("payload",retained.readText())
            assertEquals(retained,R70SharedArchives.objectFile(R70SharedArchives.directory(home),pin.sha))
        }finally{home.deleteRecursively()}
    }
    @Test fun hardlinkAliasIsNotRemovedOrCountedAsSavings(){
        val home=Files.createTempDirectory("r548-archive-alias").toFile().canonicalFile
        try{
            val a=home.resolve("isolated-modules-v1/node_web/downloads/a").apply{parentFile.mkdirs();writeText("payload")}
            val pin=R70SharedArchives.Pin("a",VerifiedModuleDownload.sha(a),a.length())
            val central=R70SharedArchives.objectFile(R70SharedArchives.directory(home),pin.sha)
            Files.createLink(central.toPath(),a.toPath())
            val result=R70SharedArchives.migrate(home,mapOf(a to pin))
            assertEquals(1,result.skipped);assertEquals(0L,result.logicalRemoved)
            assertTrue(a.isFile);assertTrue(central.isFile)
        }finally{home.deleteRecursively()}
    }
    @Test fun corruptCentralObjectIsNeverOverwritten() {
        val home=Files.createTempDirectory("r70-bad").toFile().canonicalFile
        try {
            val a=home.resolve("isolated-modules-v1/node_web/downloads/a").apply{parentFile.mkdirs();writeText("payload")}
            val pin=R70SharedArchives.Pin("a",VerifiedModuleDownload.sha(a),a.length())
            val central=R70SharedArchives.objectFile(R70SharedArchives.directory(home),pin.sha).apply{writeText("damaged")}
            val r=R70SharedArchives.migrate(home,mapOf(a to pin))
            assertEquals(1,r.skipped)
            assertEquals(0L,r.logicalRemoved)
            assertEquals("payload",a.readText())
            assertEquals("damaged",central.readText())
        } finally {home.deleteRecursively()}
    }
}
