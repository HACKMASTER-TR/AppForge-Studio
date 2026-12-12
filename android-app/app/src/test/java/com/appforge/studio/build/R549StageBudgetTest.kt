package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R549StageBudgetTest{
    private val empty=R540SelectionStore.State(0,null,null)
    private fun ref(s:String)=R540SelectionStore.Ref(s,"a".repeat(64))
    @Test fun twoUnselectedStagesBlockThirdWithoutDeletion(){
        R540MigrationStage.requireFreshStageBudget(emptyList(),empty)
        R540MigrationStage.requireFreshStageBudget(listOf("a"),empty)
        assertTrue(runCatching{R540MigrationStage.requireFreshStageBudget(listOf("a","b"),empty)}.isFailure)
    }
    @Test fun selectedAndRollbackRemainProtectedOutsideAllowance(){
        val state=R540SelectionStore.State(2,ref("a"),ref("b"))
        R540MigrationStage.requireFreshStageBudget(listOf("a","b","c"),state)
        assertTrue(runCatching{R540MigrationStage.requireFreshStageBudget(listOf("a","b","c","d"),state)}.isFailure)
        assertTrue(runCatching{R540MigrationStage.requireFreshStageBudget(listOf("a","c"),state)}.isFailure)
    }
}
