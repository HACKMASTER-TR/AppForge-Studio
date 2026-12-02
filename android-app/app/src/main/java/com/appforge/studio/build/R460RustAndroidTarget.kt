package com.appforge.studio.build

import android.content.Context
import java.io.File

/** A single pinned artifact; legacy runtime seals remain untouched. */
internal object R460RustAndroidTarget {
    const val NAME="rust-std-1.85.1-aarch64-linux-android.tar.xz"
    const val SHA="3a165858f18b13d5eeed93a57c7c658f4a7ab03ce3e47239e932a59d1b2b454f"
    const val RELATIVE="opt/appforge-device/cache/"+NAME
    const val MAX_BYTES=128L*1024*1024
    fun root(context:Context):File = RecoveryPathAnchor.checkedAndroidPath(
        File(context.applicationContext.noBackupFilesDir,"isolated-modules-v1/rust_android_ndk/rootfs"))
    fun shared(context:Context):File=R70SharedArchives.objectFile(
        R70SharedArchives.directory(context.applicationContext.noBackupFilesDir),SHA)
    fun find(context:Context,root:File=root(context)):File? {
        val home=RecoveryPathAnchor.checkedAndroidPath(context.applicationContext.noBackupFilesDir)
        val candidates=listOf(File(root,RELATIVE),shared(context),File(home,"rust-crates-v1/$NAME"))
        return R455LocalArtifact.select(candidates,SHA,MAX_BYTES)
    }
    fun available(context:Context):Boolean=runCatching {
        find(context)!=null || R87PersistentContent.packedRustTargetMatches(context)
    }.getOrDefault(false)
}
