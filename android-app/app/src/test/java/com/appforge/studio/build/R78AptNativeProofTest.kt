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
    @Test fun gpgFailureReportsStageAndStatusWithoutRawPaths() {
        val output="R78F_STAGE=GPGV:2\n[GNUPG:] NO_PUBKEY 1234\ngpgv: /private/path"
        assertEquals("R78F_GPGV_ITEM_2_EXIT_2_NO_PUBKEY",R78AptNativeProof.failureCode(2,false,output))
    }
    @Test fun toolFailureAndTimeoutReportLastStageOnly() {
        val output="R78F_STAGE=GPGV:4\n[GNUPG:] VALIDSIG 1234\nR78F_STAGE=DEB_CONTENTS:18\nPermission denied"
        assertEquals("R78F_DEB_CONTENTS_ITEM_18_EXIT_2_PERMISSION",R78AptNativeProof.failureCode(2,false,output))
        assertEquals("R78F_DEB_CONTENTS_ITEM_18_EXIT_124_TIMEOUT",R78AptNativeProof.failureCode(124,true,output))
        assertEquals("R78F_LAUNCH_ITEM_0_EXIT_2_UNCLASSIFIED",R78AptNativeProof.failureCode(2,false,""))
    }
    @Test fun gpgUsesInstallerOutputAndStatusContract() {
        assertTrue(R78AptNativeProof.command.contains("--status-fd=1 --output \"/workspace/.tmp/release-"))
        assertTrue(R78AptNativeProof.command.contains("R78F_STAGE=APT_INDEX:"))
        assertTrue(R78AptNativeProof.command.contains("R78F_STAGE=DEB_INFO:"))
        assertTrue(R78AptNativeProof.command.contains("R78F_STAGE=DEB_CONTENTS:"))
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
