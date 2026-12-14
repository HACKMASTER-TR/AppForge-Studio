package com.appforge.studio.build

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class R565BatchTest {
    private fun task(id:String,after:Set<String> = emptySet(),resource:String=id)=
        R564Orchestration.Task(id,OfflineModuleId.NODE_WEB,after,512,256,setOf(resource))
    private val budget=R564Orchestration.Budget(4096,4096,0)
    private val profile=R564Orchestration.Profile.BALANCED

    @Test fun twoIndependentAdaptersOverlapAndDependentRunsLast()=runBlocking{
        withTimeout(5000){
            val a=CompletableDeferred<Unit>();val b=CompletableDeferred<Unit>()
            val tasks=listOf(task("a"),task("b"),task("apk",setOf("a","b")))
            val result=R565TaskExecutor.run(tasks,profile,{budget}){t->
                when(t.id){
                    "a"->{a.complete(Unit);b.await()}
                    "b"->{b.complete(Unit);a.await()}
                    else->{assertTrue(a.isCompleted && b.isCompleted)}
                }
                true
            }
            assertEquals(R565TaskExecutor.State.COMPLETE,result.state)
            assertEquals(setOf("a","b","apk"),result.completed)
        }
    }
    @Test fun failureNeverStartsDependentOrNewWork()=runBlocking{
        val tasks=listOf(task("a"),task("b",setOf("a")))
        val result=R565TaskExecutor.run(tasks,profile,{budget}){false}
        assertEquals(R565TaskExecutor.State.FAILED,result.state)
        assertEquals(setOf("a"),result.failed)
        assertEquals(setOf("b"),result.pending)
    }
    @Test fun unknownBudgetBlocksWithoutExecuting()=runBlocking{
        val result=R565TaskExecutor.run(listOf(task("a")),profile,{budget.copy(thermal=null)}){
            fail("must not execute");true
        }
        assertEquals(R565TaskExecutor.State.BLOCKED,result.state)
    }
    @Test fun targetMetadataRequiredForSpecializedEngines(){
        val s=R565ProjectClassification.Signals(pythonMetadata=true,cargoManifest=true,cmakeProject=true,nodeManifest=true)
        assertEquals(setOf(OfflineModuleId.NODE_WEB,OfflineModuleId.RUST),R565ProjectClassification.candidates(s))
        val c=R565ProjectClassification.candidates(s.copy(pythonAndroidTarget=true,rustAndroidTarget=true,windowsTarget=true,expoDependency=true))
        assertTrue(c.containsAll(setOf(OfflineModuleId.PYTHON_ANDROID,OfflineModuleId.RUST_ANDROID_NDK,OfflineModuleId.WINDOWS_NATIVE,OfflineModuleId.EXPO_REACT_NATIVE)))
    }
    @Test fun historicalReceiptGrammarDoesNotConflatePreparingAndVerified(){
        assertTrue(R565QuarantineReview.validState("PREPARING",""))
        assertTrue(R565QuarantineReview.validState("VERIFIED","a".repeat(64)))
        assertFalse(R565QuarantineReview.validState("PREPARING","a".repeat(64)))
        assertFalse(R565QuarantineReview.validState("VERIFIED",""))
        assertFalse(R565QuarantineReview.validState("UNKNOWN",""))
    }
}
