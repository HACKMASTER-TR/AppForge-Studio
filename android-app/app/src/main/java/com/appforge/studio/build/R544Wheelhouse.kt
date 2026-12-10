package com.appforge.studio.build
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/** Opt-in local wheelhouse: exact pinned hash requirements, flat wheel files.
 * No network fallback or arbitrary requirement options on this route. */
internal object R544Wheelhouse {
    private val requirement=Regex("[A-Za-z0-9][A-Za-z0-9_.-]*==[0-9]+(?:\\.[0-9]+)*(?:\\.post[0-9]+)?(?: --hash=sha256:[a-f0-9]{64})+")
    private val filename=Regex("[A-Za-z0-9][A-Za-z0-9_.+-]{1,240}\\.whl")
    fun stage(source:File,requirements:File,destination:File,check:()->Unit={}):Boolean {
        val dir=RecoveryPathAnchor.checkedAndroidPath(File(source,"appforge-wheelhouse"))
        if(!dir.exists())return false
        require(dir.isDirectory && requirements.isFile && requirements.length() in 1..65536)
        val lines=requirements.readLines().map{it.trim()}.filter{it.isNotEmpty()&&!it.startsWith("#")}
        require(lines.isNotEmpty()&&lines.size<=256&&lines.all{requirement.matches(it)}){"R544_WHEEL_PIN_REQUIRED"}
        val allowed=lines.flatMap{line->Regex("--hash=sha256:([a-f0-9]{64})").findAll(line).map{it.groupValues[1]}.toList()}.toSet()
        val files=requireNotNull(dir.listFiles());require(files.size in 1..256)
        var bytes=0L;val seen=hashSetOf<String>();val dst=RecoveryPathAnchor.checkedAndroidPath(destination)
        require(!dst.exists()&&dst.mkdir())
        try{
            for(file in files.sortedBy{it.name}){
                check();require(filename.matches(file.name)&&Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS))
                bytes=Math.addExact(bytes,file.length());require(bytes<=R544ScopedDirectoryCache.MAX_BYTES)
                val digest=R525Digest.FileHasher().sha(file,check)
                require(digest in allowed && seen.add(digest)){"R544_WHEEL_HASH_MISMATCH"}
                val copy=File(dst,file.name)
                Files.copy(file.toPath(),copy.toPath(),StandardCopyOption.COPY_ATTRIBUTES)
                require(R525Digest.FileHasher().sha(copy,check)==digest)
            }
            check();return true
        }catch(e:Throwable){dst.deleteRecursively();throw e}
    }
}
