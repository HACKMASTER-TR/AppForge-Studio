package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R529ArchiveBufferTest {
    @Test fun oneBufferPerOpenSynchronousSession() {
        val a=R129ZipSource.Session()
        val b=R129ZipSource.Session()
        try {
            assertSame(a.decodeBuffer(),a.decodeBuffer())
            assertNotSame(a.decodeBuffer(),b.decodeBuffer())
            assertEquals(128*1024,a.decodeBuffer().size)
        } finally {a.close();b.close()}
        assertTrue(runCatching {a.decodeBuffer()}.isFailure)
    }
}
