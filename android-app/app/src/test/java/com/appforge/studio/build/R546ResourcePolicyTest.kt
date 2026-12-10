package com.appforge.studio.build
import org.junit.Assert.*
import org.junit.Test
class R546ResourcePolicyTest {
    @Test fun neverRaisesBaseline() {
        val d=R546ResourcePolicy.decide(8L*1024*1024*1024,false,0,8,3)
        assertEquals(3,d.gradleWorkers);assertTrue(d.admitHeavyTask)
    }
    @Test fun severeThermalLimitsWorkers() {
        val d=R546ResourcePolicy.decide(8L*1024*1024*1024,false,3,8,8)
        assertEquals(R546ResourcePolicy.Pressure.PRESSURE,d.state);assertEquals(2,d.metroWorkers)
    }
    @Test fun criticalDefersHeavyTask() {
        val d=R546ResourcePolicy.decide(8L*1024*1024*1024,true,0,8,8)
        assertFalse(d.admitHeavyTask);assertEquals(1,d.cargoJobs)
    }
    @Test fun unknownIsNotNormal() {
        val d=R546ResourcePolicy.decide(null,null,null,8,1)
        assertEquals(R546ResourcePolicy.Pressure.UNKNOWN,d.state);assertEquals(1,d.gradleWorkers)
    }
    @Test fun criticalThermalOverridesMemory() {
        assertFalse(R546ResourcePolicy.decide(Long.MAX_VALUE,false,4,8,4).admitHeavyTask)
    }
}
