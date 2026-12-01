package com.appforge.studio.build

/** Bounded clipboard payload; known credentials are never copied. */
internal object R340FailureReport {
    private const val LIMIT = 180_000
    private val credential = Regex("(?i)password|passwd|passphrase|token|authorization|client[_-]?secret|api[_-]?key|access[_-]?key|private[_-]?key|cookie|credential|signature=")
    private val userInfo = Regex("(https?://)[^/\\s@]+@", RegexOption.IGNORE_CASE)
    private val query = Regex("(https?://[^\\s?]+)\\?[^\\s]+", RegexOption.IGNORE_CASE)

    fun sanitize(value: String): String {
        var privateBlock = false
        return value.lineSequence().joinToString("\n") { raw ->
            val line = raw.filter { it == '\t' || (it >= ' ' && it != '\u007f') }
            when {
                line.contains("-----BEGIN") && line.contains("PRIVATE KEY") -> {
                    privateBlock = true; "[redacted private key]"
                }
                privateBlock -> {
                    if (line.contains("-----END") && line.contains("PRIVATE KEY")) privateBlock = false
                    "[redacted private key]"
                }
                credential.containsMatchIn(line) -> "[redacted sensitive line]"
                else -> query.replace(userInfo.replace(line, "$1[redacted]@"), "$1?[redacted]")
            }
        }
    }

    fun payload(value: String): String {
        val safe = sanitize(value)
        if (safe.length <= LIMIT) return safe
        return safe.take(60_000) + "\nAPPFORGE_R340_CAPTURE=TRUNCATED_HEAD_AND_TAIL\n" + safe.takeLast(119_900)
    }
}
