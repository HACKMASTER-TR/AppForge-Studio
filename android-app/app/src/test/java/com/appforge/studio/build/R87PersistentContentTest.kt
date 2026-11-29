package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R87PersistentContentTest {
    private val e=RuntimeGenerationStore.Entry("file",12,"a".repeat(64),false,"OWNER_READ,OWNER_WRITE")
    private val path="opt/appforge-device/jdk-17/lib/modules"
    @Test fun missingEntryReconstructsOriginalLogicalInventory() {
        val retained=mapOf("other" to e)
        assertEquals(retained+(path to e),R87PersistentContent.projection(retained,mapOf(path to e)))
    }
    @Test fun changedPresentEntryCannotBeHiddenByProjection() {
        assertThrows(IllegalArgumentException::class.java){
            R87PersistentContent.projection(mapOf(path to e.copy(digest="b".repeat(64))),mapOf(path to e))
        }
    }
    @Test fun resumedPresentExactFileIsAcceptedWithoutDuplicateRecord() {
        assertEquals(mapOf(path to e),R87PersistentContent.projection(mapOf(path to e),mapOf(path to e)))
    }
    @Test fun unexpectedRetainedEntryIsNotDiscarded() {
        val current=mapOf("unrelated" to e.copy(size=1))
        assertTrue(R87PersistentContent.projection(current,mapOf(path to e)).containsKey("unrelated"))
    }
}
