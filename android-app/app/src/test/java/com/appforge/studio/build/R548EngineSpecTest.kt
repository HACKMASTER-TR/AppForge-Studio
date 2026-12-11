package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R548EngineSpecTest {
    @Test fun candidateEngineOrderAndArtifactContractAreComplete(){
        val expected=listOf(OfflineModuleId.FAST_HTML,OfflineModuleId.LINUX_RUNTIME,
            OfflineModuleId.NODE_WEB,OfflineModuleId.ANDROID_CORE,OfflineModuleId.PYTHON_ANDROID,
            OfflineModuleId.EXPO_REACT_NATIVE,OfflineModuleId.RUST,OfflineModuleId.RUST_ANDROID_NDK,
            OfflineModuleId.WINDOWS_PORTABLE,OfflineModuleId.WINDOWS_NATIVE)
        assertEquals(expected,R548EngineSpec.installOrder)
        assertEquals(15,R548EngineSpec.exportPaths.size)
        assertEquals(13,R548EngineSpec.all.sumOf{it.matrixOutputs.size})
        assertEquals(7,R548EngineSpec.all.count{it.matrixShell})
        assertEquals(8,R548EngineSpec.all.count{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST})
        assertEquals(setOf("NODE_WEB/r541-node-android.apk","RUST_ANDROID_NDK/r541-rust-jni.apk"),
            R548EngineSpec.all.flatMap{s->s.integrationOutputs.map{s.id.name+"/"+it}}.toSet())
        for(id in R76AptStorageReview.owners)assertEquals(R548EngineSpec.get(id).matrixOutputs.first(),R88ProjectMatrix.outputName(id))
    }
    private fun request(owner:OfflineModuleId=OfflineModuleId.ANDROID_CORE,
        bytes:Long?=100L,max:Long=1000L,sha:String="a".repeat(64),
        url:String="https://dl.google.com/android/repository/platform-37.0_r02.zip")=
        R548ArchiveDemand.Request(owner,"platform-37.0_r02.zip",url,sha,bytes,max,true)
    @Test fun sameDigestSharesAcquisitionWithStrictestBound(){
        val plans=R548ArchiveDemand.coalesce(listOf(request(),request(OfflineModuleId.PYTHON_ANDROID,null,500)))
        assertEquals(1,plans.size)
        val plan=plans.single()
        assertEquals(setOf(OfflineModuleId.ANDROID_CORE,OfflineModuleId.PYTHON_ANDROID),plan.owners)
        assertEquals(100L,plan.bytes)
        assertEquals(500L,plan.maxBytes)
    }
    @Test fun conflictingIdentityOrBoundsCannotShare(){
        val first=request()
        for(other in listOf(request(bytes=99),request(sha="b".repeat(64)),
            request(bytes=null,max=50),
            request(url="https://dl.google.com/android/repository/platform-36_r02.zip"))){
            assertThrows(IllegalArgumentException::class.java){R548ArchiveDemand.coalesce(listOf(first,other))}
        }
        assertThrows(IllegalArgumentException::class.java){
            R548ArchiveDemand.coalesce(listOf(request(url="https://example.com/unknown.zip")))
        }
    }
}
