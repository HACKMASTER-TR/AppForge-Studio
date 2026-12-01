package com.appforge.studio.build

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class R329BuildFailureEvidenceTest {
    @Test fun offlineCauseSurvivesStackTrace() {
        val lines = listOf("FAILURE: Build failed with an exception.", "* What went wrong:",
            "Could not resolve all files.", "> No cached version of example:tool:1 available for offline mode.",
            "* Try:", "BUILD FAILED in 40s", "APPFORGE_EXPO_PREFAB_COMMAND=NOT_FOUND")
        val evidence = R329BuildFailureEvidence.extract(lines)
        assertEquals("> No cached version of example:tool:1 available for offline mode.", evidence.first())
        assertTrue(evidence.any { it.contains("No cached version") })
        assertTrue(evidence.none { it.contains("PREFAB_COMMAND") })
    }
    @Test fun kotlinBuildToolsConcreteCauseTakesPriority() {
        val failure = "No cached version of org.jetbrains.kotlin:kotlin-build-tools-impl:2.2.10 available for offline mode."
        val evidence = R329BuildFailureEvidence.extract(listOf(
            "Execution failed for task ':app:compileDebugKotlin'.",
            "Could not resolve all files for configuration ':app:kotlinBuildToolsApiClasspath'.",
            "Could not resolve org.jetbrains.kotlin:kotlin-build-tools-impl:2.2.10.",
            failure,
            failure,
            "BUILD FAILED in 8s"
        ))
        assertEquals(listOf(failure), evidence)
    }
    @Test fun wrapperOnlyIsNotRootCause() {
        assertTrue(R329BuildFailureEvidence.extract(listOf("BUILD FAILED in 40s",
            "APPFORGE_EXPO_PREFAB_COMMAND=NOT_FOUND", "[proroot] child exited with code 1")).isEmpty())
    }
    @Test fun compilerErrorRetained() {
        assertEquals(listOf("e: unresolved reference"), R329BuildFailureEvidence.extract(
            listOf("e: unresolved reference", "BUILD FAILED")))
    }
}
