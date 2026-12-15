package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R577RetirementRecoveryTest {
    private val leaf=R573RetirementPlan.LEAF
    private val donor=R573RetirementPlan.DONOR
    private val intent=R576FinalRetirement.Intent("a".repeat(64),"b".repeat(64),"c".repeat(64),7)
    @Test fun exactJournalRoundTrip(){
        for(p in listOf(R576FinalRetirement.Progress(intent,0),R576FinalRetirement.Progress(intent,1),
            R576FinalRetirement.Progress(intent,2),R576FinalRetirement.Progress(intent,2,true))){
            assertEquals(p,R576FinalRetirement.journalDecode(R576FinalRetirement.journalText(p)))
        }
    }
    @Test fun oneCompletedUnlinkMayPrecedeDurableJournal(){
        val p=R576FinalRetirement.Progress(intent,0)
        assertEquals(listOf(leaf,donor),R576FinalRetirement.remaining(p,emptySet()))
        assertEquals(listOf(donor),R576FinalRetirement.remaining(p,setOf(leaf)))
        assertEquals(emptyList<String>(),R576FinalRetirement.remaining(p.copy(removed=1),setOf(leaf,donor)))
        assertThrows(IllegalArgumentException::class.java){R576FinalRetirement.remaining(p,setOf(donor))}
        assertThrows(IllegalArgumentException::class.java){R576FinalRetirement.remaining(p,setOf(leaf,donor))}
        assertThrows(IllegalArgumentException::class.java){R576FinalRetirement.remaining(p.copy(removed=1),emptySet())}
    }
}
