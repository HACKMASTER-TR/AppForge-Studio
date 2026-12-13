package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * Resolve original stage references for diagnostics only. Old build evidence
 * is deliberately bound to the old APK; it is never promoted to current APK
 * evidence. No root path, execution token or install-skip decision is exposed.
 */
internal object R549ReferenceResolver {
    enum class Status { SHARED_VERIFIED, SHARED_NOT_READY, INSTALL_REQUIRED,
        NO_REFERENCE_LEDGER, DONOR_SEAL_CHANGED, REFERENCE_MATCH_NEEDS_CURRENT_ACCEPTANCE }
    data class Row(val owner:OfflineModuleId,val status:Status)
    internal fun readReport(home:File):String?{
        RecoveryPathAnchor.check(home)
        val f=File(home,"offline-build-evidence.txt")
        RecoveryPathAnchor.check(f)
        val nf=LinkOption.NOFOLLOW_LINKS
        if(!Files.exists(f.toPath(),nf))return null
        require(Files.isRegularFile(f.toPath(),nf) && f.length() in 1..(2L*1024*1024))
        val raw=f.readBytes()
        val report=raw.toString(Charsets.UTF_8)
        require(raw.contentEquals(report.toByteArray(Charsets.UTF_8)))
        return report
    }
    internal fun resolve(journal:R549UpdateTransaction.Record?,baseline:R549EngineInputPlan.Plan?,
        ledger:R549GenerationReferences.Ledger?,report:String?,current:R549EngineInputPlan.Plan,
        audit:List<R549DonorAudit.Row>,check:()->Unit={},partialHtmlOnly:Boolean=false,currentSeal:(OfflineModuleId)->String):List<Row>{
        require(audit.map{it.owner}==R548EngineSpec.installOrder)
        val differences=R549EngineInputPlan.compare(baseline,current)
        val refs=if(ledger==null || report==null)emptyMap() else {
            val j=requireNotNull(journal)
            val p=requireNotNull(baseline)
            val rows=report.lineSequence().filter{it.startsWith("R540_INPUT_")}.map{
                val parts=it.removePrefix("R540_INPUT_").split('=')
                require(parts.size==2)
                parts[0] to parts[1]
            }.toList()
            val inputs=rows.toMap()
            require(rows.size==inputs.size)
            if(partialHtmlOnly){
                require(R552DonorBaseline.partialInputs(j,p,report)==inputs){"R552_PARTIAL_BASELINE_INVALID"}
            }else{
                R540BuildEvidenceBinding.requireMatchingDiagnostic(report,j.stage,inputs)
                require(report.lineSequence().filter{it.startsWith("R541_INTEGRATION_BUILD=")}.toList()==listOf("R541_INTEGRATION_BUILD=PASS"))
            }
            require(ledger==R549GenerationReferences.expected(j,p,inputs)){"R549_DONOR_REFERENCE_BINDING"}
            ledger.refs.associateBy{it.owner}
        }
        return audit.map{row->
            check()
            val owner=row.owner
            val status=when(row.status){
                R549DonorAudit.Status.SHARED_INPUT_VERIFIED->Status.SHARED_VERIFIED
                R549DonorAudit.Status.SHARED_INPUT_NOT_READY->Status.SHARED_NOT_READY
                R549DonorAudit.Status.DONOR_READY_PATH_BOUND->{
                    require(differences.getValue(owner)==R549EngineInputPlan.Difference.OBSERVED_INPUT_MATCH_REVALIDATE)
                    val ref=refs[owner]
                    if(ref==null || (partialHtmlOnly && !R548EngineSpec.get(owner).matrixShell))Status.NO_REFERENCE_LEDGER
                    else if(currentSeal(owner)!=ref.seal)Status.DONOR_SEAL_CHANGED
                    else Status.REFERENCE_MATCH_NEEDS_CURRENT_ACCEPTANCE
                }
                else->Status.INSTALL_REQUIRED
            }
            check()
            Row(owner,status)
        }
    }
}
