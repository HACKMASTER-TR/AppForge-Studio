package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R548ArchiveRetentionReviewTest {
    @Test fun unknownAndNonRegularEntriesAreProtectedWithoutFollowingLinks(){
        val root=Files.createTempDirectory("r548-retention").toFile().canonicalFile
        try{
            val a="a".repeat(64);val b="b".repeat(64);val c="c".repeat(64)
            File(root,a+".archive").writeText("pin")
            File(root,b+".archive").writeText("legacy")
            File(root,c+".archive").writeText("unknown")
            File(root,"partial.part").writeText("partial")
            Files.createSymbolicLink(File(root,"d".repeat(64)+".archive").toPath(),File(root,a+".archive").toPath())
            val result=R548ArchiveRetentionReview.inspect(root,setOf(a),setOf(b))
            assertEquals(3,result.objects);assertEquals(16L,result.logical)
            assertEquals(1,result.pinned);assertEquals(1,result.legacy)
            assertEquals(1,result.unclassified);assertEquals(2,result.other)
            assertEquals(5,root.listFiles()!!.size)
        }finally{root.deleteRecursively()}
    }
    @Test fun selectionsAndIncompleteStagesRemainProtected(){
        val root=Files.createTempDirectory("r548-retention-report").toFile().canonicalFile
        try{
            val a="stage-00000000-0000-0000-0000-000000000001"
            val b="stage-00000000-0000-0000-0000-000000000002"
            val selection=R540SelectionStore.State(1,R540SelectionStore.Ref(a,"a".repeat(64)),null)
            val report=R548ArchiveRetentionReview.report(root,emptyList(),listOf(a,b),selection)
            assertTrue(report.any{it.startsWith("R548_RETENTION_STAGES=2 CURRENT="+a)})
            assertTrue(report.contains("R548_RETENTION_FULL_REACHABILITY=NOT_PROVEN GC=DISABLED DELETE=NO"))
            assertTrue(root.listFiles().orEmpty().isEmpty())
            assertThrows(IllegalArgumentException::class.java){
                R548ArchiveRetentionReview.report(root,emptyList(),listOf(b),selection)
            }
        }finally{root.deleteRecursively()}
    }
}
