package com.appforge.studio.build

import com.appforge.studio.ai.AppForgeBuildErrorAdvisor
import org.junit.Assert.assertEquals
import org.junit.Test

class R380ExpoNpmIntegrityTest {
    @Test fun missingExpoNotifierIsDependencyFailure() {
        val diagnosis = AppForgeBuildErrorAdvisor.diagnose(
            listOf("APPFORGE_EXPO_PACKAGE_IDENTITY=PASS PACKAGE=com.appforgestudio.test",
                "DIAG ROOT_CAUSE: Error: Cannot find module '../../utils/FileNotifier'"),
            emptyList(), "failed")
        assertEquals("Expo bağımlılık bütünlüğü", diagnosis.category)
    }

    @Test fun extractionWarningFailsAsDependencyIntegrity() {
        val diagnosis = AppForgeBuildErrorAdvisor.diagnose(
            listOf("added 724 packages in 5s",
                "R380_NPM_INSTALL=FAIL ARCHIVE_EXTRACTION_WARNING"),
            emptyList(), "failed")
        assertEquals("Expo bağımlılık bütünlüğü", diagnosis.category)
    }
}
