package com.appforge.studio.build

import java.io.File

/** Only a SHA-pinned CPython ARM64 link archive may cross module ownership. */
internal object R507PythonInputs {
    const val NAME="target-3.12.12-0-arm64-v8a.zip"
    const val SHA="7a4a278ec1fed0e0d0359fbec71d6d481d79a7efbc8e2090267a91046417027a"
    const val MAX_BYTES=32L*1024*1024
    internal fun candidates(root:File):List<File> {
        val checked=RecoveryPathAnchor.checkedAndroidPath(root)
        val gradle=File(checked,"root/.gradle-appforge/caches/modules-2/files-2.1/com.chaquo.python/target/3.12.12-0")
        val leaves=runCatching {
            RecoveryPathAnchor.check(gradle)
            gradle.listFiles().orEmpty().filter { it.name.matches(Regex("[0-9a-f]{40}")) }
                .sortedBy { it.name }.map { File(it,NAME) }
        }.getOrDefault(emptyList())
        return listOf(File(checked,"opt/appforge-device/cache/$NAME"))+leaves
    }
    fun find(root:File):File?=R455LocalArtifact.select(candidates(root),SHA,MAX_BYTES)
}
