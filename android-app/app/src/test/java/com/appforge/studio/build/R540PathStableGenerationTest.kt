package com.appforge.studio.build

import com.appforge.studio.terminal.LinuxArchitecture
import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R540PathStableGenerationTest {
    private val owner=OfflineModuleId.ANDROID_CORE
    private val arch=LinuxArchitecture.ARM64
    private val intermediate=".l2s/.l2s.fixture0001"
    private val backing=intermediate+".0002"
    private val member="usr/bin/fixture"
    private fun fixture(action:(File,File)->Unit){
        val home=Files.createTempDirectory("r540-stable-").toFile().canonicalFile
        try{
            val family=File(home,"r540-migration-v1").apply{check(mkdir())}
            val legacy=File(home,"legacy").apply{check(mkdir());File(this,"user-data").writeText("untouched")}
            action(family,legacy)
            assertEquals("untouched",File(legacy,"user-data").readText())
        }finally{home.deleteRecursively()}
    }
    private fun stage(family:File,n:Int):File{
        val stage=File(family,"stage-00000000-0000-0000-0000-"+n.toString().padStart(12,'0')).apply{check(mkdir())}
        val root=IsolatedModuleRuntimeV2.layout(stage,owner,arch).linux.rootfsDirectory
        check(root.mkdirs())
        File(root,"vendor").writeText("verified baseline")
        return stage
    }
    private fun begin(stage:File)=R540PathStableGeneration.begin(stage,owner,arch){File(it,"vendor").readText()=="verified baseline"}
    private fun open(stage:File)=R540PathStableGeneration.open(stage,owner,arch)
    private fun seed(root:File,targets:File=root){
        File(root,backing).apply{parentFile!!.mkdirs();writeText("payload")}
        Files.createSymbolicLink(File(root,intermediate).toPath(),File(targets,backing).toPath())
        for(path in listOf(member,"usr/bin/alias")){
            val link=File(root,path)
            link.parentFile!!.mkdirs()
            Files.createSymbolicLink(link.toPath(),File(targets,intermediate).toPath())
        }
    }
    private fun complete(stage:File):String=begin(stage).use{
        seed(it.root)
        it.complete(verify={root->assertEquals("payload",File(root,member).readText())})
    }
    @Test fun immutableRootSelectionAndRollback()=fixture{family,_->
        val a=stage(family,1);val b=stage(family,2)
        val ad=complete(a);val bd=complete(b)
        val roots=listOf(a,b).associateWith{open(it).root}
        val inventory=roots.values.associateWith{RuntimeGenerationStore(it).snapshot()}
        val pointer=R540SelectionStore(family)
        val ar=R540SelectionStore.Ref(a.name,ad);val br=R540SelectionStore.Ref(b.name,bd)
        val verify:(R540SelectionStore.Ref)->Unit={r->assertEquals(r.proofSha256,open(File(family,r.stage)).verifiedDigest())}
        pointer.select(ar,0,true,verify)
        pointer.select(br,1,true,verify)
        pointer.rollback(2,true,verify={verify(requireNotNull(it))})
        assertEquals(ar,pointer.read().current)
        for((root,before) in inventory){
            assertEquals(before,RuntimeGenerationStore(root).snapshot())
            assertEquals("payload",File(root,member).readText())
            assertFalse(File(root.parentFile,".v3-active-generation.json").exists())
        }
    }
    @Test fun selectionCannotChangeDuringCandidateExecution()=fixture{family,_->
        val a=stage(family,1);val b=stage(family,2)
        val ar=R540SelectionStore.Ref(a.name,complete(a))
        val br=R540SelectionStore.Ref(b.name,complete(b))
        val pointer=R540SelectionStore(family)
        val verify:(R540SelectionStore.Ref)->Unit={r->assertEquals(r.proofSha256,open(File(family,r.stage)).verifiedDigest())}
        pointer.select(ar,0,true,verify)
        val before=pointer.read()
        RuntimeMutationLock.acquire(family).use{
            assertThrows(IllegalArgumentException::class.java){pointer.select(br,before.revision,true,verify)}
            assertThrows(IllegalArgumentException::class.java){pointer.rollback(before.revision,true,{})}
            assertEquals(before,pointer.read())
        }
        assertThrows(IllegalStateException::class.java){
            pointer.select(br,before.revision,true,verify,beforeRename={error("injected before selection rename")})
        }
        assertEquals(before,pointer.read())
        assertThrows(IllegalArgumentException::class.java){pointer.select(br,0,true,verify)}
        assertThrows(IllegalStateException::class.java){pointer.select(br,before.revision,false,verify)}
        assertEquals(before,pointer.read())
        assertEquals(br,pointer.select(br,before.revision,true,verify).current)
        val after=pointer.read()
        assertThrows(IllegalStateException::class.java){
            pointer.rollback(after.revision,true,{verify(requireNotNull(it))},beforeRename={error("injected rollback")})
        }
        assertEquals(after,pointer.read())
        assertEquals(ar,pointer.rollback(after.revision,true,{verify(requireNotNull(it))}).current)
        assertEquals(ar.proofSha256,open(a).verifiedDigest())
        assertEquals(br.proofSha256,open(b).verifiedDigest())
    }
    @Test fun diagnosticSelectionBorrowsContinuousLeaseWithoutProductionAuthority()=fixture{family,_->
        val s=stage(family,1);val proof=complete(s)
        val candidate=R540SelectionStore.Ref(s.name,proof)
        val production=R540SelectionStore(family)
        val trial=R540SelectionStore(family,rehearsal=true)
        val original=production.read()
        val root=open(s).root
        val inventory=RuntimeGenerationStore(root).snapshot()
        RuntimeMutationLock.acquire(family).use{lease->
            assertThrows(IllegalStateException::class.java){
                production.selectRehearsal(candidate,0,true,lease,{})
            }
            assertThrows(IllegalArgumentException::class.java){
                trial.select(candidate,0,true,{})
            }
            val selected=trial.selectRehearsal(candidate,0,true,lease,{assertEquals(candidate,it)})
            assertEquals(candidate,selected.current)
            assertThrows(IllegalStateException::class.java){
                trial.rollbackRehearsal(selected.revision,true,lease,{error("final proof failed")})
            }
            assertEquals(selected,trial.read())
            val rolled=trial.rollbackRehearsal(selected.revision,true,lease,{assertNull(it)})
            assertNull(rolled.current);assertEquals(candidate,rolled.previous)
            assertEquals(original,production.read())
            assertEquals(inventory,RuntimeGenerationStore(root).snapshot())
        }
        val closed=RuntimeMutationLock.acquire(family).also{it.close()}
        assertThrows(IllegalStateException::class.java){
            trial.rollbackRehearsal(trial.read().revision,true,closed,{})
        }
    }
    @Test fun interruptedCandidateIsNotVerifiedOrAutomaticallyResumed()=fixture{family,_->
        val s=stage(family,1)
        begin(s).use{seed(it.root)}
        assertThrows(IllegalArgumentException::class.java){open(s).verifiedDigest()}
        assertThrows(IllegalArgumentException::class.java){begin(s)}
        assertNull(R540SelectionStore(family).read().current)
    }
    @Test fun preservationDistinguishesPreparingAndVerifiedWithoutExecutionAdmission()=fixture{family,_->
        val s=stage(family,1)
        begin(s).use{assertEquals("PREPARING",open(s).preservationRecordState())}
        val other=stage(family,2);complete(other)
        assertEquals("VERIFIED",open(other).preservationRecordState())
        assertThrows(IllegalArgumentException::class.java){open(other).requirePreparing()}
        val record=File(open(other).root.parentFile,".r540-path-stable-v1.json")
        val original=record.readText()
        record.writeText(original.replace(other.name,s.name))
        assertThrows(IllegalArgumentException::class.java){open(other).preservationRecordState()}
        record.writeText(original)
        assertEquals("VERIFIED",open(other).preservationRecordState())
        val pointer=File(family,"selection-v1.txt")
        pointer.writeText("R540_SELECTION_V1\n1\n"+other.name+" "+"a".repeat(64)+"\nLEGACY\n")
        assertThrows(IllegalArgumentException::class.java){open(other).preservationRecordState()}
    }
    @Test fun completedJournalOwnerCannotPrepareEvenWithInterruptedReceipt()=fixture{family,_->
        val s=stage(family,1)
        val identity=R549UpdateTransaction.Identity("a".repeat(64),"b".repeat(64),"c".repeat(64),1,
            listOf(R70SharedArchives.Pin("test.zip","d".repeat(64),100L)))
        var journal=R549UpdateTransaction.begin(s,identity)
        begin(s).use{preparing->
            for(id in R548EngineSpec.installOrder.takeWhile{it!=owner}+owner)
                journal=R549UpdateTransaction.completeOwner(s,journal,id)
            val original=File(preparing.root,"vendor").readText()
            assertThrows(IllegalArgumentException::class.java){open(s).requirePreparing()}
            assertThrows(IllegalArgumentException::class.java){preparing.complete(verify={error("must not execute")})}
            assertEquals(original,File(preparing.root,"vendor").readText())
        }
        assertThrows(IllegalArgumentException::class.java){begin(s)}
        assertThrows(IllegalArgumentException::class.java){R549UpdateTransaction.requireOwnerMutable(s,owner)}
        R549UpdateTransaction.requireOwnerMutable(s,OfflineModuleId.PYTHON_ANDROID)
        assertThrows(IllegalArgumentException::class.java){open(s).verifiedDigest()}
    }
    @Test fun failedAtomicReceiptPublicationIsNotVerified()=fixture{family,_->
        val s=stage(family,1)
        begin(s).use{
            seed(it.root)
            assertThrows(IllegalStateException::class.java){
                it.complete(verify={},beforeRename={error("injected before receipt publication")})
            }
        }
        assertThrows(IllegalArgumentException::class.java){open(s).verifiedDigest()}
        assertNull(R540SelectionStore(family).read().current)
    }
    @Test fun foreignTermuxLinksCannotBeSealed()=fixture{family,_->
        val a=stage(family,1);complete(a)
        val b=stage(family,2)
        begin(b).use{
            seed(it.root,open(a).root)
            val original=Files.readSymbolicLink(File(it.root,member).toPath())
            assertThrows(IllegalArgumentException::class.java){it.complete(verify={})}
            assertEquals(original,Files.readSymbolicLink(File(it.root,member).toPath()))
        }
        assertThrows(IllegalArgumentException::class.java){open(b).verifiedDigest()}
        assertEquals("payload",File(open(a).root,member).readText())
    }
    @Test fun modifiedVerifiedRootRejectsSelection()=fixture{family,_->
        val s=stage(family,1);val d=complete(s)
        File(open(s).root,backing).writeText("corrupt")
        val pointer=R540SelectionStore(family)
        assertThrows(IllegalArgumentException::class.java){pointer.select(R540SelectionStore.Ref(s.name,d),0,true,{open(s).verifiedDigest()})}
        assertNull(pointer.read().current)
    }
    @Test fun verifiedInventoryMatchesSealAndRejectsLaterMutation()=fixture{family,_->
        val s=stage(family,1);val digest=complete(s)
        val verified=open(s).verifiedInventory()
        assertEquals(digest,verified.digest)
        assertEquals(RuntimeGenerationStore(open(s).root).snapshot(),verified.entries)
        File(open(s).root,backing).writeText("changed")
        assertThrows(IllegalArgumentException::class.java){open(s).verifiedInventory()}
    }
    @Test fun stableInventoryRejectsChangedTermuxLinkTopology()=fixture{family,_->
        val s=stage(family,1);complete(s)
        val root=open(s).root
        Files.delete(File(root,"usr/bin/alias").toPath())
        assertTrue(runCatching{open(s).verifiedInventory()}.isFailure)
        assertTrue(Files.isSymbolicLink(File(root,member).toPath()))
        assertEquals("payload",File(root,member).readText())
    }
    @Test fun baselineWithoutLinkGroupsIsSupported()=fixture{family,_->
        val s=stage(family,1)
        val d=begin(s).use{it.complete(verify={root->assertTrue(File(root,"vendor").isFile)})}
        assertEquals(d,open(s).verifiedDigest())
    }
    @Test fun legacySealIsNotOverwritten()=fixture{family,_->
        val s=stage(family,1)
        val seal=File(open(s).root.parentFile,".v3-active-generation.json").apply{writeText("old seal")}
        assertThrows(IllegalArgumentException::class.java){begin(s)}
        assertEquals("old seal",seal.readText())
    }

    private val dns=listOf(java.net.InetAddress.getByAddress(byteArrayOf(10,0,0,2)))
    private fun resolver(root:File)=File(root,"etc/resolv.conf").apply{parentFile!!.mkdirs()}
    @Test fun dnsCandidatePreparingExactRootAtomicReplacement()=fixture{family,legacy->
        val s=stage(family,1)
        val external=File(legacy,"user-data")
        begin(s).use{p->
            val file=resolver(p.root)
            Files.createSymbolicLink(file.toPath(),external.toPath())
            IsolatedResolverBridge.writeCandidate(p.root,open(s),dns)
            assertEquals("nameserver 10.0.0.2\n",file.readText())
            assertFalse(Files.isSymbolicLink(file.toPath()))
            assertEquals("untouched",external.readText())
            p.complete(verify={assertEquals("nameserver 10.0.0.2\n",resolver(it).readText())})
        }
        assertEquals("nameserver 10.0.0.2\n",resolver(open(s).root).readText())
    }
    @Test fun dnsCandidateRejectsForeignAndLegacyRoots()=fixture{family,legacy->
        val a=stage(family,1);val b=stage(family,2)
        val other=resolver(open(b).root).apply{writeText("unchanged")}
        begin(a).use{
            assertThrows(IllegalArgumentException::class.java){IsolatedResolverBridge.writeCandidate(open(b).root,open(a),dns)}
            assertThrows(IllegalArgumentException::class.java){IsolatedResolverBridge.writeCandidate(legacy,open(a),dns)}
        }
        assertEquals("unchanged",other.readText())
    }
    @Test fun dnsCandidateRejectsUnpreparedAndVerifiedRoots()=fixture{family,_->
        val s=stage(family,1);val root=open(s).root
        val file=resolver(root).apply{writeText("unchanged")}
        assertThrows(IllegalArgumentException::class.java){IsolatedResolverBridge.writeCandidate(root,open(s),dns)}
        begin(s).use{it.complete(verify={})}
        assertThrows(IllegalArgumentException::class.java){IsolatedResolverBridge.writeCandidate(root,open(s),dns)}
        assertEquals("unchanged",file.readText())
        open(s).verifiedDigest()
    }
    @Test fun dnsCandidateRejectsSelectedPreparingRoot()=fixture{family,_->
        val s=stage(family,1);val root=open(s).root
        val file=resolver(root).apply{writeText("unchanged")}
        begin(s).use{}
        // Simulate inconsistent selection metadata without any legitimate admission.
        val pointer=File(family,"selection-v1.txt")
        pointer.writeText("R540_SELECTION_V1\n1\n"+s.name+" "+"a".repeat(64)+"\nLEGACY\n")
        assertThrows(IllegalArgumentException::class.java){IsolatedResolverBridge.writeCandidate(root,open(s),dns)}
        assertEquals("unchanged",file.readText())
    }
    @Test fun dnsCandidateRejectsSymlinkEtcWithoutTouchingDestination()=fixture{family,legacy->
        val s=stage(family,1)
        val target=File(legacy,"resolv.conf").apply{writeText("unchanged")}
        begin(s).use{p->
            Files.createSymbolicLink(File(p.root,"etc").toPath(),legacy.toPath())
            assertThrows(IllegalArgumentException::class.java){IsolatedResolverBridge.writeCandidate(p.root,open(s),dns)}
        }
        assertEquals("unchanged",target.readText())
    }

}
