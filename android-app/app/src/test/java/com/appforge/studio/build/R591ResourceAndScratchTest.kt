package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class R591ResourceAndScratchTest {
    @Test fun heavyOwnersHaveDistinctAdmissionReservations(){
        val fast=R570BuildAdmission.estimate("webview-static",true,false)
        val expo=R570BuildAdmission.estimate("expo",false,false)
        val rust=R570BuildAdmission.estimate("python-android",false,true)
        assertEquals(OfflineModuleId.FAST_HTML,fast.owner)
        assertEquals(OfflineModuleId.EXPO_REACT_NATIVE,expo.owner)
        assertEquals(OfflineModuleId.RUST_ANDROID_NDK,rust.owner)
        assertTrue(expo.ramMiB>fast.ramMiB && expo.scratchMiB>fast.scratchMiB)
        val gate=R570BuildAdmission.Gate()
        val request=R570BuildAdmission.Request("expo",false,estimate=expo)
        assertNull(gate.tryAcquire(request,R564Orchestration.Budget(expo.ramMiB-1,8192,0)))
        assertNull(gate.tryAcquire(request,R564Orchestration.Budget(8192,expo.scratchMiB-1,0)))
        assertNull(gate.tryAcquire(request,R564Orchestration.Budget(8192,8192,4)))
        val lease=requireNotNull(gate.tryAcquire(request,R564Orchestration.Budget(8192,8192,0)))
        assertNull(gate.tryAcquire(R570BuildAdmission.Request("candidate",false,true),R564Orchestration.Budget(8192,8192,0)))
        lease.close()
    }
    @Test fun interruptedNormalScratchRequiresLaterBootAndExactMarker(){
        val cache=Files.createTempDirectory("r591").toFile().canonicalFile
        try{
            val owned=File(cache,"r542-normal-123").apply{mkdir()}
            R549ScratchLifecycle.register(cache,owned,7)
            File(owned,"payload").writeText("scratch")
            val unknown=File(cache,"r542-normal-456").apply{mkdir()}
            File(unknown,"keep").writeText("unknown")
            assertEquals(R549ScratchLifecycle.Report(0,1,1),R549ScratchLifecycle.recover(cache,7))
            assertEquals(R549ScratchLifecycle.Report(1,0,1),R549ScratchLifecycle.recover(cache,8))
            assertFalse(owned.exists())
            assertTrue(File(unknown,"keep").isFile)
        }finally{cache.deleteRecursively()}
    }
}
