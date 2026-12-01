package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/** Immutable downloads keyed by the caller's pinned SHA. The download
 * artifact lock serializes migration with current-version transfers.
 * Partial, corrupt, unrelated and nonregular files are preserved. */
internal object R249RootfsCache {
    private val shaPattern=Regex("[a-f0-9]{64}")
    private val nofollow=LinkOption.NOFOLLOW_LINKS
    data class Result(val file:File,val removed:Int,val saved:Long,val migrated:Boolean,val preserved:Int)
    fun canonical(home:File,sha:String):File {
        require(shaPattern.matches(sha))
        val root=RecoveryPathAnchor.androidPlatformPath(home)
        RecoveryPathAnchor.check(root)
        return File(root,"verified-rootfs-downloads/"+sha+".tar.gz").also{RecoveryPathAnchor.check(it)}
    }
    fun compact(home:File,sha:String,maxBytes:Long,canceled:()->Unit={}):Result {
        require(maxBytes in 1..2L*1024*1024*1024)
        val dest=canonical(home,sha);val dir=requireNotNull(dest.parentFile)
        if(!dir.exists())return Result(dest,0,0,false,0)
        require(Files.isDirectory(dir.toPath(),nofollow))
        return RuntimeMutationLock.acquire(dir,".artifact-"+sha+".lock").use {
            val legacy=Regex(sha+"-[a-f0-9]{16}[.]tar[.]gz")
            val candidates=requireNotNull(dir.listFiles()).filter{legacy.matches(it.name)}.sortedBy{it.name}
            require(candidates.size<=256){"R249_CACHE_BOUND"}
            val verified=mutableListOf<File>();var preserved=0
            for(file in candidates){
                canceled()
                if(!Files.isRegularFile(file.toPath(),nofollow)){preserved++;continue}
                if(VerifiedArtifactCache.matches(file,sha,null,maxBytes))verified.add(file) else preserved++
            }
            var moved=false
            if(Files.exists(dest.toPath(),nofollow)){
                require(Files.isRegularFile(dest.toPath(),nofollow)&&VerifiedArtifactCache.matches(dest,sha,null,maxBytes)){"R249_CANONICAL_INVALID"}
            }else if(verified.isNotEmpty()){
                val source=verified.removeAt(0)
                canceled()
                require(VerifiedArtifactCache.matches(source,sha,null,maxBytes)){"R249_SOURCE_CHANGED"}
                RuntimeFileClone.sync(source)
                Files.move(source.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE)
                RuntimeFileClone.sync(dir,true)
                moved=true
            }
            var removed=0;var saved=0L
            if(Files.exists(dest.toPath(),nofollow)){
                require(VerifiedArtifactCache.matches(dest,sha,null,maxBytes)){"R249_CANONICAL_INVALID"}
                RuntimeFileClone.sync(dest);RuntimeFileClone.sync(dir,true)
                for(file in verified){
                    canceled()
                    require(VerifiedArtifactCache.matches(file,sha,dest.length(),maxBytes)){"R249_SOURCE_CHANGED"}
                    require(VerifiedArtifactCache.matches(dest,sha,null,maxBytes)){"R249_CANONICAL_INVALID"}
                    val size=file.length()
                    Files.delete(file.toPath());RuntimeFileClone.sync(dir,true)
                    removed++;saved=Math.addExact(saved,size)
                }
                require(VerifiedArtifactCache.matches(dest,sha,null,maxBytes)){"R249_CANONICAL_INVALID"}
            }
            Result(dest,removed,saved,moved,preserved)
        }
    }
}
