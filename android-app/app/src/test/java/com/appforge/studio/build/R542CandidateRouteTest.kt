package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R542CandidateRouteTest {
    private fun route(engine:String,vararg ids:OfflineModuleId)=
        R542CandidateRoute.plan(engine,OfflineModulePlan(OfflineModules.resolve(ids.toSet())))
    @Test fun independentBundledOutputsNeedNoLinuxOwner(){
        for(id in listOf(OfflineModuleId.FAST_HTML,OfflineModuleId.WINDOWS_PORTABLE)){
            val plan=route("webview-static",id)
            assertEquals(R542CandidateRoute.Status.BUNDLED_ONLY,plan.status)
            assertNull(plan.owner)
            assertEquals(setOf(id),plan.bundled)
        }
    }
    @Test fun completeSingleOwnerClosures(){
        for((engine,id) in listOf("linux" to OfflineModuleId.LINUX_RUNTIME,
            "webview-static" to OfflineModuleId.ANDROID_CORE,"android-gradle" to OfflineModuleId.ANDROID_CORE,
            "node-web" to OfflineModuleId.NODE_WEB,"python-android" to OfflineModuleId.PYTHON_ANDROID,
            "expo" to OfflineModuleId.EXPO_REACT_NATIVE,"rust" to OfflineModuleId.RUST,
            "android-ndk" to OfflineModuleId.RUST_ANDROID_NDK,"windows-native" to OfflineModuleId.WINDOWS_NATIVE)){
            val plan=route(engine,id)
            assertEquals(R542CandidateRoute.Status.SINGLE_OWNER,plan.status)
            assertEquals(id,plan.owner)
            assertTrue(plan.witness().contains("DISPATCH=SHADOW_ONLY ACTIVATION=NO"))
        }
    }
    @Test fun nodeAndroidCannotBorrowExpo(){
        val plan=route("node-web",OfflineModuleId.NODE_WEB,OfflineModuleId.ANDROID_CORE)
        assertEquals(R542CandidateRoute.Status.SPLIT_REQUIRED,plan.status)
        assertNull(plan.owner)
        assertEquals("NODE_TO_ANDROID_HANDOFF",plan.reason)
    }
    @Test fun nodePortableCanUseSeparateVerifiedHost(){
        val plan=route("node-web",OfflineModuleId.NODE_WEB,OfflineModuleId.WINDOWS_PORTABLE)
        assertEquals(OfflineModuleId.NODE_WEB,plan.owner)
        assertEquals(setOf(OfflineModuleId.WINDOWS_PORTABLE),plan.bundled)
    }
    @Test fun universalAndFailedPlansNeverBecomeReady(){
        assertEquals("PER_TARGET_PLAN_REQUIRED",route("universal-cross-platform",OfflineModuleId.ANDROID_CORE,OfflineModuleId.WINDOWS_PORTABLE).reason)
        assertEquals("MODULE_PLAN_ERROR",R542CandidateRoute.plan("python-android",OfflineModulePlan(listOf(OfflineModuleId.PYTHON_ANDROID),"bad")).reason)
        assertEquals("EMPTY_PLAN",route("unknown").reason)
        assertEquals("MIXED_FAST_HTML",route("webview-static",OfflineModuleId.FAST_HTML,OfflineModuleId.ANDROID_CORE).reason)
        assertEquals("INCOMPLETE_LINUX_CLOSURE",R542CandidateRoute.plan("python-android",OfflineModulePlan(listOf(OfflineModuleId.PYTHON_ANDROID))).reason)
    }
    @Test fun unrelatedGuestOwnersNeverCombined(){
        val plan=route("python-android",OfflineModuleId.PYTHON_ANDROID,OfflineModuleId.RUST_ANDROID_NDK)
        assertEquals(R542CandidateRoute.Status.BLOCKED,plan.status)
        assertNull(plan.owner)
    }
}
