package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R531PackedOwnerTest {
    @Test fun exactOwnerAndAndroidOnly() {
        val apk=setOf(DeviceArtifactKind.APK)
        assertTrue(R531PackedOwner.eligible("android-gradle",OfflineModuleId.ANDROID_CORE,apk))
        assertTrue(R531PackedOwner.eligible("android-gradle",OfflineModuleId.RUST_ANDROID_NDK,apk))
        assertTrue(R531PackedOwner.eligible("android-ndk",OfflineModuleId.RUST_ANDROID_NDK,setOf(DeviceArtifactKind.AAB)))
        assertTrue(R531PackedOwner.eligible("python-android",OfflineModuleId.PYTHON_ANDROID,apk))
        assertFalse(R531PackedOwner.eligible("android-ndk",OfflineModuleId.ANDROID_CORE,apk))
        assertFalse(R531PackedOwner.eligible("python-android",OfflineModuleId.EXPO_REACT_NATIVE,apk))
        assertFalse(R531PackedOwner.eligible("android-gradle",null,apk))
    }
    @Test fun mixedAndWindowsOrUnknownNeverBorrowOwner() {
        val apk=setOf(DeviceArtifactKind.APK)
        assertFalse(R531PackedOwner.eligible("android-gradle",OfflineModuleId.ANDROID_CORE,apk+DeviceArtifactKind.WINDOWS_EXE))
        assertFalse(R531PackedOwner.eligible("android-gradle",OfflineModuleId.ANDROID_CORE,emptySet()))
        assertFalse(R531PackedOwner.eligible("universal-cross-platform",OfflineModuleId.ANDROID_CORE,apk))
        assertFalse(R531PackedOwner.eligible("windows-native",OfflineModuleId.WINDOWS_NATIVE,apk))
    }
}
