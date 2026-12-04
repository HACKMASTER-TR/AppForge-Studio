package com.appforge.studio.build

/** Capture actual failure before UI truncation; never include environment dumps. */
internal object R511RustFailure {
    fun summarize(output:String):String {
        val lines=output.lineSequence().map { it.trim() }.filter { it.isNotEmpty() &&
            !it.contains("PATH=") && !it.contains("LC_ALL=") }.toList()
        val exception=lines.lastOrNull { it.startsWith("ValueError:") ||
            it.startsWith("FileNotFoundError:") || it.startsWith("PermissionError:") ||
            it.startsWith("subprocess.CalledProcessError:") }
        val actual=lines.filter { line ->
            val lower=line.lowercase()
            lower.contains("ld.lld: error:") || lower.contains("clang: error:") ||
                lower.startsWith("error:") || lower.contains("undefined reference") ||
                lower.contains("cannot find") || lower.contains("no such file or directory") ||
                lower.contains("permission denied")
        }
        val cause=exception ?: actual.firstOrNull() ?: "Gerçek derleyici hatası yakalanamadı."
        val details=(listOfNotNull(exception)+actual).distinct().take(8).map { it.take(1800) }
        return (listOf("R511_ROOT_CAUSE: "+cause.take(1800)) + details +
            listOf("R511_HOST_STD="+(if(lines.any{it=="R509_HOST_STD_PROBE=PASS"})"PASS" else "NOT_CONFIRMED"),
                "R511_HOST_LINK="+(if(lines.any{it=="R510_HOST_EXEC_AND_PROC_MACRO=PASS"})"PASS" else "NOT_CONFIRMED")))
            .joinToString("\n")
    }
}
