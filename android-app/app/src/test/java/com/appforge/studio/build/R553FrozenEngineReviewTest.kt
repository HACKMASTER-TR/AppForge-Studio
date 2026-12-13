package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R553FrozenEngineReviewTest {
    private val identity=R549UpdateTransaction.Identity("a".repeat(64),"b".repeat(64),"c".repeat(64),1,
        listOf(R70SharedArchives.Pin("test.zip","d".repeat(64),100L)))
    private val plan=R549EngineInputPlan.Plan(identity.apk,identity.manifest,identity.signature,identity.sequence,
        R548EngineSpec.installOrder.map{R549EngineInputPlan.Row(it,R549EngineInputPlan.fingerprint(listOf(it.name)))})
    private val journal=R549UpdateTransaction.Record("stage-00000000-0000-0000-0000-000000000001",
        identity,R548EngineSpec.installOrder)
    @Test fun studioOnlyChangeDoesNotClassifyEnginesAsChanged(){
        val next=plan.copy(apk="e".repeat(64),sequence=2)
        val rows=R553FrozenEngineReview.compare(journal,plan,next)
        assertEquals(10,rows.count{it.decision==R553FrozenEngineReview.Decision.RETAIN_CANDIDATE})
    }
    @Test fun individualInputChangeAndIncompleteOwnerAreDistinct(){
        val next=plan.copy(apk="e".repeat(64),rows=plan.rows.map{
            if(it.owner==OfflineModuleId.NODE_WEB)it.copy(digest="f".repeat(64)) else it
        })
        val rows=R553FrozenEngineReview.compare(journal.copy(completed=journal.completed.take(4)),plan,next)
        assertEquals(R553FrozenEngineReview.Decision.REVIEW_CHANGED_INPUT,rows.single{it.owner==OfflineModuleId.NODE_WEB}.decision)
        assertEquals(R553FrozenEngineReview.Decision.INCOMPLETE_OWNER,rows.single{it.owner==OfflineModuleId.PYTHON_ANDROID}.decision)
        assertTrue(R553FrozenEngineReview.compare(null,null,next).all{it.decision==R553FrozenEngineReview.Decision.NO_BASELINE})
        assertTrue(runCatching{R553FrozenEngineReview.compare(journal,plan.copy(apk="f".repeat(64)),next)}.isFailure)
    }
}
