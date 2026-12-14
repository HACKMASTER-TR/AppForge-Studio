package com.appforge.studio.build

import android.content.Context
import android.content.pm.PackageManager
import com.appforge.studio.BuildConfig
import com.appforge.studio.terminal.LinuxArchitecture
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID

/** Narrow, explicitly approved repair of incomplete diagnostic owners.
 * The sole cross-APK bridge is the observed R559 interrupted stage. Its
 * original journal and observed-input plan remain byte-for-byte intact. */
internal object R560InterruptedRecovery {
    internal const val SOURCE_STAGE="stage-e9181d7e-3715-4fd7-ada9-f8804373441f"
    internal const val SOURCE_APK="49832fb91cdd8fb2a1f09ebc91df251d1200b7ddd28a3cae91d6c13ab3725449"
    private const val SIGNER="f04693e62080489f41554ff357bab0789bf87b864aa8c5a9927279667de9d91b"
    private val nf=LinkOption.NOFOLLOW_LINKS
    internal fun requireBridge(old:R549UpdateTransaction.Record,current:R549UpdateTransaction.Identity){
        require(old.stage==SOURCE_STAGE && old.identity.apk==SOURCE_APK &&
            current.apk!=SOURCE_APK && current.copy(apk=SOURCE_APK)==old.identity &&
            old.completed==R548EngineSpec.installOrder.takeWhile{it!=OfflineModuleId.RUST_ANDROID_NDK}){
            "R560_EXACT_R559_INTERRUPTED_IDENTITY_REQUIRED"
        }
    }
    /** One further bridge for the reported fully prepared, interrupted matrix stage.
     * Does not authorize a general cross-APK upgrade or rewrite a prior journal. */
    internal fun requireCompleteBridge(original:R549UpdateTransaction.Record,old:R549UpdateTransaction.Record,current:R549UpdateTransaction.Identity){
        require(original.stage==SOURCE_STAGE && original.identity.apk==SOURCE_APK && old.stage==original.stage &&
            old.identity.copy(apk=SOURCE_APK)==original.identity && old.completed==R548EngineSpec.installOrder &&
            (original.completed==old.completed || original.completed==R548EngineSpec.installOrder.takeWhile{it!=OfflineModuleId.RUST_ANDROID_NDK}) &&
            current.apk!=old.identity.apk && current.apk!=SOURCE_APK && current.copy(apk=old.identity.apk)==old.identity){
            "R562_EXACT_COMPLETE_INTERRUPTED_STAGE_REQUIRED"
        }
    }
    private fun requireNotSelected(home:File){
        val family=requireNotNull(home.parentFile)
        for(state in listOf(R540SelectionStore(family).read(),R540SelectionStore(family,rehearsal=true).read()))
            require(state.current?.stage!=home.name && state.previous?.stage!=home.name){"R560_SELECTED_STAGE_PROTECTED"}
    }
    @Suppress("DEPRECATION")
    internal fun rebindIfNeeded(app:Context,stage:R540MigrationStage,current:R549UpdateTransaction.Identity,check:()->Unit={}){
        require(BuildConfig.DEBUG)
        val home=stage.checkedHome(app)
        val observed=R549UpdateTransaction.read(home)?:return
        if(observed.identity==current)return
        RuntimeMutationLock.acquire(requireNotNull(home.parentFile)).use{
            check()
            val old=requireNotNull(R549UpdateTransaction.read(home))
            val complete=old.completed==R548EngineSpec.installOrder
            if(complete){
                require(!R549UpdateTransaction.completeRecoveryActive(home))
                requireCompleteBridge(requireNotNull(R549UpdateTransaction.readOriginal(home)),old,current)
            }else{
                require(!R549UpdateTransaction.recoveryActive(home))
                requireBridge(old,current)
            }
            requireNotSelected(home)
            require(R549MixedGeneration.read(home)==null && R549GenerationReferences.read(home)==null &&
                R549ReferenceResolver.readReport(home)==null){"R560_EXISTING_EVIDENCE_PROTECTED"}
            val signing=requireNotNull(app.packageManager.getPackageInfo(app.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES).signingInfo)
            val signer=signing.apkContentsSigners.single()
            require(R525Digest.hex(MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()))==SIGNER){"R560_ORIGINAL_SIGNER_REQUIRED"}
            val prior=requireNotNull(R549EngineInputPlan.read(home,old.identity))
            val next=R549EngineInputPlan.capture(app,current,check)
            require(prior.copy(apk=current.apk)==next){"R560_OBSERVED_INPUTS_CHANGED"}
            for(spec in R548EngineSpec.all){
                check()
                if(spec.boundary==R548EngineSpec.Boundary.SEALED_GUEST)
                    R549MixedGeneration.requireNotReferenced(home,spec.id)
                if(spec.id in old.completed){
                    val ready=if(spec.boundary==R548EngineSpec.Boundary.SEALED_GUEST)
                        IsolatedModuleInstallerV3.ready(app,spec.id,migrationStage=stage)
                    else OfflineBuildPackManager.moduleReady(app,spec.id)
                    require(ready){"R560_RECOVERY_COMPLETED_OWNER_INVALID:"+spec.id.name}
                }
            }
            check()
            require(R549UpdateTransaction.read(home)==old && R549EngineInputPlan.read(home,old.identity)==prior)
            require(R549UpdateTransaction.identity(app,check)==current)
            requireNotSelected(home)
            if(complete)R549UpdateTransaction.rebindCompleteRecovery(home,old,current)
            else R549UpdateTransaction.rebindRecovery(home,old,current)
            require(R549EngineInputPlan.read(home,current)==next)
        }
    }
    internal fun preserve(app:Context,stage:R540MigrationStage,owner:OfflineModuleId,check:()->Unit={}){
        require(BuildConfig.DEBUG && R548EngineSpec.get(owner).boundary==R548EngineSpec.Boundary.SEALED_GUEST)
        val home=stage.checkedHome(app)
        RuntimeMutationLock.acquire(requireNotNull(home.parentFile)).use{
            check()
            requireNotSelected(home)
            stage.requireUnselected(app)
            R549UpdateTransaction.requireOwnerMutable(home,owner)
            R549MixedGeneration.requireNotReferenced(home,owner)
            require(R549MixedGeneration.read(home)?.refs?.none{it.owner==owner}!=false)
            val journal=requireNotNull(R549UpdateTransaction.read(home))
            require(journal.completed.size<R548EngineSpec.installOrder.size &&
                R548EngineSpec.installOrder[journal.completed.size]==owner){"R560_NEXT_OWNER_REQUIRED"}
            require(IsolatedModuleInstallerV3.hasProtectedCandidate(app,owner,stage))
            val arch=requireNotNull(LinuxArchitecture.fromAndroidAbis(android.os.Build.SUPPORTED_ABIS.toList()))
            val generation=R540PathStableGeneration.open(home,owner,arch)
            require(generation.preservationRecordState()=="PREPARING"){"R560_VERIFIED_OR_UNKNOWN_OWNER_PROTECTED"}
            val base=RecoveryPathAnchor.checkedAndroidPath(File(home,"isolated-modules-v1/"+owner.name.lowercase(java.util.Locale.ROOT)))
            // Retain the existing opaque quarantine namespace so every old
            // GC, census and retirement gate also protects non-Expo repairs.
            // The original owner identity remains inside its untouched record.
            val dst=RecoveryPathAnchor.checkedAndroidPath(File(home,"r545-expo-quarantine-"+UUID.randomUUID()))
            require(Files.isDirectory(base.toPath(),nf) && !Files.exists(dst.toPath(),nf))
            require(home.usableSpace>=16L*1024*1024*1024){"R560_REPAIR_FREE_SPACE"}
            check()
            requireNotSelected(home)
            R549UpdateTransaction.requireOwnerMutable(home,owner)
            require(R549UpdateTransaction.read(home)==journal)
            Files.move(base.toPath(),dst.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(requireNotNull(base.parentFile),true)
            RuntimeFileClone.sync(home,true)
            require(!Files.exists(base.toPath(),nf) && Files.isDirectory(dst.toPath(),nf))
        }
    }
}
