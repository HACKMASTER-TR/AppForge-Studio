package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.terminal.LinuxShellEngine
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID

/** Actual Rust x64 COFF -> Windows Native MinGW/CMake handoff.
 * Existing pinned standard-library archive only. Never download or borrow
 * a live toolchain. Native execution is an independent operator test. */
internal object R580RustWindowsBridge {
    private const val NAME="rust-std-1.100.1-x86_64-pc-windows-gnu.tar.xz"
    private const val SHA="3a0f58898d137dd68c8cfc3533989914420d7f4135cde62fbefec2d9a83058d6"
    private val nf=LinkOption.NOFOLLOW_LINKS
    internal fun validCoff(file:File):Boolean=runCatching{
        RecoveryPathAnchor.check(file)
        require(Files.isRegularFile(file.toPath(),nf) && file.length() in 20..16L*1024*1024)
        RandomAccessFile(file,"r").use{r->
            fun u16()=r.readUnsignedByte() or (r.readUnsignedByte() shl 8)
            val machine=u16();val sections=u16()
            r.seek(16);val optional=u16()
            machine==0x8664 && sections in 1..96 && optional==0 && 20L+40L*sections<=r.length()
        }
    }.getOrDefault(false)
    private fun assets(app:Context,dir:File,names:List<String>){
        require(dir.mkdir())
        for(name in names)app.assets.open("device-build/"+name).use{input->
            File(dir,name).outputStream().use{output->input.copyTo(output)}
        }
    }
    internal suspend fun produce(app:Context,stage:R540MigrationStage,root:File,check:()->Unit):String?{
        val home=RecoveryPathAnchor.checkedAndroidPath(app.noBackupFilesDir)
        val shared=R70SharedArchives.objectFile(R70SharedArchives.directory(home),SHA)
        val archive=R455LocalArtifact.select(listOf(shared,File(home,"rust-crates-v1/"+NAME)),SHA,128L*1024*1024)
            ?:return null
        val dest=File(root,"r580-answer.obj")
        RecoveryPathAnchor.check(dest);require(!Files.exists(dest.toPath(),nf))
        return R87PersistentContent.projectEvidenceCopy(app,OfflineModuleId.RUST,check,migrationStage=stage){clone,workspace->
            check()
            val cache=File(workspace,"crate-cache").apply{require(mkdir())}
            val pin=File(cache,NAME)
            archive.copyTo(pin)
            require(R525Digest.FileHasher().sha(pin,check)==SHA)
            assets(app,File(workspace,"runtime"),listOf("rust-windows.py","rust-windows-target-v1.json",
                "rust-android.py","install-rust-module.py"))
            File(workspace,"answer.rs").writeText("""
                #![no_std]
                #[no_mangle]
                pub extern "C" fn r580_answer() -> i32 { 42 }
            """.trimIndent())
            val command="""set -eu
                export PATH=/opt/appforge-device/rust-1.100.1/bin:/usr/sbin:/usr/bin:/sbin:/bin
                export CARGO_NET_OFFLINE=true
                prefix=/opt/appforge-device/rust-1.100.1
                if [ ! -d "${'$'}prefix/lib/rustlib/x86_64-pc-windows-gnu" ]; then
                  /usr/bin/python3.12 -I -S /workspace/runtime/rust-windows.py --prepare-target --prefix "${'$'}prefix" --cache /workspace/crate-cache
                fi
                "${'$'}prefix/bin/rustc" --version | grep -Eq '^rustc 1[.]100[.]1( |$)'
                "${'$'}prefix/bin/rustc" --sysroot "${'$'}prefix" --edition=2021 --crate-name r580_answer --crate-type=lib --target x86_64-pc-windows-gnu -C panic=abort -C opt-level=2 --emit=obj -o /workspace/answer.obj /workspace/answer.rs
                test -s /workspace/answer.obj
                echo R580_RUST_COFF_PASS
            """.trimIndent()
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r580-rust-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=1_800_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="R580_RUST_COFF_PASS"}){"R580_RUST_COFF_BUILD"}
            val obj=File(workspace,"answer.obj")
            require(validCoff(obj)){"R580_COFF_FORMAT"}
            val hash=R525Digest.FileHasher().sha(obj,check)
            obj.copyTo(dest)
            require(R525Digest.FileHasher().sha(dest,check)==hash)
            hash
        }
    }
    internal suspend fun link(app:Context,stage:R540MigrationStage,root:File,objectSha:String,check:()->Unit):List<String>{
        val obj=File(root,"r580-answer.obj")
        require(validCoff(obj) && R525Digest.FileHasher().sha(obj,check)==objectSha)
        val dest=File(root,"r580-rust-windows.exe")
        RecoveryPathAnchor.check(dest);require(!Files.exists(dest.toPath(),nf))
        return R87PersistentContent.projectEvidenceCopy(app,OfflineModuleId.WINDOWS_NATIVE,check,migrationStage=stage){clone,workspace->
            val source=File(workspace,"source").apply{require(mkdir())}
            val local=File(source,"answer.obj")
            obj.copyTo(local)
            require(R525Digest.FileHasher().sha(local,check)==objectSha)
            assets(app,File(workspace,"runtime"),listOf("build-windows-native.sh","rust-windows.py"))
            File(source,"CMakeLists.txt").writeText("""
                cmake_minimum_required(VERSION 3.20)
                project(r580 LANGUAGES C)
                set_source_files_properties(answer.obj PROPERTIES EXTERNAL_OBJECT TRUE GENERATED TRUE)
                add_executable(r580 main.c answer.obj)
                target_link_libraries(r580 PRIVATE user32)
            """.trimIndent())
            File(source,"main.c").writeText("""
                #include <windows.h>
                extern int r580_answer(void);
                int main(void) {
                    int result = r580_answer();
                    MessageBoxW(NULL, result == 42 ? L"R580_RUST_WINDOWS_RESULT_42" : L"R580_RUST_WINDOWS_FAIL",
                        L"AppForge Rust + Windows Native", MB_OK);
                    return result == 42 ? 0 : 42;
                }
            """.trimIndent())
            val command="""set -eu
                x86_64-w64-mingw32-nm /workspace/source/answer.obj | grep -Eq '[[:space:]]T[[:space:]]r580_answer$'
                /bin/sh /workspace/runtime/build-windows-native.sh
                test -f /workspace/windows-native-out/r580.exe
                /usr/bin/python3.12 -I -S -c 'import runpy,pathlib; runpy.run_path("/workspace/runtime/rust-windows.py")["check_pe"](pathlib.Path("/workspace/windows-native-out/r580.exe"))'
                echo R580_WINDOWS_LINK_PASS
            """.trimIndent()
            val result=LinuxShellEngine(app,candidateTermux=true).execute("r580-windows-"+UUID.randomUUID(),clone,workspace,
                command,confirmed=true,timeoutMs=1_800_000L)
            require(result.exitCode==0 && !result.timedOut &&
                result.output.lineSequence().any{it.trim()=="R580_WINDOWS_LINK_PASS"}){"R580_WINDOWS_LINK_FAILED"}
            val exe=File(workspace,"windows-native-out/r580.exe")
            require(R88ProjectMatrix.validOutput(exe,OfflineModuleId.WINDOWS_NATIVE))
            val hash=R525Digest.FileHasher().sha(exe,check)
            exe.copyTo(dest)
            require(R525Digest.FileHasher().sha(dest,check)==hash &&
                R525Digest.FileHasher().sha(local,check)==objectSha && R525Digest.FileHasher().sha(obj,check)==objectSha)
            listOf("R580_RUST_WINDOWS_NATIVE=BUILD_LINK_PASS",
                "R580_COFF_SHA256="+objectSha+" BYTES="+obj.length(),
                "R580_WINDOWS_EXE_SHA256="+hash+" BYTES="+dest.length(),
                "R580_WINDOWS_RUNTIME=NOT_RUN")
        }
    }
}
