package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R593StorageReceiptTest {
    private val keep=R564StorageAudit.STAGE
    private val fresh="stage-12345678-1234-1234-1234-123456789abc"
    private val apk="a".repeat(64)
    @Test fun durablePolicyScopeRejectsChangedStageOrMixedRouting(){
        val parent=Files.createTempDirectory("r593").toFile().canonicalFile
        try{
            val home=File(parent,fresh).apply{mkdir()}
            val record=R593StorageReceipt.Record(fresh,apk,listOf(keep),33000000000L)
            R593StorageReceipt.publish(home,record)
            assertEquals(record,R593StorageReceipt.read(home))
            val ids=listOf(keep,fresh).sorted()
            R593StorageReceipt.requireScope(record,fresh,apk,ids,false)
            assertThrows(IllegalArgumentException::class.java){R593StorageReceipt.requireScope(record,fresh,apk,ids,true)}
            assertThrows(IllegalArgumentException::class.java){R593StorageReceipt.requireScope(record,fresh,"b".repeat(64),ids,false)}
            assertThrows(IllegalArgumentException::class.java){R593StorageReceipt.requireScope(record,fresh,apk,listOf(fresh),false)}
            assertTrue(R593StorageReceipt.report(record,40000000000L).contains("R593_STORAGE_ACCEPTANCE=NOT_RUN"))
        }finally{parent.deleteRecursively()}
    }
}
