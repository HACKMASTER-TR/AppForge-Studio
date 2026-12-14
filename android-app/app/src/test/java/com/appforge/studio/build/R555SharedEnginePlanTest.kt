package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R555SharedEnginePlanTest {
    @Test fun countsCrossOwnerCopiesButNotSameOwnerOrSmallFiles(){
        val c=R555SharedEnginePlan.Census()
        val raw=R555SharedEnginePlan.Storage.PRIVATE
        val cas=R555SharedEnginePlan.Storage.TOOL_OBJECT
        val android=OfflineModuleId.ANDROID_CORE
        val expo=OfflineModuleId.EXPO_REACT_NATIVE
        val python=OfflineModuleId.PYTHON_ANDROID
        c.add(android,"a".repeat(64),8192,raw,true)
        c.add(expo,"a".repeat(64),8192,raw,true)
        c.add(python,"a".repeat(64),8192,cas)
        c.add(android,"b".repeat(64),4096,raw)
        c.add(expo,"b".repeat(64),4096,raw)
        c.add(android,"c".repeat(64),16384,raw,true)
        c.add(android,"c".repeat(64),16384,raw,true)
        c.add(android,"d".repeat(64),100,raw)
        c.add(expo,"d".repeat(64),100,raw)
        val r=c.summary()
        assertEquals(3,r.groups)
        assertEquals(2,r.crossOwnerGroups)
        assertEquals(2,r.sharedRawGroups)
        assertEquals(20480L,r.logicalRawReductionCeiling)
        assertEquals(16384L,r.allowlistedRawCeiling)
        assertEquals(8192L,r.projectedBytes)
        assertEquals(200L,r.smallRawBytes)
    }
    @Test fun conflictingContentSizeRejected(){
        val c=R555SharedEnginePlan.Census()
        c.add(OfflineModuleId.ANDROID_CORE,"a".repeat(64),4096,R555SharedEnginePlan.Storage.PRIVATE)
        assertThrows(IllegalArgumentException::class.java){
            c.add(OfflineModuleId.PYTHON_ANDROID,"a".repeat(64),8192,R555SharedEnginePlan.Storage.PRIVATE)
        }
    }
}
