package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R504ExpoNativeAppTest {
    @Test fun explicitExpoRustUsesNativeApp() {
        assertTrue(R504ExpoNativeApp.enabled("expo",true))
        assertFalse(R504ExpoNativeApp.enabled("expo",false))
    }
    @Test fun unrelatedRoutesStayUnchanged() {
        for (engine in listOf("android-gradle","react-native","node-web","python-android","windows-native"))
            assertFalse(engine,R504ExpoNativeApp.enabled(engine,true))
    }
    @Test fun copybackOnlyAfterSuccessAndPropagatesFailure() {
        val command=R504ExpoNativeApp.copybackCommand
        assertTrue(command.startsWith("if [ \"\$APPFORGE_GRADLE_RC\" -eq 0 ]; then "))
        assertTrue(command.contains("r506-expo-output.cjs"))
        assertTrue(command.contains("/opt/appforge-device/node-22.23.3/bin/node"))
        assertFalse(command.contains("python3"))
        assertTrue(command.contains("|| APPFORGE_GRADLE_RC=92"))
    }

    @Test fun copybackFailureHasDistinctDiagnostic() {
        assertTrue(R504ExpoNativeApp.copybackCommand.contains("R506_GRADLE_PASSED_OUTPUT_EXPORT_FAILED"))
    }

    @Test fun exportAssetUsesBuiltinNodeAndRejectsLinkedOutputs() {
        val script = listOf("src/main/assets/device-build", "app/src/main/assets/device-build",
            "android-app/app/src/main/assets/device-build")
            .map { java.io.File(it, "r506-expo-output.cjs") }.first { it.isFile }.readText()
        assertTrue(script.contains("require('node:fs')"))
        assertTrue(script.contains("fs.lstatSync"))
        assertTrue(script.contains("fs.realpathSync"))
        assertTrue(script.contains("COPYFILE_EXCL"))
        assertTrue(script.contains("R504_NATIVE_APP_OUTPUT_COPYBACK=PASS"))
    }
}
