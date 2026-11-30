package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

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

    private fun fixture(action:(File,File,R87PersistentContent.Plan)->Unit) {
        val home=Files.createTempDirectory("r87-persistent").toFile()
        try {
            val parent=File(home,"runtime").apply{mkdir()}
            val root=File(parent,"rootfs").apply{mkdir()}
            val cas=File(home,"cas").apply{mkdir()}
            val objects=File(cas,"objects").apply{mkdir()}
            val file=File(root,path).apply{parentFile!!.mkdirs();writeText("durable contents");setExecutable(true)}
            val other="opt/appforge-device/jdk-17/lib/second"
            File(root,other).writeText("another object")
            val store=RuntimeGenerationStore(root)
            store.prepare(OfflineModuleId.ANDROID_CORE).use{it.commit(verify={})}
            val inventory=store.snapshot()
            val entries=mapOf(path to inventory.getValue(path),other to inventory.getValue(other))
            for((relative,e) in entries)File(root,relative).copyTo(File(objects,e.digest))
            action(root,cas,R87PersistentContent.Plan(store.treeDigest(inventory),entries))
        } finally {home.deleteRecursively()}
    }
    @Test fun journaledPackingAndRestorationPreserveOriginalSeal()=fixture{root,cas,p->
        val seal=File(root.parentFile,".v3-active-generation.json")
        val bytes=seal.readBytes()
        val before=RuntimeGenerationStore(root).snapshot()
        assertEquals(p.entries.values.sumOf{it.size},R87PersistentContent.packRoot(root,cas,p))
        assertTrue(R87PersistentContent.hasMarker(root))
        assertTrue(p.entries.keys.none{File(root,it).exists()})
        assertThrows(IllegalArgumentException::class.java){RuntimeGenerationStore(root).reviewArchiveSeal()}
        assertEquals(p.entries.values.sumOf{it.size},R87PersistentContent.restoreRoot(root,cas,p))
        assertFalse(R87PersistentContent.hasMarker(root))
        assertEquals(before,RuntimeGenerationStore(root).snapshot())
        assertArrayEquals(bytes,seal.readBytes())
        RuntimeGenerationStore(root).reviewArchiveSeal()
    }
    @Test fun interruptionResumesBothDirectionsWithoutReseal()=fixture{root,cas,p->
        val before=RuntimeGenerationStore(root).snapshot()
        assertThrows(IllegalStateException::class.java){
            R87PersistentContent.packRoot(root,cas,p,fault={if(it=="packed-file")error("interrupt")})
        }
        assertTrue(R87PersistentContent.hasMarker(root))
        assertEquals(1,p.entries.keys.count{File(root,it).exists()})
        R87PersistentContent.packRoot(root,cas,p)
        assertThrows(IllegalStateException::class.java){
            R87PersistentContent.restoreRoot(root,cas,p,fault={error("interrupt")})
        }
        assertTrue(R87PersistentContent.hasMarker(root))
        assertEquals(1,p.entries.keys.count{File(root,it).exists()})
        R87PersistentContent.restoreRoot(root,cas,p)
        assertEquals(before,RuntimeGenerationStore(root).snapshot())
        RuntimeGenerationStore(root).reviewArchiveSeal()
    }
    @Test fun corruptCentralObjectCannotRemoveOriginalBytes()=fixture{root,cas,p->
        val before=RuntimeGenerationStore(root).snapshot()
        File(cas,"objects/"+p.entries.values.first().digest).writeText("wrong")
        assertThrows(IllegalArgumentException::class.java){R87PersistentContent.packRoot(root,cas,p)}
        assertFalse(R87PersistentContent.hasMarker(root))
        assertEquals(before,RuntimeGenerationStore(root).snapshot())
        RuntimeGenerationStore(root).reviewArchiveSeal()
    }

    @Test fun packedCopyRestoresWithoutChangingLiveStorage()=fixture{root,cas,p->
        R87PersistentContent.packRoot(root,cas,p)
        val current=RuntimeGenerationStore(root).snapshot()
        val scratch=File(cas.parentFile,"scratch").apply{mkdir()}
        kotlinx.coroutines.runBlocking {
            R87PersistentContent.withRestoredCopy(root,cas,p,scratch){clone,workspace->
                assertTrue(workspace.isDirectory)
                assertFalse(R87PersistentContent.hasMarker(clone))
                RuntimeGenerationStore(clone).reviewArchiveSeal()
                assertEquals(R87PersistentContent.projection(current,p.entries),RuntimeGenerationStore(clone).snapshot())
                File(clone,path).writeText("changed only disposable copy")
            }
        }
        assertEquals(current,RuntimeGenerationStore(root).snapshot())
        assertTrue(R87PersistentContent.hasMarker(root))
        assertTrue(scratch.listFiles()!!.isEmpty())
    }
    @Test fun disposableCopyPreservesOriginalAndVerifiesSeal()=fixture{root,cas,p->
        val expected=RuntimeGenerationStore(root).snapshot()
        R87PersistentContent.packRoot(root,cas,p)
        val packed=RuntimeGenerationStore(root).snapshot()
        val scratch=File(cas.parentFile,"scratch").apply{mkdir()}
        kotlinx.coroutines.runBlocking {
            R87PersistentContent.withDisposableCopy(root,cas,p,scratch){clone,workspace->
                assertTrue(workspace.isDirectory)
                assertEquals(expected,RuntimeGenerationStore(clone).snapshot())
                RuntimeGenerationStore(clone).reviewArchiveSeal()
                File(clone,path).writeText("disposable modification")
            }
        }
        assertEquals(packed,RuntimeGenerationStore(root).snapshot())
        assertTrue(R87PersistentContent.hasMarker(root))
        assertTrue(scratch.listFiles()!!.isEmpty())
    }
    @Test fun disposableCorruptObjectNeverExecutes()=fixture{root,cas,p->
        R87PersistentContent.packRoot(root,cas,p)
        val scratch=File(cas.parentFile,"scratch").apply{mkdir()}
        val objectFile=File(cas,"objects/"+p.entries.values.first().digest)
        objectFile.writeBytes(ByteArray(objectFile.length().toInt()){1})
        var executed=false
        assertThrows(IllegalArgumentException::class.java){kotlinx.coroutines.runBlocking {
            R87PersistentContent.withDisposableCopy(root,cas,p,scratch){_,_->executed=true}
        }}
        assertFalse(executed)
        assertTrue(R87PersistentContent.hasMarker(root))
        assertTrue(scratch.listFiles()!!.isEmpty())
    }
    @Test fun failedPackedCopyActionStillPreservesOriginal()=fixture{root,cas,p->
        R87PersistentContent.packRoot(root,cas,p)
        val scratch=File(cas.parentFile,"scratch").apply{mkdir()}
        assertThrows(IllegalStateException::class.java){kotlinx.coroutines.runBlocking {
            R87PersistentContent.withRestoredCopy(root,cas,p,scratch){_,_->error("probe failed")}
        }}
        assertTrue(R87PersistentContent.hasMarker(root))
        assertTrue(p.entries.keys.none{File(root,it).exists()})
        assertTrue(scratch.listFiles()!!.isEmpty())
    }
}
