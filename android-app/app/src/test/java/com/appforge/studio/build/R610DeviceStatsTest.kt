package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R610DeviceStatsTest {
    @Test fun recoveredSpaceIsDifferentFromPeakDrop(){
        val s=R610Range()
        listOf(250.0,239.0,251.5,249.5).forEach{s.add(it)}
        assertEquals("METRIC=FREE START=250.00 MIN=239.00 MAX=251.50 END=249.50 DELTA=-0.50 VALID=4/4 MAX_DROP=11.00",s.row("FREE",true))
    }
    @Test fun missingAmbientIsNeverZero(){
        val s=R610Range()
        s.add(null)
        s.add(Double.NaN)
        assertEquals("METRIC=ROOM START=UNAVAILABLE MIN=UNAVAILABLE MAX=UNAVAILABLE END=UNAVAILABLE DELTA=UNAVAILABLE VALID=0/2",s.row("ROOM"))
    }
    @Test fun missingEndpointIsNotBackfilled(){
        val s=R610Range()
        s.add(null)
        s.add(-1.5)
        s.add(0.0)
        assertEquals("METRIC=C START=UNAVAILABLE MIN=-1.50 MAX=0.00 END=0.00 DELTA=UNAVAILABLE VALID=2/3",s.row("C"))
    }
}
