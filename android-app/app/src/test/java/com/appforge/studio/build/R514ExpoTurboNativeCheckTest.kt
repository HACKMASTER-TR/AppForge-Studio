package com.appforge.studio.build

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class R514ExpoTurboNativeCheckTest {
    private fun asset(name:String):String=listOf("src/main/assets/device-build","app/src/main/assets/device-build",
        "android-app/app/src/main/assets/device-build").map{File(it,name)}.first{it.isFile}.readText()
    @Test fun checkAfterTarBeforeNpm() {
        val s=asset("build-expo.sh")
        val check=s.indexOf("r513-expo-turbo-check.cjs")
        assertTrue(s.indexOf("tar -xf") in 0 until check)
        assertTrue(check<s.indexOf("NPM_INSTALL_LOG="))
        assertTrue(s.contains("R514_TURBO_CHECK_FS=NATIVE_ROOTFS"))
        assertFalse(s.contains("r513-expo-turbo-check.cjs \"\$SOURCE\""))
    }
    @Test fun architectureOnlyEnabledAfterSuccessfulCheck() {
        val s=asset("build-expo.sh")
        assertTrue(s.indexOf("APPFORGE_RUST_NEW_ARCH=false")<s.indexOf("r513-expo-turbo-check.cjs"))
        assertTrue(s.indexOf("r513-expo-turbo-check.cjs")<s.indexOf("APPFORGE_RUST_NEW_ARCH=true"))
        assertTrue(s.contains("set -eu"))
    }
    @Test fun nativePathAndReceiptChecksRetained() {
        val s=asset("r513-expo-turbo-check.cjs")
        assertTrue(s.contains("nativeStagePath(process.argv[2])"))
        assertTrue(s.contains("R514 invalid native workspace"))
        assertTrue(s.contains("receipt.sourceSha256,sourceDigest(root)"))
        assertTrue(s.contains("receipt.sha256,digest(lib)"))
    }
}
