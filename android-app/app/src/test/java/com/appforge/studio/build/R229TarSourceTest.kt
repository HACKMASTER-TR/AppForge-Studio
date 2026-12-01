package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.junit.Assert.*
import org.junit.Test

class R229TarSourceTest {
    @Test fun retainedTarReferenceRoundTripAndSessionReuse(){
        val home=Files.createTempDirectory("r229-test").toFile()
        try{
            val shared=File(home,"shared-tool-archives-v1").apply{mkdir()}
            val cas=File(home,"r87-content-v1").apply{mkdir()}
            val objects=File(cas,"objects").apply{mkdir()}
            val data=ByteArray(128*1024){(it%31).toByte()}
            val archive=File(shared,"temp")
            GZIPOutputStream(archive.outputStream()).use{gz->
                TarArchiveOutputStream(gz).use{tar->
                    val entry=TarArchiveEntry("nested/file")
                    entry.size=data.size.toLong();tar.putArchiveEntry(entry);tar.write(data);tar.closeArchiveEntry()
                }
            }
            val archiveSha=VerifiedModuleDownload.sha(archive)
            val source=File(shared,archiveSha+".archive");assertTrue(archive.renameTo(source))
            val raw=File(home,"raw").apply{writeBytes(data)}
            val sha=VerifiedModuleDownload.sha(raw)
            val result=R139TarReview.compare(source,"sample.tar.gz",mapOf(sha to data.size.toLong()),1024L*1024)
            assertEquals(1,result.ordinals.getValue(sha))
            val dest=File(objects,sha);raw.copyTo(dest)
            val retained=R129ZipSource.retain(cas,source,archiveSha)
            R129ZipSource.Session().use{session->
                assertTrue(R129ZipSource.replace(R129ZipSource.Item(dest,data.size.toLong(),sha),retained,archiveSha,
                    R229TarSource.name("sample.tar.gz",1),session=session)>0)
                assertTrue(R91PackedObject.valid(dest,data.size.toLong(),sha,session=session))
                assertEquals(1,session.tarOpens)
                val out=File(home,"out")
                R91PackedObject.materialize(dest,out,data.size.toLong(),sha,session)
                assertArrayEquals(data,out.readBytes())
            }
            assertTrue(R91PackedObject.valid(dest,data.size.toLong(),sha))
            assertEquals(archiveSha,VerifiedModuleDownload.sha(retained))
        }finally{home.deleteRecursively()}
    }
    @Test fun ordinalFormatRejectsInvalidReferences(){
        assertEquals(R229TarSource.Ref(true,17),R229TarSource.parse(R229TarSource.name("sample.tar.xz",17)))
        assertNull(R229TarSource.parse("normal/zip/entry"))
        assertThrows(IllegalArgumentException::class.java){R229TarSource.parse("@APPFORGE_TAR_GZ_V1@/../17")}
    }
}
