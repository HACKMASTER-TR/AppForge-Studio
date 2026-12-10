import pathlib,runpy,tempfile,unittest,json
ROOT=pathlib.Path(__file__).resolve().parents[2]
M=runpy.run_path(str(ROOT/"android-app/app/src/main/assets/device-build/r543-ndk30-candidate.py"))
class CandidateLinkerTests(unittest.TestCase):
    def test_arm64_only_resource_filter(self):
        for path in ("sysroot/usr/lib/x86_64-linux-android/26/libc.so",
                     "sysroot/usr/lib/arm-linux-androideabi/26/libc.so",
                     "lib/clang/21/lib/linux/i386/libunwind.a",
                     "lib/clang/21/lib/linux/libclang_rt.builtins-x86_64-android.a"):
            self.assertTrue(M["other_target"](path),path)
        for path in ("sysroot/usr/lib/aarch64-linux-android/26/libc.so",
                     "sysroot/usr/include/jni.h",
                     "sysroot/usr/lib/libc++.so",
                     "lib/clang/21/lib/linux/aarch64/libunwind.a",
                     "lib/clang/21/lib/linux/libclang_rt.builtins-aarch64-android.a",
                     "lib/clang/21/include/stddef.h"):
            self.assertFalse(M["other_target"](path),path)
    def test_wrapper_fixed_target_and_private_paths(self):
        s=M["wrapper_text"]()
        for expected in ("--target=aarch64-linux-android26","--rtlib=compiler-rt","--unwindlib=libunwind","--ld-path=", "max-page-size=16384", "unset PROROOT_GUEST_EXE"):
            self.assertIn(expected,s)
        self.assertNotIn("llvm-18",s)
        self.assertNotIn("curl",s)
    def test_receipt_alone_cannot_admit_linker(self):
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d).resolve()
            with self.assertRaises(ValueError):M["verified_linker"](root)
            marker=root/"assembly.json"
            marker.write_text(json.dumps({"schema":1,"scope":"LOCAL_CANDIDATE_ASSEMBLY_ONLY","ndkSha256":M["NDK_SHA"],"packageCount":15,"packageHashes":[p[3] for p in M["LLVM"]+M["UBUNTU"]],"activation":"NO","runtimeAdmission":"BLOCKED"}))
            with self.assertRaises(ValueError):M["verified_linker"](root)
            (root/"bin").mkdir()
            wrapper=root/"bin/aarch64-linux-android26-clang"
            wrapper.write_text("#!/bin/sh\nexit 0\n");wrapper.chmod(0o700)
            with self.assertRaises(ValueError):M["verified_linker"](root)
            wrapper.write_text(M["wrapper_text"]())
            with self.assertRaises(ValueError):M["verified_linker"](root)
    def test_existing_prefix_preserved(self):
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d).resolve()
            existing=root/"existing";existing.mkdir()
            (existing/"sentinel").write_text("keep")
            with self.assertRaises(ValueError):M["assemble"](root,root/"missing.zip",existing)
            self.assertEqual("keep",(existing/"sentinel").read_text())
if __name__=="__main__":unittest.main()
