package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class IsolatedInstallTimeoutPolicyTest {
    private val androidToolchain = "/bin/sh /workspace/runtime/install-toolchain.sh webview-static"
    private val androidPack = "/bin/sh /workspace/runtime/prepare-offline-pack.sh android"

    @Test fun onlyAndroidCoreHeavyStagesCanUseSeventyFiveMinutes() {
        assertEquals(4_500_000L, IsolatedInstallTimeoutPolicy.forStep(
            OfflineModuleId.ANDROID_CORE, androidToolchain))
        assertEquals(4_500_000L, IsolatedInstallTimeoutPolicy.forStep(
            OfflineModuleId.ANDROID_CORE, androidPack))
        assertEquals(1_800_000L, IsolatedInstallTimeoutPolicy.forStep(
            OfflineModuleId.ANDROID_CORE, "/bin/sh /workspace/runtime/module-functional-test.sh ANDROID_CORE"))
    }

    @Test fun otherModulesAndGenericShellRemainOnThirtyMinutes() {
        for (module in OfflineModuleId.entries) {
            if (module == OfflineModuleId.ANDROID_CORE) continue
            assertEquals(1_800_000L, IsolatedInstallTimeoutPolicy.forStep(module, androidToolchain))
        }
        assertEquals(1_800_000L, IsolatedInstallTimeoutPolicy.forStep(null, androidPack))
        assertEquals(1_800_000L, IsolatedInstallTimeoutPolicy.forStep(
            OfflineModuleId.RUST_ANDROID_NDK, androidPack))
    }

    @Test fun onlyExactR540ExpoFixtureGetsExtendedBudget() {
        val prefix="APPFORGE_R540_TERMUX_CANDIDATE=1 APPFORGE_R91_NETWORK="
        val matrix=" /bin/sh /workspace/runtime/r88-project-matrix.sh EXPO_REACT_NATIVE"
        for(network in listOf("0","1")){
            val command=prefix+network+matrix
            assertEquals(4_500_000L,IsolatedInstallTimeoutPolicy.forStep(OfflineModuleId.EXPO_REACT_NATIVE,command))
            assertEquals(1_800_000L,IsolatedInstallTimeoutPolicy.forStep(OfflineModuleId.RUST,command))
            assertEquals(1_800_000L,IsolatedInstallTimeoutPolicy.forStep(OfflineModuleId.EXPO_REACT_NATIVE,command+"; echo extra"))
        }
        assertEquals(1_800_000L,IsolatedInstallTimeoutPolicy.forStep(OfflineModuleId.EXPO_REACT_NATIVE,
            "APPFORGE_R91_NETWORK=1"+matrix))
        assertEquals(1_800_000L,IsolatedInstallTimeoutPolicy.forStep(OfflineModuleId.EXPO_REACT_NATIVE,
            "/bin/sh /workspace/runtime/install-toolchain.sh expo"))
        assertEquals(1_800_000L,IsolatedInstallTimeoutPolicy.forStep(OfflineModuleId.EXPO_REACT_NATIVE,
            "/bin/sh /workspace/runtime/expo-functional-test-r64.sh"))
    }

    @Test fun expoTimeoutReportsOnlyKnownMarkersAndLastTask() {
        val dir=java.nio.file.Files.createTempDirectory("expo-timeout-").toFile()
        try {
            java.io.File(dir,"r129-expo-warmup.log").writeText("secret https://example.invalid\n> Task :app:compileDebugKotlin\n")
            val detail=IsolatedInstallTimeoutPolicy.expoTimeoutDetail(
                "R88_STAGE=EXPO_PREBUILD\nR88_STAGE=EXPO_GRADLE_APK\nR129_GRADLE_WARMUP=ONLINE_FIXED_FIXTURE\n",dir)
            assertEquals("expoStage=EXPO_GRADLE_APK, gradleMode=ONLINE_WARMUP, lastTask=:app:compileDebugKotlin",detail)
            val report=IsolatedInstallTimeoutPolicy.timeoutMessage(OfflineModuleId.EXPO_REACT_NATIVE,
                "APPFORGE_R91_NETWORK=1 /bin/sh /workspace/runtime/r88-project-matrix.sh EXPO_REACT_NATIVE",
                null,4_500_000L,detail)
            assertTrue(report.contains("step=EXPO_PROJECT_MATRIX"))
            assertTrue(report.contains("lastTask=:app:compileDebugKotlin"))
            assertFalse(report.contains("secret"))
            assertFalse(report.contains("example.invalid"))
            assertTrue(IsolatedInstallTimeoutPolicy.expoTimeoutDetail("R88_STAGE=EXPO_PREBUILD",dir)
                .contains("lastTask=UNREPORTED"))
        }finally{dir.deleteRecursively()}
    }

    @Test fun timeoutReportIsBoundedAndNeverPrintsRawShellCommand() {
        val secret = "secret-password-TEST123"
        val text = IsolatedInstallTimeoutPolicy.timeoutMessage(
            OfflineModuleId.ANDROID_CORE,
            "PASSWORD=$secret " + androidToolchain,
            ModulePhase.INSTALLING,
            4_500_000L)
        assertTrue(text.contains("APPFORGE_ISOLATED_INSTALL_TIMEOUT"))
        assertTrue(text.contains("module=ANDROID_CORE"))
        assertTrue(text.contains("step=ANDROID_TOOLCHAIN"))
        assertTrue(text.contains("lastAptPhase=INSTALLING"))
        assertTrue(text.contains("limitMinutes=75"))
        assertFalse(text.contains(secret))
        assertFalse(text.contains("/workspace/"))
    }
}
