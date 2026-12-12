package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/**
 * Pinned archive seed in a private PREPARING candidate, under the caller's
 * exclusive mutation lease. Identical independent files are left untouched;
 * a new digest is seeded into an absent name or replaces a specifically
 * admitted older pin whose independent durable object is retained.
 * Unknown conflicts are preserved. Never applies to active or sealed roots.
 */
internal object R549VerifiedFileSeed {
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val hash=Regex("[0-9a-f]{64}")
    private val namePattern=Regex("[A-Za-z0-9_.-]{1,180}")
    private const val MAX=2L*1024*1024*1024
    enum class Action { SKIPPED_IDENTICAL, CREATED, REPLACED_VERIFIED_PRIOR }
    data class Result(val action:Action,val bytes:Long)
    data class Prior(val source:File,val sha:String,val bytes:Long?)
    internal fun seed(cache:File,source:File,name:String,sha:String,expectedBytes:Long?,
        reflink:Boolean=false,prior:()->Prior?={null},check:()->Unit={}):Result{
        require(namePattern.matches(name) && name !in setOf(".","..") && hash.matches(sha))
        require(expectedBytes==null || expectedBytes in 1..MAX)
        RecoveryPathAnchor.check(cache);RecoveryPathAnchor.check(source)
        require(Files.isDirectory(cache.toPath(),nf) && Files.isRegularFile(source.toPath(),nf))
        require(!source.toPath().startsWith(cache.toPath()))
        val target=File(cache,name)
        RecoveryPathAnchor.check(target)
        val size=source.length()
        val mode=Files.getPosixFilePermissions(source.toPath(),nf)
        require(size in 1..MAX && (expectedBytes==null || size==expectedBytes))
        val hasher=R525Digest.FileHasher()
        fun matches(file:File):Boolean{
            check();RecoveryPathAnchor.check(file)
            return Files.isRegularFile(file.toPath(),nf) && file.length()==size &&
                Files.getPosixFilePermissions(file.toPath(),nf)==mode && hasher.sha(file,check)==sha
        }
        require(matches(source)){"R549_FILE_SEED_SOURCE_INVALID"}
        val exists=Files.exists(target.toPath(),nf)
        if(exists && matches(target)){
            require(!Files.isSameFile(source.toPath(),target.toPath())){"R549_FILE_SEED_CONFLICT_PRESERVED"}
            check()
            return Result(Action.SKIPPED_IDENTICAL,size)
        }
        val retained=if(exists)requireNotNull(prior()){"R549_FILE_SEED_CONFLICT_PRESERVED"} else null
        val oldSize=retained?.source?.length()
        val oldMode=retained?.let{
            RecoveryPathAnchor.check(it.source)
            require(hash.matches(it.sha) && it.sha!=sha && !it.source.toPath().startsWith(cache.toPath()) &&
                Files.isRegularFile(it.source.toPath(),nf) && oldSize!=null && oldSize in 1..MAX &&
                (it.bytes==null || it.bytes==oldSize))
            Files.getPosixFilePermissions(it.source.toPath(),nf)
        }
        fun verifyPrior(){
            val old=requireNotNull(retained)
            val expectedSize=requireNotNull(oldSize)
            for(file in listOf(old.source,target)){
                check();RecoveryPathAnchor.check(file)
                require(Files.isRegularFile(file.toPath(),nf) && file.length()==expectedSize &&
                    Files.getPosixFilePermissions(file.toPath(),nf)==oldMode &&
                    hasher.sha(file,check)==old.sha){"R549_FILE_SEED_CONFLICT_PRESERVED"}
            }
            require(!Files.isSameFile(old.source.toPath(),target.toPath())){"R549_FILE_SEED_PRIOR_ALIAS"}
        }
        if(retained!=null){
            verifyPrior()
            RuntimeFileClone.sync(retained.source)
            RuntimeFileClone.sync(requireNotNull(retained.source.parentFile),true)
        }
        require(cache.usableSpace>size+64L*1024*1024){"R549_FILE_SEED_SPACE"}
        val tmp=File(cache,".r549-seed-"+java.util.UUID.randomUUID()+".part")
        try{
            RuntimeFileClone.copy(source.toPath(),tmp.toPath(),reflink && size>=1024L*1024)
            require(matches(tmp) && !Files.isSameFile(source.toPath(),tmp.toPath())){"R549_FILE_SEED_COPY_INVALID"}
            require(matches(source)){"R549_FILE_SEED_SOURCE_CHANGED"}
            check()
            if(retained==null){
                require(!Files.exists(target.toPath(),nf)){"R549_FILE_SEED_CONFLICT_PRESERVED"}
                Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE)
            }else{
                verifyPrior()
                check()
                Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            }
            RuntimeFileClone.sync(cache,true)
            require(matches(target) && !Files.isSameFile(source.toPath(),target.toPath()))
            if(retained!=null){
                require(Files.isRegularFile(retained.source.toPath(),nf) && retained.source.length()==oldSize &&
                    hasher.sha(retained.source,check)==retained.sha){"R549_FILE_SEED_PRIOR_CHANGED"}
            }
            return Result(if(retained==null)Action.CREATED else Action.REPLACED_VERIFIED_PRIOR,size)
        }finally{Files.deleteIfExists(tmp.toPath())}
    }
}
