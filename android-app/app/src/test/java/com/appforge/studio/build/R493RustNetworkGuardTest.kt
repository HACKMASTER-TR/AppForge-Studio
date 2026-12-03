package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R493RustNetworkGuardTest {
    @Test fun offlineCommandUsesGuard() {
        assertEquals("/usr/bin/python3.12 -I -S /workspace/runtime/r493-offline-exec.py 'cargo build --frozen --offline'",
            R493RustNetworkGuard.command("cargo build --frozen --offline", true))
    }
    @Test fun explicitModuleAcquisitionRemainsSeparate() {
        assertEquals("review", R493RustNetworkGuard.command("review", false))
    }
    @Test fun failedExecAfterProbeCannotAuthorizeGuard() {
        assertFalse(R493RustNetworkGuard.witnessed(
            "R493_RUST_SOCKET_FILTER=PASS\nR493_RUST_SOCKET_FILTER=FAIL: COMMAND_EXEC: denied"))
    }
    @Test fun witnessMustBeAnExactLine() {
        assertTrue(R493RustNetworkGuard.witnessed("R493_RUST_SOCKET_FILTER=PASS\nresult"))
        assertFalse(R493RustNetworkGuard.witnessed("fake R493_RUST_SOCKET_FILTER=PASS"))
        assertFalse(R493RustNetworkGuard.witnessed("R493_RUST_SOCKET_FILTER=FAIL"))
    }
}
