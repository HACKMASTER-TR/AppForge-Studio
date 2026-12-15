package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R574HoldingTest {
    private val leaf=R573RetirementPlan.LEAF
    private val donor=R573RetirementPlan.DONOR
    @Test fun interruptedPrefixAndReverseRestore(){
        assertEquals(listOf(leaf,donor),R574RetirementHolding.remaining(emptySet(),false))
        assertEquals(listOf(donor),R574RetirementHolding.remaining(setOf(leaf),false))
        assertEquals(listOf(leaf),R574RetirementHolding.remaining(setOf(leaf),true))
        assertEquals(listOf(donor,leaf),R574RetirementHolding.remaining(setOf(leaf,donor),true))
        assertThrows(IllegalArgumentException::class.java){R574RetirementHolding.remaining(setOf(donor),false)}
    }
    @Test fun immutablePlanGrammar(){
        val p=R574RetirementHolding.Plan("a".repeat(64),"b".repeat(64),3,
            mapOf(leaf to "c".repeat(64),donor to "d".repeat(64)),
            mapOf(leaf to "e".repeat(64),donor to "f".repeat(64)))
        assertEquals(p,R574RetirementHolding.decode(R574RetirementHolding.encode(p)))
        assertThrows(IllegalArgumentException::class.java){R574RetirementHolding.encode(p.copy(fingerprints=mapOf(leaf to "c".repeat(64))))}
        assertThrows(IllegalArgumentException::class.java){R574RetirementHolding.encode(p.copy(apk=R564StorageAudit.APK))}
    }
}
