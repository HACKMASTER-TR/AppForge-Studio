package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Paths

/** Narrow Ubuntu payload policy. No dynamic runtime, executables, package
 * databases, config, links or writable shared mounts. Compact roots are never
 * executed; every admitted payload is restored into a private diagnostic copy. */
internal object R549UbuntuContent {
    private val part=Regex("[A-Za-z0-9_.+@=-]{1,180}")
    internal fun eligible(path:String,e:RuntimeGenerationStore.Entry):Boolean{
        if(e.kind!="file" || e.executable || e.size<128L*1024 ||
            path.split('/').any{!part.matches(it) || it=="." || it==".." || it.startsWith(".")})return false
        return path.matches(Regex("usr/lib/aarch64-linux-gnu/([A-Za-z0-9_+.-]+/)*lib[A-Za-z0-9_+.-]+[.]a")) ||
            path.matches(Regex("usr/share/locale/[A-Za-z0-9_+@.-]+/LC_MESSAGES/[A-Za-z0-9_+.-]+[.]mo")) ||
            path.matches(Regex("usr/share/(doc|man)/[A-Za-z0-9_+./@=-]+[.]gz"))
    }
    /** No inode alias is allowed; fail closed on unsupported link-count APIs. */
    internal fun independent(file:File):Boolean{
        RecoveryPathAnchor.check(file)
        val path=file.toPath()
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))return false
        val count=runCatching{(Files.getAttribute(path,"unix:nlink",LinkOption.NOFOLLOW_LINKS) as Number).toLong()}
            .getOrNull() ?: runCatching{android.system.Os.lstat(file.absolutePath).st_nlink.toLong()}.getOrNull()
        return count==1L
    }
    /** Guest absolute symlinks must not be interpreted as host absolute paths.
     * Keep both lexical and resolved contained targets; unresolved paths
     * conservatively protect their lexical prefix. */
    internal fun aliasTargets(root:File,inventory:Map<String,RuntimeGenerationStore.Entry>,
        check:()->Unit={}):Set<String>{
        val base=root.toPath()
        val result=hashSetOf<String>()
        for((relative,e) in inventory){
            check()
            if(e.kind!="link")continue
            val target=Paths.get(e.digest)
            val lexical=(if(target.isAbsolute)base.resolve(target.toString().trimStart('/'))
                else base.resolve(relative).parent.resolve(target)).normalize()
            if(!lexical.startsWith(base))continue
            val rel=base.relativize(lexical).toString().replace(File.separatorChar,'/')
            if(rel.isNotEmpty())result.add(rel)
            val real=runCatching{lexical.toFile().canonicalFile.toPath()}.getOrNull()
            if(real!=null && real.startsWith(base)){
                val canonical=base.relativize(real).toString().replace(File.separatorChar,'/')
                if(canonical.isNotEmpty())result.add(canonical)
            }
        }
        return result
    }
    internal fun coveredByAlias(path:String,targets:Set<String>):Boolean{
        var prefix=path
        while(prefix.isNotEmpty()){
            if(prefix in targets)return true
            prefix=prefix.substringBeforeLast('/',"")
        }
        return false
    }
}
