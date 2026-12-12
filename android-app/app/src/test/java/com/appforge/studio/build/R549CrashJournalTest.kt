package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R549CrashJournalTest{
    @Test fun exitCorrelationRequiresMatchingPidAndTime(){
        assertTrue(R549CrashJournal.matchesAttempt(120,5000,120,5001))
        assertFalse(R549CrashJournal.matchesAttempt(120,5000,121,5001))
        assertFalse(R549CrashJournal.matchesAttempt(120,5000,120,4999))
        assertFalse(R549CrashJournal.matchesAttempt(-1,0,-1,5001))
    }
}
