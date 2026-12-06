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
    @Test fun interruptedCandidateIsNotVerifiedOrAutomaticallyResumed()=fixture{family,_->
        val s=stage(family,1)
        begin(s).use{seed(it.root)}
        assertThrows(IllegalArgumentException::class.java){open(s).verifiedDigest()}
        assertThrows(IllegalArgumentException::class.java){begin(s)}
        assertNull(R540SelectionStore(family).read().current)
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
}
