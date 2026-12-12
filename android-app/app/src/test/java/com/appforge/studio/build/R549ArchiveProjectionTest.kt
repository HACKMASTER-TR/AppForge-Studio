package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R549ArchiveProjectionTest {
    @Test fun exactArchiveRetainedOnceAndRestoredIndependently(){
        val outer=Files.createTempDirectory("r549-projection").toFile()
        try{
            val root=File(outer,"root").apply{mkdir()}
            val shared=File(outer,"shared").apply{mkdir()}
            val archive=File(root,"opt/appforge-device/cache/tool.zip").apply{parentFile!!.mkdirs();writeText("pinned archive")}
            val sha=VerifiedModuleDownload.sha(archive)
            val blob=File(shared,sha+".archive").apply{writeBytes(archive.readBytes())}
            val pins=listOf(R70SharedArchives.Pin(archive.name,sha,archive.length()))
            val result=R549ArchiveProjection.compact(root,shared,pins,emptySet())
            assertEquals(1,result.files)
            assertFalse(archive.exists())
            assertEquals(1,R549ArchiveProjection.verify(root,shared,pins).size)
            assertEquals(1,R549ArchiveProjection.restore(root,shared,pins).files)
            assertEquals("pinned archive",archive.readText())
            assertFalse(Files.isSameFile(archive.toPath(),blob.toPath()))
            archive.writeText("changed")
            assertEquals("pinned archive",blob.readText())
        }finally{outer.deleteRecursively()}
    }
    @Test fun protectedOrTamperedCopyIsNotRemoved(){
        val outer=Files.createTempDirectory("r549-protect").toFile()
        try{
            val root=File(outer,"root").apply{mkdir()}
            val shared=File(outer,"shared").apply{mkdir()}
            val rel="opt/appforge-device/cache/tool.zip"
            val archive=File(root,rel).apply{parentFile!!.mkdirs();writeText("original")}
            val sha=VerifiedModuleDownload.sha(archive)
            val blob=File(shared,sha+".archive").apply{writeBytes(archive.readBytes())}
            val pins=listOf(R70SharedArchives.Pin(archive.name,sha,archive.length()))
            assertEquals(0,R549ArchiveProjection.compact(root,shared,pins,setOf(rel)).files)
            blob.writeText("tampered")
            assertEquals(0,R549ArchiveProjection.compact(root,shared,pins,emptySet()).files)
            assertEquals("original",archive.readText())
        }finally{outer.deleteRecursively()}
    }
    @Test fun invalidSharedSourceBlocksRestore(){
        val outer=Files.createTempDirectory("r549-tamper").toFile()
        try{
            val root=File(outer,"root").apply{mkdir()}
            val shared=File(outer,"shared").apply{mkdir()}
            val archive=File(root,"opt/appforge-device/cache/tool.zip").apply{parentFile!!.mkdirs();writeText("original")}
            val sha=VerifiedModuleDownload.sha(archive)
            val blob=File(shared,sha+".archive").apply{writeBytes(archive.readBytes())}
            val pins=listOf(R70SharedArchives.Pin(archive.name,sha,archive.length()))
            assertEquals(1,R549ArchiveProjection.compact(root,shared,pins,emptySet()).files)
            blob.writeText("tampered")
            assertTrue(runCatching{R549ArchiveProjection.restore(root,shared,pins)}.isFailure)
            assertFalse(archive.exists())
        }finally{outer.deleteRecursively()}
    }
}
