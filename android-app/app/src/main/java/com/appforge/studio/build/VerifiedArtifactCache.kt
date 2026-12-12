package com.appforge.studio.build

import java.io.File
import java.nio.file.Files

/** Trust stays with the caller's pinned manifest. No network, deletion or READY transitions. */
internal object VerifiedArtifactCache {
    @Volatile private var roots:List<File> = emptyList()
    fun configure(privateRoot:File,runtimeParent:File?) {
        val safe=RecoveryPathAnchor.androidPlatformPath(privateRoot);RecoveryPathAnchor.check(safe)
        roots=listOf(File(safe,"v9-signed-r2-canary"),File(safe,R70SharedArchives.DIRECTORY),File(safe,R72BrokerArchives.DIRECTORY),File(safe,R87PersistentContent.DIRECTORY+"/zip-sources-v1"))+
            listOfNotNull(runtimeParent?.let{File(it,".module-archive-cache-v5")})
    }
    fun reuse(target:File,sha256:String,expectedBytes:Long?,maxBytes:Long):Boolean {
        if(matches(target,sha256,expectedBytes,maxBytes))return true
        if(target.exists())return false // Never replace damaged/unowned content implicitly.
        return reuseFrom(roots,target,sha256,expectedBytes,maxBytes)
    }
    /** Caller holds the same per-artifact destination lease as download.
     * Root list remains the existing configured private cache namespaces. */
    internal fun reuseFrom(sources:List<File>,target:File,sha256:String,expectedBytes:Long?,maxBytes:Long):Boolean {
        if(matches(target,sha256,expectedBytes,maxBytes))return true
        if(Files.exists(target.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))return false
        val source=sources.asSequence().flatMap{sequenceOf(File(it,sha256),File(it,"$sha256.archive"))}
            .filter{it.absoluteFile!=target.absoluteFile}.firstOrNull{matches(it,sha256,expectedBytes,maxBytes)}?:return false
        RecoveryPathAnchor.check(target)
        val parent=requireNotNull(target.absoluteFile.parentFile)
        require(parent.isDirectory || parent.mkdirs())
        RecoveryPathAnchor.check(parent)
        require(parent.usableSpace>source.length()+64L*1024*1024)
        val temp=File(parent,".cache-import-${java.util.UUID.randomUUID()}")
        try {
            // Durable, independent CoW where the destination filesystem
            // supports it; otherwise ordinary copy. Do not reduce the reserve.
            val reflink=source.length()>=1024L*1024 && RuntimeFileClone.supported(parent)
            RuntimeFileClone.copy(source.toPath(),temp.toPath(),reflink)
            require(!Files.isSameFile(source.toPath(),temp.toPath()))
            require(matches(temp,sha256,expectedBytes,maxBytes))
            require(matches(source,sha256,expectedBytes,maxBytes)){"R548_CACHE_SOURCE_CHANGED"}
            require(!Files.exists(target.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))
            Files.move(temp.toPath(),target.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(parent,true)
        } finally {Files.deleteIfExists(temp.toPath())}
        return true
    }
    fun matches(file:File,sha256:String,expectedBytes:Long?=null,maxBytes:Long=Long.MAX_VALUE):Boolean {
        require(sha256.matches(Regex("[a-f0-9]{64}")))
        require(expectedBytes==null || expectedBytes>0)
        RecoveryPathAnchor.check(file)
        require(!Files.isSymbolicLink(file.toPath()))
        return file.isFile && file.length() in 1..maxBytes &&
            (expectedBytes==null || file.length()==expectedBytes) && VerifiedModuleDownload.sha(file)==sha256
    }
}
