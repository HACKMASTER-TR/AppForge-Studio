package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class R528SourceSealTest {
    @Test fun sourceBytesAndPreviouslyExcludedDirectoriesAffectScope() {
        val root=Files.createTempDirectory("r528").toFile()
        try {
            val file=File(root,"App.js");file.writeText("first")
            val one=R528SourceSeal.digest(root)
            file.writeText("other")
            assertNotEquals(one,R528SourceSeal.digest(root))
            file.writeText("first")
            assertEquals(one,R528SourceSeal.digest(root))
            File(root,"node_modules").mkdir()
            File(root,"node_modules/a").writeText("dependency")
            assertNotEquals(one,R528SourceSeal.digest(root))
        } finally {root.deleteRecursively()}
    }
    @Test fun symlinkDisablesCacheScope() {
        val root=Files.createTempDirectory("r528").toFile()
        try {
            File(root,"actual").writeText("x")
            Files.createSymbolicLink(File(root,"alias").toPath(),java.nio.file.Paths.get("actual"))
            assertTrue(runCatching{R528SourceSeal.digest(root)}.isFailure)
        } finally {root.deleteRecursively()}
    }
}
