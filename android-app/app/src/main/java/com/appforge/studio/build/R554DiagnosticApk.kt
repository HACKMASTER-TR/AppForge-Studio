package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.BuildConfig
import com.android.apksig.ApkVerifier
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Explicit debug-only handoff of a fixed, verified diagnostic APK.
 * Never self-update, never install silently, never select a runtime. */
internal object R554DiagnosticApk {
    internal fun prepare(context:Context,name:String,path:String,checkpoint:()->Unit={}):File{
        require(BuildConfig.DEBUG)
        val app=context.applicationContext
        return BuildModuleUsage.mutationLease().use{
            val root=File(RecoveryPathAnchor.checkedAndroidPath(app.cacheDir),"apk-installer")
            RecoveryPathAnchor.check(root)
            require(root.isDirectory || root.mkdir())
            val temp=File(root,"r554-"+UUID.randomUUID()+".part.apk")
            try{
                val hash=R568ArtifactHistory.extractApk(app.noBackupFilesDir,name,path,temp,checkpoint)
                checkpoint()
                require(ApkVerifier.Builder(temp).build().verify().isVerified){"R554_INSTALL_SIGNATURE"}
                val info=requireNotNull(app.packageManager.getPackageArchiveInfo(temp.path,0)){"R554_INSTALL_MANIFEST"}
                require(info.packageName.isNotBlank() && info.packageName!=app.packageName){"R554_INSTALL_SELF_UPDATE_DENIED"}
                val version=File(root,"r554-"+hash)
                RecoveryPathAnchor.check(version)
                require(version.isDirectory || version.mkdir())
                val target=File(version,R541ArtifactExport.apkDisplayName(path))
                RecoveryPathAnchor.check(target)
                if(Files.exists(target.toPath(),LinkOption.NOFOLLOW_LINKS)){
                    require(Files.isRegularFile(target.toPath(),LinkOption.NOFOLLOW_LINKS) &&
                        target.length()==temp.length() && target.inputStream().use{R541ArtifactExport.digest(it,target.length(),checkpoint)}==hash)
                }else{
                    Files.move(temp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE)
                    RuntimeFileClone.sync(version,true)
                    RuntimeFileClone.sync(root,true)
                }
                target
            }finally{Files.deleteIfExists(temp.toPath())}
        }
    }
}
