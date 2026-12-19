package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R611GuestTest {
    @Test fun failureIsAttributedToFirstProjectWithoutLeakingText(){
        val matrix="ANDROID_CORE PROJECT=PASS\nEXPO_REACT_NATIVE PROJECT=FAIL TYPE=IllegalArgumentException REASON=R88_EXPO_REACT_NATIVE_EXIT_137_EXPO58_OFFLINE_NATIVE_TOOL_FAILURE\nRUST PROJECT=FAIL\nR540_BUILD_MATRIX=FAIL"
        assertEquals("OWNER=EXPO_REACT_NATIVE EXIT=137",R610Guest.firstFailure(matrix))
        assertEquals("OWNER=UNKNOWN EXIT=UNAVAILABLE",R610Guest.firstFailure("private PROJECT=FAIL secret"))
        assertNull(R610Guest.firstFailure("RUST PROJECT=PASS\nR540_BUILD_MATRIX=PASS"))
    }
    @Test fun missingEndDoesNotInventReason(){
        assertEquals("GRADLE_END=NOT_OBSERVED CHILD_CPU_MS=UNAVAILABLE",R610Guest.parse(listOf("GRADLE_BEGIN 100")))
    }
    @Test fun nonzeroReturnIsPreserved(){
        assertEquals("GRADLE_MS=100 GRADLE_RC=137 CHILD_CPU_MS=UNAVAILABLE",
            R610Guest.parse(listOf("GRADLE_BEGIN 100","GRADLE_RC 137","GRADLE_END 200")))
    }
}
