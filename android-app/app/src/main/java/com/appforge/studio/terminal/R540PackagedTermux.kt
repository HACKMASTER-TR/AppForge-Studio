package com.appforge.studio.terminal

import android.content.Context
import com.appforge.studio.BuildConfig
import com.appforge.studio.build.RecoveryPathAnchor
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.FileVisitResult
import java.nio.file.attribute.BasicFileAttributes

/** Explicit internal combined-candidate launcher, not a guest security sandbox.
 * Never falls back to Proroot. Each process owns disjoint private scratch. */
internal class R540PackagedTermux private constructor(
    private val home:File,private val temp:File,
    private val native:R540TermuxLaunchContract.VerifiedNative
):AutoCloseable {
    private var process:Process?=null
    fun start(root:File,workspace:File,command:String):Process{
        check(process==null)
        val candidate=RecoveryPathAnchor.checkedAndroidPath(root)
        val work=RecoveryPathAnchor.checkedAndroidPath(workspace)
        return R540TermuxLaunchContract.guestBuilder(native,candidate,temp,
            File(temp,"shm"),work,listOf("/bin/sh","-c",command)).start().also{process=it}
    }
    override fun close(){
        if(process?.isAlive==true)return
        remove(home)
    }
    companion object{
        private fun remove(home:File){
            Files.walkFileTree(home.toPath(),object:SimpleFileVisitor<Path>(){
                override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{
                    Files.delete(file);return FileVisitResult.CONTINUE
                }
                override fun postVisitDirectory(dir:Path,exc:java.io.IOException?):FileVisitResult{
                    if(exc!=null)throw exc
                    Files.delete(dir);return FileVisitResult.CONTINUE
                }
            })
        }
        fun open(context:Context):R540PackagedTermux{
            check(BuildConfig.DEBUG){"R540_TERMUX_DEBUG_CANDIDATE_ONLY"}
            val app=context.applicationContext
            val base=RecoveryPathAnchor.checkedAndroidPath(app.noBackupFilesDir)
            val home=Files.createTempDirectory(base.toPath(),"r540-termux-exec-").toFile()
            try{
                val temp=File(home,"tmp").apply{check(mkdir())}
                Files.setPosixFilePermissions(temp.toPath(),java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"))
                File(temp,"shm").apply{check(mkdir())}
                val aliases=File(home,"aliases").apply{check(mkdir())}
                val manifest=app.assets.open("r540/termux-native-libs.tsv").bufferedReader().use{it.readText()}
                val native=R540TermuxLaunchContract.verifyNative(File(app.applicationInfo.nativeLibraryDir).canonicalFile,aliases,manifest)
                return R540PackagedTermux(home,temp,native)
            }catch(e:Throwable){remove(home);throw e}
        }
    }
}
