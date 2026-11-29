package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class R79R86IntegratedTest {
    @Test fun allowlistSeparatesToolCategoriesAndRejectsUnownedPaths() {
        assertEquals("JDK",R79R86Integrated.category("opt/appforge-device/jdk-17/lib/modules"))
        assertEquals("NDK_LLVM_CMAKE",R79R86Integrated.category("opt/appforge-device/android-sdk/ndk/27.1.12297006/source.properties"))
        assertEquals("ANDROID_SDK",R79R86Integrated.category("opt/appforge-device/android-sdk/platforms/android-37/android.jar"))
        assertEquals("GRADLE_MAVEN",R79R86Integrated.category("root/.gradle-appforge/caches/modules-2/files-2.1/example/file.jar"))
        assertNull(R79R86Integrated.category("workspace/project.txt"))
        assertNull(R79R86Integrated.category("opt/appforge-device/jdk-17/../secret"))
    }
    @Test fun aliasesDoNotBecomeIndependentSavings() {
        val a=R79R86Integrated.Candidate(OfflineModuleId.ANDROID_CORE,"opt/appforge-device/jdk-17/lib/modules","a".repeat(64),12,"inode-1","JDK")
        val b=a.copy(owner=OfflineModuleId.PYTHON_ANDROID)
        assertTrue(R79R86Integrated.groups(listOf(a,b)).isEmpty())
        val c=b.copy(inode="inode-2")
        assertEquals(12L,R79R86Integrated.groups(listOf(a,c)).single().excess)
    }
    @Test fun reconstructionPreservesOriginalBytesAndPermissions() {
        val home=Files.createTempDirectory("r79-reconstruct").toFile()
        try {
            val parent=File(home,"runtime").apply{mkdir()}
            val root=File(parent,"rootfs").apply{mkdir()}
            val scratch=File(home,"scratch").apply{mkdir()}
            val original=File(root,"tool").apply{writeText("same");setExecutable(true)}
            val store=RuntimeGenerationStore(root)
            store.prepare(OfflineModuleId.ANDROID_CORE).use{it.commit(verify={})}
            val objectFile=File(home,"object").apply{writeText("same")}
            runBlocking {
                store.withDiagnosticClone(scratch,sourceFor={if(it=="tool")objectFile else null}){clone->
                    val restored=File(clone,"tool")
                    assertEquals("same",restored.readText())
                    assertEquals(original.canExecute(),restored.canExecute())
                    assertFalse(Files.isSameFile(restored.toPath(),objectFile.toPath()))
                    restored.writeText("different")
                }
            }
            assertEquals("same",objectFile.readText());assertEquals("same",original.readText())
            store.reviewArchiveSeal();assertTrue(scratch.listFiles()!!.isEmpty())
        } finally {home.deleteRecursively()}
    }
    @Test fun wrongSameSizeObjectCannotExecute() {
        val home=Files.createTempDirectory("r79-corrupt").toFile()
        try {
            val parent=File(home,"runtime").apply{mkdir()}
            val root=File(parent,"rootfs").apply{mkdir()}
            File(root,"tool").writeText("same")
            val scratch=File(home,"scratch").apply{mkdir()}
            val store=RuntimeGenerationStore(root)
            store.prepare(OfflineModuleId.ANDROID_CORE).use{it.commit(verify={})}
            val wrong=File(home,"wrong").apply{writeText("evil")}
            var ran=false
            assertThrows(IllegalArgumentException::class.java){runBlocking {
                store.withDiagnosticClone(scratch,sourceFor={if(it=="tool")wrong else null}){ran=true}
            }}
            assertFalse(ran);store.reviewArchiveSeal();assertTrue(scratch.listFiles()!!.isEmpty())
        } finally {home.deleteRecursively()}
    }
}
