package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R78ECombinedAcceptanceTest {
    @Test fun preflightRequiresEveryHealthyUniqueOwner() {
        val roots=R76AptStorageReview.owners.map { id->
            R76AptStorageReview.Root(id,true,true,true,emptyList(),0,"COMPLETE")
        }
        assertTrue(R78ECombinedAcceptance.preflightPass(R76AptStorageReview.Report(roots)))
        assertFalse(R78ECombinedAcceptance.preflightPass(R76AptStorageReview.Report(roots.dropLast(1)+roots.first())))
        assertFalse(R78ECombinedAcceptance.preflightPass(R76AptStorageReview.Report(roots.dropLast(1)+roots.last().copy(seal=false))))
    }
    @Test fun nativeRequiresExactCountsAndAllOwners() {
        val rows=R76AptStorageReview.owners.map { id->
            R77AptCasReplay.Row(id,21,100,R78AptNativeProof.Counts(4,16,1))
        }
        assertTrue(R78ECombinedAcceptance.nativePass(rows))
        assertFalse(R78ECombinedAcceptance.nativePass(rows.dropLast(1)))
        assertFalse(R78ECombinedAcceptance.nativePass(rows.dropLast(1)+rows.last().copy(nativeProof=null)))
        assertFalse(R78ECombinedAcceptance.nativePass(rows.dropLast(1)+rows.last().copy(files=22)))
    }
    @Test fun postSealSummaryAloneCannotAuthorizePass() {
        val lines=R76AptStorageReview.owners.joinToString("\n"){it.name+" READY=true SEAL=PASS ENTRIES=1"}
        assertTrue(R78ECombinedAcceptance.sealReportPass(lines+"\nSEAL_PASS=7/7"))
        assertFalse(R78ECombinedAcceptance.sealReportPass("SEAL_PASS=7/7"))
        assertFalse(R78ECombinedAcceptance.sealReportPass(lines.replaceFirst("READY=true","READY=false")+"\nSEAL_PASS=7/7"))
    }
}
