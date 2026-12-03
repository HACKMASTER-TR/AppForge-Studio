package com.appforge.studio.build

import com.appforge.studio.model.ProjectDraft
import org.junit.Assert.*
import org.junit.Test

class R490NodeAndroidRouteTest {
    private val node=ProjectDraft(appName="Node test",sourceBuildEngine="node-web",importedFolder="/fixture",buildOutput="apk")
    private val plan=OfflineModulePlan(listOf(OfflineModuleId.LINUX_RUNTIME,OfflineModuleId.ANDROID_CORE,OfflineModuleId.NODE_WEB))
    @Test fun androidNodeUsesSeparateVerifiedOwners() {
        assertTrue(R490NodeAndroidRoute.eligible(node,plan))
        assertEquals(listOf(OfflineModuleId.NODE_WEB,OfflineModuleId.ANDROID_CORE),R490NodeAndroidRoute.owners)
        assertFalse(ModuleIsolationV1.request(OfflineModuleId.NODE_WEB).dependencyOrder.contains(OfflineModuleId.ANDROID_CORE))
    }
    @Test fun bothOwnersMustPassVerification() {
        assertTrue(R490NodeAndroidRoute.ready { true })
        assertFalse(R490NodeAndroidRoute.ready { it==OfflineModuleId.NODE_WEB })
        assertFalse(R490NodeAndroidRoute.ready { it==OfflineModuleId.ANDROID_CORE })
    }
    @Test fun otherEnginesAndMixedOutputsCannotUseRoute() {
        assertFalse(R490NodeAndroidRoute.eligible(node.copy(sourceBuildEngine="expo"),plan))
        assertFalse(R490NodeAndroidRoute.eligible(node,plan.copy(modules=plan.modules+OfflineModuleId.WINDOWS_PORTABLE)))
        assertFalse(R490NodeAndroidRoute.eligible(node,plan.copy(error="blocked")))
    }
}
