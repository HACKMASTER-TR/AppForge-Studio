package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R543PythonCandidateTest {
    @Test fun explicitCandidatePinDoesNotChangeLegacyAsset(){
        val dir=Files.createTempDirectory("r543-python").toFile().canonicalFile
        try{
            val root=File(dir,"root").apply{mkdir()}
            val runtime=File(dir,"runtime")
            val template=File(runtime,"python-template/build.gradle.kts").apply{
                parentFile!!.mkdirs()
                writeText("plugins { id(\"com.chaquo.python\") version \"17.0.0\" apply false }")
            }
            val original=template.readText()
            assertEquals("17.0.0",R543PythonCandidate.version(root))
            R543PythonCandidate.prepareTemplate(runtime,R543PythonCandidate.BASELINE)
            assertEquals(original,template.readText())
            R543PythonCandidate.prepareTemplate(runtime,R543PythonCandidate.CANDIDATE)
            assertTrue(template.readText().contains("17.2.0"))
            assertThrows(IllegalArgumentException::class.java){R543PythonCandidate.prepareTemplate(runtime,R543PythonCandidate.CANDIDATE)}
            R543PythonCandidate.recordAccepted(root)
            assertEquals("17.2.0",R543PythonCandidate.version(root))
            assertThrows(IllegalArgumentException::class.java){R543PythonCandidate.recordAccepted(root)}
            val marker=File(root,"opt/appforge-device/isolated-v3/r543-python-version.txt")
            marker.writeText("17.2.0-beta\n")
            assertThrows(IllegalArgumentException::class.java){R543PythonCandidate.version(root)}
            template.writeText(original)
            R543PythonCandidate.prepareTemplate(runtime,R543PythonCandidate.BASELINE)
            assertEquals(original,template.readText())
        }finally{dir.deleteRecursively()}
    }
}
