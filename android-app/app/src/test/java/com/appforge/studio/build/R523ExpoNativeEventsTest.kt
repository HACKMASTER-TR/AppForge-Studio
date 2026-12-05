package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R523ExpoNativeEventsTest {
    @Test fun keepsBoundedStructuredEvidence() {
        val a = "R523_CXX_BEGIN FILE=ExpoViewEventEmitter.cpp MODE=NORMAL PID=42"
        val b = "R523_CXX_END FILE=ExpoViewEventEmitter.cpp MODE=NORMAL PID=42 EXIT=124"
        assertEquals(listOf(a,b),R523ExpoNativeEvents.parse(a+"\n"+b+"\npassword=hidden"))
    }
    @Test fun rejectsUnstructuredAndPathBearingRecords() {
        assertTrue(R523ExpoNativeEvents.parse("R523_CXX_BEGIN FILE=/private/user.cpp MODE=NORMAL PID=42\nR523_CXX_BEGIN FILE=x.cpp MODE=BAD PID=42").isEmpty())
    }
    @Test fun nativeTimeoutPrecedesRecoveredCrash() {
        val line = "R523_CXX_TIMEOUT FILE=ExpoViewEventEmitter.cpp MODE=NORMAL PID=42 LIMIT_SEC=90"
        assertEquals(line,R329BuildFailureEvidence.extract(listOf("clang frontend command failed with exit code 139",line)).first())
    }
}
