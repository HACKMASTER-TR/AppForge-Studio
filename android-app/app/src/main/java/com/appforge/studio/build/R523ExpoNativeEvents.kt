package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Read only bounded, structured native compiler evidence from the disposable workspace.
 * This log is diagnostic, never authority to publish an artifact. */
internal object R523ExpoNativeEvents {
    private const val MAX_BYTES = 65536
    private val event = Regex("""R523_CXX_(?:BEGIN|END|TIMEOUT) FILE=[A-Za-z0-9_.-]{1,128} MODE=(?:NORMAL|IDENTICAL|SEPARATE_CC1) PID=[0-9]{1,12}(?: EXIT=[0-9]{1,3}| LIMIT_SEC=90)?""")
    private val retry = Regex("""R520_CLANG_RETRY_(?:START|PASS|FAILED) FILE=[A-Za-z0-9_.-]{1,128}(?: (?:MODE=(?:IDENTICAL|SEPARATE_CC1)|REASON=139|EXIT=[0-9]{1,3})){1,3}""")
    private val nativeCache = Regex("R528_NATIVE_OBJECT=(HIT|MISS|STORED|PRESERVED|BYPASS|BYPASS_PREPROCESS|BYPASS_EXTERNAL_INPUT|BYPASS_CHANGED_INPUT)")
    internal fun parse(text: String): List<String> = text.lineSequence()
        .filter { event.matches(it) || retry.matches(it) || nativeCache.matches(it) }
        .toList().takeLast(256).map { R340FailureReport.sanitize(it) }

    fun read(file: File): List<String> = runCatching {
        RecoveryPathAnchor.check(file)
        val path = file.toPath()
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return emptyList()
        Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS).use { input ->
            val bytes = ByteArray(MAX_BYTES + 1)
            var total = 0
            while (total < bytes.size) {
                val n = input.read(bytes,total,bytes.size-total)
                if (n < 0) break
                total += n
            }
            if (total > MAX_BYTES) emptyList() else parse(String(bytes,0,total,Charsets.UTF_8))
        }
    }.getOrDefault(emptyList())
}
