package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R502RustOwnerTest {
    @Test fun jniAndJsiShareVerifiedAndroidRustOwner() {
        for (engine in listOf("android-gradle", "android-ndk", "expo", "react-native", "python-android"))
            assertTrue(engine, R502RustOwner.androidOwner(listOf(engine)))
    }
    @Test fun otherAndMixedTargetsKeepExistingAdmission() {
        for (engine in listOf("node-web", "webview-static", "windows-native"))
            assertFalse(engine, R502RustOwner.androidOwner(listOf(engine)))
        assertFalse(R502RustOwner.androidOwner(emptyList()))
        assertFalse(R502RustOwner.androidOwner(listOf("android-gradle", "webview-static")))
    }
    @Test fun isolatedJsiUsesPinnedAndroidSdk() {
        assertEquals(" --sdk /opt/appforge-device/android-sdk", R502RustOwner.sdkArgument(true, true))
        assertEquals("", R502RustOwner.sdkArgument(true, false))
        assertEquals("", R502RustOwner.sdkArgument(false, true))
        assertEquals("", R502RustOwner.sdkArgument(false, false))
    }
}
