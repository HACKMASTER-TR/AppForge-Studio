package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.BuildConfig
import com.appforge.studio.V9R2BundleReader
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

/** Genuine extension signature must be verified before acquisition. Only a
 * fresh unselected migration generation may receive this private compiler.
 * The existing Rust selector is deliberately unchanged until device acceptance. */
internal object R545Ndk30Install {
    private const val ASSET="r543-ndk30"
    private const val PREFIX="opt/appforge-device/r543-ndk30"
    private const val MARKER="opt/appforge-device/isolated-v3/r545-ndk30-signature.txt"
    private const val MAX_DEB=64L*1024*1024
    val archive=R68PinnedAndroidArchives.Archive("android-ndk-r30-linux.zip",
        "https://dl.google.com/android/repository/android-ndk-r30-linux.zip",
        R543Ndk30Admission.NDK_SHA,R543Ndk30Admission.NDK_BYTES)
    data class Authorization(val plan:R543Ndk30Admission.Plan,val digest:String)
    fun authorize(app:Context):Authorization {
        check(BuildConfig.DEBUG)
        val base=V9R2ReleaseStore.load(app)
        val assets=app.assets
        val raw=assets.open("$ASSET/extension-v1.json").use{V9R2BundleReader.bounded(it,32768)}
        val sig=assets.open("$ASSET/extension-v1.sig").use{V9R2BundleReader.bounded(it,64)}
        val plan=R543Ndk30Admission.verify(base.manifest,base.signature,raw,sig,R543Ndk30Admission.SEQUENCE)
        return Authorization(plan,R525Digest.hex(java.security.MessageDigest.getInstance("SHA-256").digest(raw)))
    }
    private fun deb(root:File,sha:String)=R70SharedArchives.objectFile(root,sha)
    suspend fun prefetch(app:Context,control:DownloadControl,progress:(ModuleProgress)->Unit){
        val authorization=authorize(app)
        val job=currentCoroutineContext()
        val operation=java.util.UUID.randomUUID().toString()
        DownloadNetwork.configure(app);DownloadNetwork.prepareJournal()
        val cache=R70SharedArchives.directory(app.noBackupFilesDir)
        for((sha,size) in authorization.plan.packages){
            job.ensureActive();control.checkpoint()
            val file=deb(cache,sha)
            if(!Files.exists(file.toPath(),LinkOption.NOFOLLOW_LINKS)){
                V9R2ObjectTransfer.downloadBounded(file,sha,size,MAX_DEB,
                    canceled={!job.isActive || control.request!=DownloadControl.Request.NONE},
                    progress={done,total->progress(ModuleProgress(OfflineModuleId.RUST_ANDROID_NDK,operation,ModulePhase.DOWNLOADING,
                        bytesDownloaded=done,bytesTotal=total,detail="R545 signed NDK package",acquisitionPending=true))})
            }
            R540ArchivePrefetch.requirePinned(file,sha,size,MAX_DEB)
        }
        val source=R70SharedArchives.objectFile(cache,archive.sha256)
        if(!Files.exists(source.toPath(),LinkOption.NOFOLLOW_LINKS)){
            VerifiedModuleDownload.download(archive.url,archive.sha256,source,OfflineModuleId.RUST_ANDROID_NDK,operation,
                canceled={!job.isActive || control.request!=DownloadControl.Request.NONE},
                open={ModuleArtifactBroker.Companion.RedirectConnection(it)},
                progress={progress(it.copy(acquisitionPending=true))},maxBytes=2L*1024*1024*1024,expectedBytes=archive.bytes)
        }
        R540ArchivePrefetch.requirePinned(source,archive.sha256,archive.bytes)
    }
    fun stageInputs(app:Context,workspace:File,check:()->Unit={}):Authorization{
        val authorization=authorize(app)
        val root=R70SharedArchives.directory(app.noBackupFilesDir)
        val inputs=RecoveryPathAnchor.checkedAndroidPath(File(workspace,"r545-ndk30-inputs"))
        require(inputs.mkdir())
        fun copy(source:File,target:File,sha:String,size:Long,max:Long){
            check();R540ArchivePrefetch.requirePinned(source,sha,size,max)
            require(!target.exists() && target.parentFile!!.usableSpace>size+64L*1024*1024)
            Files.newInputStream(source.toPath(),LinkOption.NOFOLLOW_LINKS).use{input->
                Files.newOutputStream(target.toPath(),StandardOpenOption.CREATE_NEW).use{out->
                    val buf=ByteArray(128*1024);var done=0L
                    while(true){check();val n=input.read(buf);if(n<0)break
                        done=Math.addExact(done,n.toLong());require(done<=size);out.write(buf,0,n)}
                    require(done==size)
                }
            }
            R540ArchivePrefetch.requirePinned(target,sha,size,max)
        }
        for((sha,size) in authorization.plan.packages)copy(deb(root,sha),File(inputs,"$sha.deb"),sha,size,MAX_DEB)
        copy(R70SharedArchives.objectFile(root,archive.sha256),File(inputs,archive.name),archive.sha256,
            R543Ndk30Admission.NDK_BYTES,2L*1024*1024*1024)
        return authorization
    }
    val commands=listOf(
        "/usr/bin/python3.12 -I -S /workspace/runtime/r543-ndk30-candidate.py /workspace/r545-ndk30-inputs /workspace/r545-ndk30-inputs/android-ndk-r30-linux.zip /$PREFIX",
        "/usr/bin/python3.12 -I -S /workspace/runtime/r545-ndk30-probe.py /$PREFIX")
    fun record(root:File,auth:Authorization){
        val prefix=RecoveryPathAnchor.checkedAndroidPath(File(root,PREFIX))
        require(File(prefix,"assembly.json").isFile)
        val marker=RecoveryPathAnchor.checkedAndroidPath(File(root,MARKER))
        require(marker.parentFile!!.isDirectory || marker.parentFile!!.mkdirs())
        Files.newOutputStream(marker.toPath(),StandardOpenOption.CREATE_NEW).use{it.write((auth.digest+"\n").toByteArray())}
        RuntimeFileClone.sync(marker)
    }
    fun requireInstalled(app:Context,root:File){
        val auth=authorize(app)
        val marker=RecoveryPathAnchor.checkedAndroidPath(File(root,MARKER))
        require(marker.isFile && marker.length()==65L && marker.readText()==auth.digest+"\n"){"R545_SIGNED_NDK30_GENERATION_REQUIRED"}
        require(File(root,"$PREFIX/assembly.json").isFile)
    }
}
