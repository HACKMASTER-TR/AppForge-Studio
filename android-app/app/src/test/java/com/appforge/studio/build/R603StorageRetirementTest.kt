package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R603StorageRetirementTest {
    private val tree=R575TreeProof.Proof("a".repeat(64),10,100)
    private val p=R603StorageRetirement.Plan("b".repeat(64),1,2,
        "00000000-0000-0000-0000-000000000001",
        "r545-expo-quarantine-00000000-0000-0000-0000-000000000002",
        "c".repeat(64),tree,tree)
    @Test fun planStrictAndPerHoldNonce(){
        val raw=R603StorageRetirement.encode(p)
        assertEquals(p,R603StorageRetirement.decode(raw))
        assertNotEquals(raw,R603StorageRetirement.encode(p.copy(nonce="00000000-0000-0000-0000-000000000003")))
        assertThrows(IllegalArgumentException::class.java){R603StorageRetirement.encode(p.copy(q="../user-projects"))}
        assertThrows(IllegalArgumentException::class.java){R603StorageRetirement.encode(p.copy(apk=R603StorageRetirement.APK))}
        assertThrows(IllegalArgumentException::class.java){R603StorageRetirement.decode(raw+"unknown\n")}
    }
    @Test fun onlyExactPrefixCanBeHeldOrRemoved(){
        for(n in 0..2)assertTrue(R603StorageRetirement.prefix(n,R603StorageRetirement.Vector(n>=1,n>=2)))
        assertFalse(R603StorageRetirement.prefix(1,R603StorageRetirement.Vector(false,true)))
        assertEquals(0,R603StorageRetirement.remaining(listOf(false,false)))
        assertEquals(1,R603StorageRetirement.remaining(listOf(true,false)))
        assertEquals(2,R603StorageRetirement.remaining(listOf(true,true)))
        assertThrows(IllegalArgumentException::class.java){R603StorageRetirement.remaining(listOf(false,true))}
    }
    @Test fun intentCannotUseHistoricalExportOrWrongStage(){
        val i=R603StorageRetirement.Intent("d".repeat(64),
            "R541-"+R603StorageRetirement.KEEP+"-00000000-0000-0000-0000-000000000003.zip","e".repeat(64),9)
        assertEquals(i,R603StorageRetirement.intentDecode(R603StorageRetirement.intentText(i)))
        assertThrows(IllegalArgumentException::class.java){R603StorageRetirement.intentText(i.copy(sha=R603StorageRetirement.EXPORT_SHA))}
        assertThrows(IllegalArgumentException::class.java){R603StorageRetirement.intentText(i.copy(name=i.name.replace(R603StorageRetirement.KEEP,R603StorageRetirement.OLD)))}
        assertThrows(IllegalArgumentException::class.java){R566QuarantineCleanup.requireLaterBoot(i.boot,i.boot)}
    }
    @Test fun freshReportRequiresDetachedProofAndNoReplay(){
        val inputs=R540BuildEvidenceBinding.keys.associateWith{"b".repeat(64)}
        val ph="d".repeat(64)
        val rows=listOf("APPFORGE_R540_CANDIDATE_EVIDENCE_V1","R540_STAGE="+R603StorageRetirement.KEEP)+
            R548EngineSpec.installOrder.map{it.name+" PROJECT=PASS ARTIFACT=test BYTES=1 SHA256="+"c".repeat(64)}+
            listOf("PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN","R540_BUILD_MATRIX=PASS","R541_INTEGRATION_BUILD=PASS")+
            R540BuildEvidenceBinding.lines(inputs)+listOf("R540_STABLE_CLOSURE=NOT_VERIFIED","R540_ACTIVATION=NOT_AUTHORIZED",
                "R603_DETACHED_HOLD_SHA256="+ph,"R603_FRESH_MATRIX_NO_REPLAY=YES",
                "R567_SCOPE=NEW_APK_FIXED_FIXTURES_ON_HISTORICAL_ROOTS","R567_HISTORICAL_INPUTS_POSTCHECK=PASS",
                "R567_ORIGINAL_EVIDENCE_MUTATION=NO","R567_CURRENT_APK_FIXED_MATRIX=PASS","APPFORGE_R540_CANDIDATE_EVIDENCE_END")
        val report=rows.joinToString("\n",postfix="\n")
        R603StorageRetirement.requireFresh(report,inputs,ph)
        assertThrows(IllegalArgumentException::class.java){R603StorageRetirement.requireFresh(report,inputs,"e".repeat(64))}
        assertThrows(IllegalArgumentException::class.java){R603StorageRetirement.requireFresh(report.replace("R603_FRESH_MATRIX_NO_REPLAY=YES","R548_MATRIX_REUSED=RUST"),inputs,ph)}
    }
}
