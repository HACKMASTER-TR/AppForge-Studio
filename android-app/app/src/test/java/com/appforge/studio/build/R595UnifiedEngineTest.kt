package com.appforge.studio.build

import com.appforge.studio.model.ProjectDraft
import com.appforge.studio.model.SourceMode
import org.junit.Assert.*
import org.junit.Test

class R595UnifiedEngineTest {
    @Test fun explicitRoutesArePreservedAndWindowsTargetIsResolved(){
        val draft=ProjectDraft(sourceBuildEngine="node-web",sourceTechnology="react",buildOutput="apk")
        assertSame(draft,R595UnifiedEngine.resolveDraft(draft))
        assertEquals("node-web",R595UnifiedEngine.effectiveSourceEngine(draft))
        assertEquals("windows-native",R595UnifiedEngine.effectiveSourceEngine(
            ProjectDraft(sourceBuildEngine="android-ndk",sourceTechnology="cpp",buildOutput="native-exe")))
    }
    @Test fun autoUrlIsWebWithoutLocalSourceScan(){
        val draft=ProjectDraft(sourceMode=SourceMode.URL,sourceBuildEngine="auto",webUrl="https://example.com")
        assertEquals("webview-static",R595UnifiedEngine.resolveDraft(draft).sourceBuildEngine)
        assertEquals("auto",draft.sourceBuildEngine)
    }
    @Test fun allTenProvidersStayInExistingDependencyOrder(){
        val order=R548EngineSpec.installOrder
        assertEquals(10,order.size)
        assertEquals(OfflineModuleId.WINDOWS_NATIVE,order.last())
        assertEquals(OfflineModuleId.WINDOWS_PORTABLE,order[order.lastIndex-1])
    }
}
