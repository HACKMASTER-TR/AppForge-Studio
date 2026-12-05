package com.appforge.studio.build

/** Do not expand any engine's capability or allow mixed-output runtime borrowing.
 * R531 only selects an already verified packed owner's independent clone. */
internal object R531PackedOwner {
    fun eligible(engine:String,owner:OfflineModuleId?,outputs:Set<DeviceArtifactKind>):Boolean {
        if(outputs.isEmpty() || outputs.any{it !in setOf(DeviceArtifactKind.APK,DeviceArtifactKind.AAB)})return false
        return when(engine) {
            "android-gradle" -> owner in setOf(OfflineModuleId.ANDROID_CORE,OfflineModuleId.RUST_ANDROID_NDK)
            "android-ndk" -> owner==OfflineModuleId.RUST_ANDROID_NDK
            "python-android" -> owner==OfflineModuleId.PYTHON_ANDROID
            else -> false
        }
    }
}
