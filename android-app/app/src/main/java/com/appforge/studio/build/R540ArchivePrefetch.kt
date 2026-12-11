package com.appforge.studio.build

import android.content.Context
import android.os.Build
import com.appforge.studio.BuildConfig
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import org.json.JSONObject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

/** APK-pinned ARM64 delta only. Not an installer manifest, and never activates
 * a module. The debug APK's original signature protects these immutable pins.
 * APT admission remains independently subject to the existing signed release. */
internal object R540ArchivePrefetch {
    private const val ASSET="r540/arm64-stage-plan.json"
    private const val MAX=256L*1024*1024
    private const val TOTAL=447753102L
    private val names=setOf("OpenJDK17U-jdk_aarch64_linux_hotspot_17.0.21.1_2.tar.gz",
        "node-v26.14.0-linux-arm64.tar.xz","npm-12.2.3.tgz",
        "rustc-1.100.1-aarch64-unknown-linux-gnu.tar.xz","cargo-1.100.1-aarch64-unknown-linux-gnu.tar.xz",
        "rust-std-1.100.1-aarch64-unknown-linux-gnu.tar.xz","rust-std-1.100.1-wasm32-unknown-unknown.tar.xz",
        "rust-std-1.100.1-aarch64-linux-android.tar.xz","cmake-4.5.1-linux-aarch64.tar.gz","ninja-linux-aarch64.zip")
    internal data class Row(val name:String,val sha:String,val bytes:Long)
    internal fun plan(app:Context):List<Row> {
        check(BuildConfig.DEBUG && Build.SUPPORTED_ABIS.contains("arm64-v8a")){"R540_ARM64_DEBUG_REQUIRED"}
        val obj=JSONObject(app.assets.open(ASSET).bufferedReader().use{it.readText()})
        require(obj.getInt("schema")==1 && obj.getString("bucket")=="appforge-packages-staging" &&
            !obj.getBoolean("productionEligible") && !obj.getBoolean("installerManifest"))
        val rows=obj.getJSONArray("objects")
        require(rows.length()==10)
        val pins=R70SharedArchives.pins(app).groupBy{it.sha}
        val result=(0 until rows.length()).map{ i->
            val r=rows.getJSONObject(i)
            val sha=r.getString("sha256")
            val name=r.getString("file")
            val bytes=r.getLong("bytes")
            require(sha.matches(Regex("[a-f0-9]{64}")) && bytes in 1..MAX)
            require(r.getString("key")=="objects/sha256/"+sha.substring(0,2)+"/"+sha)
            val expectedName=if(name.startsWith("OpenJDK17U-"))"temurin-jdk17-aarch64.tar.gz" else name
            require(pins[sha].orEmpty().any{it.name==expectedName && (it.bytes==null || it.bytes==bytes)}){"R540_INSTALLER_PIN_MISMATCH"}
            Row(name,sha,bytes)
        }
        require(result.map{it.name}.toSet()==names && result.map{it.sha}.distinct().size==10 && result.sumOf{it.bytes}==TOTAL)
        return result
    }

    /** No download, creation, repair or trust fallback. Called under the mutation lease
     * before a fresh candidate is created or a preserved one is resumed. */
    internal fun requireVerified(context:Context,canceled:()->Unit={}) {
        val app=context.applicationContext
        val rows=plan(app)
        val cache=File(RecoveryPathAnchor.checkedAndroidPath(app.noBackupFilesDir),R70SharedArchives.DIRECTORY)
        RecoveryPathAnchor.check(cache)
        for(row in rows) {
            canceled()
            val file=R70SharedArchives.objectFile(cache,row.sha)
            require(VerifiedArtifactCache.matches(file,row.sha,row.bytes,MAX)){"R540_VERIFIED_ARCHIVE_REQUIRED"}
        }
    }

    /** For staged installation only, refuse an upstream fallback for a delta pin. */
    internal fun requireIfDelta(app:Context,sha:String,source:File):Boolean {
        val row=plan(app).singleOrNull{it.sha==sha} ?: return false
        require(VerifiedArtifactCache.matches(source,row.sha,row.bytes,MAX)){"R540_VERIFIED_ARCHIVE_REQUIRED"}
        return true
    }

    /** Static archive closure, not a claim of Maven/npm/SDK dependency closure.
     * Called only inside the explicit unified preparation mutation lease. */
    internal fun requirePinned(source:File,sha:String,bytes:Long?=null,maxBytes:Long=2L*1024*1024*1024) {
        require(VerifiedArtifactCache.matches(source,sha,bytes,maxBytes)){
            "R540_PINNED_ARCHIVE_REQUIRED:"+sha
        }
    }

    suspend fun fetch(context:Context,userApproved:Boolean,control:DownloadControl,
        onStep:(String)->Unit={},progress:(Long,Long)->Unit={_,_->}):Int {
        check(userApproved){"R540_EXPLICIT_CONSENT_REQUIRED"}
        val app=context.applicationContext
        val job=currentCoroutineContext()
        onStep("DELTA_PLAN")
        val rows=plan(app)
        onStep("DELTA_LEASE")
        return BuildModuleUsage.mutationLease().use {
            onStep("DELTA_CACHE")
            DownloadNetwork.configure(app)
            DownloadNetwork.prepareJournal()
            VerifiedArtifactCache.configure(app.noBackupFilesDir,OfflineBuildPackManager.runtimeRootfs(app)?.parentFile)
            val cache=R70SharedArchives.directory(app.noBackupFilesDir)
            var done=0L
            for((index,row) in rows.withIndex()) {
                onStep("DELTA_OBJECT_"+(index+1))
                job.ensureActive();control.checkpoint()
                val selected=R70SharedArchives.objectFile(cache,row.sha)
                // A retained CAS source must be verified in place, not replaced.
                if(Files.exists(selected.toPath(),LinkOption.NOFOLLOW_LINKS)) {
                    require(VerifiedArtifactCache.matches(selected,row.sha,row.bytes,MAX)){"R540_EXISTING_ARCHIVE_INVALID"}
                } else {
                    val destination=File(cache,row.sha+".archive")
                    RecoveryPathAnchor.check(destination)
                    V9R2ObjectTransfer.downloadBounded(destination,row.sha,row.bytes,
                        canceled={ !job.isActive || control.request!=DownloadControl.Request.NONE },
                        maxObjectBytes=MAX,progress={part,_->progress(done+part,TOTAL)})
                    require(VerifiedArtifactCache.matches(destination,row.sha,row.bytes,MAX)){"R540_ARCHIVE_VERIFY_FAILED"}
                }
                done+=row.bytes
                progress(done,TOTAL)
            }
            rows.size
        }
    }

    /** Fixed rootfs and frozen PyO3 inputs are acquired only before candidate creation. */
    internal suspend fun prepareRootfsAndPyo3(app:Context,control:DownloadControl,
        progress:(ModuleProgress)->Unit) {
        val job=currentCoroutineContext()
        DownloadNetwork.configure(app)
        DownloadNetwork.prepareJournal()
        val arch=requireNotNull(com.appforge.studio.terminal.LinuxArchitecture.fromAndroidAbis(Build.SUPPORTED_ABIS.toList()))
        val manifest=requireNotNull(com.appforge.studio.terminal.LinuxRuntimeManifestRegistry.find(
            com.appforge.studio.terminal.LinuxDistribution.UBUNTU,arch))
        job.ensureActive();control.checkpoint()
        com.appforge.studio.terminal.VerifiedLinuxRootfsInstaller(app).prepareVerifiedCache(manifest,
            canceled={ !job.isActive || control.request!=DownloadControl.Request.NONE },
            progress={progress(it.copy(acquisitionPending=true))})
        R508Pyo3Seed.acquire(app,java.util.UUID.randomUUID().toString(),
            canceled={ !job.isActive || control.request!=DownloadControl.Request.NONE },
            checkpoint={job.ensureActive();control.checkpoint()},progress=progress,preserveInvalid=true)
        require(R508Pyo3Seed.ready(app)){"R540_PYO3_REQUIRED"}
    }

    // The signed legacy APT catalogue covers these five base module families;
    // Rust shares Python and Rust Android shares Expo via the existing resolver.
    private val aptFamilies=setOf(OfflineModuleId.ANDROID_CORE,OfflineModuleId.NODE_WEB,
        OfflineModuleId.PYTHON_ANDROID,OfflineModuleId.EXPO_REACT_NATIVE,OfflineModuleId.WINDOWS_NATIVE)

    internal suspend fun prepareSignedApt(app:Context,control:DownloadControl,progress:(ModuleProgress)->Unit) {
        val job=currentCoroutineContext()
        val operation=java.util.UUID.randomUUID().toString()
        val release=V9R2ReleaseStore.load(app)
        val arch=requireNotNull(com.appforge.studio.terminal.LinuxArchitecture.fromAndroidAbis(Build.SUPPORTED_ABIS.toList()))
        val plan=V9SelectiveR2ModuleCache.signedPlan(app,release.manifest,release.signature,
            release.sequence,aptFamilies,arch.distroArchitecture,r540NodeAtomic=true)
        job.ensureActive();control.checkpoint()
        // Inspect first: refuse corrupt existing objects rather than quarantine or replace them.
        val before=V9SelectiveR2ModuleCache.status(app,plan)
        if(before.missing.isNotEmpty()) {
            DownloadNetwork.configure(app)
            DownloadNetwork.prepareJournal()
            V9SelectiveR2ModuleCache.fetchSelectedWithConsent(app,release.manifest,release.signature,
                release.sequence,aptFamilies,arch.distroArchitecture,true,
                canceled={ !job.isActive || control.request!=DownloadControl.Request.NONE },
                onProgress={i,total,done,bytes->
                    progress(ModuleProgress(OfflineModuleId.LINUX_RUNTIME,operation,ModulePhase.DOWNLOADING,
                        bytesDownloaded=done,bytesTotal=bytes,detail="R540 APT $i/$total",acquisitionPending=true))
                })
        }
        job.ensureActive();control.checkpoint()
        require(V9SelectiveR2ModuleCache.status(app,plan).missing.isEmpty()){"R540_SIGNED_APT_REQUIRED"}
    }

    internal fun requireSignedApt(app:Context,release:V9R2ReleaseStore.Bundle,
        selected:Set<OfflineModuleId>,architecture:String) {
        val plan=V9SelectiveR2ModuleCache.signedPlan(app,release.manifest,release.signature,
            release.sequence,selected,architecture,r540NodeAtomic=true)
        require(V9SelectiveR2ModuleCache.status(app,plan).missing.isEmpty()){"R540_SIGNED_APT_REQUIRED"}
    }

    /** Acquire remaining reviewed static pins before creating any candidate root.
     * The ten delta pins are local-only; damaged retained objects are never replaced. */
    internal suspend fun prepareAdditionalPins(app:Context,control:DownloadControl,
        progress:(ModuleProgress)->Unit) {
        val job=currentCoroutineContext()
        val operation=java.util.UUID.randomUUID().toString()
        DownloadNetwork.configure(app)
        DownloadNetwork.prepareJournal()
        VerifiedArtifactCache.configure(app.noBackupFilesDir,OfflineBuildPackManager.runtimeRootfs(app)?.parentFile)
        val root=R70SharedArchives.directory(app.noBackupFilesDir)
        val delta=plan(app).map{it.sha}.toSet()
        val order=R540MigrationStage.order
        val android=R68PinnedAndroidArchives.plan(
            app.assets.open("device-build/verified-toolchain-sources-v4.json").bufferedReader().use{it.readText()},
            order,Build.SUPPORTED_ABIS.contains("arm64-v8a")) + R543AndroidCore.archives + R545ExpoCandidateInputs.gradleArchive
        val demands=android.map{R548ArchiveDemand.Request(OfflineModuleId.ANDROID_CORE,it.name,it.url,it.sha256,it.bytes,2L*1024*1024*1024,true)}+
            order.flatMap{id->IsolatedModuleInstallerV3.toolArchives(app,id).map{
                R548ArchiveDemand.Request(id,it.name,it.url,it.sha256,null,1024L*1024*1024,false)
            }}
        // Keep exactly the admitted static archive scope; one acquisition and
        // verification per digest. Do not infer new authorization from an alias.
        for(pin in R548ArchiveDemand.coalesce(demands)) {
            job.ensureActive();control.checkpoint()
            val source=R70SharedArchives.objectFile(root,pin.sha)
            if(pin.sha !in delta && !Files.exists(source.toPath(),LinkOption.NOFOLLOW_LINKS)) {
                val report:(ModuleProgress)->Unit={progress(it.copy(acquisitionPending=true))}
                val canceled={!job.isActive || control.request!=DownloadControl.Request.NONE}
                if(pin.redirect)VerifiedModuleDownload.download(pin.url,pin.sha,source,pin.owner,operation,
                    canceled=canceled,open={ModuleArtifactBroker.Companion.RedirectConnection(it)},
                    progress=report,maxBytes=pin.maxBytes,expectedBytes=pin.bytes)
                else VerifiedModuleDownload.download(pin.url,pin.sha,source,pin.owner,operation,
                    canceled=canceled,progress=report,maxBytes=pin.maxBytes,expectedBytes=pin.bytes)
            }
            requirePinned(source,pin.sha,pin.bytes,pin.maxBytes)
        }
    }
}
