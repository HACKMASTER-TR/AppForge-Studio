package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import org.junit.Assert.*
import org.junit.Test

class R549VerifiedFileSeedTest{
    @Test fun sameBytesAndModeSkipWithoutRewriting(){
        val dir=Files.createTempDirectory("r549-file-seed").toFile()
        try{
            val cache=File(dir,"cache").apply{mkdir()}
            val source=File(dir,"source").apply{writeText("pinned bytes")}
            val sha=R525Digest.FileHasher().sha(source){}
            val first=R549VerifiedFileSeed.seed(cache,source,"tool.zip",sha,source.length())
            assertEquals(R549VerifiedFileSeed.Action.CREATED,first.action)
            val dest=File(cache,"tool.zip")
            val key=Files.readAttributes(dest.toPath(),java.nio.file.attribute.BasicFileAttributes::class.java).fileKey()
            val stamp=Files.getLastModifiedTime(dest.toPath())
            assertEquals(R549VerifiedFileSeed.Action.SKIPPED_IDENTICAL,
                R549VerifiedFileSeed.seed(cache,source,"tool.zip",sha,source.length()).action)
            assertEquals(key,Files.readAttributes(dest.toPath(),java.nio.file.attribute.BasicFileAttributes::class.java).fileKey())
            assertEquals(stamp,Files.getLastModifiedTime(dest.toPath()))
            assertFalse(Files.isSameFile(source.toPath(),dest.toPath()))
            dest.writeText("other bytes!")
            assertTrue(runCatching{R549VerifiedFileSeed.seed(cache,source,"tool.zip",sha,null)}.isFailure)
            assertEquals("other bytes!",dest.readText())
            assertEquals("pinned bytes",source.readText())
        }finally{dir.deleteRecursively()}
    }
    @Test fun modeSymlinkAndHardlinkConflictsArePreserved(){
        val dir=Files.createTempDirectory("r549-file-conflict").toFile()
        try{
            val cache=File(dir,"cache").apply{mkdir()}
            val source=File(dir,"source").apply{writeText("archive")}
            val sha=R525Digest.FileHasher().sha(source){}
            val dest=File(cache,"tool.zip")
            R549VerifiedFileSeed.seed(cache,source,dest.name,sha,null)
            val mode=Files.getPosixFilePermissions(dest.toPath())
            val changed=if(PosixFilePermission.OWNER_EXECUTE in mode)mode-PosixFilePermission.OWNER_EXECUTE else mode+PosixFilePermission.OWNER_EXECUTE
            Files.setPosixFilePermissions(dest.toPath(),changed)
            assertTrue(runCatching{R549VerifiedFileSeed.seed(cache,source,dest.name,sha,null)}.isFailure)
            assertEquals(changed,Files.getPosixFilePermissions(dest.toPath()))
            Files.delete(dest.toPath())
            Files.createLink(dest.toPath(),source.toPath())
            assertTrue(runCatching{R549VerifiedFileSeed.seed(cache,source,dest.name,sha,null)}.isFailure)
            Files.delete(dest.toPath())
            Files.createSymbolicLink(dest.toPath(),source.toPath())
            assertTrue(runCatching{R549VerifiedFileSeed.seed(cache,source,dest.name,sha,null)}.isFailure)
            assertTrue(Files.isSymbolicLink(dest.toPath()))
            assertTrue(runCatching{R549VerifiedFileSeed.seed(cache,source,"../foreign",sha,null)}.isFailure)
        }finally{dir.deleteRecursively()}
    }
}
