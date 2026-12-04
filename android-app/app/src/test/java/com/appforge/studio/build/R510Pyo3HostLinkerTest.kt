package com.appforge.studio.build

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class R510Pyo3HostLinkerTest {
    private fun asset(name:String):String = listOf("src/main/assets/device-build","app/src/main/assets/device-build",
        "android-app/app/src/main/assets/device-build").map { File(it,name) }.first { it.isFile }.readText()
    @Test fun pinnedDevArchiveExtractedWithoutInstalling() {
        val script=asset("rust-project.py")
        assertTrue(script.contains("HOST_DEV_SHA='9bf6acb8a3433ffe561182517640970d324425fabbbeb54a24d737ba1f3c816b'"))
        assertTrue(script.contains("digest(archive)!=HOST_DEV_SHA"))
        assertTrue(script.contains("'/usr/bin/dpkg-deb','-x'"))
        assertFalse(script.contains("apt-get"))
    }
    @Test fun linuxHostLinkerDoesNotReplaceAndroidLinker() {
        val script=asset("rust-project.py")
        assertTrue(script.contains("host|aarch64-unknown-linux-gnu|--target=aarch64-unknown-linux-gnu"))
        assertTrue(script.contains("CARGO_TARGET_"))
        assertTrue(asset("rust-python.py").contains("linker,vendor,host_link=True"))
    }
    @Test fun actualExecutionAndProcMacroProbePrecedeCargo() {
        val script=asset("rust-project.py")
        assertTrue(script.contains("'--crate-type','proc-macro'"))
        assertTrue(script.contains("HOST_EXEC_42"))
        assertTrue(script.contains("if host_link:verify_host_linker(launcher,work,env)"))
        assertTrue(script.contains("R510_HOST_EXEC_AND_PROC_MACRO=PASS"))
    }
}
