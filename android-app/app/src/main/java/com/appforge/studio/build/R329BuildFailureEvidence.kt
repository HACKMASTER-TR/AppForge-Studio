package com.appforge.studio.build

/** Prefer causal diagnostics, not wrapper status lines or post-failure probes. */
internal object R329BuildFailureEvidence {
    fun extract(lines: List<String>): List<String> {
        val values = lines.map { it.trim() }.filter { it.isNotEmpty() }
        val identity = values.filter {
            it.contains("APPFORGE_EXPO_PACKAGE_IDENTITY_MISMATCH", ignoreCase = true) ||
                it.contains("APK package identity mismatch", ignoreCase = true)
        }.distinct()
        if (identity.isNotEmpty()) return identity.take(8)
        val offlineMissing = values.filter {
            val v = it.lowercase()
            v.contains("no cached version") || v.contains("no cached resource") ||
                v.contains("not available for offline mode")
        }.distinct()
        if (offlineMissing.isNotEmpty()) return offlineMissing.take(8)
        val nativeTimeout = values.filter { it.startsWith("R523_CXX_TIMEOUT ") }.distinct()
        if (nativeTimeout.isNotEmpty()) return nativeTimeout.take(3)
        val retryFailed = values.filter {
            it.startsWith("R520_CLANG_RETRY_FAILED ") || it.startsWith("R519_CLANG_RETRY_FAILED ")
        }.distinct()
        if (retryFailed.isNotEmpty()) return retryFailed.take(3)
        val clangCrash = values.filter {
            it.contains("clang frontend command failed with exit code 139", ignoreCase = true)
        }.distinct()
        if (clangCrash.isNotEmpty() && values.none {
                it.startsWith("R519_CLANG_RETRY_PASS ") || it.startsWith("R520_CLANG_RETRY_PASS ")
            }) return clangCrash.take(3)
        val concrete = values.filter {
            val v = it.lowercase()
            v.startsWith("e:") || v.startsWith("error:") ||
                v.startsWith("npm error code") || v.contains("no cached version") ||
                v.contains("not available for offline mode") || v.contains("no cached resource") ||
                v.contains("could not resolve") || v.contains("could not find") ||
                v.contains("was not found in any of the following sources") ||
                v.contains("failed to find build tools") || v.contains("cmake error") ||
                v.startsWith("ninja: error") || v.contains("exec format error")
        }.distinct()
        val sectionStart = values.indexOfFirst { it == "* What went wrong:" }
        val section = if (sectionStart < 0) emptyList() else values.drop(sectionStart+1)
            .takeWhile { !it.startsWith("* Try:") && !it.startsWith("* Exception is:") && !it.startsWith("* Get more help") && !it.startsWith("BUILD FAILED") }
            .filterNot { it.startsWith("at ") }.take(8)
        val causes = values.filter { it.startsWith("Caused by:") }.distinct().take(3)
        return (concrete.take(5) + section + causes).distinct().take(8)
    }
}
