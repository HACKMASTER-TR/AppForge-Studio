package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R573RetirementPlanTest {
    private val ids=listOf(R564StorageAudit.STAGE,R573RetirementPlan.DONOR,R573RetirementPlan.LEAF)
    private val route=mapOf(R573RetirementPlan.LEAF to R573RetirementPlan.DONOR)
    private val empty=R540SelectionStore.State(0,null,null)
    private val ref=R540SelectionStore.Ref(R573RetirementPlan.LEAF,"a".repeat(64))
    @Test fun leafMustPrecedeDonor(){
        assertEquals(listOf(R573RetirementPlan.LEAF,R573RetirementPlan.DONOR),
            R573RetirementPlan.order(ids,route,empty,R540SelectionStore.State(2,null,ref)))
    }
    @Test fun changedTopologyAndProductionReferencesAreRejected(){
        assertThrows(IllegalArgumentException::class.java){R573RetirementPlan.order(ids,emptyMap(),empty,empty)}
        assertThrows(IllegalArgumentException::class.java){R573RetirementPlan.order(ids,route,empty.copy(previous=ref),empty)}
        assertThrows(IllegalArgumentException::class.java){R573RetirementPlan.order(ids,route,empty,empty.copy(current=ref))}
    }
    @Test fun releaseReceiptBindsCurrentProofAndOldReference(){
        val proof=R573CurrentAcceptance.Proof("b".repeat(64),
            "R541-"+R564StorageAudit.STAGE+"-00000000-0000-0000-0000-000000000001.zip","c".repeat(64),"d".repeat(64))
        val receipt=R573RetirementPlan.receiptText(R540SelectionStore.State(2,null,ref),proof)
        assertTrue(receipt.contains(ref.proofSha256))
        assertTrue(receipt.contains(proof.sha))
        assertThrows(IllegalArgumentException::class.java){
            R573RetirementPlan.receiptText(R540SelectionStore.State(2,null,ref),proof.copy(apk=R564StorageAudit.APK))
        }
    }
}
