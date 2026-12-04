package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R507PythonInputsTest {
    @Test fun knownMavenCacheOnly() {
        val root=Files.createTempDirectory("pyo3-input").toFile().canonicalFile
        try {
            val dir=File(root,"root/.gradle-appforge/caches/modules-2/files-2.1/com.chaquo.python/target/3.12.12-0")
            val hash=File(dir,"a".repeat(40)).apply{mkdirs()}
            File(dir,"untrusted").mkdir()
            assertEquals(listOf(File(root,"opt/appforge-device/cache/${R507PythonInputs.NAME}"),File(hash,R507PythonInputs.NAME)),R507PythonInputs.candidates(root))
        } finally { root.deleteRecursively() }
    }
    @Test fun wrongDigestCannotSatisfyPythonInput() {
        val root=Files.createTempDirectory("pyo3-input").toFile().canonicalFile
        try {
            File(root,"opt/appforge-device/cache/${R507PythonInputs.NAME}").apply{parentFile.mkdirs();writeText("not pinned")}
            assertNull(R507PythonInputs.find(root))
        } finally { root.deleteRecursively() }
    }
}
