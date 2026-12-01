package com.appforge.studio.build

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Only the app-authored fixture may use this partial artifact cache.
 * It is not a validated seed and never enters ordinary user builds. */
internal object R340PartialGradleSeed {
    private const val LIMIT = 1536L * 1024 * 1024
    private const val MAX_FILES = 30000
    private val nofollow = LinkOption.NOFOLLOW_LINKS
    private fun store(app: Context) = File(RecoveryPathAnchor.androidPlatformPath(app.noBackupFilesDir), "r340-expo-partial-artifacts-v1")
    private fun cache(clone: File) = File(clone, "root/.gradle-appforge/caches/modules-2/files-2.1")
    internal fun allowed(relative: String): Boolean {
        val p = relative.split('/')
        return p.size == 5 && p.all { it.isNotEmpty() && it != "." && it != ".." && !it.contains('\\') } &&
            p[3].matches(Regex("[a-f0-9]{40}")) && !p.last().endsWith(".lock")
    }
    private fun hash(file: File, canceled: () -> Unit): String {
        val md = MessageDigest.getInstance("SHA-1")
        file.inputStream().use { input ->
            val b = ByteArray(128 * 1024)
            while (true) { canceled(); val n = input.read(b); if (n < 0) break; md.update(b, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    private fun files(root: File): List<File> {
        RecoveryPathAnchor.check(root)
        if (!Files.exists(root.toPath(), nofollow)) return emptyList()
        require(Files.isDirectory(root.toPath(), nofollow))
        val result = ArrayList<File>()
        Files.walk(root.toPath()).use { paths ->
            paths.iterator().forEachRemaining { p ->
                require(!Files.isSymbolicLink(p))
                if (Files.isRegularFile(p, nofollow)) {
                    require(result.size < MAX_FILES)
                    result.add(p.toFile())
                } else require(Files.isDirectory(p, nofollow))
            }
        }
        return result
    }
    private fun copy(source: File, destination: File, expected: String, canceled: () -> Unit): Boolean {
        RecoveryPathAnchor.check(source); RecoveryPathAnchor.check(destination)
        if (Files.exists(destination.toPath(), nofollow)) return false
        if (source.length() !in 1..LIMIT || hash(source, canceled) != expected) return false
        val parent = destination.parentFile!!
        require(parent.isDirectory || parent.mkdirs())
        RecoveryPathAnchor.check(parent)
        require(parent.usableSpace > source.length() + 64L * 1024 * 1024)
        val temp = Files.createTempFile(parent.toPath(), ".r340-", ".part").toFile()
        try {
            source.inputStream().use { input ->
                FileOutputStream(temp).use { out ->
                    val b = ByteArray(128 * 1024)
                    while (true) { canceled(); val n = input.read(b); if (n < 0) break; out.write(b, 0, n) }
                    out.fd.sync()
                }
            }
            require(hash(temp, canceled) == expected)
            canceled()
            Files.move(temp.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(parent, true)
            return true
        } finally { temp.delete() }
    }
    fun baseline(clone: File): Set<String> {
        val root = cache(clone)
        return files(root).map { it.relativeTo(root).invariantSeparatorsPath }.filter(::allowed).toSet()
    }
    fun prepare(app: Context, clone: File, canceled: () -> Unit): String {
        val root = store(app); val dest = cache(clone)
        var count = 0; var bytes = 0L
        for (f in files(root)) {
            canceled()
            val rel = f.relativeTo(root).invariantSeparatorsPath
            if (!allowed(rel)) continue
            require(f.length() <= LIMIT - bytes)
            bytes += f.length()
            if (copy(f, File(dest, rel), rel.split('/')[3], canceled)) count++
        }
        return "R340_PARTIAL_REUSE=PASS FILES=$count"
    }
    fun persist(app: Context, clone: File, baseline: Set<String>, canceled: () -> Unit): String {
        val root = store(app); val source = cache(clone)
        val existing = files(root)
        var total = existing.sumOf { it.length() }
        var count = existing.size
        var added = 0; var bytes = 0L
        for (f in files(source)) {
            canceled()
            val rel = f.relativeTo(source).invariantSeparatorsPath
            if (!allowed(rel) || rel in baseline || f.length() > LIMIT - total || count >= MAX_FILES) continue
            if (copy(f, File(root, rel), rel.split('/')[3], canceled)) {
                count++; added++; total += f.length(); bytes += f.length()
            }
        }
        return "R340_PARTIAL_RETAIN=PASS FILES=$added ADDED_BYTES=$bytes TOTAL_BYTES=$total"
    }
    fun clear(app: Context) {
        val root = store(app)
        RecoveryPathAnchor.check(root)
        files(root)
        if (root.isDirectory) require(root.deleteRecursively())
    }
}
