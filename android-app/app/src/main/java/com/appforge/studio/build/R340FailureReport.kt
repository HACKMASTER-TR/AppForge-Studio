package com.appforge.studio.build

/** Bounded clipboard payload; known credentials are never copied. */
internal object R340FailureReport {
    private const val LIMIT = 180_000
    private val credential = Regex("(?i)password|passwd|passphrase|token|authorization|client[_-]?secret|api[_-]?key|access[_-]?key|private[_-]?key|cookie|credential|signature=")
    private val userInfo = Regex("(https?://)[^/\\s@]+@", RegexOption.IGNORE_CASE)
    private val query = Regex("(https?://[^\\s?]+)\\?[^\\s]+", RegexOption.IGNORE_CASE)

    private fun safeLines(lines: Sequence<String>): Sequence<String> = sequence {
        var privateBlock = false
        for (raw in lines) {
            val line = raw.filter { it == '\t' || (it >= ' ' && it != '\u007f') }
            yield(when {
                line.contains("-----BEGIN") && line.contains("PRIVATE KEY") -> {
                    privateBlock = true; "[redacted private key]"
                }
                privateBlock -> {
                    if (line.contains("-----END") && line.contains("PRIVATE KEY")) privateBlock = false
                    "[redacted private key]"
                }
                credential.containsMatchIn(line) -> "[redacted sensitive line]"
                else -> query.replace(userInfo.replace(line, "$1[redacted]@"), "$1?[redacted]")
            })
        }
    }

    fun sanitize(value: String): String = safeLines(value.lineSequence()).joinToString("\n")

    private fun bounded(lines: Sequence<String>): String {
        val head = StringBuilder()
        val tail = StringBuilder()
        var seen = 0L
        for (line in safeLines(lines)) {
            val chunk = if(seen == 0L) line else "\n" + line
            seen += chunk.length
            if(head.length < LIMIT) head.append(chunk.take(LIMIT-head.length))
            if(chunk.length >= 119_900) { tail.setLength(0); tail.append(chunk.takeLast(119_900)) }
            else {
                val excess = (tail.length + chunk.length - 119_900).coerceAtLeast(0)
                if(excess > 0) tail.delete(0,excess)
                tail.append(chunk)
            }
        }
        if(seen <= LIMIT) return head.toString()
        return head.substring(0,60_000) + "\nAPPFORGE_R340_CAPTURE=TRUNCATED_HEAD_AND_TAIL\n" + tail
    }
    fun payload(value: String): String = bounded(value.lineSequence())
    fun fromFile(file: java.io.File): String = file.bufferedReader().useLines { bounded(it) }
}
