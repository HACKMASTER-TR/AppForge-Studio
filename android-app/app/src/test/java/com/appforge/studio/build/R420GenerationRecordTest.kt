package com.appforge.studio.build

import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class R420GenerationRecordTest {
    @get:Rule val temp=TemporaryFolder()
    private fun record(previous:String,changed:JSONArray=JSONArray())=JSONObject()
        .put("schema",1).put("module","RUST_ANDROID_NDK")
        .put("previous",previous).put("previousDigest","a".repeat(64)).put("changed",changed)

    @Test fun legacyLargeRecordDoesNotBlockAndProtectsPrevious() {
        val parent=temp.newFolder().canonicalFile
        val root=File(parent,"rootfs").apply{mkdir()}
        val previous=File(parent,".v3-previous-"+UUID.randomUUID()).apply{mkdir()}
        val marker=File(previous,"keep").apply{writeText("rollback")}
        val file=File(root,"opt/appforge-device/generations-v4/latest.json")
        require(file.parentFile!!.mkdirs())
        val paths=JSONArray()
        repeat(55000){paths.put("opt/appforge-device/"+ "nested/".repeat(10)+"file-$it")}
        R420GenerationRecord.write(file,record(previous.name,paths))
        assertTrue(file.length()>4L*1024*1024)
        val before=RustProjectPolicy.digest(file)
        assertEquals(previous.name,R420GenerationRecord.read(file).previous)
        assertEquals(0,RuntimeStorageBudget.oldSnapshotBudget(root,parent.listFiles()!!.toList()).count)
        RuntimeStorageBudget.requireAdmission(root,available=Long.MAX_VALUE)
        assertEquals(before,RustProjectPolicy.digest(file))
        assertEquals("rollback",marker.readText())
    }

    @Test fun invalidPreviousCannotAuthorizeCleanup() {
        val file=temp.newFile()
        file.writeText(record("../user-data").toString())
        assertThrows(IllegalArgumentException::class.java){R420GenerationRecord.read(file)}
        assertTrue(file.isFile)
    }

    @Test fun excessiveRecordStillFailsWithExplicitBound() {
        val file=temp.newFile()
        RandomAccessFile(file,"rw").use{it.setLength(R420GenerationRecord.MAX_BYTES+1)}
        val error=assertThrows(IllegalArgumentException::class.java){R420GenerationRecord.read(file)}
        assertTrue(error.message.orEmpty().contains("GENERATION_RECORD"))
        assertEquals(R420GenerationRecord.MAX_BYTES+1,file.length())
    }
}
