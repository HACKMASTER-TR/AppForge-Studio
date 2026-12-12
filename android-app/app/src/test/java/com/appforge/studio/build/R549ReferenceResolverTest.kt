package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R549ReferenceResolverTest{
    private val stage="stage-00000000-0000-0000-0000-000000000001"
    private val identity=R549UpdateTransaction.Identity("a".repeat(64),"b".repeat(64),"c".repeat(64),1,
        listOf(R70SharedArchives.Pin("test.zip","d".repeat(64),100L)))
    private val j=R549UpdateTransaction.Record(stage,identity,R548EngineSpec.installOrder)
    private val p=R549EngineInputPlan.Plan(identity.apk,identity.manifest,identity.signature,identity.sequence,
        R548EngineSpec.installOrder.map{R549EngineInputPlan.Row(it,R549EngineInputPlan.fingerprint(listOf(it.name)))})
    private val next=p.copy(apk="f".repeat(64),sequence=2)
    private val inputs=R540BuildEvidenceBinding.keys.associateWith{if(it=="STUDIO_APK")identity.apk else "e".repeat(64)}
    private val ledger=R549GenerationReferences.expected(j,p,inputs)
    private val audit=R549DonorAudit.inspect(j,p,next,guestReady={true},sharedReady={true})
    private val report=(listOf("APPFORGE_R540_CANDIDATE_EVIDENCE_V1","R540_STAGE="+stage,
        "R540_BUILD_MATRIX=PASS","PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN","R540_STABLE_CLOSURE=NOT_VERIFIED",
        "R540_ACTIVATION=NOT_AUTHORIZED","R541_INTEGRATION_BUILD=PASS")+
        R548EngineSpec.installOrder.map{it.name+" PROJECT=PASS diagnostic"}+
        R540BuildEvidenceBinding.lines(inputs)+listOf("APPFORGE_R540_CANDIDATE_EVIDENCE_END","")).joinToString("\n")
    @Test fun validReferencesNeverGrantCurrentExecution(){
        val rows=R549ReferenceResolver.resolve(j,p,ledger,report,next,audit,
            currentSeal={if(it==OfflineModuleId.NODE_WEB)"d".repeat(64) else "e".repeat(64)})
        assertEquals(7,rows.count{it.status==R549ReferenceResolver.Status.REFERENCE_MATCH_NEEDS_CURRENT_ACCEPTANCE})
        assertEquals(2,rows.count{it.status==R549ReferenceResolver.Status.SHARED_VERIFIED})
        assertEquals(R549ReferenceResolver.Status.DONOR_SEAL_CHANGED,rows.single{it.owner==OfflineModuleId.NODE_WEB}.status)
    }
    @Test fun missingAndInvalidEvidenceCannotResolve(){
        val rows=R549ReferenceResolver.resolve(j,p,ledger,null,next,audit,currentSeal={error("unexpected")})
        assertEquals(8,rows.count{it.status==R549ReferenceResolver.Status.NO_REFERENCE_LEDGER})
        assertTrue(runCatching{R549ReferenceResolver.resolve(j,p,ledger,report.replace("R541_INTEGRATION_BUILD=PASS","R541_INTEGRATION_BUILD=FAIL"),next,audit,currentSeal={error("unexpected")})}.isFailure)
        assertTrue(runCatching{R549ReferenceResolver.resolve(j,p,ledger.copy(apk="f".repeat(64)),report,next,audit,currentSeal={error("unexpected")})}.isFailure)
    }
}
