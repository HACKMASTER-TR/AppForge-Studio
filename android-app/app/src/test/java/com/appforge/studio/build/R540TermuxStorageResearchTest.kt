package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Synthetic two-hop groups exercise real R87 pack, restore and both copy paths.
 * Physical Research 3 verified the same canonical Java parser against actual
 * installed 48-package trees. This class does not activate the new runtime. */
class R540TermuxStorageResearchTest {
    private val intermediate=".l2s/.l2s.fixture0001"
    private val backing=intermediate+".0002"
    private val members=listOf("usr/bin/fixture","usr/bin/alias")
    private val ordinary="opt/appforge-device/jdk-17/lib/modules"
    private fun fixture(action:(File,File,R87PersistentContent.Plan)->Unit){
        val home=Files.createTempDirectory("r540-termux-storage-").toFile().canonicalFile
        try{
            val parent=File(home,"runtime").apply{check(mkdir())}
            val root=File(parent,"rootfs").apply{check(mkdir())}
            val cas=File(home,"cas").apply{check(mkdir())}
            val objects=File(cas,"objects").apply{check(mkdir())}
            val store=RuntimeGenerationStore(root)
            store.prepare(OfflineModuleId.ANDROID_CORE).use{tx->
                File(tx.root,backing).apply{parentFile!!.mkdirs();writeText("original backing")}
                Files.createSymbolicLink(File(tx.root,intermediate).toPath(),File(root,backing).toPath())
                for(relative in members){
                    val file=File(tx.root,relative)
                    file.parentFile!!.mkdirs()
                    Files.createSymbolicLink(file.toPath(),File(root,intermediate).toPath())
                }
                File(tx.root,ordinary).apply{parentFile!!.mkdirs();writeText("ordinary packable object")}
                Files.createSymbolicLink(File(tx.root,"ordinary-link").toPath(),PathsForTest.ordinary())
                tx.commit(verify={})
            }
            val full=store.snapshot()
            store.reviewArchiveSeal()
            val entry=full.getValue(ordinary)
            File(root,ordinary).copyTo(File(objects,entry.digest))
            action(root,cas,R87PersistentContent.Plan(store.treeDigest(full),mapOf(ordinary to entry)))
        }finally{home.deleteRecursively()}
    }
    private object PathsForTest {
        fun ordinary()=java.nio.file.Paths.get("/usr/bin/fixture")
    }
    @Test fun durableCopyPreservesTwoHopGroup()=fixture{root,cas,plan->exercise(root,cas,plan,false)}
    @Test fun disposableCopyPreservesTwoHopGroup()=fixture{root,cas,plan->exercise(root,cas,plan,true)}
    private fun exercise(root:File,cas:File,plan:R87PersistentContent.Plan,fast:Boolean){
        val store=RuntimeGenerationStore(root)
        val full=store.snapshot()
        val sealFile=File(root.parentFile,".v3-active-generation.json")
        val seal=sealFile.readBytes()
        assertEquals(plan.entries.values.sumOf{it.size},R87PersistentContent.packRoot(root,cas,plan))
        val packed=store.snapshot()
        val scratch=File(cas.parentFile,"scratch").apply{check(mkdir())}
        runBlocking{
            R540TermuxCopySeal.withVerifiedCopy(root,cas,plan,scratch,fast){clone,_,proof->
                assertEquals(3,proof.rebased)
                assertEquals(plan.seal,proof.sourceSeal)
                assertNotEquals(plan.seal,proof.projectedDigest)
                val expected=full.toMutableMap()
                expected[intermediate]=full.getValue(intermediate).copy(digest=File(clone,backing).path)
                for(relative in members)expected[relative]=full.getValue(relative).copy(digest=File(clone,intermediate).path)
                val copyStore=RuntimeGenerationStore(clone)
                assertEquals(expected,copyStore.snapshot())
                assertEquals(proof.projectedDigest,copyStore.treeDigest(expected))
                assertArrayEquals(seal,File(clone.parentFile,".v3-active-generation.json").readBytes())
                assertFalse(Files.isSameFile(File(root,backing).toPath(),File(clone,backing).toPath()))
                assertThrows(IllegalArgumentException::class.java){copyStore.reviewArchiveSeal()}
                File(clone,members.first()).writeText("clone only")
                assertEquals("clone only",File(clone,members.last()).readText())
                assertEquals("original backing",File(root,backing).readText())
            }
        }
        assertEquals(packed,store.snapshot())
        assertArrayEquals(seal,sealFile.readBytes())
        assertTrue(R87PersistentContent.hasMarker(root))
        assertTrue(scratch.listFiles()!!.isEmpty())
        R87PersistentContent.restoreRoot(root,cas,plan)
        assertEquals(full,store.snapshot())
        store.reviewArchiveSeal()
    }
    @Test fun corruptedCloneRejectedBeforeRebase()=fixture{root,cas,plan->
        R87PersistentContent.packRoot(root,cas,plan)
        val before=RuntimeGenerationStore(root).snapshot()
        val scratch=File(cas.parentFile,"scratch").apply{check(mkdir())}
        runBlocking{
            R87PersistentContent.withDisposableCopy(root,cas,plan,scratch){clone,_->
                File(clone,backing).writeText("corrupt")
                assertThrows(IllegalArgumentException::class.java){R540TermuxCopySeal.verifyAndRebase(root,clone,plan.seal)}
                assertEquals(File(root,backing).toPath(),Files.readSymbolicLink(File(clone,intermediate).toPath()))
            }
        }
        assertEquals(before,RuntimeGenerationStore(root).snapshot())
        assertEquals("original backing",File(root,backing).readText())
    }
    @Test fun candidateCloneUsesTermuxRawGateAndRetainsIndependentProjection()=fixture{root,cas,plan->
        val store=RuntimeGenerationStore(root)
        val before=store.acceptanceInventory()
        val scratch=File(cas.parentFile,"scratch").apply{check(mkdir())}
        val events=mutableListOf<String>()
        var scans=0
        runBlocking{
            store.withDiagnosticClone(scratch,candidateInventory={
                scans++
                val entries=store.acceptanceInventory()
                assertEquals(before,entries)
                R540PathStableGeneration.VerifiedInventory(plan.seal,entries)
            },timing={events.add(it)}){clone->
                assertEquals("original backing",File(clone,members.first()).readText())
                assertFalse(Files.isSameFile(File(root,backing).toPath(),File(clone,backing).toPath()))
                File(clone,members.first()).writeText("disposable")
                assertEquals("original backing",File(root,backing).readText())
            }
        }
        assertEquals(3,scans)
        assertTrue(events.contains("R548_CLONE_RAW_INVENTORY_GATE=TERMUX_VERIFIER"))
        assertEquals(before,store.acceptanceInventory())
        assertTrue(scratch.listFiles().orEmpty().isEmpty())
    }
    @Test fun packedBackingRejectedBeforeCopy()=fixture{root,cas,plan->
        val store=RuntimeGenerationStore(root)
        val before=store.snapshot()
        val scratch=File(cas.parentFile,"scratch").apply{check(mkdir())}
        val bad=R87PersistentContent.Plan(plan.seal,plan.entries+(backing to before.getValue(backing)))
        var executed=false
        assertThrows(IllegalArgumentException::class.java){runBlocking{
            R540TermuxCopySeal.withVerifiedCopy(root,cas,bad,scratch,true){_,_,_->executed=true}
        }}
        assertFalse(executed)
        assertEquals(before,store.snapshot())
        assertFalse(R87PersistentContent.hasMarker(root))
    }
}
