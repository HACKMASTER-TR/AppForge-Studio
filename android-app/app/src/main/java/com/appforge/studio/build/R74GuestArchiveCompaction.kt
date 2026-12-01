package com.appforge.studio.build

import android.content.Context
import android.os.Build
import com.appforge.studio.terminal.LinuxArchitecture
import com.appforge.studio.terminal.LinuxDistribution
import com.appforge.studio.terminal.LinuxRuntimeLayout
import java.io.File

/** Explicit, journaled compaction of the 28 R73-reviewed paths. No tool binaries or rollback data. */
internal object R74GuestArchiveCompaction {
    data class Row(val id:OfflineModuleId,val removed:Int,val bytes:Long,val ready:Boolean)
    data class Report(val rows:List<Row>,val freeBefore:Long,val freeAfter:Long)
    fun compact(app:Context,canceled:()->Unit={},progress:(Int,Int)->Unit={_,_->}):Report {
        val home=RecoveryPathAnchor.androidPlatformPath(app.noBackupFilesDir)
        RecoveryPathAnchor.check(home)
        require(LinuxArchitecture.fromAndroidAbis(Build.SUPPORTED_ABIS.toList())==LinuxArchitecture.ARM64)
        val central=File(home,R70SharedArchives.DIRECTORY)
        RecoveryPathAnchor.check(central);require(central.isDirectory)
        val pins=R70SharedArchives.pins(app).associateBy{it.name}
        val plan=R73GuestArchiveReview.plannedNames()
        val rows=mutableListOf<Row>()
        val freeBefore=home.usableSpace
        // No other app-managed runtime mutation may run under the caller's lease.
        for((id,names) in plan) {
            canceled()
            val root=LinuxRuntimeLayout(File(home,"isolated-modules-v1/"+id.name.lowercase(java.util.Locale.ROOT)+"/rootfs"),
                LinuxDistribution.UBUNTU,LinuxArchitecture.ARM64).rootfsDirectory
            fun verify(){require(IsolatedModuleInstallerV3.ready(app,id,allowArchiveCompaction=true)){"R74_NOT_READY:"+id.name}}
            verify()
            val result=RuntimeGenerationStore(root).compactInstallArchives(names.map{pins.getValue(it)},central,
                verify={verify()},canceled=canceled)
            val ready=IsolatedModuleInstallerV3.ready(app,id)
            require(ready){"R74_FINAL_NOT_READY:"+id.name}
            rows.add(Row(id,result.first,result.second,ready))
            progress(rows.size,plan.size)
        }
        return Report(rows,freeBefore,home.usableSpace)
    }
}
