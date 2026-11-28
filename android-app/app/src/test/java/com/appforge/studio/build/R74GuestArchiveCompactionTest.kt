package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R74GuestArchiveCompactionTest {
    private fun fixture(run:(File,RuntimeGenerationStore,File,R70SharedArchives.Pin,File)->Unit) {
        val home=Files.createTempDirectory("r74-compact").toFile()
        try {
            val root=File(home,"runtime/rootfs").apply{mkdirs()}
            File(root,"tool").writeText("installed")
            val store=RuntimeGenerationStore(root)
            val relative="opt/appforge-device/cache/fixture.zip"
            store.prepare(OfflineModuleId.ANDROID_CORE).use {tx->
                File(tx.root,relative).apply{parentFile!!.mkdirs();writeText("pinned archive")}
                tx.commit(verify={})
            }
            val guest=File(root,relative)
            val pin=R70SharedArchives.Pin("fixture.zip",VerifiedModuleDownload.sha(guest),guest.length())
            val central=R70SharedArchives.directory(home)
            R70SharedArchives.objectFile(central,pin.sha).writeBytes(guest.readBytes())
            run(root,store,central,pin,guest)
        } finally {home.deleteRecursively()}
    }
    @Test fun compactionPreservesToolsAndRollbackAndIsIdempotent() = fixture {root,store,central,pin,guest->
        val old=root.parentFile!!.listFiles()!!.single{it.name.startsWith(".v3-previous-")}
        val expected=File(old,"tool").readText()
        assertEquals(1 to guest.length(),store.compactInstallArchives(listOf(pin),central,{}))
        assertFalse(guest.exists())
        assertEquals("installed",File(root,"tool").readText())
        assertEquals(expected,File(old,"tool").readText())
        store.reviewArchiveSeal()
        assertTrue(store.rollbackAvailable(OfflineModuleId.ANDROID_CORE))
        assertEquals(0 to 0L,store.compactInstallArchives(listOf(pin),central,{}))
    }
    @Test fun resumesAfterDeletionAndAfterSealWithoutBlessingOtherChanges() {
        for(point in listOf("archive-removed","sealed"))fixture {root,store,central,pin,guest->
            assertThrows(IllegalStateException::class.java){
                store.compactInstallArchives(listOf(pin),central,{},fault={if(it==point)error("injected")})
            }
            assertFalse(guest.exists())
            assertTrue(File(root.parentFile,".r74-archive-compaction.json").isFile)
            assertFalse(store.rollbackAvailable(OfflineModuleId.ANDROID_CORE))
            assertThrows(IllegalArgumentException::class.java){store.recover()}
            assertEquals(0 to 0L,store.compactInstallArchives(listOf(pin),central,{}))
            store.reviewArchiveSeal()
        }
    }
    @Test fun centralDamagePreventsDeletion() = fixture {root,store,central,pin,guest->
        R70SharedArchives.objectFile(central,pin.sha).writeText("damaged")
        assertThrows(IllegalArgumentException::class.java){store.compactInstallArchives(listOf(pin),central,{})}
        assertTrue(guest.isFile);store.reviewArchiveSeal()
        assertFalse(File(root.parentFile,".r74-archive-compaction.json").exists())
    }
    @Test fun unrelatedMutationDuringInterruptionBlocksResealing() = fixture {root,store,central,pin,guest->
        assertThrows(IllegalStateException::class.java){
            store.compactInstallArchives(listOf(pin),central,{},fault={if(it=="journal")error("injected")})
        }
        File(root,"tool").writeText("changed")
        assertThrows(IllegalArgumentException::class.java){store.compactInstallArchives(listOf(pin),central,{})}
        assertTrue(guest.isFile)
        assertTrue(File(root.parentFile,".r74-archive-compaction.json").isFile)
    }
}
