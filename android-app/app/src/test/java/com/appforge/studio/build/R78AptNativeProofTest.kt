package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import com.appforge.studio.terminal.TerminalCommandPolicy

class R78AptNativeProofTest {
    @Test fun exactNativeCountsRequired() {
        assertEquals(R78AptNativeProof.Counts(4,16,48),R78AptNativeProof.parse(0,false,"R78_NATIVE_PROOF=4:16:48",20,48))
        for(s in listOf("R78_NATIVE_PROOF=4:15:48","R78_NATIVE_PROOF=4:16:47","R78_NATIVE_PROOF=4:16:48\nR78_NATIVE_PROOF=4:16:48","")) {
            assertThrows(IllegalArgumentException::class.java){R78AptNativeProof.parse(0,false,s,20,48)}
        }
    }
    @Test fun failureOrTimeoutCannotBecomePass() {
        assertThrows(IllegalArgumentException::class.java){R78AptNativeProof.parse(1,false,"R78_NATIVE_PROOF=4:16:48",20,48)}
        assertThrows(IllegalArgumentException::class.java){R78AptNativeProof.parse(0,true,"R78_NATIVE_PROOF=4:16:48",20,48)}
    }
    @Test fun fixedNativeCommandDoesNotInstallPackages() {
        val command=R78AptNativeProof.command
        assertTrue(TerminalCommandPolicy.review(command).allowed)
        assertTrue(command.contains("/usr/bin/gpgv --keyring /usr/share/keyrings/ubuntu-archive-keyring.gpg"))
        assertTrue(command.contains("/usr/bin/dpkg-deb --contents"))
        assertTrue(command.contains("/usr/lib/apt/apt-helper cat-file"))
        assertFalse(command.contains("apt-get"))
        assertFalse(command.contains("dpkg --install"))
        assertFalse(command.contains("http://"))
        assertFalse(command.contains("https://"))
    }
}
