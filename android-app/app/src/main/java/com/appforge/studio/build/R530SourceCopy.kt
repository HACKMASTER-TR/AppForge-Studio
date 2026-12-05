package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

/** For a fresh private workspace only. Inspect before copying; unsupported
 * source layouts use the existing uncached route. Hash the bytes as written. */
internal object R530SourceCopy {
    private val nofollow = LinkOption.NOFOLLOW_LINKS
    private data class Item(val relative:String,val directory:Boolean,val size:Long)
    private fun plan(source:File,canceled:()->Unit):List<Item> {
        RecoveryPathAnchor.check(source)
        require(source.isDirectory)
        val items=mutableListOf<Item>()
        var bytes=0L
        Files.walk(source.toPath()).use { paths ->
            paths.iterator().forEachRemaining { path ->
                canceled()
                require(items.size<20000 && !Files.isSymbolicLink(path))
                val attrs=Files.readAttributes(path,BasicFileAttributes::class.java,nofollow)
                val relative=source.toPath().relativize(path).toString()
                require(relative.none{it=='\n'||it=='\r'||it=='\t'||it=='\u0000'})
                require(attrs.isDirectory || attrs.isRegularFile)
                if(attrs.isRegularFile)bytes=Math.addExact(bytes,attrs.size())
                require(bytes<=512L*1024*1024)
                items.add(Item(relative,attrs.isDirectory,if(attrs.isDirectory)0L else attrs.size()))
            }
        }
        return items.sortedBy{it.relative}
    }

    /** Null means unsupported before destination creation; copy errors propagate. */
    fun copyAndSeal(source:File,target:File,canceled:()->Unit={}):String? {
        val safeSource=runCatching{RecoveryPathAnchor.checkedAndroidPath(source)}.getOrNull()?:return null
        val safeTarget=RecoveryPathAnchor.checkedAndroidPath(target)
        require(!Files.exists(safeTarget.toPath(),nofollow))
        require(!safeTarget.toPath().startsWith(safeSource.toPath()) && !safeSource.toPath().startsWith(safeTarget.toPath()))
        val items=runCatching{plan(safeSource,canceled)}.getOrNull()
        canceled()
        if(items==null)return null
        val buffer=ByteArray(128*1024)
        val digest=MessageDigest.getInstance("SHA-256")
        val entries=ArrayList<String>(items.size)
        for(item in items) {
            canceled()
            val src=if(item.relative.isEmpty())safeSource else File(safeSource,item.relative)
            val dst=if(item.relative.isEmpty())safeTarget else File(safeTarget,item.relative)
            RecoveryPathAnchor.check(src);RecoveryPathAnchor.check(dst)
            val attrs=Files.readAttributes(src.toPath(),BasicFileAttributes::class.java,nofollow)
            require(attrs.isDirectory==item.directory && (item.directory || attrs.isRegularFile && attrs.size()==item.size))
            var hash=""
            if(item.directory) Files.createDirectory(dst.toPath())
            else {
                digest.reset()
                var total=0L
                Files.newInputStream(src.toPath(),nofollow).use { input ->
                    Files.newOutputStream(dst.toPath(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE).use { output ->
                        while(true) {
                            canceled()
                            val n=input.read(buffer)
                            if(n<0)break
                            if(n>0) {
                                total=Math.addExact(total,n.toLong())
                                require(total<=item.size)
                                output.write(buffer,0,n);digest.update(buffer,0,n)
                            }
                        }
                    }
                }
                require(total==item.size && dst.length()==item.size)
                hash=R525Digest.hex(digest.digest())
            }
            val mode=Files.getPosixFilePermissions(dst.toPath(),nofollow).map{it.name}.sorted().joinToString(",")
            entries.add(if(item.directory)"D\t${item.relative}\t$mode" else "F\t${item.relative}\t$mode\t$hash")
        }
        // A change to the source tree shape during the copy cannot seed the cache.
        require(plan(safeSource,canceled)==items){"R530_SOURCE_LAYOUT_CHANGED"}
        return R525Digest.linesSha(entries.sorted().asSequence())
    }
}
