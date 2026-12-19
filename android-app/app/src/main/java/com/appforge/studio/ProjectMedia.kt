package com.appforge.studio

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** Static hints only. Never launch project code, fetch URLs or delete files. */
internal object ProjectMedia {
    private val refs=Regex("""(?i)(?:\b(?:src|href|poster)\s*=\s*["']|url\(\s*["']?)([^"'()\s?#]{1,512})""")
    private fun group(path:String)=when(path.substringAfterLast('.',"").lowercase()){
        "png","jpeg","jpg","webp","svg","avif","ico" -> "Görsel"
        "gif","apng","webm","mp4" -> "Hareketli"
        "ogg","mp3","wav","aac","flac" -> "Ses"
        "ttf","otf","woff","woff2" -> "Yazı tipi"
        "tmx","tmj" -> "Harita"
        else -> null
    }
    fun inspect(files:File, folder:String, checkpoint:()->Unit):String {
        val parent=File(files.canonicalFile,"projects")
        val root=File(folder)
        require(parent.canonicalFile==parent && root.isAbsolute && root.canonicalFile==root &&
            root.parentFile==parent && root.isDirectory)
        val media=sortedMapOf<String,Long>()
        val linked=sortedSetOf<String>()
        var budget=4*1024*1024
        var skipped=0
        var entries=0
        Files.walk(root.toPath(),22).use { paths ->
            val iterator=paths.iterator()
            while(iterator.hasNext()){
                checkpoint()
                require(++entries<=6000)
                val path=iterator.next()
                val rel=root.toPath().relativize(path)
                require(rel.nameCount<=21 && !Files.isSymbolicLink(path))
                if(!Files.isRegularFile(path,NOFOLLOW_LINKS))continue
                val key=rel.toString()
                require(key.length<=512 && key.none{it.isISOControl()})
                if(group(key)!=null){media[key]=Files.size(path);continue}
                if(key.substringAfterLast('.').lowercase() !in listOf("htm","html","css"))continue
                val len=Files.size(path)
                if(len>minOf(budget,524288)){skipped++;continue}
                val buf=ByteArray(len.toInt())
                Files.newInputStream(path,NOFOLLOW_LINKS).use{java.io.DataInputStream(it).readFully(buf)}
                budget-=buf.size
                refs.findAll(String(buf,Charsets.UTF_8)).forEach { m->
                    val value=m.groupValues[1]
                    if(':' !in value && !value.startsWith("//") && group(value)!=null){
                        val target=if(value.startsWith('/'))root.toPath().resolve(value.drop(1)) else path.parent.resolve(value)
                        val norm=target.normalize()
                        if(norm.startsWith(root.toPath())){
                            require(linked.size<10000)
                            linked.add(root.toPath().relativize(norm).toString())
                        }
                    }
                }
            }
        }
        fun sample(items:Collection<String>)=items.take(8).joinToString("\n"){it.take(100)}
        return buildString {
            appendLine("Varlıklar • ${media.size} dosya • ${media.values.sum()} bayt")
            media.keys.groupingBy{group(it)}.eachCount().forEach{(k,v)->appendLine("$k • $v")}
            val missing=linked-media.keys
            val unused=media.keys-linked
            appendLine("Olası eksik • ${missing.size}")
            if(missing.isNotEmpty())appendLine(sample(missing))
            appendLine("Statik bağlantı bulunamadı • ${unused.size}")
            if(unused.isNotEmpty())appendLine(sample(unused))
            append("Yalnızca HTML ve CSS • Atlanan belge $skipped • Her listede en fazla 8 örnek. Dinamik kullanımlar görünmeyebilir.")
        }
    }
}
