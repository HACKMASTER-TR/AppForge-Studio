package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class R608LayersTest {
    @Test fun countsUniqueObjectsAcrossOwnersOnly(){
        val layers=R608Layers()
        layers.record("a","usr/bin/a","x",17)
        layers.record("a","usr/bin/b","x",17)
        layers.record("b","usr/bin/a","x",17)
        layers.record("b","opt/jdk-17/z","y",32)
        val rows=mutableListOf<String>()
        layers.report{rows.add(it)}
        assertTrue(rows.first().contains("REFS=4 LOGICAL_BYTES=83 UNIQUE_OBJECTS=2"))
        assertTrue(rows.contains("R608_LAYER=LINUX UNIQUE_BYTES=17 MULTI_OWNER_UNIQUE_BYTES=17"))
        assertTrue(rows.contains("R608_LAYER=JDK UNIQUE_BYTES=32 MULTI_OWNER_UNIQUE_BYTES=0"))
        assertTrue(runCatching{layers.record("c","usr/bin/x","x",1)}.isFailure)
    }
    @Test fun changedObjectStopsReuseAndFinalCheck(){
        val dir=Files.createTempDirectory("r608").toFile()
        try{
            val file=dir.resolve("object")
            file.writeText("abc")
            val session=R553SharedVerificationSession()
            var n=0
            fun verify()=session.verify(file,"a".repeat(64),3,"ARCHIVE_RAW"){n++;Unit}
            verify();verify()
            assertEquals(1,n)
            assertTrue(session.finishTrial{}.contains("HITS=1"))
            val replacement=dir.resolve("new")
            replacement.writeText("def")
            Files.move(replacement.toPath(),file.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            assertTrue(runCatching{verify()}.isFailure)
            assertTrue(runCatching{session.finishTrial{}}.isFailure)
            assertEquals(1,n)
        }finally{dir.deleteRecursively()}
    }
}
