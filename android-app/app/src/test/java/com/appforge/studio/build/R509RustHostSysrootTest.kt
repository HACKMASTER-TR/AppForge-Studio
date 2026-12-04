package com.appforge.studio.build

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class R509RustHostSysrootTest {
    private fun script():String = listOf("src/main/assets/device-build","app/src/main/assets/device-build",
        "android-app/app/src/main/assets/device-build").map { File(it,"rust-project.py") }.first { it.isFile }.readText()
    @Test fun sharedLauncherInjectsSysrootForAllCompilerInvocations() {
        val s=script()
        assertTrue(s.contains("def native_compiler_launcher"))
        assertTrue(s.contains("shlex.quote(str(rustc))+' --sysroot '+shlex.quote(str(prefix))"))
        assertTrue(s.contains("RUSTC=str(launcher)"))
        assertTrue(s.contains("RUSTC_WRAPPER='',RUSTC_WORKSPACE_WRAPPER=''"))
    }
    @Test fun hostProbePrecedesCargoAndUsesSameLauncher() {
        val s=script().substringAfter("def native_cargo_run").substringBefore("def build(")
        assertTrue(s.contains("check=subprocess.run([str(launcher)"))
        assertTrue(s.indexOf("R509_HOST_STD_PROBE=PASS") < s.indexOf("return subprocess.run(args"))
        assertFalse(s.contains("'--target'"))
        assertTrue(s.contains("R509_HOST_STD_PROBE_FAILED"))
    }
    @Test fun nativeOnlyRoutingRetainsTargetFlagsAndOfflineBuild() {
        val s=script()
        assertTrue(s.contains("p=native_cargo_run(args,root,env,prefix) if target!='wasm32-unknown-unknown'"))
        assertTrue(s.contains("env['CARGO_ENCODED_RUSTFLAGS']='\\x1f'.join(flags)"))
        assertTrue(s.contains("'--frozen','--offline'"))
    }
}
