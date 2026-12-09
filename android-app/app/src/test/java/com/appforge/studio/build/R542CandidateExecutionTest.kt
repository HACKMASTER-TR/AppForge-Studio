package com.appforge.studio.build

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class R542CandidateExecutionTest {
    private fun plan(engine:String,vararg ids:OfflineModuleId)=
        R542CandidateExecution.plan(engine,OfflineModulePlan(OfflineModules.resolve(ids.toSet())))
    @Test fun splitIsExplicitAndSequential()=runBlocking{
        val p=plan("node-web",OfflineModuleId.NODE_WEB,OfflineModuleId.ANDROID_CORE,OfflineModuleId.WINDOWS_PORTABLE)
        val order=mutableListOf<String>()
        val result=R542CandidateExecution.sequential(p,{}, {owner->
            order.add("begin:"+owner.name);order.add("postcheck:"+owner.name)
        },{owner->order.add("begin:"+owner.name);42})
        assertEquals(42,result)
        assertEquals(listOf("begin:NODE_WEB","postcheck:NODE_WEB","begin:ANDROID_CORE"),order)
        assertEquals(setOf(OfflineModuleId.WINDOWS_PORTABLE),p.bundled)
    }
    @Test fun producerFailureNeverStartsConsumer()=runBlocking{
        var consumer=false
        val p=plan("node-web",OfflineModuleId.NODE_WEB,OfflineModuleId.ANDROID_CORE)
        try {
            R542CandidateExecution.sequential(p,{}, {error("POSTCHECK_FAILED")},{consumer=true})
            fail("expected failure")
        }catch(e:IllegalStateException){assertEquals("POSTCHECK_FAILED",e.message)}
        assertFalse(consumer)
    }
    @Test fun universalUsesOnlyAndroidOwnerAndIndependentHost(){
        val p=plan("universal-cross-platform",OfflineModuleId.ANDROID_CORE,OfflineModuleId.WINDOWS_PORTABLE)
        assertEquals(listOf(OfflineModuleId.ANDROID_CORE),p.owners)
        assertEquals(setOf(OfflineModuleId.WINDOWS_PORTABLE),p.bundled)
        assertThrows(IllegalArgumentException::class.java){plan("universal-cross-platform",OfflineModuleId.WINDOWS_PORTABLE)}
    }
    @Test fun inconsistentOwnerAndUnimplementedRoutesFailClosed(){
        assertThrows(IllegalArgumentException::class.java){plan("python-android",OfflineModuleId.EXPO_REACT_NATIVE)}
        assertThrows(IllegalArgumentException::class.java){plan("rust",OfflineModuleId.RUST)}
        assertThrows(IllegalStateException::class.java){plan("webview-static",OfflineModuleId.FAST_HTML)}
    }
    @Test fun singleOwnerRunsOnce()=runBlocking{
        val p=plan("python-android",OfflineModuleId.PYTHON_ANDROID)
        val value=R542CandidateExecution.sequential(p,{}, {fail("unexpected producer")},{it})
        assertEquals(OfflineModuleId.PYTHON_ANDROID,value)
    }
}
