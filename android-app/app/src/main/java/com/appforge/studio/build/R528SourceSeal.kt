package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

/** Exact pre-execution copy scope. No exclusions, no symlinks, no mtime shortcuts.
 * An unsupported source disables optional caching, not ordinary compilation. */
internal object R528SourceSeal {
    fun digest(root: File, canceled: () -> Unit = {}): String {
        RecoveryPathAnchor.check(root)
        require(root.isDirectory)
        val entries=mutableListOf<String>()
        val hasher=R525Digest.FileHasher()
        var bytes=0L
        Files.walk(root.toPath()).use { paths ->
            paths.iterator().forEachRemaining { path ->
                canceled()
                require(entries.size<20000)
                require(!Files.isSymbolicLink(path))
                val attrs=Files.readAttributes(path,BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS)
                val relative=root.toPath().relativize(path).toString()
                require(relative.none{it=='\n'||it=='\r'||it=='\t'||it=='\u0000'})
                val mode=Files.getPosixFilePermissions(path,LinkOption.NOFOLLOW_LINKS).map{it.name}.sorted().joinToString(",")
                if(attrs.isDirectory) entries.add("D\t$relative\t$mode")
                else {
                    require(attrs.isRegularFile)
                    bytes=Math.addExact(bytes,attrs.size())
                    require(bytes<=512L*1024*1024)
                    entries.add("F\t$relative\t$mode\t"+hasher.sha(path.toFile(),canceled))
                    require(Files.size(path)==attrs.size())
                }
            }
        }
        return R525Digest.linesSha(entries.sorted().asSequence())
    }
}
