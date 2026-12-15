package com.appforge.studio.build

import android.content.Context
import android.provider.Settings
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.FileVisitResult
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermission

/**
 * Candidate diagnostic scratch only. Never infer ownership from a prefix.
 * On the same boot, a guest child might outlive its parent process: do not
 * reclaim abandoned scratch until a strictly later device boot is observed.
 * No stage, project, exported artifact, shared object or unknown cache cleanup.
 */
internal object R549ScratchLifecycle {
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val names=Regex("(r78b-native-|r539-project-|r569-web-|r542-normal-)[0-9]+")
    private const val MARKER=".r549-owned-scratch-v1"
    internal data class Report(val removed:Int,val pending:Int,val unknown:Int)
    private fun boot(app:Context):Int=runCatching{
        Settings.Global.getInt(app.contentResolver,"boot_count",-1)
    }.getOrDefault(-1).coerceAtLeast(-1)
    private fun check(cache:File,outer:File){
        RecoveryPathAnchor.check(cache);RecoveryPathAnchor.check(outer)
        require(outer.parentFile==cache && names.matches(outer.name) &&
            Files.isDirectory(outer.toPath(),nf))
    }
    private fun bytes(name:String,boot:Int)=("R549_SCRATCH_V1\n"+name+"\n"+boot+"\n").toByteArray(Charsets.UTF_8)
    internal fun register(cache:File,outer:File,boot:Int){
        check(cache,outer);require(boot>=-1)
        require(outer.listFiles()?.isEmpty()==true)
        val marker=File(outer,MARKER)
        require(marker.createNewFile())
        FileOutputStream(marker).use{it.write(bytes(outer.name,boot));it.fd.sync()}
        RuntimeFileClone.sync(outer,true)
        RuntimeFileClone.sync(cache,true)
    }
    fun register(app:Context,outer:File)=register(RecoveryPathAnchor.checkedAndroidPath(app.cacheDir),outer,boot(app))
    private fun read(cache:File,outer:File):Int?{
        check(cache,outer)
        val marker=File(outer,MARKER)
        if(!Files.isRegularFile(marker.toPath(),nf) || marker.length() !in 1..256)return null
        val raw=marker.readBytes()
        val lines=raw.toString(Charsets.UTF_8).split('\n')
        val value=lines.getOrNull(2)?.toIntOrNull()?:return null
        if(value< -1 || !raw.contentEquals(bytes(outer.name,value)))return null
        return value
    }
    /** Called on normal completion by the owning operation, or after reboot
     * by recovery. Never follow guest links, never change file permissions.
     * Preserve ownership marker until all payload entries have been removed. */
    internal fun removeOwned(cache:File,outer:File){
        check(cache,outer)
        require(read(cache,outer)!=null){"R549_SCRATCH_OWNERSHIP_INVALID"}
        val marker=File(outer,MARKER).toPath()
        Files.walkFileTree(outer.toPath(),object:SimpleFileVisitor<Path>(){
            override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult{
                require(attrs.isDirectory && !Files.isSymbolicLink(dir))
                val mode=Files.getPosixFilePermissions(dir,nf).toMutableSet()
                mode.add(PosixFilePermission.OWNER_WRITE);mode.add(PosixFilePermission.OWNER_EXECUTE)
                Files.setPosixFilePermissions(dir,mode)
                return FileVisitResult.CONTINUE
            }
            override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{
                if(file!=marker)Files.delete(file)
                return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir:Path,error:java.io.IOException?):FileVisitResult{
                if(error!=null)throw error
                if(dir!=outer.toPath())Files.delete(dir)
                return FileVisitResult.CONTINUE
            }
        })
        require(outer.listFiles()?.map{it.name}==listOf(MARKER))
        Files.delete(marker);Files.delete(outer.toPath());RuntimeFileClone.sync(cache,true)
    }
    internal fun recover(cache:File,boot:Int,canceled:()->Unit={}):Report{
        RecoveryPathAnchor.check(cache);require(cache.isDirectory)
        var removed=0;var pending=0;var unknown=0;var count=0
        Files.newDirectoryStream(cache.toPath()).use{children->
            for(child in children){
                canceled();require(++count<=100000)
                if(!names.matches(child.fileName.toString()))continue
                if(!Files.isDirectory(child,nf)){unknown++;continue}
                val outer=child.toFile()
                val ownerBoot=read(cache,outer)
                if(ownerBoot==null){unknown++;continue}
                if(ownerBoot>=0 && boot>ownerBoot){
                    removeOwned(cache,outer);removed++
                }else pending++
            }
        }
        return Report(removed,pending,unknown)
    }
    /** GC must not race surviving diagnostic clones, including unknown ones.
     * Do not remove anything during this preflight. */
    internal fun requireNoDiagnosticScratch(app:Context,ownedWebScratch:File?=null){
        val cache=RecoveryPathAnchor.checkedAndroidPath(app.cacheDir)
        if(ownedWebScratch!=null){
            require(ownedWebScratch.name.startsWith("r569-web-") &&
                read(cache,ownedWebScratch)==boot(app)){"R584_WEB_SCRATCH_OWNERSHIP"}
        }
        Files.newDirectoryStream(cache.toPath()).use{children->
            require(children.none{it.toFile()!=ownedWebScratch && (it.fileName.toString().startsWith("r78b-native-") ||
                it.fileName.toString().startsWith("r539-project-") ||
                it.fileName.toString().startsWith("r569-web-") ||
                it.fileName.toString().startsWith("r542-normal-"))}){"R549_GC_SCRATCH_PROTECTED"}
        }
    }
    fun beforeCandidateOperation(app:Context,canceled:()->Unit={},report:(String)->Unit={}){
        val result=recover(RecoveryPathAnchor.checkedAndroidPath(app.cacheDir),boot(app),canceled)
        report("R549_SCRATCH_REMOVED="+result.removed+" PENDING_PROTECTED="+result.pending+" UNKNOWN_PROTECTED="+result.unknown)
        require(result.pending==0){"R549_SCRATCH_PENDING_REBOOT_OR_BOOT_ID_UNAVAILABLE"}
    }
}
