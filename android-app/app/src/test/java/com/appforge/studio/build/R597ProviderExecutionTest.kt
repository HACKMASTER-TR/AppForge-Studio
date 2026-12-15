package com.appforge.studio.build

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class R597ProviderExecutionTest {
    private val producer=R597ProviderExecution.Step("producer",OfflineModuleId.NODE_WEB,emptySet())
    private val consumer=R597ProviderExecution.Step("consumer",OfflineModuleId.ANDROID_CORE,setOf("producer"))
    @Test fun failureDoesNotReturnOrStartConsumer(): Unit = runBlocking<Unit> {
        val events=mutableListOf<String>()
        try{
            R597ProviderExecution.run(listOf(producer,consumer),{}, {s,p->events.add(s.id+":"+p.name)}){
                error("ORIGINAL_SEAL_FAILED")
            }
            fail("Expected adapter failure")
        }catch(e:IllegalStateException){assertEquals("ORIGINAL_SEAL_FAILED",e.message)}
        assertEquals(listOf("producer:BEGIN"),events)
    }
    @Test fun orderedBoundariesAndWindowsLast(): Unit = runBlocking<Unit> {
        val events=mutableListOf<String>()
        val windows=R597ProviderExecution.Step("windows",OfflineModuleId.WINDOWS_PORTABLE,setOf("consumer"))
        R597ProviderExecution.run(listOf(producer,consumer,windows),{}, {s,p->events.add(s.id+":"+p.name)}){}
        assertEquals(listOf("producer:BEGIN","producer:RETURNED","consumer:BEGIN","consumer:RETURNED","windows:BEGIN","windows:RETURNED"),events)
        assertThrows(IllegalArgumentException::class.java){R597ProviderExecution.validate(listOf(consumer,producer))}
        assertThrows(IllegalArgumentException::class.java){R597ProviderExecution.validate(listOf(windows.copy(after=emptySet()),producer,consumer))}
    }
    @Test fun cancellationAtBoundaryPreventsNextProvider(): Unit = runBlocking<Unit> {
        val events=mutableListOf<String>()
        var returned=false
        try{
            R597ProviderExecution.run(listOf(producer,consumer),{
                if(returned)throw java.util.concurrent.CancellationException("stop")
            },{s,p->events.add(s.id+":"+p.name)}){returned=true}
            fail("Expected cancellation")
        }catch(e:java.util.concurrent.CancellationException){assertEquals("stop",e.message)}
        assertEquals(listOf("producer:BEGIN"),events)
    }
}
