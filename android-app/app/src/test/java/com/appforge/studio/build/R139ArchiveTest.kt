package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.junit.Assert.*
import org.junit.Test

class R139ArchiveTest {
    @Test fun wholeArchiveRestoresExactOriginal() {
        val dir=Files.createTempDirectory("r139-whole").toFile()
        try {
            val cas=File(dir,"r87-content-v1").apply{mkdir()}
            val objects=File(cas,"objects").apply{mkdir()}
            val shared=File(dir,"shared-tool-archives-v1").apply{mkdir()}
            val original=File(dir,"original").apply{writeBytes(ByteArray(128*1024){(it%71).toByte()})}
            val sha=VerifiedModuleDownload.sha(original)
            val source=File(shared,sha+".archive");original.copyTo(source)
            val obj=File(objects,sha);original.copyTo(obj)
            val retained=R129ZipSource.retain(cas,source,sha)
            assertTrue(R129ZipSource.replace(R129ZipSource.Item(obj,original.length(),sha),retained,sha,R129ZipSource.WHOLE_ARCHIVE)>0)
            val restored=File(dir,"restored")
            R91PackedObject.materialize(obj,restored,original.length(),sha)
            assertArrayEquals(original.readBytes(),restored.readBytes())
        }finally{dir.deleteRecursively()}
    }
    @Test fun tarGzipReviewMatchesContentWithoutExtracting() {
        val dir=Files.createTempDirectory("r139-tar").toFile()
        try {
            val original=File(dir,"original").apply{writeBytes(ByteArray(65536){(it%17).toByte()})}
            val sha=VerifiedModuleDownload.sha(original)
            val archive=File(dir,"archive.tar.gz")
            TarArchiveOutputStream(GZIPOutputStream(archive.outputStream())).use{tar->
                val entry=TarArchiveEntry("different-name");entry.size=original.length()
                tar.putArchiveEntry(entry);tar.write(original.readBytes());tar.closeArchiveEntry()
            }
            val before=VerifiedModuleDownload.sha(archive)
            val result=R139TarReview.compare(archive,archive.name,mapOf(sha to original.length()),1024L*1024)
            assertEquals(setOf(sha),result.matches);assertFalse(result.partial)
            assertEquals(before,VerifiedModuleDownload.sha(archive))
            assertFalse(File(dir,"different-name").exists())
        }finally{dir.deleteRecursively()}
    }
    @Test fun boundedTarReviewCannotClaimUnexaminedEntry() {
        val dir=Files.createTempDirectory("r139-limit").toFile()
        try {
            val original=File(dir,"original").apply{writeBytes(ByteArray(65536))}
            val archive=File(dir,"archive.tar.gz")
            TarArchiveOutputStream(GZIPOutputStream(archive.outputStream())).use{tar->
                val entry=TarArchiveEntry("payload");entry.size=original.length()
                tar.putArchiveEntry(entry);tar.write(original.readBytes());tar.closeArchiveEntry()
            }
            val result=R139TarReview.compare(archive,archive.name,mapOf(VerifiedModuleDownload.sha(original) to original.length()),4096)
            assertTrue(result.partial);assertTrue(result.matches.isEmpty());assertTrue(result.bytes<=4096)
        }finally{dir.deleteRecursively()}
    }
}
