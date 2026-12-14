package com.appforge.studio.build

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class R572ResumeTest {
    private fun task(id:String,after:Set<String> = emptySet())=
        R564Orchestration.Task(id,OfflineModuleId.NODE_WEB,after,128,128,setOf(id))
    private val budget=R564Orchestration.Budget(4096,4096,0)
    @Test fun verifiedProducerIsNotExecutedAgain()=runBlocking{
        val executed=mutableListOf<String>()
        val result=R565TaskExecutor.run(listOf(task("a"),task("b",setOf("a"))),
            R564Orchestration.Profile.BALANCED,{budget},verifiedCompleted=setOf("a")){
            executed.add(it.id);true
        }
        assertEquals(listOf("b"),executed)
        assertEquals(R565TaskExecutor.State.COMPLETE,result.state)
        assertEquals(setOf("a","b"),result.completed)
    }
    @Test fun invalidReplayDependencyIsRejected()=runBlocking{
        var rejected=false
        try{
            R565TaskExecutor.run(listOf(task("a"),task("b",setOf("a"))),
                R564Orchestration.Profile.BALANCED,{budget},verifiedCompleted=setOf("b")){true}
        }catch(e:IllegalArgumentException){rejected=true}
        assertTrue(rejected)
    }
    @Test fun allReplayedDoesNotRequireFreshCompilerBudget()=runBlocking{
        val result=R565TaskExecutor.run(listOf(task("a")),R564Orchestration.Profile.BALANCED,
            {error("no fresh work")},verifiedCompleted=setOf("a")){error("must not execute")}
        assertEquals(R565TaskExecutor.State.COMPLETE,result.state)
    }
}
