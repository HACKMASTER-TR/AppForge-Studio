package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class R613ExpoTest {
    private fun fixture(test:(File)->Unit){
        val root=Files.createTempDirectory("expo613").toFile()
        try {
            val dir=File(root,"runtime").apply{check(mkdir())}
            val assets=listOf("","app/","android-app/app/").map{File(it+"src/main/assets/device-build")}
                .first{File(it,"r545-expo-native-candidate.sh").isFile}
            for(name in listOf("r545-expo-native-candidate.sh","r545-expo-candidate-smoke.sh"))
                File(assets,name).copyTo(File(dir,name))
            R610Guest.prepare(root,OfflineModuleId.EXPO_REACT_NATIVE)
            test(root)
        } finally { root.deleteRecursively() }
    }
    @Test fun offlineFixtureUsesOneWorkerAndPreservesFailure()=fixture{root->
        val native=File(root,"runtime/r545-expo-native-candidate.sh").readText()
        val smoke=File(root,"runtime/r545-expo-candidate-smoke.sh").readText()
        assertTrue(smoke.contains("\nworkers=1\n"))
        assertTrue(smoke.contains(". /workspace/runtime/r545-expo-native-candidate.sh"))
        assertTrue(native.contains("workers=1\necho \"R546_EXPO_NATIVE_WORKERS"))
        assertTrue(native.contains("kotlin.compiler.execution.strategy=in-process"))
        assertTrue(native.contains("--offline"))
        assertTrue(native.contains(":app:assembleRelease :app:bundleRelease"))
        assertTrue(native.contains("R547ExpoArchiveCheck.java audit"))
        val sh=File("/bin/sh")
        if(sh.canExecute()){
            val fragment=native.substringAfter("echo \"R545_EXPO58_NATIVE_GRADLE_MODE=\$mode BUILD_TOOLS=36.0.0\"\n")
                .substringBefore("\napk=app/").replace("/workspace/r610-times",File(root,"marks").path)
            val stub=File(root,"fake.sh")
            stub.writeText("set -eu\nlog=log\ngradle=mock\nmock(){ return \"\$1\"; }\n"+fragment)
            for(code in listOf(1,137)){
                val p=ProcessBuilder(sh.path,stub.path,code.toString()).directory(root).redirectErrorStream(true).start()
                val output=p.inputStream.bufferedReader().readText()
                assertEquals(output,code,p.waitFor())
                assertTrue(output,output.contains("R613_GRADLE_RETURN=$code"))
            }
        }
    }
    @Test fun evidenceIsBoundedAndDoesNotGuessOom()=fixture{root->
        val log=File(root,"r545-expo-native-offline.log")
        assertEquals("LOG=UNAVAILABLE",R610Guest.expoDetail(root))
        log.writeText("OutOfMemoryError\n"+"x".repeat(70000)+"\n> Task :app:compileReleaseKotlin\nprivate message\n")
        val detail=R610Guest.expoDetail(root)
        assertTrue(detail,detail.endsWith("LAST_TASK=:app:compileReleaseKotlin SIGNAL=UNKNOWN"))
        assertFalse(detail.contains("private"))
        log.appendText("java.lang.OutOfMemoryError\n")
        assertTrue(R610Guest.expoDetail(root).endsWith("SIGNAL=JVM_OOM"))
    }
}
