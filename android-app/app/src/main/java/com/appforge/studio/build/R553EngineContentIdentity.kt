package com.appforge.studio.build

/** Separate path-bound engine content identity from the Studio APK which
 * produced the diagnostic report. A content identity is not an acceptance
 * credential, a portable root hash or proof of kernel-enforced immutability. */
internal object R553EngineContentIdentity {
    private const val PREFIX="R553_ENGINE_CONTENT_"
    internal fun identities(inputs:Map<String,String>):Map<OfflineModuleId,String>{
        R540BuildEvidenceBinding.lines(inputs) // validates complete exact keys and digests
        return R548EngineSpec.installOrder.associateWith{owner->
            val rows=when(owner){
                OfflineModuleId.FAST_HTML->listOf("HTML_APK="+inputs.getValue("HTML_APK"),
                    "HTML_AAB="+inputs.getValue("HTML_AAB"))
                OfflineModuleId.WINDOWS_PORTABLE->listOf("WINDOWS_HOST="+inputs.getValue("WINDOWS_HOST"))
                else->listOf("ROOT="+inputs.getValue("ROOT_"+owner.name))
            }
            R549EngineInputPlan.fingerprint(listOf("R553_ENGINE_CONTENT_V1","OWNER="+owner.name)+rows)
        }
    }
    internal fun lines(inputs:Map<String,String>):List<String>{
        val rows=identities(inputs).map{(owner,digest)->PREFIX+owner.name+"="+digest}
        return rows+listOf(PREFIX+"SET="+R549EngineInputPlan.fingerprint(rows))
    }
    internal fun requireIfPresent(report:String,inputs:Map<String,String>){
        val found=report.lineSequence().filter{it.startsWith(PREFIX)}.toList()
        if(found.isNotEmpty())require(found==lines(inputs)){"R553_ENGINE_CONTENT_IDENTITY_CHANGED"}
    }
    /** Historical observation only. The exact original report must still
     * match the historical journal identity; no current root was read. */
    internal fun historical(report:String,journal:R549UpdateTransaction.Record):Map<String,String>{
        R549UpdateTransaction.requireCompleteIdentity(journal,journal.identity)
        val pairs=report.lineSequence().filter{it.startsWith("R540_INPUT_")}.map{
            val fields=it.removePrefix("R540_INPUT_").split('=')
            require(fields.size==2)
            fields[0] to fields[1]
        }.toList()
        val inputs=pairs.toMap()
        require(pairs.size==inputs.size && inputs["STUDIO_APK"]==journal.identity.apk)
        R540BuildEvidenceBinding.requireMatchingDiagnostic(report,journal.stage,inputs)
        require(report.lineSequence().filter{it.startsWith("R541_INTEGRATION_BUILD=")}.toList()==listOf("R541_INTEGRATION_BUILD=PASS"))
        return inputs
    }
}
