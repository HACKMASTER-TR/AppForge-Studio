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
    @Test fun centralObjectReferencesAreCountedOncePerNamespace(){
        val c=R555SharedEnginePlan.Census()
        val tool=R555SharedEnginePlan.Storage.TOOL_OBJECT
        val archive=R555SharedEnginePlan.Storage.PINNED_ARCHIVE
        val a=OfflineModuleId.ANDROID_CORE
        val b=OfflineModuleId.EXPO_REACT_NATIVE
        val digest="e".repeat(64)
        c.add(a,digest,8192,tool)
        c.add(b,digest,8192,tool)
        c.add(a,digest,8192,archive)
        c.add(b,digest,8192,archive)
        val result=c.summary()
        assertEquals(8192L,result.uniqueToolLogicalBytes)
        assertEquals(8192L,result.uniqueArchiveLogicalBytes)
        assertEquals(16384L,result.repeatedReferenceLogicalBytes)
        assertEquals(32768L,result.projectedBytes)
    }
    @Test fun encodedObjectsCountOnceWithoutConflatingNamespaces(){
        val s=R555SharedEnginePlan.StoredObjects()
        val tool=R555SharedEnginePlan.Storage.TOOL_OBJECT
        val archive=R555SharedEnginePlan.Storage.PINNED_ARCHIVE
        val digest="f".repeat(64)
        s.record(tool,digest,8192){2048}
        s.record(tool,digest,8192){error("duplicate must not reread length")}
        s.record(archive,digest,8192){8192}
        assertEquals(R555SharedEnginePlan.StoredObjects.Total(1,8192,2048),s.total(tool))
        assertEquals(R555SharedEnginePlan.StoredObjects.Total(1,8192,8192),s.total(archive))
        assertThrows(IllegalArgumentException::class.java){s.record(tool,digest,8193){2048}}
        assertThrows(IllegalArgumentException::class.java){s.record(archive,"a".repeat(64),8192){2048}}
    }
}
