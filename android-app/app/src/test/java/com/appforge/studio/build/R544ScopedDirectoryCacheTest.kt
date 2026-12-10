package com.appforge.studio.build
import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
class R544ScopedDirectoryCacheTest {
    private val scope="a".repeat(64)
    @Test fun exactScopeAndMtimeRoundTrip(){
        val root=Files.createTempDirectory("r544-dir").toFile().canonicalFile
        try{
            val src=File(root,"src").apply{mkdir()}
            val f=File(src,"a").apply{mkdir()}.let{File(it,"data").apply{writeText("bytes")}}
            f.setLastModified(1700000000123)
            val p=R544ScopedDirectoryCache.capture(src,File(root,"pending"),"cargo",scope)
            assertEquals("STORED",R544ScopedDirectoryCache.publish(root,p))
            val dest=File(root,"dest")
            assertEquals("SCOPE_MISS",R544ScopedDirectoryCache.restore(root,"cargo","b".repeat(64),dest))
            assertFalse(dest.exists())
            assertEquals("HIT",R544ScopedDirectoryCache.restore(root,"cargo",scope,dest))
            assertEquals("bytes",File(dest,"a/data").readText())
            assertEquals(f.lastModified(),File(dest,"a/data").lastModified())
            File(dest,"a/data").writeText("changed")
            assertEquals("bytes",f.readText())
        }finally{root.deleteRecursively()}
    }
    @Test fun corruptArchiveNeverRestoresPartial(){
        val root=Files.createTempDirectory("r544-dir").toFile().canonicalFile
        try{
            val src=File(root,"src").apply{mkdir()};File(src,"a").writeText("bytes")
            val p=R544ScopedDirectoryCache.capture(src,File(root,"pending"),"node",scope)
            R544ScopedDirectoryCache.publish(root,p)
            val slot=File(root,"r544-directory-cache-v1/node.bin")
            java.io.RandomAccessFile(slot,"rw").use{it.seek(it.length()-1);it.write(0)}
            val dest=File(root,"dest")
            assertEquals("INVALID",R544ScopedDirectoryCache.restore(root,"node",scope,dest))
            assertFalse(dest.exists());assertTrue(slot.isFile)
        }finally{root.deleteRecursively()}
    }
    @Test fun refusesSymlinks(){
        val root=Files.createTempDirectory("r544-dir").toFile().canonicalFile
        try{
            val src=File(root,"src").apply{mkdir()};val f=File(root,"outside").apply{writeText("keep")}
            Files.createSymbolicLink(File(src,"link").toPath(),f.toPath())
            assertThrows(IllegalArgumentException::class.java){R544ScopedDirectoryCache.capture(src,File(root,"pending"),"node",scope)}
            assertEquals("keep",f.readText())
        }finally{root.deleteRecursively()}
    }
}
