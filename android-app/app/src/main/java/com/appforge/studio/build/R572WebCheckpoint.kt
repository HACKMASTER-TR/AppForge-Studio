package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Separate producer checkpoint; the full-matrix receipt is never reused.
 * Only an explicit rerun after current APK and every historical root have
 * been revalidated may replay a producer. The final integration still runs. */
internal object R572WebCheckpoint {
    internal fun open(noBackup:File,inputs:Map<String,String>,check:()->Unit):R548MatrixCheckpoint{
        val parent=RecoveryPathAnchor.checkedAndroidPath(noBackup)
        val dir=File(parent,"r572-web-producer-checkpoint-v1")
        RecoveryPathAnchor.check(dir)
        if(!Files.exists(dir.toPath(),LinkOption.NOFOLLOW_LINKS)){
            require(dir.mkdir())
            RuntimeFileClone.sync(parent,true)
        }
        require(Files.isDirectory(dir.toPath(),LinkOption.NOFOLLOW_LINKS))
        return R548MatrixCheckpoint.open(dir,R564StorageAudit.STAGE,inputs,check)
    }
}
