package com.appforge.studio.build
import org.junit.Assert.*
import org.junit.Test

class R340FailureSupportTest {
    @Test fun credentialLinesAndUrlSecretsAreRedacted() {
        val raw = "Caused by: java.lang.IllegalStateException\npassword=unsafe\nhttps://user:pass@example.com/a?secret=bad\n\tat org.gradle.Example.run(Example.java:42)"
        val safe = R340FailureReport.payload(raw)
        assertFalse(safe.contains("unsafe")); assertFalse(safe.contains("user:pass")); assertFalse(safe.contains("secret=bad"))
        assertTrue(safe.contains("Example.java:42"))
    }
    @Test fun oversizedReportsExplicitlyMarkTruncation() {
        val safe = R340FailureReport.payload("FIRST\n" + "x".repeat(200000) + "\nLAST")
        assertTrue(safe.startsWith("FIRST")); assertTrue(safe.endsWith("LAST"))
        assertTrue(safe.contains("TRUNCATED_HEAD_AND_TAIL"))
        assertTrue(safe.length <= 180000)
    }
    @Test fun partialCacheRequiresGradleArtifactHashPath() {
        val hash = "a".repeat(40)
        assertTrue(R340PartialGradleSeed.allowed("com.android.tools/sdklib/31.11.0/$hash/sdklib.jar"))
        assertFalse(R340PartialGradleSeed.allowed("com.android.tools/../31.11.0/$hash/sdklib.jar"))
        assertFalse(R340PartialGradleSeed.allowed("com.android.tools/sdklib/31.11.0/bad/sdklib.jar"))
        assertFalse(R340PartialGradleSeed.allowed("com.android.tools/sdklib/31.11.0/$hash/file.lock"))
    }
}
