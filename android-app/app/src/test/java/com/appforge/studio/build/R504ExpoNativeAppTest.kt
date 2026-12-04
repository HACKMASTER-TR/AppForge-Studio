package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R504ExpoNativeAppTest {
    @Test fun explicitExpoRustUsesNativeApp() {
        assertTrue(R504ExpoNativeApp.enabled("expo",true))
        assertFalse(R504ExpoNativeApp.enabled("expo",false))
    }
    @Test fun unrelatedRoutesStayUnchanged() {
        for (engine in listOf("android-gradle","react-native","node-web","python-android","windows-native"))
            assertFalse(engine,R504ExpoNativeApp.enabled(engine,true))
    }
    @Test fun copybackOnlyAfterSuccessAndPropagatesFailure() {
        val command=R504ExpoNativeApp.copybackCommand
        assertTrue(command.startsWith("if [ \"\$APPFORGE_GRADLE_RC\" -eq 0 ]; then "))
        assertTrue(command.contains("r504-expo-output.py"))
        assertTrue(command.contains("|| APPFORGE_GRADLE_RC=92"))
    }
}
