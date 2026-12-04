package com.appforge.studio.build

/** One explicit user build action, never permission from import/re-entry.
 * This does not waive the preparation engine's offline or integrity gates. */
internal object R492BuildEntry {
    fun requireExplicitRustRequest(explicit: Boolean) {
        require(explicit) { "Rust kaynak derlemesi için Uygulamayı Derle düğmesini kullanın." }
    }

    fun failureReason(status: String): String? {
        val structured = status.lineSequence().firstOrNull { it.startsWith("R511_ROOT_CAUSE: ") }
            ?.removePrefix("R511_ROOT_CAUSE: ")?.trim()
        if (!structured.isNullOrBlank()) return structured.take(420)
        val specific = status.lineSequence().lastOrNull {
            val line = it.trimStart()
            line.startsWith("ValueError:") || line.startsWith("OFFLINE_RUST_TARGET_MISSING:")
        }?.trim()
        val reason = specific ?: Regex("""\[RUST_[A-Z_]+\s*/[^\]\r\n]+\]:\s*([^\r\n]+)""")
            .find(status)?.groupValues?.get(1)?.trim()
        return reason?.takeIf { it.isNotBlank() }?.take(300)
    }
}
