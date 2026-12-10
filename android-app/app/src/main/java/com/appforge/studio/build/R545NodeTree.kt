package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import org.json.JSONObject

/** Reuse only a pre-build, npm-ci-verified registry tree. The common cache
 * format rejects links: keep the narrow npm .bin links as inert metadata and
 * recreate only relative, contained, regular-file destinations. */
internal object R545NodeTree {
    private val nf=LinkOption.NOFOLLOW_LINKS
    fun eligible(source:File):Boolean=runCatching{
        val lock=RecoveryPathAnchor.checkedAndroidPath(File(source,"package-lock.json"))
        require(lock.isFile && lock.length() in 1..4L*1024*1024 && !File(source,".npmrc").exists())
        val packages=JSONObject(lock.readText()).getJSONObject("packages")
        require(packages.length() in 2..10000)
        for(key in packages.keys().asSequence()){
            if(key.isEmpty())continue
            require(key.startsWith("node_modules/") && key.split('/').all{it.isNotEmpty()&&it!="."&&it!=".." } && !key.contains('\\'))
            val obj=packages.getJSONObject(key)
            require(!obj.optBoolean("link") && obj.getString("resolved").startsWith("https://registry.npmjs.org/") &&
                obj.getString("integrity").matches(Regex("sha512-[A-Za-z0-9+/]{86}==")))
        }
        true
    }.getOrDefault(false)
    private fun linkTarget(root:File,link:File,raw:String):File{
        require(link.parentFile.name==".bin" && raw.length in 1..512 && !raw.startsWith("/") && !raw.contains('\\'))
        val path=link.parentFile.toPath().resolve(raw).normalize()
        require(path.startsWith(root.toPath()) && Files.isRegularFile(path,nf))
        RecoveryPathAnchor.check(path.toFile())
        return path.toFile()
    }
    fun snapshot(tree:File,mirror:File,check:()->Unit={}){
        val root=RecoveryPathAnchor.checkedAndroidPath(tree)
        require(root.isDirectory && mirror.mkdir())
        val data=File(mirror,"tree").apply{require(mkdir())}
        val links=JSONObject();var total=0L;var count=0
        Files.walk(root.toPath()).use{stream->stream.iterator().forEachRemaining{p->
            check();require(++count<20000)
            if(p==root.toPath())return@forEachRemaining
            val relative=root.toPath().relativize(p).toString()
            val dest=RecoveryPathAnchor.checkedAndroidPath(File(data,relative))
            if(Files.isSymbolicLink(p)){
                val raw=Files.readSymbolicLink(p).toString()
                linkTarget(root,p.toFile(),raw);links.put(relative,raw)
            }else if(Files.isDirectory(p,nf)){
                require(dest.mkdir())
                val mode=Files.getPosixFilePermissions(p,nf)
                require(java.nio.file.attribute.PosixFilePermission.OWNER_WRITE in mode && java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE in mode)
                Files.setPosixFilePermissions(dest.toPath(),mode)
            }
            else{
                require(Files.isRegularFile(p,nf))
                total=Math.addExact(total,Files.size(p));require(total<=R544ScopedDirectoryCache.MAX_BYTES)
                Files.copy(p,dest.toPath(),StandardCopyOption.COPY_ATTRIBUTES)
            }
        }}
        require(links.length()<=2048)
        File(mirror,"links.json").writeText(links.toString())
    }
    fun materialize(mirror:File,destination:File,check:()->Unit={}){
        val root=RecoveryPathAnchor.checkedAndroidPath(File(mirror,"tree"))
        val record=RecoveryPathAnchor.checkedAndroidPath(File(mirror,"links.json"))
        require(record.isFile && record.length() in 2..(2L*1024*1024))
        val links=JSONObject(record.readText())
        require(links.length()<=2048 && !destination.exists())
        for(name in links.keys().asSequence()){
            check()
            require(name.split('/').all{it.isNotEmpty()&&it!="."&&it!=".."}&&!name.contains('\\'))
            val link=RecoveryPathAnchor.checkedAndroidPath(File(root,name))
            require(link.toPath().startsWith(root.toPath())&&!Files.exists(link.toPath(),nf))
            val raw=links.getString(name);linkTarget(root,link,raw)
            Files.createSymbolicLink(link.toPath(),java.nio.file.Paths.get(raw))
        }
        check();Files.move(root.toPath(),destination.toPath(),StandardCopyOption.ATOMIC_MOVE)
    }
}
