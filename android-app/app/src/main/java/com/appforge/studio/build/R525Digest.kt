package com.appforge.studio.build

import java.io.File
import java.security.MessageDigest

/** Exact lowercase SHA-256 encoding; no Formatter allocation per byte. */
internal object R525Digest {
    private const val HEX = "0123456789abcdef"
    fun hex(bytes: ByteArray): String {
        val result = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val b = bytes[i].toInt() and 255
            result[2 * i] = HEX[b ushr 4]
            result[2 * i + 1] = HEX[b and 15]
        }
        return String(result)
    }

    /** Owned by one synchronous inventory walk; never shared with guest code. */
    class FileHasher {
        private val buffer = ByteArray(65536)
        private val digest = MessageDigest.getInstance("SHA-256")
        fun sha(file: File, canceled: () -> Unit = {}): String {
            digest.reset()
            file.inputStream().use { input ->
                while (true) {
                    canceled()
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (n > 0) digest.update(buffer, 0, n)
                }
            }
            return hex(digest.digest())
        }
    }

    /** Same UTF-8 newline-separated encoding as joinToString("\\n"), without one giant string. */
    fun linesSha(lines: Sequence<String>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        var first = true
        for (line in lines) {
            if (!first) digest.update(10.toByte())
            first = false
            digest.update(line.toByteArray(Charsets.UTF_8))
        }
        return hex(digest.digest())
    }
}
