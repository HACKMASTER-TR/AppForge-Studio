package com.appforge.studio.io

import org.junit.Assert.*
import org.junit.Test

class SavedBuildCountTest {
    private fun build(status:String,apk:String?=null,aab:String?=null,exe:String?=null)=
        SavedBuild("id","Test","com.appforge.test",status,0,apk,aab,exe)
    @Test fun failedAndCancelledAttemptsAreNotSuccessfulBuilds(){
        assertFalse(build("failed","available").successfulArtifact)
        assertFalse(build("cancelled","available").successfulArtifact)
    }
    @Test fun successRequiresAnArtifact(){
        assertFalse(build("success").successfulArtifact)
        assertFalse(build("success","null","",null).successfulArtifact)
    }
    @Test fun anyRealOutputCountsOnce(){
        assertTrue(build("success","available").successfulArtifact)
        assertTrue(build("success",aab="available").successfulArtifact)
        assertTrue(build("success",exe="available").successfulArtifact)
        assertEquals(1,listOf(build("success","available","available"),build("failed")).count{it.successfulArtifact})
    }
}
