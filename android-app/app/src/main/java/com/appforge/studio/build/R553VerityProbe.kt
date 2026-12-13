package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/** Test only a fresh, owned 8 KiB file on the private engine volume.
 * Does not enable verity on engine roots or CAS objects. */
internal object R553VerityProbe {
    internal fun status(code:Int):String=when(code){
        0->"FILE_CONTENT_PROTECTION_OBSERVED"
        -1->"NATIVE_API_UNAVAILABLE"
        -2->"PROBE_FILE_INVALID"
        -3->"MEASUREMENT_FAILED"
        -4->"WRITABLE_OPEN_SUCCEEDED"
        -5->"WRITE_REJECTION_UNEXPECTED"
        else->if(code>0)"ENABLE_ERRNO_"+code else "UNKNOWN_FAILURE"
    }
    internal fun run(context:Context,check:()->Unit={}):String{
        require(BuildConfig.DEBUG)
        val app=context.applicationContext
        return BuildModuleUsage.mutationLease().use{
            check()
            val parent=RecoveryPathAnchor.checkedAndroidPath(app.noBackupFilesDir)
            val dir=Files.createTempDirectory(parent.toPath(),".r553-verity-probe-").toFile()
            val file=File(dir,"sample")
            val moved=File(dir,"renamed")
            val payload=ByteArray(8192){(it%251).toByte()}
            try{
                FileOutputStream(file).use{it.write(payload);it.fd.sync()}
                RecoveryPathAnchor.check(file)
                check()
                val code=RuntimeFileClone.probeVerity(file)
                check()
                val bytesMatch=Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS) &&
                    file.readBytes().contentEquals(payload)
                var rename="NOT_RUN"
                if(code==0 && bytesMatch){
                    // A successful rename is evidence that file protection
                    // is not directory/namespace immutability.
                    rename=try{
                        Files.move(file.toPath(),moved.toPath(),StandardCopyOption.ATOMIC_MOVE)
                        require(moved.readBytes().contentEquals(payload))
                        "ALLOWED"
                    }catch(_:java.io.IOException){"NOT_ESTABLISHED"}
                }
                buildString{
                    appendLine("R553_VERITY_PROBE="+status(code))
                    appendLine("R553_VERITY_NATIVE_RESULT="+code)
                    appendLine("R553_PROBE_BYTES_MATCH="+(if(bytesMatch)"PASS" else "FAIL"))
                    appendLine("R553_PROBE_RENAME="+rename)
                    appendLine("R553_PROBE_SCOPE=OWNED_8192_BYTE_DISPOSABLE_FILE")
                    appendLine("R553_ROOT_NAMESPACE_IMMUTABILITY=NOT_ESTABLISHED")
                    appendLine("R553_ENGINE_FILES_MODIFIED=NO")
                    appendLine("R553_RUNTIME_REUSE_AUTHORIZATION=NO")
                    appendLine("PRODUCTION_ACTIVATION=NO")
                }
            }finally{
                Files.deleteIfExists(moved.toPath())
                Files.deleteIfExists(file.toPath())
                Files.delete(dir.toPath())
            }
        }
    }
}
