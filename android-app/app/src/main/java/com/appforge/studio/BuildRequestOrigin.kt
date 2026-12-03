package com.appforge.studio

/** Per-request authority; never persisted and never granted by navigation. */
internal enum class BuildRequestOrigin(val allowsSourceExecution: Boolean) {
    USER_BUILD(true),
    AUTOMATIC_CONVERSION(false)
}

/** Keep the actual preflight failure visible without displaying the full log. */
internal object RustBuildErrorSummary {
    fun reason(status: String): String? {
        val line = status.lineSequence().firstOrNull {
            it.contains("Rust hazırlığı engellendi [RUST_")
        } ?: return null
        return line.substringAfter("]: ", "").trim().take(300).takeIf { it.isNotEmpty() }
    }
}
