package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R548MatrixCheckpointTest {
    private val stage="stage-00000000-0000-0000-0000-000000000001"
    private val inputs=R540BuildEvidenceBinding.keys.associateWith{"a".repeat(64)}
    private val id=OfflineModuleId.ANDROID_CORE
    private fun fixture(action:(File,File,File)->Unit){
        val root=Files.createTempDirectory("r548-matrix").toFile().canonicalFile
        try{
            val apk=File(root,"r88-output.apk").apply{writeText("fixed apk bytes")}
            val aab=File(root,"r539-output.aab").apply{writeText("fixed bundle bytes")}
            action(root,apk,aab)
        }finally{root.deleteRecursively()}
    }
    private fun sha(file:File)=VerifiedModuleDownload.sha(file)
    private fun row(apk:File,aab:File)=id.name+" PROJECT=PASS ORIGINAL_SEAL=PASS ARTIFACT="+apk.name+" BYTES="+apk.length()+" SHA256="+sha(apk)+" AAB_BYTES="+aab.length()+" AAB_SHA256="+sha(aab)
    private fun store(root:File)=R548MatrixCheckpoint.open(root,stage,inputs)
    private fun capture(store:R548MatrixCheckpoint,file:File){store.capture(id,file,file.length(),sha(file))}
    @Test fun completePairSurvivesReopenButIncompletePairDoesNot()=fixture{root,apk,aab->
        val first=store(root)
        capture(first,apk)
        assertThrows(IllegalArgumentException::class.java){first.complete(id,row(apk,aab))}
        val second=store(root)
        assertNull(second.restore(id){_,_,_->fail("partial must not replay")})
        capture(second,apk);capture(second,aab);second.complete(id,row(apk,aab))
        val delivered=mutableListOf<String>()
        val third=store(root)
        assertEquals(row(apk,aab),third.restore(id){file,size,digest->
            assertEquals(file.length(),size);assertEquals(sha(file),digest)
            delivered+=file.name
        })
        assertEquals(listOf(apk.name,aab.name),delivered)
        third.clearAfterPublication()
        assertFalse(File(root,"r548-matrix-checkpoint-v1").exists())
        assertTrue(apk.isFile);assertTrue(aab.isFile)
    }
    @Test fun tamperedPairIsRejectedBeforeAnyDelivery()=fixture{root,apk,aab->
        val first=store(root)
        capture(first,apk);capture(first,aab);first.complete(id,row(apk,aab))
        File(root,"r548-matrix-checkpoint-v1/ANDROID_CORE/r539-output.aab").writeText("tampered")
        assertNull(store(root).restore(id){_,_,_->fail("tampered group must not replay")})
        assertEquals("fixed apk bytes",apk.readText())
    }
    @Test fun changedStudioApkOrRootSealInvalidatesCheckpoint()=fixture{root,apk,aab->
        for(key in listOf("STUDIO_APK","ROOT_RUST")){
            val first=store(root)
            capture(first,apk);capture(first,aab);first.complete(id,row(apk,aab))
            val changed=R548MatrixCheckpoint.open(root,stage,inputs+(key to "b".repeat(64)))
            assertNull(changed.restore(id){_,_,_->fail("foreign binding must not replay")})
        }
    }
    @Test fun mismatchedProofCannotCommit()=fixture{root,apk,aab->
        val first=store(root)
        capture(first,apk);capture(first,aab)
        assertThrows(IllegalArgumentException::class.java){first.complete(id,row(apk,aab).replace("ORIGINAL_SEAL=PASS","ORIGINAL_SEAL=FAIL"))}
        assertNull(store(root).restore(id){_,_,_->fail("failed proof must not replay")})
    }
}
