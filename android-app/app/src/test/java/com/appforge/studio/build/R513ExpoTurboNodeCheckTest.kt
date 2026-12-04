package com.appforge.studio.build

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class R513ExpoTurboNodeCheckTest {
    private fun asset(name:String):String=listOf("src/main/assets/device-build","app/src/main/assets/device-build","android-app/app/src/main/assets/device-build").map{File(it,name)}.first{it.isFile}.readText()
    @Test fun turboPrecheckUsesInstalledNodeBeforeArchitectureEnable() {
        val script=asset("build-expo.sh").substringBefore("NPM_INSTALL_LOG=")
        assertTrue(script.contains("r513-expo-turbo-check.cjs"))
        assertFalse(script.contains("python3.12"))
        assertTrue(script.indexOf("r513-expo-turbo-check.cjs")<script.indexOf("APPFORGE_RUST_NEW_ARCH=true"))
        assertTrue(script.contains("r513-expo-turbo-check.cjs \"\$NPM_PROJECT\""))
        assertTrue(script.indexOf("tar -xf")<script.indexOf("r513-expo-turbo-check.cjs"))
    }
    @Test fun copiedSourceAndArtifactStillVerified() {
        val s=asset("r513-expo-turbo-check.cjs")
        assertTrue(s.contains("receipt.sourceSha256,sourceDigest(root)"))
        assertTrue(s.contains("receipt.sha256,digest(lib)"))
        assertTrue(s.contains("fs.realpathSync"))
    }
    @Test fun checkRequiresExplicitNewArchitectureAndNativeFiles() {
        val s=asset("r513-expo-turbo-check.cjs")
        assertTrue(s.contains("architecture:'turbomodule'"))
        assertTrue(s.contains("newArchEnabled,true"))
        assertTrue(s.contains("RustTurboModule.cpp"))
        assertTrue(s.contains("R513_EXPO_TURBO_NODE_CHECK=PASS"))
    }
}
