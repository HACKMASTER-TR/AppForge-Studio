package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test
import com.appforge.studio.terminal.TerminalCommandPolicy

class R78AptNativeProofTest {
    @Test fun exactNativeCountsRequired() {
        assertEquals(R78AptNativeProof.Counts(4,16,48),R78AptNativeProof.parse(0,false,"R78_NATIVE_PROOF=4:16:48:0",20,48))
        for(s in listOf("R78_NATIVE_PROOF=4:15:48:0","R78_NATIVE_PROOF=4:16:47:0","R78_NATIVE_PROOF=4:16:48:0\nR78_NATIVE_PROOF=4:16:48:0","")) {
            assertThrows(IllegalArgumentException::class.java){R78AptNativeProof.parse(0,false,s,20,48)}
        }
    }
    @Test fun failureOrTimeoutCannotBecomePass() {
        assertThrows(IllegalArgumentException::class.java){R78AptNativeProof.parse(1,false,"R78_NATIVE_PROOF=4:16:48:0",20,48)}
        assertThrows(IllegalArgumentException::class.java){R78AptNativeProof.parse(0,true,"R78_NATIVE_PROOF=4:16:48:0",20,48)}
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
    @Test fun explicitStreamCountCannotExceedVerifiedPackages() {
        assertEquals(R78AptNativeProof.Counts(4,16,48,2),R78AptNativeProof.parse(0,false,"R78_NATIVE_PROOF=4:16:48:2",20,48))
        for(value in listOf("R78_NATIVE_PROOF=4:16:48:49","R78_NATIVE_PROOF=4:16:48","R78_NATIVE_PROOF=4:16:48:-1"))
            assertThrows(IllegalArgumentException::class.java){R78AptNativeProof.parse(0,false,value,20,48)}
    }
    @Test fun guestLocalDebPathAndNarrowStreamFallback() {
        val cmd=R78AptNativeProof.command
        assertTrue(cmd.contains("export TMPDIR=/tmp/appforge-r78g-temp"))
        assertTrue(cmd.contains("for f in /tmp/appforge-r78g-debs/*.deb"))
        assertTrue(cmd.contains("--ctrl-tarfile"))
        assertTrue(cmd.contains("No such file or directory"))
        assertTrue(cmd.contains("R78F_STAGE=DEB_CONTROL_STREAM:"))
        assertFalse(cmd.contains("for f in /workspace/archives/*.deb"))
    }
    @Test fun stageDiagnosticsIdentifyTemporaryDirectoryAndTar() {
        assertEquals("R78F_DEB_INFO_ITEM_1_EXIT_2_TEMP_DIRECTORY",R78AptNativeProof.failureCode(2,false,"R78F_STAGE=DEB_INFO:1\nunable to create temporary directory: No such file or directory"))
        assertEquals("R78F_DEB_CONTENTS_ITEM_3_EXIT_2_TAR_EXEC",R78AptNativeProof.failureCode(2,false,"R78F_STAGE=DEB_CONTENTS:3\nunable to execute tar: No such file or directory"))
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
