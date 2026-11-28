package com.appforge.studio.build

import android.content.Context
import android.os.Build
import com.appforge.studio.terminal.LinuxArchitecture
import com.appforge.studio.terminal.LinuxDistribution
import com.appforge.studio.terminal.LinuxRuntimeLayout
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes

/** Read-only audit of the exact signed snapshot stores; not a removal or mount plan. */
internal object R76AptStorageReview {
    internal val owners=listOf(OfflineModuleId.ANDROID_CORE,OfflineModuleId.EXPO_REACT_NATIVE,
        OfflineModuleId.NODE_WEB,OfflineModuleId.PYTHON_ANDROID,OfflineModuleId.RUST,
        OfflineModuleId.RUST_ANDROID_NDK,OfflineModuleId.WINDOWS_NATIVE)
    private val deb=Regex("[a-f0-9]{64}[.]deb")
    private val index=Regex("snapshot[.]ubuntu[.]com_ubuntu_"+AptModuleLocks.SNAPSHOT+
        "_dists_(noble|noble-updates|noble-security|noble-backports)_(InRelease|(main|restricted|universe|multiverse)_binary-(arm64|amd64)_Packages([.]lz4)?)")
    data class ObjectCopy(val kind:String,val sha:String,val bytes:Long,val inode:String?)
    data class Root(val id:OfflineModuleId,val ready:Boolean,val seal:Boolean,val metadata:Boolean,val copies:List<ObjectCopy>,val rejected:Int)
    data class Totals(val files:Int,val bytes:Long,val uniqueBytes:Long,val excess:Long,val unknown:Int)
    data class Report(val roots:List<Root>) {
        fun totals(kind:String)=summarize(roots.filter{it.ready&&it.seal&&it.metadata}.flatMap{it.copies}.filter{it.kind==kind})
    }
    internal fun summarize(copies:List<ObjectCopy>):Totals {
        val known=copies.filter{it.inode!=null}.distinctBy{it.inode}
        val groups=known.groupBy{Triple(it.kind,it.sha,it.bytes)}
        val bytes=known.sumOf{it.bytes}
        val unique=groups.values.sumOf{it.first().bytes}
        return Totals(known.size,bytes,unique,bytes-unique,copies.count{it.inode==null})
    }
    internal fun inspectDirectory(dir:File,kind:String,canceled:()->Unit={}):Pair<List<ObjectCopy>,Int> {
        require(kind in setOf("DEB","INDEX"))
        RecoveryPathAnchor.check(dir)
        require(dir.isDirectory)
        val copies=mutableListOf<ObjectCopy>();var rejected=0;var entries=0
        Files.newDirectoryStream(dir.toPath()).use { stream ->
            for(path in stream) {
                canceled()
                require(++entries<=4096){"R76_DIRECTORY_LIMIT"}
                val name=path.fileName.toString()
                if(!(if(kind=="DEB")deb else index).matches(name))continue
                val a=Files.readAttributes(path,BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS)
                if(!a.isRegularFile || a.size() !in 1..(128L*1024*1024)) {rejected++;continue}
                RecoveryPathAnchor.check(path.toFile())
                val sha=VerifiedModuleDownload.sha(path.toFile())
                val b=Files.readAttributes(path,BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS)
                if(a.size()!=b.size() || a.lastModifiedTime()!=b.lastModifiedTime() || a.fileKey()!=b.fileKey() ||
                    (kind=="DEB" && sha!=name.removeSuffix(".deb"))) {rejected++;continue}
                copies.add(ObjectCopy(kind,sha,a.size(),a.fileKey()?.toString()))
            }
        }
        return copies to rejected
    }
    fun review(app:Context,canceled:()->Unit={},progress:(Int,Int)->Unit={_,_->}):Report {
        val home=RecoveryPathAnchor.androidPlatformPath(app.noBackupFilesDir)
        RecoveryPathAnchor.check(home)
        require(LinuxArchitecture.fromAndroidAbis(Build.SUPPORTED_ABIS.toList())==LinuxArchitecture.ARM64)
        val rows=mutableListOf<Root>()
        for(id in owners) {
            canceled()
            val root=LinuxRuntimeLayout(File(home,"isolated-modules-v1/"+id.name.lowercase(java.util.Locale.ROOT)+"/rootfs"),
                LinuxDistribution.UBUNTU,LinuxArchitecture.ARM64).rootfsDirectory
            val ready=IsolatedModuleInstallerV3.ready(app,id)
            var seal=false;var metadata=false
            val copies=mutableListOf<ObjectCopy>();var rejected=0
            try {
                RecoveryPathAnchor.check(root)
                require(ready)
                RuntimeGenerationStore(root).reviewArchiveSeal(canceled)
                seal=true
                val store=File(root,"opt/appforge-device/apt-snapshot-v1/arm64-"+AptModuleLocks.SNAPSHOT)
                val lists=File(store,"lists");val archives=File(store,"archives")
                RecoveryPathAnchor.check(lists);RecoveryPathAnchor.check(archives)
                AptModuleLocks.reviewPinnedMetadata(lists,"arm64")
                metadata=true
                canceled()
                val (i,ir)=inspectDirectory(lists,"INDEX",canceled)
                val (a,ar)=inspectDirectory(archives,"DEB",canceled)
                require(i.size==20){"R76_INDEX_COUNT"}
                copies.addAll(i);copies.addAll(a);rejected=ir+ar
            } catch(e:kotlinx.coroutines.CancellationException){throw e}
              catch(_:Exception){copies.clear();rejected++}
            canceled()
            rows.add(Root(id,ready,seal,metadata,copies,rejected))
            progress(rows.size,owners.size)
        }
        return Report(rows)
    }
}
