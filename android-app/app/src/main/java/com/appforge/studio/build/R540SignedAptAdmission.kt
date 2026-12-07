package com.appforge.studio.build

import android.content.Context
import java.io.File
import java.nio.file.Files

/**
 * Explicit candidate-only R2 admission. Uses the actual pinned Ed25519 policy
 * and private content-addressed cache. No downloading or production authority.
 * Callers own the stage mutation lease; never pass an active legacy root.
 */
internal object R540SignedAptAdmission {
    fun plan(context:Context,owner:OfflineModuleId):V9SelectiveR2ModuleCache.SignedSelection{
        val release=V9R2ReleaseStore.load(context)
        val family=when(owner){
            OfflineModuleId.RUST->OfflineModuleId.PYTHON_ANDROID
            OfflineModuleId.RUST_ANDROID_NDK->OfflineModuleId.EXPO_REACT_NATIVE
            else->owner
        }
        return V9SelectiveR2ModuleCache.signedPlan(context,release.manifest,release.signature,
            release.sequence,setOf(family),"arm64",r540NodeAtomic=true)
    }
    fun seed(context:Context,root:File,owner:OfflineModuleId):V9SelectiveR2ModuleCache.SignedSelection{
        val plan=seedCached(context,root,owner)
        requireStaged(root,plan)
        return plan
    }

    /** Actual installer acquires signed indexes via the existing broker after
     * cache admission; full verification remains mandatory after update. */
    fun seedCached(context:Context,root:File,owner:OfflineModuleId):V9SelectiveR2ModuleCache.SignedSelection{
        RecoveryPathAnchor.check(root)
        require(root.isDirectory)
        val plan=plan(context,owner)
        val before=V9SelectiveR2ModuleCache.status(context,plan)
        require(before.missing.isEmpty() && before.existing.size==plan.objects.size &&
            before.existingBytes==plan.objects.sumOf{it.bytes}){"R540_SIGNED_APT_CACHE_INCOMPLETE"}
        val result=V9R2AptInstallReuse.seedForDebug(context,root,owner,r540NodeAtomic=true)
        require(result.missing==0 && result.available==plan.selection.packages.size &&
            result.verifiedBytes==plan.selection.totalBytes){"R540_SIGNED_APT_SEED_INCOMPLETE"}
        requireObjects(root,plan)
        return plan
    }
    /** Signed metadata inputs and every deb must match before the guest is launched. */
    fun requireStaged(root:File,plan:V9SelectiveR2ModuleCache.SignedSelection){
        requireObjects(root,plan)
        val lists=File(root,"opt/appforge-device/apt-snapshot-v1/arm64-"+AptModuleLocks.SNAPSHOT+"/lists")
        RecoveryPathAnchor.check(lists)
        AptModuleLocks.reviewPinnedMetadata(lists,"arm64")
    }
    private fun requireObjects(root:File,plan:V9SelectiveR2ModuleCache.SignedSelection){
        val store=File(root,"opt/appforge-device/apt-snapshot-v1/arm64-"+AptModuleLocks.SNAPSHOT)
        val lists=File(store,"lists")
        val archives=File(store,"archives")
        RecoveryPathAnchor.check(lists);RecoveryPathAnchor.check(archives)
        for(obj in plan.objects){
            val file=if(obj.kind=="deb")File(archives,obj.sha256+".deb")
                else {
                    require(obj.kind=="InRelease")
                    requireNotNull(lists.listFiles()).filter{it.name.endsWith("_InRelease") &&
                        !Files.isSymbolicLink(it.toPath()) && it.isFile &&
                        it.length()==obj.bytes && VerifiedModuleDownload.sha(it)==obj.sha256}.single()
                }
            RecoveryPathAnchor.check(file)
            require(file.isFile && file.length()==obj.bytes &&
                VerifiedModuleDownload.sha(file)==obj.sha256){"R540_SIGNED_APT_OBJECT_MISMATCH:"+obj.sha256}
        }
    }
}
