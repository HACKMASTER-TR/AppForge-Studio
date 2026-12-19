package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import org.junit.Test
import org.junit.Assert.*

class ArtifactSizeTest {
    @Test fun bothArmsHaveEveryArtifact(){
        val root=Files.createTempDirectory("arm").toFile()
        try {
            val ledger=R610Trial()
            val expected=mutableSetOf<String>()
            assertThrows(IllegalArgumentException::class.java){ledger.report()}
            for(hybrid in listOf(false,true)) for(key in R548EngineSpec.exportPaths) {
                val owner=OfflineModuleId.valueOf(key.substringBefore('/'))
                val file=File(root,key)
                file.parentFile!!.mkdirs()
                if(file.extension in setOf("apk","aab"))ZipOutputStream(file.outputStream()).use{
                    it.putNextEntry(ZipEntry("test.txt"))
                    it.write("test".toByteArray())
                    it.closeEntry()
                } else file.writeText("test")
                ledger.record(hybrid,owner,file,"test"){}
                val arm=if(hybrid)"HYBRID" else "BASELINE"
                expected.add("ARTIFACT_SIZE ARM=$arm FILE=$key BYTES=${file.length()}")
            }
            assertEquals(30,expected.size)
            assertEquals(expected,ledger.report().lines().drop(1).toSet())
        }finally{root.deleteRecursively()}
    }
}
