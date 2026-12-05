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

    suspend fun fetch(context:Context,userApproved:Boolean,control:DownloadControl,
        progress:(Long,Long)->Unit={_,_->}):Int {
        check(userApproved){"R540_EXPLICIT_CONSENT_REQUIRED"}
        val app=context.applicationContext
        val job=currentCoroutineContext()
        val rows=plan(app)
        return BuildModuleUsage.mutationLease().use {
            DownloadNetwork.configure(app)
            DownloadNetwork.prepareJournal()
            VerifiedArtifactCache.configure(app.noBackupFilesDir,OfflineBuildPackManager.runtimeRootfs(app)?.parentFile)
            val cache=R70SharedArchives.directory(app.noBackupFilesDir)
            var done=0L
            for(row in rows) {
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
}
