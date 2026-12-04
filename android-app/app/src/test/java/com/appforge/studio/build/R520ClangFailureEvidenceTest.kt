package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R520ClangFailureEvidenceTest {
    @Test fun differentFileFailureIsNotMaskedByEarlierRecovery() {
        val failed = "R520_CLANG_RETRY_FAILED FILE=ExpoViewEventEmitter.cpp EXIT=1 REASON=139 MODE=SEPARATE_CC1"
        assertEquals(failed, R329BuildFailureEvidence.extract(listOf(
            "R520_CLANG_RETRY_PASS FILE=ExpoViewShadowNode.cpp MODE=IDENTICAL",
            "clang frontend command failed with exit code 139", failed)).first())
    }
    @Test fun laterOrdinaryFailureRemainsVisibleAfterRecovery() {
        assertEquals("error: later failure", R329BuildFailureEvidence.extract(listOf(
            "clang frontend command failed with exit code 139",
            "R520_CLANG_RETRY_PASS FILE=ExpoViewEventEmitter.cpp MODE=SEPARATE_CC1",
            "error: later failure")).first())
    }
}
