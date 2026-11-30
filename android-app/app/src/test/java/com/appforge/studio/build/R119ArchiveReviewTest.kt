package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class R119ArchiveReviewTest {
    @Test fun exactEvidenceOnly() {
        assertTrue(R119ArchiveReview.directEvidence("opt/appforge-device/node-22.23.3/bin/node"))
        assertFalse(R119ArchiveReview.directEvidence("var/lib/dpkg/status"))
        assertFalse(R119ArchiveReview.directEvidence("opt/appforge-device/node-22.23.3/bin/../bin/node"))
        assertFalse(R119ArchiveReview.directEvidence("opt/appforge-device/android-sdk/ndk/27.1.12297006/source.properties"))
    }
    @Test fun matchesOriginalContentNotEntryName() {
        val dir=Files.createTempDirectory("r119-zip").toFile()
        try {
            val data=ByteArray(65536){(it%37).toByte()}
            val original=File(dir,"original").apply{writeBytes(data)}
            val sha=VerifiedModuleDownload.sha(original)
            val zip=File(dir,"archive.zip")
            ZipOutputStream(zip.outputStream()).use{out->
                out.putNextEntry(ZipEntry("one/different-name"));out.write(data);out.closeEntry()
                out.putNextEntry(ZipEntry("two/another"));out.write(ByteArray(data.size){99});out.closeEntry()
            }
            val before=VerifiedModuleDownload.sha(zip)
            val result=R119ArchiveReview.compareZip(zip,mapOf(sha to data.size.toLong()),2L*data.size)
            assertEquals(setOf(sha),result.matches)
            assertEquals(2L*data.size,result.readBytes)
            assertFalse(result.incomplete)
            assertEquals(before,VerifiedModuleDownload.sha(zip))
        } finally {dir.deleteRecursively()}
    }
    @Test fun boundedReviewNeverClaimsUnexaminedMatch() {
        val dir=Files.createTempDirectory("r119-budget").toFile()
        try {
            val original=File(dir,"original").apply{writeBytes(ByteArray(65536))}
            val zip=File(dir,"archive.zip")
            ZipOutputStream(zip.outputStream()).use{out->
                out.putNextEntry(ZipEntry("entry"));out.write(original.readBytes());out.closeEntry()
            }
            val result=R119ArchiveReview.compareZip(zip,mapOf(VerifiedModuleDownload.sha(original) to original.length()),original.length()-1)
            assertTrue(result.incomplete);assertTrue(result.matches.isEmpty());assertEquals(0L,result.readBytes)
        } finally {dir.deleteRecursively()}
    }
}
