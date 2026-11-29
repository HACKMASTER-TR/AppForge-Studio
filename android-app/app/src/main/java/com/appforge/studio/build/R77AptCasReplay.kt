package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.terminal.LinuxArchitecture
import com.appforge.studio.terminal.LinuxDistribution
import com.appforge.studio.terminal.LinuxRuntimeLayout
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/** Offline rehearsal only. Independent materialization; never hardlink or mount live guests. */
internal object R77AptCasReplay {
    data class Row(val id:OfflineModuleId,val files:Int,val bytes:Long,val nativeProof:R78AptNativeProof.Counts?=null)
    data class Report(val rows:List<Row>,val objects:Int,val uniqueBytes:Long,val restoredBytes:Long)
    private const val MAX=128L*1024*1024
    private fun valid(f:File,sha:String,bytes:Long):Boolean {
        RecoveryPathAnchor.check(f)
        return sha.matches(Regex("[a-f0-9]{64}")) && bytes in 0..MAX &&
            Files.isRegularFile(f.toPath(),LinkOption.NOFOLLOW_LINKS) &&
            f.length()==bytes && VerifiedModuleDownload.sha(f)==sha
    }
    internal fun copyVerified(source:File,target:File,sha:String,bytes:Long,canceled:()->Unit={}) {
        require(valid(source,sha,bytes)){"R77_SOURCE_MISMATCH"}
        RecoveryPathAnchor.check(target)
        require(!Files.exists(target.toPath(),LinkOption.NOFOLLOW_LINKS))
        val parent=requireNotNull(target.parentFile)
        require(parent.isDirectory)
        val part=Files.createTempFile(parent.toPath(),".r77-",".part").toFile()
        try {
            FileOutputStream(part).use { out ->
                source.inputStream().use { input ->
                    val buffer=ByteArray(65536);var total=0L
                    while(true) {
                        canceled();val n=input.read(buffer);if(n<0)break
                        total+=n;require(total<=bytes);out.write(buffer,0,n)
                    }
                    require(total==bytes)
                }
                out.fd.sync()
            }
            require(valid(part,sha,bytes)){"R77_COPY_MISMATCH"}
            Files.move(part.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE)
        } finally {Files.deleteIfExists(part.toPath())}
    }
    internal fun putObject(cas:File,source:File,copy:R76AptStorageReview.ObjectCopy,canceled:()->Unit={}):Boolean {
        require(copy.sha.matches(Regex("[a-f0-9]{64}")))
        val objectFile=File(cas,copy.sha)
        require(valid(source,copy.sha,copy.bytes))
        if(Files.exists(objectFile.toPath(),LinkOption.NOFOLLOW_LINKS)) {
            require(valid(objectFile,copy.sha,copy.bytes)){"R77_OBJECT_MISMATCH"}
            return false
        }
        copyVerified(source,objectFile,copy.sha,copy.bytes,canceled)
        return true
    }
    internal fun replayObject(cas:File,destination:File,copy:R76AptStorageReview.ObjectCopy,canceled:()->Unit={}) {
        require(copy.name.matches(Regex("[A-Za-z0-9_.+-]{1,180}")) && copy.name !in setOf(".",".."))
        require(copy.sha.matches(Regex("[a-f0-9]{64}")))
        copyVerified(File(cas,copy.sha),File(destination,copy.name),copy.sha,copy.bytes,canceled)
    }
    suspend fun rehearse(app:Context,canceled:()->Unit={},progress:(Int,Int)->Unit={_,_->},nativeProof:Boolean=false,auditObserver:(R76AptStorageReview.Report)->Unit={},rowObserver:(Row)->Unit={},nativeObserver:(OfflineModuleId)->Unit={}):Report {
        val home=RecoveryPathAnchor.androidPlatformPath(app.noBackupFilesDir)
        val cache=RecoveryPathAnchor.androidPlatformPath(app.cacheDir)
        RecoveryPathAnchor.check(home);RecoveryPathAnchor.check(cache)
        val audit=R76AptStorageReview.review(app,canceled){a,_->progress(a,14)}
        auditObserver(audit)
        require(audit.roots.size==7 && audit.roots.all{it.status=="COMPLETE" && it.rejected==0 && it.copies.all{c->c.inode!=null}})
        val total=audit.roots.flatMap{it.copies}
        val unique=total.distinctBy{it.sha}
        require(unique.size<=4096 && total.size<=16384)
        val uniqueBytes=unique.sumOf{it.bytes}
        val maxRoot=audit.roots.maxOf{it.copies.sumOf{c->c.bytes}}
        require(cache.usableSpace>uniqueBytes+maxRoot+256L*1024*1024){"R77_INSUFFICIENT_SPACE"}
        val scratch=Files.createTempDirectory(cache.toPath(),"r77-apt-replay-").toFile()
        try {
            val cas=File(scratch,"objects").apply{check(mkdir())}
            fun sourceRoot(id:OfflineModuleId)=LinuxRuntimeLayout(File(home,"isolated-modules-v1/"+id.name.lowercase(java.util.Locale.ROOT)+"/rootfs"),
                LinuxDistribution.UBUNTU,LinuxArchitecture.ARM64).rootfsDirectory
            var objects=0;var stored=0L
            for(row in audit.roots) {
                val store=File(sourceRoot(row.id),"opt/appforge-device/apt-snapshot-v1/arm64-"+AptModuleLocks.SNAPSHOT)
                for(c in row.copies) {
                    canceled()
                    val dir=File(store,if(c.kind=="INDEX")"lists" else "archives")
                    if(putObject(cas,File(dir,c.name),c,canceled)){objects++;stored+=c.bytes}
                }
            }
            require(objects==unique.size && stored==uniqueBytes)
            val rows=mutableListOf<Row>()
            for(row in audit.roots) {
                canceled()
                val replay=File(scratch,"replay-"+row.id.name).apply{check(mkdir())}
                try {
                    val lists=File(replay,"lists").apply{check(mkdir())}
                    val archives=File(replay,"archives").apply{check(mkdir())}
                    for(c in row.copies) {
                        canceled()
                        replayObject(cas,if(c.kind=="INDEX")lists else archives,c,canceled)
                    }
                    AptModuleLocks.reviewPinnedMetadata(lists,"arm64")
                    val (i,ir)=R76AptStorageReview.inspectDirectory(lists,"INDEX",canceled)
                    val (a,ar)=R76AptStorageReview.inspectDirectory(archives,"DEB",canceled)
                    fun identity(c:R76AptStorageReview.ObjectCopy)=listOf(c.kind,c.name,c.sha,c.bytes.toString())
                    require(ir==0 && ar==0 && (i+a).map(::identity).toSet()==row.copies.map(::identity).toSet() &&
                        i.size+a.size==row.copies.size){"R77_REPLAY_MISMATCH"}
                    val proof=if(nativeProof) {
                        nativeObserver(row.id)
                        R78AptNativeProof.verify(app,sourceRoot(row.id),replay,i.size,a.size,canceled)
                    } else null
                    if(nativeProof) {
                        val (afterI,afterIr)=R76AptStorageReview.inspectDirectory(lists,"INDEX",canceled)
                        val (afterA,afterAr)=R76AptStorageReview.inspectDirectory(archives,"DEB",canceled)
                        require(afterIr==0 && afterAr==0 && (afterI+afterA).map(::identity).toSet()==row.copies.map(::identity).toSet() && afterI.size+afterA.size==row.copies.size)
                    }
                    RuntimeGenerationStore(sourceRoot(row.id)).reviewArchiveSeal(canceled)
                    require(IsolatedModuleInstallerV3.ready(app,row.id))
                    rows.add(Row(row.id,i.size+a.size,row.copies.sumOf{it.bytes},proof))
                } finally {check(replay.deleteRecursively()){"R77_TEMP_CLEANUP"}}
                rowObserver(rows.last())
                progress(7+rows.size,14)
            }
            return Report(rows,objects,stored,rows.sumOf{it.bytes})
        } finally {check(scratch.deleteRecursively()){"R77_TEMP_CLEANUP"}}
    }
}
