package com.appforge.studio.build

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class R540FailureDiagnosticTest {
    @Test fun guestExitAndFinalErrorSurviveWarnings() {
        val output=(1..100).joinToString("\n"){"update-alternatives: warning: missing manpage $it"}+
            "\nAPPFORGE_APT_LOCK_ERROR: installed package state mismatch: xz-utils"
        val e=R540FailureDiagnostic.CommandFailure(60,"install-toolchain.sh","OFFLINE_TEST",output)
        val report=R540FailureDiagnostic.report("INSTALL_ANDROID_CORE","ANDROID_CORE","INSTALLING",e)
        assertTrue(report.contains("EXIT_CODE=60"))
        assertTrue(report.contains("COMMAND=install-toolchain.sh"))
        assertTrue(report.contains("APT_PHASE=OFFLINE_TEST"))
        assertTrue(report.contains("installed package state mismatch: xz-utils"))
        assertTrue(report.length<25000)
    }
    @Test fun diagnosticRedactsNetworkAndToken() {
        val e=R540FailureDiagnostic.CommandFailure(100,"install-toolchain.sh",null,
            "error: https://example.invalid/private token=secretvalue")
        val report=R540FailureDiagnostic.report("INSTALL_ANDROID_CORE",null,null,e)
        assertFalse(report.contains("example.invalid"))
        assertFalse(report.contains("secretvalue"))
    }
    @Test fun expoGradleRootCauseSurvivesDiscardedWorkspaceAndStackTail() {
        val workspace=java.nio.file.Files.createTempDirectory("expo-diagnostic").toFile()
        try {
            java.io.File(workspace,"r545-expo-native-warm.log").writeText(
                "> Task :app:mergeReleaseResources FAILED\n"+
                "* What went wrong:\nExecution failed for task ':app:mergeReleaseResources'.\n"+
                "> Android resource linking failed: missing fixture resource\n"+
                "  detail from aapt2 token=secretvalue https://example.invalid/private\n"+
                "* Try:\n"+(1..500).joinToString("\n"){"    at org.gradle.Fake.frame($it)"}+
                "\nBUILD FAILED")
            java.io.File(workspace,"r545-expo-native-offline.log").writeText("error: WRONG_MODE")
            val evidence=R540FailureDiagnostic.expoGradleEvidence(workspace,
                "/bin/sh /workspace/runtime/r545-expo-candidate-smoke.sh warm")
            val e=R540FailureDiagnostic.CommandFailure(1,"r545-expo-candidate-smoke.sh",null,
                (1..200).joinToString("\n"){"at org.gradle.Fake.frame($it)"}+"\nBUILD FAILED",evidence)
            val report=R540FailureDiagnostic.report("INSTALL_EXPO_REACT_NATIVE","EXPO_REACT_NATIVE","INSTALLING",e)
            assertTrue(report.contains("R547_EXPO_GRADLE_MODE=warm"))
            assertTrue(report.contains("R547_EXPO_GRADLE_LOG=READ"))
            assertTrue(report.contains("Execution failed for task ':app:mergeReleaseResources'"))
            assertTrue(report.contains("missing fixture resource"))
            assertTrue(report.contains("detail from aapt2"))
            assertFalse(report.contains("WRONG_MODE"))
            assertFalse(report.contains("secretvalue"))
            assertFalse(report.contains("example.invalid"))
            assertTrue(report.length<25000)
            assertTrue(R540FailureDiagnostic.expoGradleEvidence(workspace,"/bin/sh /workspace/runtime/install-toolchain.sh").isEmpty())
        } finally { workspace.deleteRecursively() }
    }
    @Test fun expoDiagnosticMissingLogIsExplicitAndDoesNotInventCause() {
        val workspace=java.nio.file.Files.createTempDirectory("expo-no-log").toFile()
        try {
            val evidence=R540FailureDiagnostic.expoGradleEvidence(workspace,
                "/bin/sh /workspace/runtime/r545-expo-candidate-smoke.sh offline")
            assertTrue(evidence.contains("R547_EXPO_GRADLE_MODE=offline"))
            assertTrue(evidence.contains("R547_EXPO_GRADLE_LOG=UNAVAILABLE"))
        } finally {workspace.deleteRecursively()}
    }

}
