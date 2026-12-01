package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class R78DTmpRecoveryTest {
    private fun digest(m:Map<String,RuntimeGenerationStore.Entry>)=MessageDigest.getInstance("SHA-256")
        .digest(m.toSortedMap().entries.joinToString("\n"){it.key+"\t"+it.value}.toByteArray()).joinToString(""){"%02x".format(it)}
    private fun fixture(block:(File,File,RuntimeGenerationStore,String,String,String)->Unit) {
        val home=Files.createTempDirectory("r78d-test").toFile()
        try {
            val root=File(home,"rootfs").apply{mkdir()}
            File(root,"tmp").mkdir()
            File(root,"tmp/keep").writeText("keep")
            File(root,"tool").writeText("original")
            val store=RuntimeGenerationStore(root)
            store.prepare(OfflineModuleId.ANDROID_CORE).use{it.commit(verify={})}
            val seal=File(home,".v3-active-generation.json").readText()
            val expected=JSONObject(seal).getString("digest")
            File(root,"tmp/extra").writeBytes(ByteArray(2463){7})
            val observed=digest(store.snapshot())
            block(home,root,store,expected,observed,seal)
        }finally{home.deleteRecursively()}
    }
    @Test fun quarantineRestoresOriginalSealWithoutResealingAndIsIdempotent()=fixture{home,root,store,expected,observed,seal->
        val result=store.quarantineProvenTmp(expected,observed,2463,verify={})
        assertFalse(result.resumed)
        assertEquals(2463L,result.bytes)
        assertFalse(File(root,"tmp/extra").exists())
        assertArrayEquals(ByteArray(2463){7},File(home,".r78d-quarantined-file").readBytes())
        assertEquals("keep",File(root,"tmp/keep").readText())
        assertEquals(seal,File(home,".v3-active-generation.json").readText())
        store.reviewArchiveSeal()
        assertTrue(store.quarantineProvenTmp(expected,observed,2463,verify={}).resumed)
    }
    @Test fun bothInterruptionBoundariesResumeWithoutLosingFile() {
        for(point in listOf("before-move","after-move"))fixture{home,root,store,expected,observed,seal->
            assertThrows(IllegalStateException::class.java){store.quarantineProvenTmp(expected,observed,2463,verify={},fault={if(it==point)error("interrupted")})}
            assertTrue(File(home,".r78d-tmp-recovery.json").isFile)
            assertTrue(File(root,"tmp/extra").isFile xor File(home,".r78d-quarantined-file").isFile)
            assertThrows(IllegalArgumentException::class.java){store.reviewArchiveSeal()}
            assertTrue(store.quarantineProvenTmp(expected,observed,2463,verify={}).resumed)
            store.reviewArchiveSeal()
            assertEquals(seal,File(home,".v3-active-generation.json").readText())
        }
    }
    @Test fun unrelatedMutationBlocksQuarantine()=fixture{home,root,store,expected,observed,seal->
        File(root,"tool").writeText("unrelated")
        assertThrows(IllegalArgumentException::class.java){store.quarantineProvenTmp(expected,observed,2463,verify={})}
        assertTrue(File(root,"tmp/extra").isFile)
        assertFalse(File(home,".r78d-quarantined-file").exists())
        assertEquals(seal,File(home,".v3-active-generation.json").readText())
    }
    @Test fun changedRetainedBytesBlockCompletion()=fixture{home,root,store,expected,observed,seal->
        assertThrows(IllegalStateException::class.java){store.quarantineProvenTmp(expected,observed,2463,verify={},fault={if(it=="after-move")error("interrupted")})}
        File(home,".r78d-quarantined-file").writeBytes(ByteArray(2463){8})
        assertThrows(IllegalArgumentException::class.java){store.quarantineProvenTmp(expected,observed,2463,verify={})}
        assertTrue(File(home,".r78d-tmp-recovery.json").exists())
        assertEquals(seal,File(home,".v3-active-generation.json").readText())
    }
}
