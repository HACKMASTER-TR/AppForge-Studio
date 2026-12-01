package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.terminal.LinuxArchitecture
import com.appforge.studio.terminal.LinuxDistribution
import com.appforge.studio.terminal.LinuxRuntimeLayout
import java.io.File

/** Only the exact R78C physical incident is authorized. */
internal object R78DTmpRecovery {
    fun run(app:Context,canceled:()->Unit={}):String {
        val home=RecoveryPathAnchor.androidPlatformPath(app.noBackupFilesDir)
        RecoveryPathAnchor.check(home)
        val root=LinuxRuntimeLayout(File(home,"isolated-modules-v1/android_core/rootfs"),
            LinuxDistribution.UBUNTU,LinuxArchitecture.ARM64).rootfsDirectory
        val store=RuntimeGenerationStore(root)
        val r=store.quarantineProvenTmp(R78CTmpProof.EXPECTED,R78CTmpProof.OBSERVED,2463L,
            verify={require(IsolatedModuleInstallerV3.ready(app,OfflineModuleId.ANDROID_CORE,allowTmpRecovery=true))},canceled=canceled)
        store.reviewArchiveSeal(canceled)
        require(IsolatedModuleInstallerV3.ready(app,OfflineModuleId.ANDROID_CORE))
        return buildString {
            appendLine("AppForge R78D — exact seal recovery")
            appendLine("ANDROID_CORE READY=true SEAL=PASS")
            appendLine("ORIGINAL_SEAL="+r.originalSeal)
            appendLine("QUARANTINED=1 BYTES="+r.bytes+" RESUMED="+r.resumed)
            appendLine("RESEAL=NO; DELETE=NO; RETAINED_FILE=VERIFIED; ROLLBACK_COPIES_UNCHANGED=YES")
        }
    }
}
