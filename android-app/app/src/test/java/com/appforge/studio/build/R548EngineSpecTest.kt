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
    @Test fun currentDirectToolRoutesRemainAdmittedWithoutWideningBroker(){
        val rows=listOf(
            Triple(OfflineModuleId.NODE_WEB,"npm-12.2.3.tgz","https://registry.npmjs.org/npm/-/npm-12.2.3.tgz"),
            Triple(OfflineModuleId.RUST,"rustc-1.100.1-aarch64-unknown-linux-gnu.tar.xz","https://static.rust-lang.org/dist/2026-11-27/rustc-1.100.1-aarch64-unknown-linux-gnu.tar.xz"),
            Triple(OfflineModuleId.RUST_ANDROID_NDK,"rust-std-1.100.1-aarch64-linux-android.tar.xz","https://static.rust-lang.org/dist/2026-11-27/rust-std-1.100.1-aarch64-linux-android.tar.xz"),
            Triple(OfflineModuleId.WINDOWS_NATIVE,"cmake-4.5.1-linux-aarch64.tar.gz","https://github.com/Kitware/CMake/releases/download/v4.5.1/cmake-4.5.1-linux-aarch64.tar.gz"),
            Triple(OfflineModuleId.WINDOWS_NATIVE,"ninja-linux-aarch64.zip","https://github.com/ninja-build/ninja/releases/download/v1.13.2/ninja-linux-aarch64.zip")
        )
        val requests=rows.mapIndexed{i,(owner,name,url)->
            R548ArchiveDemand.Request(owner,name,url,(i+1).toString().repeat(64),null,1024L*1024*1024,false)
        }
        assertEquals(5,R548ArchiveDemand.coalesce(requests).size)
        for(r in requests){
            assertThrows(IllegalArgumentException::class.java){R548ArchiveDemand.coalesce(listOf(r.copy(redirect=true)))}
            assertThrows(IllegalArgumentException::class.java){R548ArchiveDemand.coalesce(listOf(r.copy(url=r.url+"?extra=1")))}
            assertThrows(IllegalArgumentException::class.java){R548ArchiveDemand.coalesce(listOf(r.copy(owner=OfflineModuleId.FAST_HTML)))}
        }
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
