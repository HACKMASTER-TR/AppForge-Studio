package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/**
 * Research characterization of the actual AppForge storage implementation.
 * No Crest runtime dispatch, production reseal or packing policy is changed.
 * The fixed synthetic group is deliberately generated in a disposable root.
 */
class R540CrestStorageResearchTest {
    private val backing = ".l2s/.l2s.42"
    private val marker = backing + ".0002"
    private val memberPaths = listOf("usr/bin/perl-fixture", "usr/bin/perl-alias")
    private val ordinary = "opt/appforge-device/jdk-17/lib/modules"

    private fun fixture(action:(File,File,R87PersistentContent.Plan)->Unit) {
        val home = Files.createTempDirectory("r540-crest-storage-").toFile().canonicalFile
        try {
            val parent = File(home,"runtime").apply{check(mkdir())}
            val root = File(parent,"rootfs").apply{check(mkdir())}
            val cas = File(home,"cas").apply{check(mkdir())}
            val objects = File(cas,"objects").apply{check(mkdir())}
            val store = RuntimeGenerationStore(root)
            // Populate a brand-new synthetic generation. Its final absolute
            // path is known; no pre-existing .l2s root is renamed here.
            store.prepare(OfflineModuleId.ANDROID_CORE).use { tx ->
                File(tx.root,backing).apply{parentFile!!.mkdirs();writeText("original backing")}
                File(tx.root,marker).writeText("")
                File(tx.root,ordinary).apply{parentFile!!.mkdirs();writeText("ordinary packable object")}
                for(relative in memberPaths){
                    val link=File(tx.root,relative)
                    link.parentFile!!.mkdirs()
                    Files.createSymbolicLink(link.toPath(),File(root,backing).toPath())
                }
                tx.commit(verify={})
            }
            val full=store.snapshot()
            store.reviewArchiveSeal()
            assertEquals("file",full.getValue(backing).kind)
            assertEquals("file",full.getValue(marker).kind)
            for(relative in memberPaths){
                assertEquals("link",full.getValue(relative).kind)
                assertEquals(File(root,backing).path,full.getValue(relative).digest)
            }
            val entry=full.getValue(ordinary)
            File(root,ordinary).copyTo(File(objects,entry.digest))
            action(root,cas,R87PersistentContent.Plan(store.treeDigest(full),mapOf(ordinary to entry)))
        }finally{home.deleteRecursively()}
    }

    @Test fun actualR87DurableRestoredCopyRequiresAnIndependentLinkProjection()=fixture{root,cas,plan->
        exercise(root,cas,plan,false)
    }

    @Test fun actualR87FastDisposableCopyRequiresAnIndependentLinkProjection()=fixture{root,cas,plan->
        exercise(root,cas,plan,true)
    }

    private fun exercise(root:File,cas:File,plan:R87PersistentContent.Plan,fast:Boolean){
        val store=RuntimeGenerationStore(root)
        val full=store.snapshot()
        val originalSeal=File(root.parentFile,".v3-active-generation.json").readBytes()
        assertEquals(plan.entries.values.sumOf{it.size},R87PersistentContent.packRoot(root,cas,plan))
        val packed=store.snapshot()
        assertFalse(File(root,ordinary).exists())
        assertTrue(R87PersistentContent.hasMarker(root))
        val scratch=File(cas.parentFile,"scratch").apply{check(mkdir())}
        val action:suspend(File,File)->Unit={clone,_->
            val copyStore=RuntimeGenerationStore(clone)
            val raw=copyStore.snapshot()
            assertEquals(full,raw)
            assertEquals(plan.seal,copyStore.treeDigest(raw))
            for(relative in memberPaths){
                val link=File(clone,relative).toPath()
                // Current R87 raw seal passes while the host link aliases
                // the original backing, not its independent copied file.
                assertEquals(File(root,backing).toPath(),Files.readSymbolicLink(link))
                assertTrue(Files.isSameFile(link,File(root,backing).toPath()))
                assertFalse(Files.isSameFile(link,File(clone,backing).toPath()))
                // Fixture-only exact substitution. This is NOT an adapter
                // for arbitrary Crest roots; device rebase remains separate.
                val tmp=link.resolveSibling(link.fileName.toString()+".research-part")
                Files.createSymbolicLink(tmp,File(clone,backing).toPath())
                Files.move(tmp,link,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            }
            val rebased=copyStore.snapshot()
            val expected=full.toMutableMap()
            for(relative in memberPaths)expected[relative]=full.getValue(relative).copy(digest=File(clone,backing).path)
            assertEquals(expected,rebased)
            assertNotEquals(plan.seal,copyStore.treeDigest(rebased))
            // Never overwrite the source's original seal to hide the path change.
            assertArrayEquals(originalSeal,File(clone.parentFile,".v3-active-generation.json").readBytes())
            assertThrows(IllegalArgumentException::class.java){copyStore.reviewArchiveSeal()}
            File(clone,memberPaths.first()).writeText("clone only")
            assertEquals("clone only",File(clone,memberPaths.last()).readText())
            assertEquals("original backing",File(root,backing).readText())
            assertTrue(Files.isRegularFile(File(clone,backing).toPath(),LinkOption.NOFOLLOW_LINKS))
        }
        runBlocking{
            if(fast)R87PersistentContent.withDisposableCopy(root,cas,plan,scratch,action=action)
            else R87PersistentContent.withRestoredCopy(root,cas,plan,scratch,action=action)
        }
        assertEquals(packed,store.snapshot())
        assertArrayEquals(originalSeal,File(root.parentFile,".v3-active-generation.json").readBytes())
        assertTrue(R87PersistentContent.hasMarker(root))
        assertTrue(scratch.listFiles()!!.isEmpty())
        R87PersistentContent.restoreRoot(root,cas,plan)
        assertEquals(full,store.snapshot())
        store.reviewArchiveSeal()
    }

    @Test fun verifiedCrestDurableCopyUsesSharedRebase()=fixture{root,cas,plan->
        exerciseVerified(root,cas,plan,false)
    }

    @Test fun verifiedCrestFastCopyUsesSharedRebase()=fixture{root,cas,plan->
        exerciseVerified(root,cas,plan,true)
    }

    private fun exerciseVerified(root:File,cas:File,plan:R87PersistentContent.Plan,fast:Boolean){
        val store=RuntimeGenerationStore(root)
        val full=store.snapshot()
        val originalSeal=File(root.parentFile,".v3-active-generation.json").readBytes()
        R87PersistentContent.packRoot(root,cas,plan)
        val packed=store.snapshot()
        val scratch=File(cas.parentFile,"verified-scratch").apply{check(mkdir())}
        runBlocking{
            R540CrestCopySeal.withVerifiedCopy(root,cas,plan,scratch,fast){clone,_,proof->
                assertEquals(2,proof.rebased)
                assertEquals(plan.seal,proof.sourceSeal)
                assertNotEquals(plan.seal,proof.projectedDigest)
                val expected=full.toMutableMap()
                for(relative in memberPaths)expected[relative]=full.getValue(relative).copy(digest=File(clone,backing).path)
                val cloneStore=RuntimeGenerationStore(clone)
                assertEquals(expected,cloneStore.snapshot())
                assertEquals(proof.projectedDigest,cloneStore.treeDigest(expected))
                assertArrayEquals(originalSeal,File(clone.parentFile,".v3-active-generation.json").readBytes())
                File(clone,memberPaths.first()).writeText("verified clone only")
                assertEquals("verified clone only",File(clone,memberPaths.last()).readText())
                assertEquals("original backing",File(root,backing).readText())
            }
        }
        assertEquals(packed,store.snapshot())
        assertArrayEquals(originalSeal,File(root.parentFile,".v3-active-generation.json").readBytes())
        assertTrue(R87PersistentContent.hasMarker(root))
        assertTrue(scratch.listFiles()!!.isEmpty())
        R87PersistentContent.restoreRoot(root,cas,plan)
        assertEquals(full,store.snapshot())
        store.reviewArchiveSeal()
    }

    @Test fun corruptRawCloneCannotBeRebasedOrExecuted()=fixture{root,cas,plan->
        R87PersistentContent.packRoot(root,cas,plan)
        val before=RuntimeGenerationStore(root).snapshot()
        val scratch=File(cas.parentFile,"negative-scratch").apply{check(mkdir())}
        runBlocking{
            R87PersistentContent.withDisposableCopy(root,cas,plan,scratch){clone,_->
                val link=File(clone,memberPaths.first()).toPath()
                File(clone,backing).writeText("corrupt clone")
                assertThrows(IllegalArgumentException::class.java){R540CrestCopySeal.verifyAndRebase(root,clone,plan.seal)}
                assertEquals(File(root,backing).toPath(),Files.readSymbolicLink(link))
            }
        }
        assertEquals(before,RuntimeGenerationStore(root).snapshot())
        assertEquals("original backing",File(root,backing).readText())
    }

    @Test fun packedCrestBackingPlanIsRejectedBeforeAction()=fixture{root,cas,plan->
        val store=RuntimeGenerationStore(root)
        val before=store.snapshot()
        val scratch=File(cas.parentFile,"blocked-scratch").apply{check(mkdir())}
        val bad=R87PersistentContent.Plan(plan.seal,plan.entries+(backing to before.getValue(backing)))
        var executed=false
        assertThrows(IllegalArgumentException::class.java){runBlocking{
            R540CrestCopySeal.withVerifiedCopy(root,cas,bad,scratch,true){_,_,_->executed=true}
        }}
        assertFalse(executed)
        assertEquals(before,store.snapshot())
        assertFalse(R87PersistentContent.hasMarker(root))
    }

    @Test fun actualR540PointerSelectionAndRollbackDoNotMoveRoots(){
        val home=Files.createTempDirectory("r540-crest-pointer-").toFile().canonicalFile
        try{
            val parent=File(home,"r540-migration-v1").apply{check(mkdir())}
            val first=File(parent,"stage-11111111-1111-1111-1111-111111111111").apply{check(mkdir())}
            val second=File(parent,"stage-22222222-2222-2222-2222-222222222222").apply{check(mkdir())}
            val states=listOf(first,second).associateWith{root->
                File(root,backing).apply{parentFile!!.mkdirs();writeText(root.name)}
                File(root,marker).writeText("")
                for(relative in memberPaths){
                    val link=File(root,relative)
                    link.parentFile!!.mkdirs()
                    Files.createSymbolicLink(link.toPath(),File(root,backing).toPath())
                }
                RuntimeGenerationStore(root).snapshot()
            }
            val store=R540SelectionStore(parent)
            val refs=listOf(first,second).map{root->
                R540SelectionStore.Ref(root.name,RuntimeGenerationStore(root).treeDigest(states.getValue(root)))
            }
            val verify:(R540SelectionStore.Ref)->Unit={ref->
                val root=File(parent,ref.stage)
                assertEquals(ref.proofSha256,RuntimeGenerationStore(root).treeDigest(RuntimeGenerationStore(root).snapshot()))
            }
            store.select(refs[0],0,true,verify)
            store.select(refs[1],1,true,verify)
            store.rollback(2,true,verify={ref->verify(requireNotNull(ref))})
            assertEquals(refs[0],store.read().current)
            assertEquals(refs[1],store.read().previous)
            for((root,inventory) in states){
                assertEquals(inventory,RuntimeGenerationStore(root).snapshot())
                assertEquals(root.name,File(root,memberPaths.first()).readText())
            }
        }finally{home.deleteRecursively()}
    }
}
