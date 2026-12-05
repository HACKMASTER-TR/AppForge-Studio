package com.appforge.studio.build

import android.content.Context
import java.io.File

/** A single pinned artifact; legacy runtime seals remain untouched. */
internal object R460RustAndroidTarget {
    const val NAME="rust-std-1.100.1-aarch64-linux-android.tar.xz"
    const val SHA="d9daf1a486f35c2fa586ec6404c523bdbb45fc5de4bb491a7e5f8c0f6b798e64"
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
