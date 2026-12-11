package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R88ProjectMatrixTest {
    @Test fun diagnosticTailIsBoundedAndRedactsCredentials() {
        val text=(1..40).joinToString("\n"){"line "+it}+"\npassword=secret\n"+"x".repeat(900)
        val lines=R88ProjectMatrix.diagnosticTail(text)
        assertEquals(24,lines.size)
        assertFalse(lines.any{it.contains("secret")})
        assertTrue(lines.all{it.length<=520})
        assertEquals(500,lines.last().length)
    }
    @Test fun mapsAllSevenOwnersToExpectedArtifactTypes() {
        assertEquals(7,R76AptStorageReview.owners.size)
        assertEquals(3,R76AptStorageReview.owners.count{R88ProjectMatrix.outputName(it)=="r88-output.apk"})
        assertEquals("r88-output.wasm",R88ProjectMatrix.outputName(OfflineModuleId.RUST))
        assertEquals("r88-output.so",R88ProjectMatrix.outputName(OfflineModuleId.RUST_ANDROID_NDK))
        assertEquals("r88-output.exe",R88ProjectMatrix.outputName(OfflineModuleId.WINDOWS_NATIVE))
    }
    @Test fun expoRequiresBundleResourcesAndArm64NativeLibraries() {
        val home=Files.createTempDirectory("r179-apk").toFile()
        try {
            val apk=File(home,"app.apk")
            val entries=listOf("AndroidManifest.xml","classes.dex","resources.arsc","assets/index.android.bundle","lib/arm64-v8a/libexpo-modules-core.so","lib/arm64-v8a/libreactnative.so","lib/arm64-v8a/libhermes.so")
            fun write(names:List<String>){
                java.util.zip.ZipOutputStream(apk.outputStream()).use{z->
                    for(name in names){z.putNextEntry(java.util.zip.ZipEntry(name));z.write(42);z.closeEntry()}
                }
            }
            write(entries.dropLast(1))
            assertFalse(R88ProjectMatrix.validOutput(apk,OfflineModuleId.EXPO_REACT_NATIVE))
            write(entries)
            assertTrue(R88ProjectMatrix.validOutput(apk,OfflineModuleId.EXPO_REACT_NATIVE))
            assertTrue(R88ProjectMatrix.validOutput(apk,OfflineModuleId.EXPO_REACT_NATIVE,true))
            val modern=entries.dropLast(1)+"lib/arm64-v8a/libhermesvm.so"
            write(modern)
            assertFalse(R88ProjectMatrix.validOutput(apk,OfflineModuleId.EXPO_REACT_NATIVE))
            assertTrue(R88ProjectMatrix.validOutput(apk,OfflineModuleId.EXPO_REACT_NATIVE,true))
            for(name in modern){
                write(modern.filterNot{it==name})
                assertFalse("Missing "+name,R88ProjectMatrix.validOutput(apk,OfflineModuleId.EXPO_REACT_NATIVE,true))
            }
            write(modern.dropLast(1)+"lib/x86_64/libhermesvm.so")
            assertFalse(R88ProjectMatrix.validOutput(apk,OfflineModuleId.EXPO_REACT_NATIVE,true))
        }finally{home.deleteRecursively()}
    }
    @Test fun candidatePythonFixtureFollowsSealedRootPin(){
        val home=Files.createTempDirectory("r547-python-matrix").toFile().canonicalFile
        try{
            val root=File(home,"root").apply{mkdir()}
            val runtime=File(home,"runtime")
            val template=File(runtime,"python-template/build.gradle.kts").apply{
                parentFile!!.mkdirs()
                writeText("plugins { id(\"com.chaquo.python\") version \"17.0.0\" apply false }")
            }
            val baseline=template.readText()
            assertEquals("17.0.0",R88ProjectMatrix.preparePythonFixture(root,runtime))
            assertEquals(baseline,template.readText())
            R543PythonCandidate.recordAccepted(root)
            val marker=File(root,"opt/appforge-device/isolated-v3/r543-python-version.txt")
            val pin=marker.readText()
            assertEquals("17.2.0",R88ProjectMatrix.preparePythonFixture(root,runtime))
            assertTrue(template.readText().contains("17.2.0"))
            assertEquals(pin,marker.readText())
            template.writeText(baseline)
            marker.writeText("17.2.1\n")
            assertThrows(IllegalArgumentException::class.java){R88ProjectMatrix.preparePythonFixture(root,runtime)}
            assertEquals(baseline,template.readText())
        }finally{home.deleteRecursively()}
    }
    @Test fun rejectsMissingWrongAndLinkedArtifacts() {
        val home=Files.createTempDirectory("r88-output").toFile()
        try {
            val f=File(home,"output")
            assertFalse(R88ProjectMatrix.validOutput(f,OfflineModuleId.RUST))
            f.writeText("fake")
            assertFalse(R88ProjectMatrix.validOutput(f,OfflineModuleId.RUST))
            f.writeBytes(byteArrayOf(0,97,115,109,1,0,0,0))
            assertTrue(R88ProjectMatrix.validOutput(f,OfflineModuleId.RUST))
            val link=File(home,"link")
            Files.createSymbolicLink(link.toPath(),f.toPath())
            assertFalse(R88ProjectMatrix.validOutput(link,OfflineModuleId.RUST))
        } finally{home.deleteRecursively()}
    }
}
