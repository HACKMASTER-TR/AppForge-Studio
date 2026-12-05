package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class R530SourceCopyTest {
    @Test fun copyMatchesIndependentSeal() {
        val root=Files.createTempDirectory("r530").toFile()
        try {
            val src=File(root,"source").apply{mkdir()}
            File(src,"empty").mkdir()
            File(src,"alt").mkdir()
            File(src,"alt/ünicode.txt").writeText("Türkçe")
            val bytes=ByteArray(524289){it.toByte()}
            File(src,"large.bin").writeBytes(bytes)
            File(src,"zero").createNewFile()
            val dst=File(root,"target")
            assertEquals(R530SourceCopy.copyAndSeal(src,dst),R528SourceSeal.digest(dst))
            assertArrayEquals(bytes,File(dst,"large.bin").readBytes())
            File(src,"large.bin").writeBytes(ByteArray(bytes.size){(it+1).toByte()})
            assertNotEquals(R528SourceSeal.digest(dst),R530SourceCopy.copyAndSeal(src,File(root,"second")))
        } finally {root.deleteRecursively()}
    }
    @Test fun unsupportedSymlinkDoesNotCreateTarget() {
        val root=Files.createTempDirectory("r530").toFile()
        try {
            val src=File(root,"source").apply{mkdir()}
            File(src,"file").writeText("x")
            Files.createSymbolicLink(File(src,"link").toPath(),java.nio.file.Paths.get("file"))
            val dst=File(root,"target")
            assertNull(R530SourceCopy.copyAndSeal(src,dst))
            assertFalse(dst.exists())
        } finally {root.deleteRecursively()}
    }
}
