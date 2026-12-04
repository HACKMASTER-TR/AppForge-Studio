package com.appforge.studio.build

/** Rust compiler ownership is separate from the final Android consumer. */
internal object R502RustOwner {
    private val supported = setOf("android-gradle", "android-ndk", "expo", "react-native", "python-android")

    fun androidOwner(engines: List<String>): Boolean =
        engines.isNotEmpty() && engines.all { it in supported }

    fun sdkArgument(jsi: Boolean, isolatedAndroid: Boolean): String =
        if (jsi && isolatedAndroid) " --sdk /opt/appforge-device/android-sdk" else ""
}
