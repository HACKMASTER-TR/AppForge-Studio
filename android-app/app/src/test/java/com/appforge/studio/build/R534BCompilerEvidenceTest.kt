package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R534BCompilerEvidenceTest {
    @Test fun revisedRecoveryModesAndHelperEvidenceAreRecognized() {
        val lines=listOf(
            "R534B_NATIVE_HELPER=NO_INTERPRETER",
            "R534B_NATIVE_HELPER=INVOKED",
            "R534B_COMPILER_STACK_KIB=32768",
            "R523_CXX_BEGIN FILE=ExpoViewShadowNode.cpp MODE=STACK PID=21200",
            "R520_CLANG_RETRY_START FILE=ExpoViewShadowNode.cpp MODE=STACK_NODEBUG REASON=139",
            "R523_CXX_TIMEOUT FILE=ExpoViewShadowNode.cpp MODE=STACK_NODEBUG PID=21200 LIMIT_SEC=90")
        assertEquals(lines,R523ExpoNativeEvents.parse(lines.joinToString("\n")))
        assertTrue(R329BuildFailureEvidence.extract(lines).single().contains("STACK_NODEBUG"))
    }
}
