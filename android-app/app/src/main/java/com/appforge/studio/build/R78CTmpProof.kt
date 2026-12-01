package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.terminal.LinuxArchitecture
import com.appforge.studio.terminal.LinuxDistribution
import com.appforge.studio.terminal.LinuxRuntimeLayout
import java.io.File

/** Bounded proof for the observed Android Core incident. No filesystem writes. */
internal object R78CTmpProof {
    const val EXPECTED="3483f8f6a75500a0c9acdc72ecc61bd53b2d49faa57f3a4e60d3c3a6b25454f0"
    const val OBSERVED="1b2bac2bbe2bf05614296aace8ccf4a4fe96dcccf590c37904249da73e30d053"
    data class Result(val candidates:Int,val attempts:Int,val matches:Int,val entries:Int,val bytes:Long,val selected:List<String>,val status:String)
    internal fun search(current:Map<String,RuntimeGenerationStore.Entry>,expected:String,candidates:List<String>,
        digest:(Map<String,RuntimeGenerationStore.Entry>)->String,canceled:()->Unit={}):Result {
        require(expected.matches(Regex("[a-f0-9]{64}")))
        require(candidates.distinct().size==candidates.size && candidates.all{it.matches(Regex("tmp/[^/]+")) && it !in setOf("tmp/.","tmp/..") && it in current})
        if(candidates.size !in 1..8)return Result(candidates.size,0,0,0,0,emptyList(),"BOUNDED_SEARCH_UNAVAILABLE")
        val groups=candidates.map{p->current.keys.filter{it==p || it.startsWith(p+"/")}.toSet()}
        var attempts=0;var matches=0;var selected=emptyList<String>();var matched=emptySet<String>()
        for(mask in 1 until (1 shl candidates.size)) {
            canceled()
            val indices=candidates.indices.filter{mask and (1 shl it)!=0}
            val remove=indices.flatMap{groups[it]}.toSet()
            attempts++
            if(digest(current-remove)==expected) {
                matches++;selected=indices.map{candidates[it]};matched=remove
            }
        }
        if(matches!=1)return Result(candidates.size,attempts,matches,0,0,emptyList(),"NO_UNIQUE_EXACT_PROOF")
        return Result(candidates.size,attempts,matches,matched.size,matched.sumOf{current.getValue(it).size},selected,"EXACT_ORIGINAL_SEAL")
    }
    fun report(app:Context,canceled:()->Unit={}):String {
        val home=RecoveryPathAnchor.androidPlatformPath(app.noBackupFilesDir)
        RecoveryPathAnchor.check(home)
        val root=LinuxRuntimeLayout(File(home,"isolated-modules-v1/android_core/rootfs"),
            LinuxDistribution.UBUNTU,LinuxArchitecture.ARM64).rootfsDirectory
        require(IsolatedModuleInstallerV3.ready(app,OfflineModuleId.ANDROID_CORE))
        val r=RuntimeGenerationStore(root).proveTmpRecovery(EXPECTED,OBSERVED,canceled)
        return buildString {
            appendLine("AppForge R78C — exact tmp recovery proof")
            appendLine("ANDROID_CORE READY=true EXPECTED="+EXPECTED+" OBSERVED="+OBSERVED)
            appendLine("STATUS="+r.status+" CANDIDATES="+r.candidates+" ATTEMPTS="+r.attempts+" MATCHES="+r.matches)
            appendLine("SELECTED_SUBTREES="+r.selected.size+" SELECTED_ENTRIES="+r.entries+" SELECTED_BYTES="+r.bytes)
            // No names of arbitrary guest temporary files in exported diagnostics.
            appendLine("PROJECTED_ORIGINAL_SEAL="+(if(r.matches==1)EXPECTED else "NOT_PROVEN"))
            appendLine("READ_ONLY=YES; QUARANTINE=NO; DELETE=NO; RESEAL=NO")
        }
    }
}
