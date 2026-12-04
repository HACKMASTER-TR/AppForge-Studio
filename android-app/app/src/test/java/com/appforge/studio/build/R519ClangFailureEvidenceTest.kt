package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R519ClangFailureEvidenceTest {
    @Test fun clangCrashPrecedesGenericTaskFailure() {
        val crash = "C/C++: clang: error: clang frontend command failed with exit code 139 (use -v to see invocation)"
        val result = R329BuildFailureEvidence.extract(listOf("* What went wrong:", "Execution failed for task ':expo-modules-core:buildCMakeDebug[arm64-v8a]'.", crash))
        assertEquals(crash, result.first())
    }
    @Test fun recoveredCrashDoesNotHideLaterFailure() {
        val result = R329BuildFailureEvidence.extract(listOf("clang frontend command failed with exit code 139", "R519_CLANG_RETRY_PASS FILE=ExpoViewShadowNode.cpp", "error: later error"))
        assertEquals("error: later error", result.first())
    }
}
