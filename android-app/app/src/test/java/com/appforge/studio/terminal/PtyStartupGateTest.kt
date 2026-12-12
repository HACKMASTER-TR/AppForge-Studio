package com.appforge.studio.terminal

import org.junit.Assert.*
import org.junit.Test

class PtyStartupGateTest {
    @Test fun stopDuringStartupPreventsHandoffAndAllowsLaterRetry(){
        val gate=PtyStartupGate()
        gate.begin()
        assertThrows(IllegalStateException::class.java){gate.begin()}
        gate.requestStop()
        assertThrows(IllegalStateException::class.java){gate.requireHandoff()}
        gate.finish()
        gate.begin()
        gate.handoff()
        gate.finish()
    }
    @Test fun closeBeforeOrDuringStartupPermanentlyRejectsHandoff(){
        val gate=PtyStartupGate()
        gate.begin()
        gate.close()
        assertThrows(IllegalStateException::class.java){gate.requireHandoff()}
        gate.finish()
        assertThrows(IllegalStateException::class.java){gate.begin()}
        val before=PtyStartupGate()
        before.close()
        assertThrows(IllegalStateException::class.java){before.begin()}
    }
}
