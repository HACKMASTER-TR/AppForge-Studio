package com.appforge.studio.build

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Separate diagnostic evidence for a new APK exercising the unchanged
 * R563 roots. Never writes old journal, ledger, report or selection. */
internal object R567Requalification {
    private const val DIRECTORY="r567-requalification-v1"
    internal fun currentInputs(historical:Map<String,String>,currentApk:String):Map<String,String>{
        R540BuildEvidenceBinding.lines(historical)
        require(historical["STUDIO_APK"]==R564StorageAudit.APK && currentApk!=R564StorageAudit.APK)
        return (historical+("STUDIO_APK" to currentApk)).also{R540BuildEvidenceBinding.lines(it)}
    }
    internal fun existingNamespace(noBackup:File):File?{
        val parent=RecoveryPathAnchor.checkedAndroidPath(noBackup)
        val root=File(parent,DIRECTORY)
        RecoveryPathAnchor.check(root)
        if(!Files.exists(root.toPath(),LinkOption.NOFOLLOW_LINKS))return null
        require(Files.isDirectory(root.toPath(),LinkOption.NOFOLLOW_LINKS))
        return root
    }
    internal fun namespace(noBackup:File):File{
        val parent=RecoveryPathAnchor.checkedAndroidPath(noBackup)
        val root=File(parent,DIRECTORY)
        RecoveryPathAnchor.check(root)
        if(!Files.exists(root.toPath(),LinkOption.NOFOLLOW_LINKS))require(root.mkdir())
        require(Files.isDirectory(root.toPath(),LinkOption.NOFOLLOW_LINKS))
        return root
    }
    internal fun inputs(app:Context,stage:R540MigrationStage,check:()->Unit):Map<String,String>{
        if(stage.checkedHome(app).name==R603StorageRetirement.KEEP)return R603StorageRetirement.inputs(app,stage,check)
        var observed:Map<String,String>?=null
        R564StorageAudit.historicalUnderMutation(app,stage.checkedHome(app).name,check,{},onVerified={old,apk->
            observed=currentInputs(old,apk)
        })
        return requireNotNull(observed)
    }
}
