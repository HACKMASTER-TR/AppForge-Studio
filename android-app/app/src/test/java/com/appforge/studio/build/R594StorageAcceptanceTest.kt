package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R594StorageAcceptanceTest {
    @Test fun repeatedLogicalIsSeparateFromStoredBytes(){
        val a="a".repeat(64);val b="b".repeat(64)
        val refs=listOf(R594StorageAcceptance.Ref(a,100),R594StorageAcceptance.Ref(a,100),R594StorageAcceptance.Ref(b,80))
        val result=R594StorageAcceptance.totals(refs){sha,_->if(sha==a)50 else 80}
        assertEquals(3,result.references)
        assertEquals(2,result.unique)
        assertEquals(280L,result.logical)
        assertEquals(180L,result.uniqueLogical)
        assertEquals(100L,result.repeatedLogical)
        assertEquals(130L,result.stored)
        assertThrows(IllegalArgumentException::class.java){
            R594StorageAcceptance.totals(refs+R594StorageAcceptance.Ref(a,99)){_,n->n}
        }
    }
    @Test fun storageReceiptMustBeBoundToMatrix(){
        val r=R593StorageReceipt.Record("stage-12345678-1234-1234-1234-123456789abc","a".repeat(64),
            listOf(R564StorageAudit.STAGE),33000000000L)
        val report="R594_STORAGE_POLICY="+R593StorageReceipt.POLICY+"\nR594_STORAGE_RECEIPT_SHA256="+R593StorageReceipt.digest(r)+"\n"
        R594StorageAcceptance.requireReceipt(report,r)
        assertThrows(IllegalArgumentException::class.java){R594StorageAcceptance.requireReceipt(report,r.copy(beforeBytes=1))}
        assertThrows(IllegalArgumentException::class.java){R594StorageAcceptance.requireReceipt(report+report,r)}
    }
}
