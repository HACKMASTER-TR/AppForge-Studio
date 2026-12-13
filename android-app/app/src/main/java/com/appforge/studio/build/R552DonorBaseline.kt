package com.appforge.studio.build

import java.io.File

/** Only the exact HTML-only failed matrix can bootstrap diagnostic shell probes.
 * No persisted full ledger, activation, or acceptance is manufactured. */
internal object R552DonorBaseline {
    internal data class Evidence(val ledger:R549GenerationReferences.Ledger,val partialHtmlOnly:Boolean)
    private val sha=Regex("[a-f0-9]{64}")
    internal fun partialInputs(j:R549UpdateTransaction.Record,p:R549EngineInputPlan.Plan,report:String):Map<String,String>{
        R549UpdateTransaction.requireCompleteIdentity(j,j.identity)
        require(report.length in 1..(2*1024*1024)){"R552_PARTIAL_SIZE"}
        val rows=report.split('\n')
        require(rows.first()=="APPFORGE_R540_CANDIDATE_EVIDENCE_V1" &&
            rows.last()=="" && rows.getOrNull(rows.size-2)=="APPFORGE_R540_CANDIDATE_EVIDENCE_END"){"R552_PARTIAL_ENVELOPE"}
        fun exact(key:String,value:String){
            require(rows.filter{it.startsWith(key+"=")}==listOf(key+"="+value)){"R552_PARTIAL_FIELD"}
        }
        exact("R540_STAGE",j.stage)
        exact("R540_BUILD_MATRIX","FAIL")
        exact("R541_INTEGRATION_BUILD","SKIPPED")
        exact("PHYSICAL_ARTIFACT_EXECUTION","NOT_RUN")
        exact("R540_STABLE_CLOSURE","NOT_VERIFIED")
        exact("R540_ACTIVATION","NOT_AUTHORIZED")
        exact("R88","PASS PROJECTS=7/7 PACKED_AVAILABLE=0/7")
        require(rows.none{it.startsWith("R549_MIXED_") || it.startsWith("R541_EXPORT=")}){"R552_PARTIAL_ROUTE"}
        val inputRows=rows.filter{it.startsWith("R540_INPUT_")}
        val inputs=inputRows.associate{
            val parts=it.removePrefix("R540_INPUT_").split('=')
            require(parts.size==2 && sha.matches(parts[1]))
            parts[0] to parts[1]
        }
        require(inputRows==R540BuildEvidenceBinding.lines(inputs) && inputs["STUDIO_APK"]==j.identity.apk){"R552_PARTIAL_INPUTS"}
        R549GenerationReferences.expected(j,p,inputs)
        val outcomes=rows.filter{it.matches(Regex("[A-Z_]+ PROJECT=(PASS|FAIL)( .*)?"))}
        require(outcomes.size==10 && outcomes.map{it.substringBefore(' ')}.toSet()==R548EngineSpec.installOrder.map{it.name}.toSet()){"R552_PARTIAL_OUTCOMES"}
        require(outcomes.single{it.startsWith("FAST_HTML ")}=="FAST_HTML PROJECT=FAIL TYPE=IllegalArgumentException REASON=UNSPECIFIED"){"R552_PARTIAL_HTML_FAILURE"}
        for(spec in R548EngineSpec.all.filter{it.id!=OfflineModuleId.FAST_HTML}){
            val name=Regex.escape(spec.matrixOutputs.first())
            val seal=if(spec.matrixShell)" ORIGINAL_SEAL=PASS" else ""
            val suffix=if(spec.matrixOutputs.size==2)" AAB_BYTES=[1-9][0-9]* AAB_SHA256=[a-f0-9]{64}" else ""
            val expected=Regex(spec.id.name+" PROJECT=PASS"+seal+" ARTIFACT="+name+" BYTES=[1-9][0-9]* SHA256=[a-f0-9]{64}"+suffix)
            require(expected.matches(outcomes.single{it.startsWith(spec.id.name+" ")})){"R552_PARTIAL_OWNER_PROOF"}
        }
        return inputs
    }
    internal fun read(home:File,j:R549UpdateTransaction.Record?,p:R549EngineInputPlan.Plan?,report:String?):Evidence?{
        val stored=R549GenerationReferences.read(home)
        if(stored!=null)return Evidence(stored,false)
        if(j==null || p==null || report==null || R549MixedGeneration.read(home)!=null)return null
        require(home.name==j.stage)
        val inputs=runCatching{partialInputs(j,p,report)}.getOrNull()?:return null
        return Evidence(R549GenerationReferences.expected(j,p,inputs),true)
    }
}
