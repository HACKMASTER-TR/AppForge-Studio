package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R598SharedStorageSelectionTest {
    private fun entry(digest:Char,bytes:Long)=RuntimeGenerationStore.Entry("file",bytes,digest.toString().repeat(64),false,"")
    @Test fun repeatedGroupAndExistingObjectUseBoundedManifest(){
        val rows=linkedMapOf("z" to entry('a',10000),"a" to entry('a',10000),
            "existing" to entry('b',4096),"single" to entry('c',20000))
        val seen=mutableListOf<String>()
        val selected=R549ToolProjection.selectEntries(rows,3){e->seen.add(e.digest);e.digest=="b".repeat(64)}
        assertEquals(setOf("existing","a","z"),selected.keys)
        assertEquals(3,seen.size)
        assertEquals(selected,R549ToolProjection.selectEntries(rows.toList().reversed().toMap(),3){it.digest=="b".repeat(64)})
    }
    @Test fun lastSlotPrefersLargestRemainingPayloadWithoutClaimingDuplication(){
        val rows=mapOf("x" to entry('a',4096),"y" to entry('a',4096),"big" to entry('b',65536))
        assertEquals(setOf("big"),R549ToolProjection.selectEntries(rows,1){false}.keys)
    }
    @Test fun conflictingDigestSizesRejectedBeforeObjectLookup(){
        val rows=mapOf("x" to entry('a',4096),"y" to entry('a',8192))
        assertThrows(IllegalArgumentException::class.java){
            R549ToolProjection.selectEntries(rows,2){error("lookup must not run")}
        }
    }
    @Test fun verifiedCommonBaseSeedPrecedesUnprovenSingletonOnlyAfterExistingObjects(){
        val rows=mapOf("base" to entry('a',65536),"private" to entry('b',1000000),
            "existing" to entry('c',4096),"small-base" to entry('d',4096))
        val selection=R549ToolProjection.selectEntries(rows,2,setOf("base","small-base")){it.digest=="c".repeat(64)}
        assertEquals(setOf("base","existing"),selection.keys)
        assertEquals(setOf("existing","private"),R549ToolProjection.selectEntries(rows,2){it.digest=="c".repeat(64)}.keys)
        assertThrows(IllegalArgumentException::class.java){
            R549ToolProjection.selectEntries(rows,2,setOf("missing")){false}
        }
    }
}
