package com.appforge.studio.build
import org.junit.Assert.*
import org.junit.Test

class R339GradleSeedTest {
    @Test fun dependencyMetadataAndArtifactsAllowed() {
        assertTrue(R339GradleSeed.allowed("files-2.1/group/artifact/1/hash/a.jar"))
        assertTrue(R339GradleSeed.allowed("metadata-2.107/module-metadata.bin"))
    }
    @Test fun traversalAndMutableGradleStateRejected() {
        listOf("../a","files-2.1/../../x","files-2.1/a.lock","metadata-2.107/gc.properties","init.d/evil.gradle","files-2.1//a","files-2.1/./a","/files-2.1/a").forEach {
            assertFalse(it,R339GradleSeed.allowed(it))
        }
    }
}
