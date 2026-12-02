package com.appforge.studio.build

import java.io.File

/** Resolve only explicit, unambiguous applicationId literals. Never guess from namespace. */
internal object R400NativeIdentity {
    private val literal = Regex("""(?m)^([ \t]*applicationId[ \t]*(?:=[ \t]*|[ \t]+))(["'])([A-Za-z_]\w*(?:\.[A-Za-z_]\w*)+)\2[ \t]*;?[ \t]*(?://[^\r\n]*)?$""")
    private val declarations = Regex("""\bapplicationId\b""")
    private val suffix = Regex("""\bapplicationIdSuffix\b""")
    private val valid = Regex("""[A-Za-z_]\w*(?:\.[A-Za-z_]\w*)+""")

    private fun script(root: File): File? =
        listOf(File(root, "app/build.gradle.kts"), File(root, "app/build.gradle"))
            .filter { it.isFile && it.length() in 1..1_048_576L }.singleOrNull()

    private fun match(text: String): MatchResult? {
        // Complex DSL, flavors, suffixes and ambiguous declarations are left to Gradle.
        if (text.contains("/*") || suffix.containsMatchIn(text) ||
            declarations.findAll(text).count() != 1) return null
        return literal.findAll(text).singleOrNull()
    }

    fun detect(root: File): String? = script(root)?.readText()?.let { match(it)?.groupValues?.get(3) }

    /** Only edit the disposable build copy, and only the verified literal. */
    fun applyRequested(root: File, requested: String): Boolean {
        require(valid.matches(requested)) { "Geçersiz Android paket adı" }
        val file = script(root) ?: return false
        val text = file.readText()
        val found = match(text) ?: return false
        val id = found.groups[3] ?: return false
        if (id.value == requested) return false
        file.writeText(text.replaceRange(id.range, requested))
        return true
    }
}
