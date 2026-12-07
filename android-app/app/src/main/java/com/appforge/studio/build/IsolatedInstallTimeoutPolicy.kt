package com.appforge.studio.build

/** Bounded device-local install budgets; no extension for unrelated shell commands. */
internal object IsolatedInstallTimeoutPolicy {
    const val DEFAULT_TIMEOUT_MS = 1_800_000L
    const val ANDROID_CORE_TIMEOUT_MS = 4_500_000L

    const val EXPO_MATRIX_TIMEOUT_MS = 4_500_000L

    internal fun isCandidateExpoMatrix(module: OfflineModuleId?, command: String): Boolean =
        module == OfflineModuleId.EXPO_REACT_NATIVE &&
            Regex("^APPFORGE_R540_TERMUX_CANDIDATE=1 APPFORGE_R91_NETWORK=[01] /bin/sh /workspace/runtime/r88-project-matrix\\.sh EXPO_REACT_NATIVE$").matches(command)

    fun forStep(module: OfflineModuleId?, command: String): Long {
        if (isCandidateExpoMatrix(module, command)) return EXPO_MATRIX_TIMEOUT_MS
        if (module != OfflineModuleId.ANDROID_CORE) return DEFAULT_TIMEOUT_MS
        return when {
            "/workspace/runtime/install-toolchain.sh webview-static" in command -> ANDROID_CORE_TIMEOUT_MS
            "/workspace/runtime/prepare-offline-pack.sh android" in command -> ANDROID_CORE_TIMEOUT_MS
            else -> DEFAULT_TIMEOUT_MS
        }
    }

    /** Fixed fixture markers and bounded known logs; never include raw shell output. */
    internal fun expoTimeoutDetail(output: String, workspace: java.io.File): String {
        val markers = setOf("EXPO_NODE_PREFLIGHT","EXPO_LOCK_CACHE","EXPO_PREBUILD",
            "EXPO_NATIVE_DISCOVERY","EXPO_BUILD_TOOLS","EXPO_GRADLE_VERSION","EXPO_GRADLE_APK")
        val rows = output.lineSequence().map { it.trim() }.toList()
        val stage = rows.lastOrNull { it.startsWith("R88_STAGE=") && it.substringAfter("=") in markers }
            ?.substringAfter("=") ?: "UNREPORTED"
        val mode = if(stage != "EXPO_GRADLE_APK") "UNREPORTED" else rows.lastOrNull {
            it in setOf("R129_GRADLE_WARMUP=ONLINE_FIXED_FIXTURE","R340_WARMUP_RETRY=START",
                "R129_EXPO_OFFLINE_RETRY=START")
        }?.let { if(it == "R129_EXPO_OFFLINE_RETRY=START") "OFFLINE_RETRY" else "ONLINE_WARMUP" } ?: "OFFLINE_FIRST"
        val logName = when(mode) {
            "ONLINE_WARMUP" -> "r129-expo-warmup.log"
            "OFFLINE_FIRST", "OFFLINE_RETRY" -> "r109-expo-gradle.log"
            else -> null
        }
        val task = logName?.let { name ->
            runCatching {
                val file = java.io.File(workspace, name)
                RecoveryPathAnchor.check(file)
                require(java.nio.file.Files.isRegularFile(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
                java.nio.file.Files.newByteChannel(file.toPath(), setOf<java.nio.file.OpenOption>(
                    java.nio.file.StandardOpenOption.READ, java.nio.file.LinkOption.NOFOLLOW_LINKS)).use { channel ->
                    channel.position((channel.size()-32768L).coerceAtLeast(0L))
                    val buffer=java.nio.ByteBuffer.allocate(32768)
                    while(buffer.hasRemaining()) { if(channel.read(buffer)<=0)break }
                    String(buffer.array(),0,buffer.position(),Charsets.UTF_8).lineSequence()
                        .mapNotNull { Regex("^> Task (:[A-Za-z0-9_.:-]{1,96})(?: [A-Z-]+)?$").matchEntire(it.trim())?.groupValues?.get(1) }
                        .lastOrNull()
                }
            }.getOrNull()
        } ?: "UNREPORTED"
        return "expoStage=$stage, gradleMode=$mode, lastTask=$task"
    }

    /** Never echo shell output, filesystem paths or remote URLs in timeout errors. */
    private fun stepName(command: String): String = when {
        "install-toolchain.sh webview-static" in command -> "ANDROID_TOOLCHAIN"
        "prepare-offline-pack.sh android" in command -> "ANDROID_OFFLINE_PACK"
        "install-toolchain.sh expo" in command -> "EXPO_TOOLCHAIN"
        "r88-project-matrix.sh EXPO_REACT_NATIVE" in command -> "EXPO_PROJECT_MATRIX"
        "expo-functional-test-r64.sh" in command -> "EXPO_FUNCTIONAL_TEST"
        "module-functional-test.sh" in command -> "FUNCTIONAL_TEST"
        "isolated-physical-acceptance.sh" in command -> "PHYSICAL_ACCEPTANCE"
        else -> "OTHER"
    }

    fun timeoutMessage(
        module: OfflineModuleId?, command: String, phase: ModulePhase?, timeoutMs: Long,
        detail: String? = null
    ): String {
        val moduleName = module?.name ?: "UNKNOWN"
        val phaseName = phase?.name ?: "UNREPORTED"
        val stepName = stepName(command)
        return "APPFORGE_ISOLATED_INSTALL_TIMEOUT: module=$moduleName, " +
            "step=$stepName, lastAptPhase=$phaseName, limitMinutes=${timeoutMs / 60_000L}. " +
            (detail?.let { "$it. " } ?: "") +
            "Korunan kurulum ve doğrulanmış önbellek silinmedi; işlem READY sayılmadı."
    }
}
