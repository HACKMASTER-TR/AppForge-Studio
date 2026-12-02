package com.appforge.studio.build

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class R400NativeIdentityTest {
    @get:Rule val temp = TemporaryFolder()
    private fun script(name: String, body: String): Pair<File,File> {
        val root = temp.newFolder()
        val file = File(root,"app/$name")
        file.parentFile.mkdirs()
        file.writeText(body)
        return root to file
    }

    @Test fun detectsKotlinApplicationIdNotNamespace() {
        val (root,_) = script("build.gradle.kts", """
            android {
                namespace = "com.example.code"
                defaultConfig {
                    applicationId = "com.appforgestudio.coretest"
                }
            }
        """.trimIndent())
        assertEquals("com.appforgestudio.coretest", R400NativeIdentity.detect(root))
    }
    @Test fun detectsGroovyLiteral() {
        val (root,_) = script("build.gradle", "android {\n defaultConfig {\n applicationId 'com.example.nativeapp'\n }\n}")
        assertEquals("com.example.nativeapp", R400NativeIdentity.detect(root))
    }
    @Test fun editsOnlyLiteralAndKeepsNamespace() {
        val (root,file) = script("build.gradle.kts", "android {\n namespace = \"com.example.code\"\n applicationId = \"com.example.old\"\n}")
        assertTrue(R400NativeIdentity.applyRequested(root,"com.example.newapp"))
        assertTrue(file.readText().contains("namespace = \"com.example.code\""))
        assertEquals("com.example.newapp",R400NativeIdentity.detect(root))
        assertFalse(R400NativeIdentity.applyRequested(root,"com.example.newapp"))
    }
    @Test fun refusesAmbiguousOrDynamicIdentity() {
        val (root,file) = script("build.gradle.kts", "applicationId = \"com.example.old\"\napplicationIdSuffix = \".debug\"")
        val original = file.readText()
        assertNull(R400NativeIdentity.detect(root))
        assertFalse(R400NativeIdentity.applyRequested(root,"com.example.newapp"))
        assertEquals(original,file.readText())
        file.writeText("applicationId = providers.gradleProperty(\"id\").get()")
        assertNull(R400NativeIdentity.detect(root))
    }
}
