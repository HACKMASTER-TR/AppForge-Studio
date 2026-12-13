package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.BuildConfig
import com.appforge.studio.terminal.LinuxArchitecture
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Explicit diagnostic recovery of only a failed Expo58 owner.
 * The opaque quarantined root is never executable or used as a source of
 * dependencies. Its absolute PRoot links may no longer resolve as before.
 * Do not delete, re-seal, or resume a partially mutated root.
 */
internal object R545ExpoRetry {
    private val nf=LinkOption.NOFOLLOW_LINKS
    fun preserveInterrupted(app:Context,stage:R540MigrationStage,check:()->Unit={}):Boolean{
        require(BuildConfig.DEBUG)
        val home=stage.checkedHome(app)
        val owner=OfflineModuleId.EXPO_REACT_NATIVE
        RuntimeMutationLock.acquire(requireNotNull(home.parentFile)).use{
            check()
            stage.requireUnselected(app)
            R549MixedGeneration.requireNotReferenced(home,owner)
            require(R549MixedGeneration.read(home)?.refs?.none{it.owner==owner}!=false){"R549_REFERENCED_OWNER_READ_ONLY"}
            if(IsolatedModuleInstallerV3.ready(app,owner,migrationStage=stage))return false
            R549UpdateTransaction.requireOwnerMutable(home,owner)
            val base=RecoveryPathAnchor.checkedAndroidPath(File(home,"isolated-modules-v1/expo_react_native"))
            if(!Files.exists(base.toPath(),nf))return false
            val generation=R540PathStableGeneration.open(home,owner,LinuxArchitecture.ARM64)
            val recordState=generation.preservationRecordState()
            // An obsolete sealed Expo54 generation has no Expo58 native proof.
            // Preserve it rather than changing its receipt or reusing its files.
            // A current Expo58 proof with a failing readiness check is an
            // integrity investigation, not permission to replace that owner.
            if(recordState=="VERIFIED"){
                val currentProof=runCatching{R545ExpoCandidateInputs.requireNativeBuild(generation.root)}.isSuccess
                require(!currentProof){"R547_EXPO_VERIFIED_CURRENT_PROOF_NOT_READY"}
            }
            // PREPARING may have stopped before all seven inputs were copied.
            // Nothing from this namespace is admitted to the replacement.
            check()
            val dst=RecoveryPathAnchor.checkedAndroidPath(File(home,"r545-expo-quarantine-"+UUID.randomUUID()))
            require(Files.isDirectory(base.toPath(),nf) && !Files.exists(dst.toPath(),nf))
            stage.requireUnselected(app)
            R549UpdateTransaction.requireOwnerMutable(home,owner)
            Files.move(base.toPath(),dst.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(requireNotNull(base.parentFile),true)
            RuntimeFileClone.sync(home,true)
            require(!Files.exists(base.toPath(),nf) && Files.isDirectory(dst.toPath(),nf))
            return true
        }
    }
}
