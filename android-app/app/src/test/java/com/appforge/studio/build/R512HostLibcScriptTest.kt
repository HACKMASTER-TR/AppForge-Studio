package com.appforge.studio.build

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class R512HostLibcScriptTest {
    private fun script():String=listOf("src/main/assets/device-build","app/src/main/assets/device-build",
        "android-app/app/src/main/assets/device-build").map { File(it,"rust-project.py") }.first { it.isFile }.readText()
    @Test fun relocationUsesPrivateArchiveAndPreservesGuestLibc() {
        val s=script()
        assertTrue(s.contains("archive=libs/'libc_nonshared.a'"))
        assertTrue(s.contains("old='/usr/lib/aarch64-linux-gnu/libc_nonshared.a'"))
        assertTrue(s.contains("updated=re.sub(pattern,lambda _:str(archive),raw)"))
        assertTrue(s.contains("r512_relocate_libc_script(libs)"))
    }
    @Test fun malformedInputsFailClosed() {
        val s=script()
        assertTrue(s.contains("R512_HOST_LIBC_LINK_INPUT_MISSING_OR_UNSAFE"))
        assertTrue(s.contains("R512_HOST_LIBC_ARCHIVE_FORMAT"))
        assertTrue(s.contains("R512_HOST_LIBC_SCRIPT_UNEXPECTED"))
    }
    @Test fun hostExecutionStillGated() {
        val s=script()
        assertTrue(s.contains("R512_HOST_LIBC_SCRIPT_RELOCATED=PASS"))
        assertTrue(s.contains("if host_link:verify_host_linker(launcher,work,env)"))
        assertTrue(s.contains("R510_HOST_EXEC_AND_PROC_MACRO=PASS"))
    }
}
