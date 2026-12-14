package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R558RetirementReviewTest {
    @Test fun keepsDonorsAndSelectionsEvenWhenNewStageIsChosen(){
        val ids=listOf("old","mixed","new","partial")
        val active=R540SelectionStore.State(0,null,null)
        val rehearsal=R540SelectionStore.State(1,R540SelectionStore.Ref("mixed","a".repeat(64)),null)
        val result=R558RetirementReview.protectedReasons(ids,"new",
            ids.associateWith{it!="partial"},mapOf("mixed" to "old"),active,rehearsal)
        assertEquals(setOf("REFERENCED_DONOR"),result["old"])
        assertEquals(setOf("REHEARSAL_OR_ROLLBACK"),result["mixed"])
        assertEquals(setOf("REQUESTED_KEEP"),result["new"])
        assertEquals(setOf("INCOMPLETE_OR_UNJOURNALED"),result["partial"])
    }
    @Test fun independentOldStageIsReviewOnlyAndBrokenRouteRejected(){
        val ids=listOf("old","new")
        val empty=R540SelectionStore.State(0,null,null)
        val done=ids.associateWith{true}
        assertTrue(R558RetirementReview.protectedReasons(ids,"new",done,emptyMap(),empty,empty).getValue("old").isEmpty())
        assertThrows(IllegalArgumentException::class.java){
            R558RetirementReview.protectedReasons(ids,"new",done,mapOf("old" to "missing"),empty,empty)
        }
        assertThrows(IllegalArgumentException::class.java){
            R558RetirementReview.protectedReasons(ids,"new",done,mapOf("old" to "new","new" to "old"),empty,empty)
        }
    }
}
