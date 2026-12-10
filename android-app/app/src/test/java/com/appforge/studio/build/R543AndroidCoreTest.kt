package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R543AndroidCoreTest {
    @Test fun exactPinAndGeneratedWrapperOnly(){
        val home=Files.createTempDirectory("r543-android").toFile().canonicalFile
        try{
            val root=File(home,"root").apply{mkdir()}
            val project=File(home,"wrapper").apply{mkdir()}
            val rootBuild=File(project,"build.gradle.kts").apply{writeText("plugins { id(\"com.android.application\") version \"9.1.1\" apply false }")}
            val app=File(project,"app/build.gradle.kts").apply{parentFile!!.mkdirs();writeText("android { compileSdk = 37 }")}
            assertFalse(R543AndroidCore.enabled(root))
            R543AndroidCore.prepareWrapper(project)
            assertTrue(rootBuild.readText().contains("9.5.3"))
            assertTrue(app.readText().contains("minorApiLevel = 2"))
            assertTrue(app.readText().contains("36.0.0"))
            assertThrows(IllegalArgumentException::class.java){R543AndroidCore.prepareWrapper(project)}
            R543AndroidCore.recordAccepted(root)
            assertTrue(R543AndroidCore.enabled(root))
            assertThrows(IllegalArgumentException::class.java){R543AndroidCore.recordAccepted(root)}
            File(root,"opt/appforge-device/isolated-v3/r543-android-core.txt").appendText("invalid")
            assertThrows(IllegalArgumentException::class.java){R543AndroidCore.enabled(root)}
            assertEquals(2,R543AndroidCore.archives.size)
        }finally{home.deleteRecursively()}
    }
}
