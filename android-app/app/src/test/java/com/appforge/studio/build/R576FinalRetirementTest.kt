package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R576FinalRetirementTest {
    private val keys=setOf(R573RetirementPlan.LEAF,R573RetirementPlan.DONOR)
    private val p=R574RetirementHolding.Plan("a".repeat(64),"b".repeat(64),3,
        keys.associateWith{"c".repeat(64)},keys.associateWith{"d".repeat(64)})
    @Test fun priorArchiveAndUnboundProofAreRejected(){
        val old=R573CurrentAcceptance.Proof(p.apk,"test",p.export,"e".repeat(64))
        assertThrows(IllegalArgumentException::class.java){R576FinalRetirement.requireFreshProof(old,p)}
        val fresh=old.copy(sha="f".repeat(64),detached=R574RetirementHolding.planHash(p))
        R576FinalRetirement.requireFreshProof(fresh,p)
        assertThrows(IllegalArgumentException::class.java){R576FinalRetirement.requireFreshProof(fresh.copy(detached=null),p)}
        assertThrows(IllegalArgumentException::class.java){R576FinalRetirement.requireFreshProof(fresh.copy(sha=p.export),p)}
    }
    @Test fun intentRequiresExactEncoding(){
        val i=R576FinalRetirement.Intent(p.apk,p.export,R574RetirementHolding.planHash(p),7)
        assertEquals(i,R576FinalRetirement.decode(R576FinalRetirement.encode(i)))
        assertThrows(IllegalArgumentException::class.java){R576FinalRetirement.encode(i.copy(boot=-1))}
    }
}
