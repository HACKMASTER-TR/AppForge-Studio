package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.terminal.LinuxArchitecture
import com.appforge.studio.terminal.LinuxDistribution
import com.appforge.studio.terminal.LinuxRuntimeLayout
import java.io.File

internal object R78BSealReview {
    fun report(app:Context,canceled:()->Unit={},progress:(Int,Int)->Unit={_,_->}):String {
        val home=RecoveryPathAnchor.androidPlatformPath(app.noBackupFilesDir)
        RecoveryPathAnchor.check(home)
        var pass=0
        return buildString {
            appendLine("AppForge R78B — generation seal diagnosis")
            for((n,id) in R76AptStorageReview.owners.withIndex()) {
                canceled()
                val root=LinuxRuntimeLayout(File(home,"isolated-modules-v1/"+id.name.lowercase(java.util.Locale.ROOT)+"/rootfs"),
                    LinuxDistribution.UBUNTU,LinuxArchitecture.ARM64).rootfsDirectory
                val ready=IsolatedModuleInstallerV3.ready(app,id)
                try {
                    val d=RuntimeGenerationStore(root).diagnoseSeal(canceled)
                    if(d.matches)pass++
                    appendLine(id.name+" READY="+ready+" SEAL="+(if(d.matches)"PASS" else "MISMATCH")+" ENTRIES="+d.entries+" NEWER_HINTS="+d.newer)
                    if(!d.matches) {
                        appendLine("EXPECTED="+d.expected+" ACTUAL="+d.actual)
                        appendLine("AREAS="+d.areas.entries.joinToString(","){it.key+":"+it.value})
                        appendLine("KNOWN_PATH_HINTS="+d.knownPaths.joinToString(","))
                    }
                } catch(e:kotlinx.coroutines.CancellationException){throw e}
                  catch(e:Exception){appendLine(id.name+" READY="+ready+" SEAL=ERROR TYPE="+e.javaClass.simpleName)}
                progress(n+1,R76AptStorageReview.owners.size)
            }
            appendLine("SEAL_PASS="+pass+"/7")
            appendLine("READ_ONLY=YES; RESEAL=NO; DELETE=NO; HISTORICAL_FILE_MANIFEST=UNAVAILABLE; TIMESTAMPS=HINT_ONLY")
        }
    }
}
