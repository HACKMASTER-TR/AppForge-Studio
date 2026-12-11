package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class RuntimeFileCloneTest {
    @Test fun disposableCopyRetainsMetadataAndIndependentWrites() {
        val dir=Files.createTempDirectory("scratch-cow").toFile().canonicalFile
        try{
            val source=File(dir,"source").apply{writeBytes(ByteArray(131072){(it%251).toByte()})}
            val expected=source.readBytes()
            val mode=java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-x---")
            Files.setPosixFilePermissions(source.toPath(),mode)
            val modified=java.nio.file.attribute.FileTime.fromMillis(1700000000000L)
            Files.setLastModifiedTime(source.toPath(),modified)
            for(useClone in listOf(false,RuntimeFileClone.supported(dir,false))){
                val target=File(dir,"scratch")
                val used=RuntimeFileClone.copyScratch(source.toPath(),target.toPath(),useClone)
                if(!useClone)assertFalse(used)
                assertFalse(Files.isSameFile(source.toPath(),target.toPath()))
                assertEquals(mode,Files.getPosixFilePermissions(target.toPath()))
                assertEquals(modified,Files.getLastModifiedTime(target.toPath()))
                assertArrayEquals(expected,target.readBytes())
                target.writeText("changed scratch")
                assertArrayEquals(expected,source.readBytes())
                assertTrue(target.delete())
            }
        }finally{dir.deleteRecursively()}
    }
    @Test fun capabilityProbeOrIndependentFallbackNeverSharesWritableInodes() {
        val dir=Files.createTempDirectory("reflink-capability").toFile()
        try {
            val available=RuntimeFileClone.supported(dir)
            val source=File(dir,"source").apply{writeText("original")}
            val target=File(dir,"clone")
            RuntimeFileClone.copy(source.toPath(),target.toPath(),available)
            assertFalse(Files.isSameFile(source.toPath(),target.toPath()))
            source.writeText("active");assertEquals("original",target.readText())
            target.writeText("staged");assertEquals("active",source.readText())
            println("CLONE_CAPABILITY reflink=$available allocated_bytes=${RuntimeFileClone.allocatedBytes(target.path)}")
        } finally {dir.deleteRecursively()}
    }
}
