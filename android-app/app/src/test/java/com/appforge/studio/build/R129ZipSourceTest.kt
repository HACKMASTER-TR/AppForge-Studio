package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class R129ZipSourceTest {
    private fun fixture(dir:File):Triple<R129ZipSource.Item,File,ByteArray> {
        val cas=File(dir,"r87-content-v1").apply{mkdir()}
        val objects=File(cas,"objects").apply{mkdir()}
        val shared=File(dir,"shared-tool-archives-v1").apply{mkdir()}
        val bytes=ByteArray(128*1024);Random(129).nextBytes(bytes)
        val raw=File(dir,"original").apply{writeBytes(bytes)}
        val sha=VerifiedModuleDownload.sha(raw)
        val objectFile=File(objects,sha);raw.copyTo(objectFile)
        val zip=File(shared,"temp.zip")
        ZipOutputStream(zip.outputStream()).use{it.putNextEntry(ZipEntry("sdk/a.bin"));it.write(bytes);it.closeEntry()}
        val archive=File(shared,VerifiedModuleDownload.sha(zip)+".archive")
        assertTrue(zip.renameTo(archive))
        return Triple(R129ZipSource.Item(objectFile,bytes.size.toLong(),sha),archive,bytes)
    }
    @Test fun retainedArchiveRestoresExactBytesAndReturnsAfterRestore() {
        val dir=Files.createTempDirectory("r129-zip").toFile()
        try{
            val (item,source,bytes)=fixture(dir);val cas=item.file.parentFile!!.parentFile!!
            val sha=VerifiedModuleDownload.sha(source)
            val archive=R129ZipSource.retain(cas,source,sha)
            assertFalse(source.exists());assertEquals(sha,VerifiedModuleDownload.sha(archive))
            assertEquals(archive,R70SharedArchives.objectFile(source.parentFile!!,sha))
            assertTrue(R129ZipSource.replace(item,archive,sha,"sdk/a.bin")>0)
            assertTrue(R129ZipSource.isReference(item.file))
            val restored=File(dir,"restored")
            R91PackedObject.materialize(item.file,restored,item.size,item.sha)
            assertArrayEquals(bytes,restored.readBytes())
            assertThrows(IllegalArgumentException::class.java){R129ZipSource.returnArchives(cas,source.parentFile!!)}
            assertTrue(item.file.delete())
            R129ZipSource.returnArchives(cas,source.parentFile!!)
            assertEquals(sha,VerifiedModuleDownload.sha(source));assertFalse(archive.exists())
        }finally{dir.deleteRecursively()}
    }
    @Test fun zipSessionReusesArchiveAndMaterializesVerifiedBytes() {
        val dir=Files.createTempDirectory("r169-zip").toFile()
        try {
            val (item,source,bytes)=fixture(dir)
            val cas=item.file.parentFile!!.parentFile!!
            val sha=VerifiedModuleDownload.sha(source)
            val archive=R129ZipSource.retain(cas,source,sha)
            assertTrue(R129ZipSource.replace(item,archive,sha,"sdk/a.bin")>0)
            R129ZipSource.Session().use{session->
                repeat(3){i->
                    val output=File(dir,"restored-"+i)
                    R91PackedObject.materializeDisposable(item.file,output,item.size,item.sha,session)
                    assertArrayEquals(bytes,output.readBytes())
                }
                assertEquals(1,session.opens)
            }
        }finally{dir.deleteRecursively()}
    }
    @Test fun missingEntryDoesNotReplaceOriginal() {
        val dir=Files.createTempDirectory("r129-missing").toFile()
        try{
            val (item,source,bytes)=fixture(dir);val cas=item.file.parentFile!!.parentFile!!
            val sha=VerifiedModuleDownload.sha(source);val archive=R129ZipSource.retain(cas,source,sha)
            assertThrows(IllegalArgumentException::class.java){R129ZipSource.replace(item,archive,sha,"missing")}
            assertArrayEquals(bytes,item.file.readBytes())
        }finally{dir.deleteRecursively()}
    }
    @Test fun canceledPublicationPreservesOriginal() {
        val dir=Files.createTempDirectory("r129-cancel").toFile()
        try{
            val (item,source,bytes)=fixture(dir);val cas=item.file.parentFile!!.parentFile!!
            val sha=VerifiedModuleDownload.sha(source);val archive=R129ZipSource.retain(cas,source,sha)
            assertThrows(IllegalStateException::class.java){R129ZipSource.replace(item,archive,sha,"sdk/a.bin"){error("stop")}}
            assertArrayEquals(bytes,item.file.readBytes())
        }finally{dir.deleteRecursively()}
    }
    @Test fun lostSourceFailsClosed() {
        val dir=Files.createTempDirectory("r129-lost").toFile()
        try{
            val (item,source,_)=fixture(dir);val cas=item.file.parentFile!!.parentFile!!
            val sha=VerifiedModuleDownload.sha(source);val archive=R129ZipSource.retain(cas,source,sha)
            assertTrue(R129ZipSource.replace(item,archive,sha,"sdk/a.bin")>0)
            assertTrue(archive.delete())
            assertFalse(R91PackedObject.valid(item.file,item.size,item.sha))
        }finally{dir.deleteRecursively()}
    }
}
