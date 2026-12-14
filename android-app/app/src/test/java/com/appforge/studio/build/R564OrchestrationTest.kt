package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R564OrchestrationTest {
    private fun task(id:String,after:Set<String> = emptySet(),resource:String=id)=
        R564Orchestration.Task(id,OfflineModuleId.NODE_WEB,after,512,256,setOf(resource))
    private val budget=R564Orchestration.Budget(4096,4096,0)
    private val profile=R564Orchestration.Profile.PERFORMANCE

    @Test fun independentTasksRunBeforeDependentTask(){
        val tasks=listOf(task("node"),task("rust"),task("apk",setOf("node","rust")))
        assertEquals(listOf("node","rust"),R564Orchestration.admit(tasks,emptySet(),emptySet(),profile,budget))
        assertEquals(listOf("apk"),R564Orchestration.admit(tasks,setOf("node","rust"),emptySet(),profile,budget))
    }
    @Test fun exclusiveResourcesAndBudgetBoundAdmission(){
        val tasks=listOf(task("a",resource="gradle"),task("b",resource="gradle"),task("c"))
        assertEquals(listOf("a"),R564Orchestration.admit(tasks,emptySet(),emptySet(),profile,budget.copy(ramMiB=512)))
        assertEquals(listOf("a","c"),R564Orchestration.admit(tasks,emptySet(),emptySet(),profile,budget))
        assertEquals(listOf("c"),R564Orchestration.admit(tasks,emptySet(),setOf("a"),profile,budget))
    }
    @Test fun thermalAndUnknownTelemetryBlockNewWork(){
        val tasks=listOf(task("a"),task("b"))
        assertEquals(emptyList<String>(),R564Orchestration.admit(tasks,emptySet(),setOf("a"),profile,budget.copy(thermal=4)))
        assertEquals(emptyList<String>(),R564Orchestration.admit(tasks,emptySet(),emptySet(),profile,budget.copy(ramMiB=null)))
        assertEquals(listOf("a"),R564Orchestration.admit(tasks,emptySet(),emptySet(),profile,budget.copy(thermal=2)))
    }
    @Test fun cyclesAndInvalidCompletionFailClosed(){
        assertThrows(IllegalArgumentException::class.java){
            R564Orchestration.validate(listOf(task("a",setOf("b")),task("b",setOf("a"))))
        }
        assertThrows(IllegalArgumentException::class.java){
            R564Orchestration.admit(listOf(task("a"),task("b",setOf("a"))),setOf("b"),emptySet(),profile,budget)
        }
    }
}
