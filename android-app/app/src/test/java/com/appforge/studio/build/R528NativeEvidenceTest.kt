package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R528NativeEvidenceTest {
    @Test fun nativeCacheEventsAreStrictAndDoNotLeakCompilerArguments() {
        val events=listOf("R528_NATIVE_OBJECT=HIT","R528_NATIVE_OBJECT=MISS",
            "R528_NATIVE_OBJECT=STORED","R528_NATIVE_OBJECT=BYPASS_CHANGED_INPUT")
        assertEquals(events,R523ExpoNativeEvents.parse((events+"R528_NATIVE_OBJECT=HIT path=/secret").joinToString("\n")))
    }
}
