package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.BuildConfig
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * R540 staging capability, never used by normal project dispatch.
 * All candidate roots are new private directories. The active isolation tree,
 * original R87 catalog and existing rollback generations are never renamed.
 * A failed candidate is retained; this class deliberately has no publish API.
 */
internal class R540MigrationStage private constructor(private val home:File) {
    fun checkedHome(context:Context):File {
        val appHome=RecoveryPathAnchor.checkedAndroidPath(context.applicationContext.noBackupFilesDir)
        val parent=File(appHome,"r540-migration-v1")
        RecoveryPathAnchor.check(home)
        require(home.isDirectory && home.absoluteFile.parentFile==parent &&
            home.name.matches(Regex("stage-[0-9a-f-]{36}"))){"R540_STAGE_PATH_INVALID"}
        require(Files.isDirectory(parent.toPath(),LinkOption.NOFOLLOW_LINKS))
        return home
    }

    companion object {
        internal val order=listOf(OfflineModuleId.FAST_HTML,OfflineModuleId.LINUX_RUNTIME,
            OfflineModuleId.ANDROID_CORE,OfflineModuleId.NODE_WEB,OfflineModuleId.PYTHON_ANDROID,
            OfflineModuleId.EXPO_REACT_NATIVE,OfflineModuleId.RUST,OfflineModuleId.RUST_ANDROID_NDK,
            OfflineModuleId.WINDOWS_PORTABLE,OfflineModuleId.WINDOWS_NATIVE)

        private fun create(context:Context):R540MigrationStage {
            val appHome=RecoveryPathAnchor.checkedAndroidPath(context.applicationContext.noBackupFilesDir)
            val parent=File(appHome,"r540-migration-v1")
            RecoveryPathAnchor.check(parent)
            if(!parent.exists())require(parent.mkdir())
            require(Files.isDirectory(parent.toPath(),LinkOption.NOFOLLOW_LINKS))
            val home=File(parent,"stage-"+UUID.randomUUID())
            RecoveryPathAnchor.check(home)
            require(home.mkdir()){"R540_STAGE_CREATE_FAILED"}
            return R540MigrationStage(home)
        }

        /**
         * Staging only: explicit module-center consent is mandatory. The UI must
         * not expose this until the release catalog and full-matrix gates exist.
         * Shared pinned archive caches may acquire verified objects, but no
         * active module receives a new root or receipt from this operation.
         */
        suspend fun prepareAll(context:Context,userApproved:Boolean,sdkConsent:Boolean,
            control:DownloadControl=DownloadControl(),onProgress:(ModuleProgress)->Unit={}):R540MigrationStage {
            check(BuildConfig.DEBUG && userApproved && sdkConsent){"R540_EXPLICIT_CONSENT_REQUIRED"}
            require(order.size==10 && order.toSet()==OfflineModules.all.map{it.id}.toSet())
            val app=context.applicationContext
            val job=currentCoroutineContext()
            return BuildModuleUsage.mutationLease().use {
                job.ensureActive();control.checkpoint()
                // Verify the original signed APT release before creating a candidate.
                // This is not evidence of a new R540 distribution being published.
                V9R2ReleaseStore.load(app)
                val candidate=create(app)
                for(id in order) {
                    job.ensureActive();control.checkpoint()
                    if(id==OfflineModuleId.FAST_HTML || id==OfflineModuleId.WINDOWS_PORTABLE) {
                        // Existing bundled/host versions only; no claim of latest-version acceptance.
                        require(OfflineBuildPackManager.moduleReady(app,id)){"R540_EXISTING_BUNDLED_OR_HOST_NOT_READY_"+id.name}
                    } else {
                        IsolatedModuleInstallerV3.installSelected(app,id,sdkConsent,control,
                            migrationStage=candidate,onProgress=onProgress)
                        require(IsolatedModuleInstallerV3.ready(app,id,migrationStage=candidate)){"R540_CANDIDATE_NOT_READY_"+id.name}
                    }
                }
                candidate // not ACTIVE, not a full offline acceptance result
            }
        }
    }
}
