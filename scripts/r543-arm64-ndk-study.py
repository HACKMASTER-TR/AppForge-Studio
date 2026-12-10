#!/usr/bin/env python3
"""Test native ARM64 distro clang against verified NDK r30 target resources.
Never execute x86_64 executables from the NDK archive."""
import hashlib,importlib.util,json,pathlib,platform,shlex,shutil,stat,subprocess,sys,zipfile
ROOT=pathlib.Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location("archive",ROOT/"scripts/r543-archive-study.py")
a=importlib.util.module_from_spec(spec);spec.loader.exec_module(a)
def run(cmd,out,name,cwd):
    p=subprocess.run(list(map(str,cmd)),cwd=cwd,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=180)
    (out/(name+".log")).write_text(p.stdout)
    if p.returncode:raise RuntimeError(name+" exit "+str(p.returncode)+": "+p.stdout[-1500:])
    return p.stdout
def extract(z,root):
    prefix="android-ndk-r30/toolchains/llvm/prebuilt/linux-x86_64/"
    for m in z.infolist():
        if not m.filename.startswith(prefix):continue
        rel=m.filename[len(prefix):]
        if not (rel.startswith("sysroot/") or rel.startswith("lib/clang/")):continue
        p=pathlib.PurePosixPath(rel)
        if p.is_absolute() or ".." in p.parts or "\\" in rel or stat.S_ISLNK(m.external_attr>>16):raise ValueError("Unexpected target archive member")
        dst=root.joinpath(*p.parts)
        if m.is_dir():dst.mkdir(parents=True,exist_ok=True);continue
        dst.parent.mkdir(parents=True,exist_ok=True)
        with z.open(m) as src,dst.open("xb") as f:shutil.copyfileobj(src,f)
def elf(path,out,name,work,symbol):
    header=run(["readelf","-h",path],out,name+"-header",work)
    seg=run(["readelf","-lW",path],out,name+"-segments",work)
    sym=run(["readelf","--dyn-syms","--wide",path],out,name+"-symbols",work)
    dynamic=run(["readelf","-dW",path],out,name+"-dynamic",work)
    loads=[x.split() for x in seg.splitlines() if x.strip().startswith("LOAD ")]
    if "AArch64" not in header or "DYN" not in header or not loads or any(int(x[-1],16)<16384 for x in loads) or symbol not in sym:raise ValueError("ELF validation")
    if "(NEEDED)" not in dynamic or "libc.so" not in dynamic:raise ValueError("Android libc dependency absent")
def main():
    out=pathlib.Path(sys.argv[1]).resolve();out.mkdir()
    work=out/"work";work.mkdir();report={"scope":"NATIVE_ARM64_HOST_NDK_R30_LINK_ONLY","activation":"NO","physicalAcceptance":"NOT_RUN","checks":{}}
    try:
        if platform.machine()!="aarch64":raise ValueError("ARM64 host required")
        pin=next(x for x in json.loads((ROOT/"quality/acceptance/r539-upstream-archives.json").read_text())["archives"] if x["file"]=="android-ndk-r30-linux.zip")
        report["archive"]=a.verify(pin,work,keep=True)
        import os
        assembled=None
        retained=os.environ.get("R543_BASELINE_DEBS")
        if retained:
            module_path=ROOT/"android-app/app/src/main/assets/device-build/r543-ndk30-candidate.py"
            import runpy
            assembled=work/"assembled"
            receipt=runpy.run_path(str(module_path),run_name="candidate_assembly")["assemble"](pathlib.Path(retained),work/pin["file"],assembled)
            report["candidateAssembly"]=receipt
            (out/"candidate-assembly.json").write_text(json.dumps(receipt,indent=2))
            target_root=assembled/"target"
        else:
            target_root=work/"target"
            with zipfile.ZipFile(work/pin["file"]) as z:extract(z,target_root)
        (work/pin["file"]).unlink()
        root=target_root/"sysroot"
        resources=[p for p in (target_root/"lib/clang").iterdir() if (p/"include/stddef.h").is_file()]
        if len(resources)!=1:raise ValueError("Ambiguous NDK compiler resource directory")
        res=resources[0]
        import os
        private=os.environ.get("R543_PRIVATE_LLVM_ROOT")
        if private:
            prefix=assembled/"llvm" if assembled else pathlib.Path(private).resolve()
            bindir=prefix/"usr/lib/llvm-21/bin"
            cc,cxx,lld=map(str,(bindir/"clang",bindir/"clang++",bindir/"ld.lld"))
            assert all(pathlib.Path(x).resolve().is_relative_to(prefix) for x in (cc,cxx,lld))
            os.environ["LD_LIBRARY_PATH"]=str(prefix/"usr/lib/aarch64-linux-gnu")+":"+str(prefix/"usr/lib/llvm-21/lib")
            report["compilerOrigin"]="PRIVATE_SIGNED_LLVM21_PACKAGES"
        else:
            cc=shutil.which("clang-21");cxx=shutil.which("clang++-21");lld=shutil.which("ld.lld-21")
            report["compilerOrigin"]="INSTALLED_HOST_TOOLS"
        if not all((cc,cxx,lld)):raise ValueError("Native clang/clang++/lld 21 not available")
        for name,exe in [("clang",cc),("clang++",cxx),("lld",lld)]:
            with pathlib.Path(exe).open("rb") as f:
                if a.machine(f.read(20))!="aarch64":raise ValueError("Native host ELF required")
            report[name]=run([exe,"--version"],out,name+"-version",work).splitlines()[0]
        report["targetResourceDir"]=res.name
        builtins=res/"lib/linux/libclang_rt.builtins-aarch64-android.a"
        unwind=res/"lib/linux/aarch64/libunwind.a"
        for label,lib in (("compilerRt",builtins),("libunwind",unwind)):
            if not lib.is_file() or lib.is_symlink():raise ValueError("Missing pinned target runtime: "+str(lib))
            with lib.open("rb") as f:
                header=f.read(8)
                if header!=bytes.fromhex("213c617263683e0a"):raise ValueError("Invalid target runtime archive "+label+" header="+header.hex())
            report[label]={"path":str(lib.relative_to(target_root)),"sha256":hashlib.sha256(lib.read_bytes()).hexdigest()}
        common=["--target=aarch64-linux-android26","--sysroot="+str(root),"-resource-dir="+str(res),"--ld-path="+lld,
                "--rtlib=compiler-rt","--unwindlib=libunwind","-L"+str(unwind.parent),
                "-shared","-fPIC","-Wl,-z,max-page-size=16384","-Wl,-z,common-page-size=16384","-Wl,--no-undefined"]
        (work/"jni.c").write_text('#include <jni.h>\n#include <unistd.h>\nJNIEXPORT jint JNICALL Java_com_appforge_r543_Probe_value(JNIEnv *e,jclass c) { return getpid()>0?42:0; }\n')
        (work/"exception.cpp").write_text('#include <stdexcept>\nextern "C" int appforge_cpp_42() { try { throw std::runtime_error("fixture"); } catch(const std::exception&) { return 42; } }\n')
        for name,exe,source,symbol in [("jni",cc,"jni.c","Java_com_appforge_r543_Probe_value"),("cpp-exception",cxx,"exception.cpp","appforge_cpp_42")]:
            try:
                target=work/(name+".so")
                flags=common+(["-stdlib=libc++"] if name=="cpp-exception" else [])
                driver=run([exe,*flags,"-###",work/source,"-o",target],out,name+"-driver",work)
                link_lines=[line for line in driver.splitlines() if line.lstrip().startswith('"') and lld in line]
                if len(link_lines)!=1:raise ValueError("Expected exact native LLD driver invocation")
                args=shlex.split(link_lines[0])
                if any(arg in ("-lgcc","-lgcc_s","-lstdc++") for arg in args):raise ValueError("Unexpected GNU target runtime")
                if str(builtins) not in args:raise ValueError("Pinned Android compiler-rt not selected")
                if not any(arg in ("-lunwind","-l:libunwind.a",str(unwind)) for arg in args):raise ValueError("Android unwind runtime not selected")
                if "-L"+str(unwind.parent) not in args and str(unwind) not in args:raise ValueError("Pinned unwind search path missing")
                run([exe,*flags,work/source,"-o",target],out,name+"-link",work)
                elf(target,out,name,work,symbol)
                report["checks"][name]="PASS"
            except Exception as e:report["checks"][name]={"status":"FAIL","error":str(e)}
        if "--rust" in sys.argv[2:]:
            try:
                import r543_rust_target_study as rust
                rustc,version=rust.prepare(work,out)
                report["rustVersion"]=version
                # Rust passes its own Android linker flags; explicitly select
                # the same pinned NDK compiler resources as the proven C route.
                wrapper=work/"rust-linker.sh"
                fixed=[cc,"--target=aarch64-linux-android26","--sysroot="+str(root),"-resource-dir="+str(res),"--ld-path="+lld,
                       "--rtlib=compiler-rt","--unwindlib=libunwind","-L"+str(unwind.parent),
                       "-Wl,-z,max-page-size=16384","-Wl,-z,common-page-size=16384","-Wl,--no-undefined"]
                if assembled:
                    production=runpy.run_path(str(ROOT/"android-app/app/src/main/assets/device-build/rust-android.py"),run_name="r543_candidate_probe")
                    selected,proof=production["probe_r543_candidate"](assembled)
                    wrapper=pathlib.Path(selected)
                    report["candidateLinkerProbe"]=proof
                    (out/"candidate-linker-probe.json").write_text(json.dumps(proof,indent=2))
                else:
                    wrapper.write_text("#!/bin/sh\nexec "+shlex.join(fixed)+' "$@"\n');wrapper.chmod(0o700)
                source=work/"rust_probe.rs"
                source.write_text('#[no_mangle] pub extern "C" fn Java_com_appforge_r543_RustProbe_value() -> i32 {42}\n')
                target=work/"rust-probe.so"
                run([rustc,source,"--edition=2021","--crate-type=cdylib","--target=aarch64-linux-android","-C","linker="+str(wrapper),"-o",target],out,"rust-link",work)
                elf(target,out,"rust",work,"Java_com_appforge_r543_RustProbe_value")
                report["rustSoSha256"]=hashlib.sha256(target.read_bytes()).hexdigest()
                report["checks"]["rust-jni"]="PASS"
                # Exercise production Cargo builder on a private copy of the real example.
                import os,time,re
                project=work/"cargo-jni"
                fixture=ROOT/"examples/rust-android-jni"
                project.mkdir()
                for name in ("Cargo.toml","Cargo.lock"):
                    shutil.copy2(fixture/name,project/name)
                shutil.copytree(fixture/"src",project/"src")
                lock=hashlib.sha256((project/"Cargo.lock").read_bytes()).hexdigest()
                cargo_home=work/"cargo-home";cargo_home.mkdir()
                builder=ROOT/"android-app/app/src/main/assets/device-build/rust-project.py"
                env=os.environ.copy()
                env.update(CARGO_HOME=str(cargo_home),CARGO_NET_OFFLINE="true",
                           APPFORGE_R532_STABLE_NATIVE_PATH="1",
                           R543_HOST_NETNS=os.readlink("/proc/self/ns/net"))
                preflight='python3 -c "import socket,os,json,subprocess; assert os.geteuid()!=0 and os.readlink(\\"/proc/self/ns/net\\")!=os.environ[\\"R543_HOST_NETNS\\"]; assert sorted(n for _,n in socket.if_nameindex())==[\\"lo\\"]; routes=[r for f in (\\"-4\\",\\"-6\\") for r in json.loads(subprocess.check_output([\\"ip\\",\\"-j\\",f,\\"route\\",\\"show\\",\\"table\\",\\"all\\"]))]; assert all(r.get(\\"dev\\")==\\"lo\\" and r.get(\\"dst\\")!=\\"default\\" and not any(k in r for k in (\\"gateway\\",\\"via\\",\\"multipath\\")) for r in routes),routes"; exec "$@"'
                command=["sudo","unshare","--net","--","bash","-euc",'ip link set dev lo up; exec "$@"',"bash",
                         "runuser","-u",os.environ["USER"],"--","env","-i",
                         *[k+"="+env[k] for k in ("PATH","HOME","CARGO_HOME","CARGO_NET_OFFLINE","APPFORGE_R532_STABLE_NATIVE_PATH","R543_HOST_NETNS","LD_LIBRARY_PATH") if k in env],
                         "bash","-euc",preflight,"bash",sys.executable,"-I","-S",str(builder),str(project),
                         "--target","aarch64-linux-android","--prefix",str(rustc.parent.parent),"--linker",str(wrapper),
                         "--source-execution-consent"]
                report["cargoReplay"]={}
                for phase in ("cold","repeat","changed"):
                    if phase=="repeat":
                        import runpy
                        cache=runpy.run_path(str(ROOT/"scripts/r544-scoped-cache.py"))
                        scope=hashlib.sha256((lock+"\0"+str(project)+"\0"+version+"\0"+hashlib.sha256((project/"src/lib.rs").read_bytes()).hexdigest()+"\0"+hashlib.sha256(wrapper.read_bytes()).hexdigest()).encode()).hexdigest()
                        report["cargoCachePublish"]=cache["publish"](project/"target",work/"cargo-target-slot",scope)
                        (project/"target").rename(work/"cargo-target-original")
                        report["cargoCacheRestore"]=cache["restore"](work/"cargo-target-slot",project/"target",scope)
                    if phase=="changed":
                        f=project/"src/lib.rs"
                        original=f.read_text()
                        assert original.count("{ 42 }")==1
                        time.sleep(1.1)
                        f.write_text(original.replace("{ 42 }","{ 43 }"))
                    started=time.monotonic_ns()
                    proc=subprocess.run(command,cwd=project,env=env,stdout=subprocess.PIPE,
                                        stderr=subprocess.STDOUT,text=True,timeout=240)
                    (out/("cargo-"+phase+".log")).write_text(proc.stdout)
                    if proc.returncode:raise RuntimeError("Cargo "+phase+" failed: "+proc.stdout[-1800:])
                    receipt=json.loads(proc.stdout.strip().splitlines()[-1])
                    assert receipt["state"]=="ARTIFACT_BUILT_NOT_APP_ACCEPTED" and receipt["lockSha256"]==lock
                    assert hashlib.sha256((project/"Cargo.lock").read_bytes()).hexdigest()==lock
                    assert len(receipt["artifacts"])==1
                    item=receipt["artifacts"][0]
                    binary=project/item["path"]
                    assert binary.resolve().is_relative_to(project/"target/aarch64-linux-android")
                    assert hashlib.sha256(binary.read_bytes()).hexdigest()==item["sha256"]
                    elf(binary,out,"cargo-"+phase,work,"Java_com_example_rustjni_MainActivity_rustAnswer")
                    count=re.search(r"R531_CARGO_TASKS FRESH=(\d+) COMPILED=(\d+)",proc.stdout)
                    assert count,"Cargo task evidence missing"
                    fresh,compiled=map(int,count.groups())
                    report["cargoReplay"][phase]={"ms":(time.monotonic_ns()-started)//1000000,"fresh":fresh,"compiled":compiled,"sha256":item["sha256"],"bytes":item["bytes"]}
                    if phase=="cold":assert compiled>0
                    if phase=="repeat":assert fresh>0 and compiled==0
                    if phase=="changed":assert compiled>0
                assert report["cargoReplay"]["cold"]["sha256"]==report["cargoReplay"]["repeat"]["sha256"]
                assert report["cargoReplay"]["cold"]["sha256"]!=report["cargoReplay"]["changed"]["sha256"]
                report["checks"]["rust-cargo-offline-replay"]="PASS"
                if private:
                    import importlib.util
                    spec=importlib.util.spec_from_file_location("baseline",ROOT/"scripts/r543-llvm21-baseline.py")
                    baseline=importlib.util.module_from_spec(spec);spec.loader.exec_module(baseline)
                    proof=baseline.main(work,out,prefix,target_root,assembled/"system" if assembled else None)
                    elf(proof,out,"baseline-jni",work,"Java_com_appforge_r543_Baseline_value")
                    report["checks"]["baseline-container-jni"]="PASS"

            except Exception as e:
                name=("baseline-container-jni" if report["checks"].get("rust-cargo-offline-replay")=="PASS" else
                      "rust-cargo-offline-replay" if report["checks"].get("rust-jni")=="PASS" else "rust-jni")
                report["checks"][name]={"status":"FAIL","error":str(e)}
    except Exception as e:report["error"]=str(e)
    finally:
        shutil.rmtree(work)
        (out/"report.json").write_text(json.dumps(report,indent=2));print(json.dumps(report),flush=True)
    return 0 if len(report["checks"])==((5 if __import__("os").environ.get("R543_PRIVATE_LLVM_ROOT") else 4) if "--rust" in sys.argv[2:] else 2) and all(x=="PASS" for x in report["checks"].values()) else 1
if __name__=="__main__":raise SystemExit(main())
