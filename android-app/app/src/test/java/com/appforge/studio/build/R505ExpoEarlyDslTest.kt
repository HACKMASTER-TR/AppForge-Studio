package com.appforge.studio.build

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class R505ExpoEarlyDslTest {
    private fun asset(name: String): String =
        listOf("src/main/assets/device-build", "app/src/main/assets/device-build",
            "android-app/app/src/main/assets/device-build")
            .map { File(it, name) }.first { it.isFile }.readText()

    @Test fun actualInitRegistersBeforeProjectAndFinalizesDsl() {
        val script = asset("r505-expo-app-early.init.gradle")
        val before = script.indexOf("gradle.beforeProject")
        val plugin = script.indexOf("p.pluginManager.withPlugin")
        val finalize = script.indexOf("components.finalizeDsl")
        val setter = script.indexOf("dsl.externalNativeBuild.cmake.buildStagingDirectory = cxxRoot")
        assertTrue(before >= 0 && plugin > before && finalize > plugin && setter > finalize)
        assertFalse(script.contains("afterEvaluate"))
        assertTrue(script.contains("p.layout.buildDirectory.set(appBuild)"))
    }

    @Test fun actualRootScriptExcludesAppFromBothLateHooks() {
        val script = asset("build-expo.sh")
        assertEquals(2, Regex(Regex.escape("if (subproject.path != \":app\") {")).findAll(script).count())
        assertTrue(script.contains("appforge-r505-app-early.init.gradle"))
        assertTrue(script.contains("R505_APP_EARLY_INIT=READY"))
    }

    @Test fun nativeAppInitIsScopedAndCopybackStillRequiresSuccess() {
        val script = asset("r505-expo-app-early.init.gradle")
        assertTrue(script.contains("p.path != \":app\""))
        assertTrue(script.contains("p.rootProject.projectDir.canonicalFile != expectedProject"))
        assertTrue(R504ExpoNativeApp.earlyInitArgument.contains("appforge-r505-app-early.init.gradle"))
        assertTrue(R504ExpoNativeApp.copybackCommand.contains("|| APPFORGE_GRADLE_RC=92"))
    }
}
