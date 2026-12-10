#!/usr/bin/env python3
"""Research copy of the real AppForge Python template; no APK release or device mutation."""
import hashlib, json, os, pathlib, shutil, subprocess, sys, time, zipfile
from r543_python_prepare_retry import prepare,with_ci_mirror
ROOT=pathlib.Path(__file__).resolve().parents[1]
TEMPLATE=ROOT/"android-app/app/src/main/assets/device-build/python-template"
def digest(p):
    with p.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()
def inventory(root):
    return {str(p.relative_to(root)):digest(p) for p in sorted(root.rglob("*")) if p.is_file()}
def run(cmd,cwd,env,log):
    started=time.monotonic_ns()
    with log.open("w") as f:
        result=subprocess.run(cmd,cwd=cwd,env=env,stdout=f,stderr=subprocess.STDOUT,timeout=900)
    if result.returncode:
        print(log.read_text()[-12000:],flush=True)
        raise RuntimeError(log.name+" exit "+str(result.returncode))
    return (time.monotonic_ns()-started)//1000000
def inspect(p,prefix):
    with zipfile.ZipFile(p) as z:
        names=set(z.namelist())
        for abi,machine in (("arm64-v8a",183),("x86_64",62)):
            for lib in ("libpython3.12.so","libchaquopy_java.so"):
                path=prefix+"lib/"+abi+"/"+lib
                with z.open(path) as f:elf=f.read(20)
                assert elf[:4]==b"\x7fELF" and int.from_bytes(elf[18:20],"little")==machine,path
        assert any(x.startswith(prefix+"assets/chaquopy/") for x in names)
        assert z.testzip() is None
    return {"bytes":p.stat().st_size,"sha256":digest(p)}
def main():
    out=pathlib.Path(sys.argv[1]).resolve()
    version=sys.argv[2]
    assert version in ("17.0.0","17.2.0")
    out.mkdir()
    original=inventory(TEMPLATE)
    work=out/"work"
    report={"scope":"REAL_PYTHON_TEMPLATE_HOST_RESEARCH","chaquopy":version,"physicalAcceptance":"NOT_RUN","activation":"NO","status":"FAIL"}
    try:
        project=work/"project"
        shutil.copytree(TEMPLATE,project)
        root=project/"build.gradle.kts"
        text=root.read_text()
        old='id("com.chaquo.python") version "17.0.0"'
        assert text.count(old)==1
        root.write_text(text.replace(old,'id("com.chaquo.python") version "'+version+'"'))
        settings=project/"settings.gradle.kts"
        settings.write_text(with_ci_mirror(settings.read_text(),version,True))
        report["pluginRepository"]="CI_CHAQUOPY_COORDINATE_MIRROR"
        # Only adapt the build host Python path in the disposable copy.
        py=shutil.which("python3.12")
        assert py
        app=project/"app/build.gradle.kts"
        text=app.read_text()
        assert text.count('"/usr/bin/python3.12"')==1
        app.write_text(text.replace('"/usr/bin/python3.12"',json.dumps(py)))
        import runpy
        wheels=runpy.run_path(str(ROOT/"scripts/r544-wheel-fixture.py"))
        wheelhouse=work/"wheelhouse"
        requirements=wheels["fixture"](wheelhouse)
        # Use the same options as the device-generated Gradle script.
        (project/"app/requirements.txt").write_text(requirements)
        text=app.read_text()
        old='        pip {'
        assert text.count(old)==1
        app.write_text(text.replace(old,old+'\n            options("--no-index", "--find-links", '+json.dumps(str(wheelhouse))+', "--require-hashes")'))
        report["wheelRequirementsSha256"]=hashlib.sha256(requirements.encode()).hexdigest()
        report["wheelCount"]=2
        env=os.environ.copy()
        env["GRADLE_USER_HOME"]=str(work/"gradle-home")
        args=["gradle","--no-daemon","--max-workers=2","--console=plain"]
        tasks=["assembleRelease","bundleRelease"]
        report["prepareMs"],report["prepareAttempts"]=prepare(
            lambda name,refresh:run(args+(["--refresh-dependencies"] if refresh else [])+tasks,project,env,out/(name+".log")),
            lambda name:(out/(name+".log")).read_text(),version)
        # Actual host template, no synthetic replacement activity or Python bridge.
        # Snapshot exact Chaquopy Maven artifact group, not arbitrary Gradle
        # metadata and not a claim of project wheel closure.
        import runpy
        cache=runpy.run_path(str(ROOT/"scripts/r544-scoped-cache.py"))
        group=work/"gradle-home/caches/modules-2/files-2.1/com.chaquo.python"
        scope=hashlib.sha256(json.dumps({"version":version,"template":original,"gradle":"9.3.1","jdk":"17","python":"3.12"},sort_keys=True).encode()).hexdigest()
        slot=work/"chaquopy-cache-slot"
        report["chaquopyCachePublish"]=cache["publish"](group,slot,scope)
        group.rename(work/"chaquopy-cache-original")
        report["chaquopyCacheRestore"]=cache["restore"](slot,group,scope)
        wheelScope=hashlib.sha256(requirements.encode()).hexdigest()
        wheelSlot=work/"wheel-cache-slot"
        report["wheelCachePublish"]=cache["publish"](wheelhouse,wheelSlot,wheelScope)
        wheelhouse.rename(work/"wheel-original")
        report["wheelCacheRestore"]=cache["restore"](wheelSlot,wheelhouse,wheelScope)
        for phase in ("cold","repeat","changed"):
            if phase=="changed":
                main=project/"app/src/main/python/main.py"
                main.write_text(main.read_text()+"\n# R543 source change\nR543_SOURCE_CHANGE = 42\n")
            # Separate new namespace on a hosted runner; no external routes.
            # Gradle needs local sockets for its file-lock contention handler.
            # Bring up only loopback INSIDE the new namespace, then drop root.
            cmd=["sudo","unshare","--net","--","bash","-euc",
                 'ip link set dev lo up; exec "$@"',"bash",
                 "runuser","-u",os.environ["USER"],"--","env",
                 "R543_HOST_NETNS="+os.readlink("/proc/self/ns/net"),
                 "PATH="+env["PATH"],"HOME="+env["HOME"],"JAVA_HOME="+env["JAVA_HOME"],
                 "ANDROID_HOME="+env["ANDROID_HOME"],"GRADLE_USER_HOME="+env["GRADLE_USER_HOME"],
                 "bash","-euc",
                 'python3 -c "import json, os, socket, subprocess; assert os.geteuid()!=0; assert os.readlink(\\"/proc/self/ns/net\\") != os.environ[\\"R543_HOST_NETNS\\"]; assert sorted(n for _,n in socket.if_nameindex()) == [\\"lo\\"]; routes=[r for f in (\\"-4\\",\\"-6\\") for r in json.loads(subprocess.check_output([\\"ip\\",\\"-j\\",f,\\"route\\",\\"show\\",\\"table\\",\\"all\\"]))]; print(routes,flush=True); assert all(r.get(\\"dev\\")==\\"lo\\" and r.get(\\"dst\\")!=\\"default\\" and not any(k in r for k in (\\"gateway\\",\\"via\\",\\"multipath\\")) for r in routes), routes; sock=socket.socket(socket.AF_INET,socket.SOCK_DGRAM); sock.bind((\\"0.0.0.0\\",0)); sock.close(); print(\\"R543_ISOLATED_LOOPBACK=PASS\\",flush=True)"; exec "$@"',
                 "bash",*args,"--offline",*(["clean"] if phase!="repeat" else []),*tasks]
            ms=run(cmd,project,env,out/(phase+".log"))
            apk=project/"app/build/outputs/apk/release/app-release-unsigned.apk"
            aab=project/"app/build/outputs/bundle/release/app-release.aab"
            wheels["inspect_archive"](apk,"");wheels["inspect_archive"](aab,"base/")
            report[phase]={"ms":ms,"apk":inspect(apk,""),"aab":inspect(aab,"base/"),"wheelClosure":"PASS"}
        assert inventory(TEMPLATE)==original
        report["status"]="REAL_TEMPLATE_OFFLINE_PASS"
    except Exception as e:report["error"]=str(e)
    finally:
        shutil.rmtree(work,ignore_errors=True)
        (out/"report.json").write_text(json.dumps(report,indent=2)+"\n")
        print(json.dumps(report),flush=True)
    return 0 if report["status"]=="REAL_TEMPLATE_OFFLINE_PASS" else 1
if __name__=="__main__":raise SystemExit(main())
