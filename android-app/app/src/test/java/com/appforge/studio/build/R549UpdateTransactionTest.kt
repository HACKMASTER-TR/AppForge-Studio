package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R549UpdateTransactionTest {
    private fun id(apk:String="a",pins:List<R70SharedArchives.Pin> =listOf(R70SharedArchives.Pin("jdk.zip","d".repeat(64),100L)))=
        R549UpdateTransaction.Identity(apk.repeat(64),"b".repeat(64),"c".repeat(64),1,pins)
    @Test fun durableOrderedProgressAndChangedInputRefused(){
        val outer=Files.createTempDirectory("r549-update").toFile()
        try{
            val home=File(outer,"r540-migration-v1/stage-00000000-0000-0000-0000-000000000001").apply{mkdirs()}
            val initial=R549UpdateTransaction.begin(home,id())
            assertEquals(initial,R549UpdateTransaction.requireResume(home,id()))
            assertTrue(runCatching{R549UpdateTransaction.requireResume(home,id("e"))}.isFailure)
            assertTrue(runCatching{R549UpdateTransaction.completeOwner(home,initial,R548EngineSpec.installOrder[1])}.isFailure)
            assertTrue(runCatching{R549UpdateTransaction.completeOwner(home,initial,R548EngineSpec.installOrder.first()){error("interrupted")}}.isFailure)
            assertEquals(initial,R549UpdateTransaction.read(home))
            var record=initial
            for(owner in R548EngineSpec.installOrder)record=R549UpdateTransaction.completeOwner(home,record,owner)
            assertEquals(R548EngineSpec.installOrder,R549UpdateTransaction.read(home)!!.completed)
            assertEquals(record,R549UpdateTransaction.completeOwner(home,record,R548EngineSpec.installOrder.first()))
            assertTrue(runCatching{R549UpdateTransaction.completeOwner(home,initial,R548EngineSpec.installOrder.first())}.isFailure)
            assertFalse(File(home.parentFile,"selection-v1.txt").exists())
        }finally{outer.deleteRecursively()}
    }
    @Test fun exactIdentityRequiresResumeAndIncompleteCannotAuthorizeEvidence(){
        val stage="stage-00000000-0000-0000-0000-000000000001"
        val partial=R549UpdateTransaction.Record(stage,id(),emptyList())
        val full=partial.copy(completed=R548EngineSpec.installOrder)
        for(record in listOf(partial,full)){
            assertTrue(runCatching{R549UpdateTransaction.requireDistinctIdentity(listOf(record),id())}.isFailure)
            R549UpdateTransaction.requireDistinctIdentity(listOf(record),id("e"))
        }
        assertTrue(runCatching{R549UpdateTransaction.requireCompleteIdentity(partial,id())}.isFailure)
        assertTrue(runCatching{R549UpdateTransaction.requireCompleteIdentity(full,id("e"))}.isFailure)
        R549UpdateTransaction.requireCompleteIdentity(full,id())
    }
    @Test fun deltaUsesContentIdentityNotFilenameAndNeverAuthorizesRemoval(){
        val old=id(pins=listOf(R70SharedArchives.Pin("old.zip","d".repeat(64),100L),
            R70SharedArchives.Pin("unused.zip","e".repeat(64),200L)))
        val next=id(pins=listOf(R70SharedArchives.Pin("new.zip","f".repeat(64),300L),
            R70SharedArchives.Pin("renamed.zip","d".repeat(64),100L)))
        assertEquals(R549UpdateTransaction.Delta(1,1,1,300L,0),R549UpdateTransaction.delta(old,next))
    }
}
