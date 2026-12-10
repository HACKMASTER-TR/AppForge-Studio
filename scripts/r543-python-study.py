#!/usr/bin/env python3
"""Standalone Chaquopy candidate build. Does not modify the active app/template."""
import hashlib,json,os,pathlib,shutil,subprocess,sys,zipfile,time
def run(cmd,cwd,out,name,env):
    with (out/(name+".log")).open("w") as log:
        p=subprocess.run(cmd,cwd=cwd,env=env,stdout=log,stderr=subprocess.STDOUT,timeout=900)
    if p.returncode:
        detail=(out/(name+".log")).read_text()
        print(detail[-12000:],flush=True)
        raise RuntimeError(name+" exit "+str(p.returncode))
def inspect(path,prefix):
    with zipfile.ZipFile(path) as z:
        names=set(z.namelist())
        required={prefix+"lib/arm64-v8a/libpython3.12.so",prefix+"lib/arm64-v8a/libchaquopy_java.so"}
        if not required<=names:raise ValueError("Missing Python native payload: "+str(sorted(required-names)))
        if not any(n.startswith(prefix+"assets/chaquopy/") for n in names):raise ValueError("Python assets missing")
        if z.testzip() is not None:raise ValueError("Archive CRC failure")
        elf=z.read(prefix+"lib/arm64-v8a/libpython3.12.so")
        if elf[:4]!=b"\x7fELF" or int.from_bytes(elf[18:20],"little")!=183:raise ValueError("Python target ELF")
        return {"bytes":path.stat().st_size,"sha256":hashlib.sha256(path.read_bytes()).hexdigest(),"arm64PythonElf":"PASS"}
def main():
    out=pathlib.Path(sys.argv[1]).resolve();out.mkdir()
    root=out/"work";root.mkdir()
    report={"scope":"CHAQUOPY_HOST_BUILD_AND_OFFLINE_REPLAY","activation":"NO","physicalAcceptance":"NOT_RUN","chaquopy":"17.2.0","agp":"9.1.1","gradle":"9.3.1","python":"3.12","status":"FAIL"}
    try:
        (root/"settings.gradle").write_text("pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\ndependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }\nrootProject.name='r543-python-study'\ninclude ':app'\n")
        (root/"build.gradle").write_text("plugins { id 'com.android.application' version '9.1.1' apply false; id 'com.chaquo.python' version '17.2.0' apply false }\n")
        app=root/"app";app.mkdir()
        py=shutil.which("python3.12")
        if not py:raise ValueError("Python 3.12 host unavailable")
        (app/"build.gradle").write_text("plugins { id 'com.android.application'; id 'com.chaquo.python' }\nandroid { namespace 'com.appforge.r543.pythonprobe'; compileSdk 37; defaultConfig { applicationId 'com.appforge.r543.pythonprobe'; minSdk 26; targetSdk 37; versionCode 1; versionName '1.0'; ndk { abiFilters 'arm64-v8a' } } }\nchaquopy { defaultConfig { version = '3.12'; buildPython '"+py+"' } }\n")
        main=app/"src/main";(main/"java/com/appforge/r543/pythonprobe").mkdir(parents=True);(main/"python").mkdir()
        (main/"AndroidManifest.xml").write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application android:label="R543 Python"><activity android:name=".Probe" android:exported="true"/></application></manifest>')
        (main/"java/com/appforge/r543/pythonprobe/Probe.java").write_text('package com.appforge.r543.pythonprobe; import com.chaquo.python.Python; import com.chaquo.python.android.AndroidPlatform; public class Probe extends android.app.Activity { public void onCreate(android.os.Bundle b) {super.onCreate(b); if(!Python.isStarted()) Python.start(new AndroidPlatform(this)); android.widget.TextView t=new android.widget.TextView(this); t.setText(Python.getInstance().getModule("probe").callAttr("run").toString()); setContentView(t);}}')
        (main/"python/probe.py").write_text('def run():\n    return "APPFORGE_R543_PYTHON_42"\n')
        env=os.environ.copy();env["GRADLE_USER_HOME"]=str(root/"gradle-home")
        args=["gradle","--no-daemon","--max-workers=2","--console=plain"]
        for attempt in range(1,4):
            name="prepare" if attempt==1 else "prepare-retry-"+str(attempt)
            try:
                run(args+(["--refresh-dependencies"] if attempt>1 else [])+["assembleRelease","bundleRelease"],root,out,name,env)
                report["prepareAttempts"]=attempt
                break
            except RuntimeError:
                detail=(out/(name+".log")).read_text()
                missing="Plugin [id: 'com.chaquo.python', version: '17.2.0'" in detail and "was not found" in detail
                unsafe=any(x in detail.lower() for x in ("checksum mismatch","hash mismatch","signature invalid","pkix","sslhandshakeexception","401 unauthorized","403 forbidden","404 not found","compilation error"))
                if attempt==3 or not missing or unsafe:raise
                print("R543_CHAQUOPY_MARKER_RESOLUTION_RETRY="+str(attempt),flush=True)
                time.sleep(15*attempt)
        for phase in ("initial","offline"):
            if phase=="offline":
                run(args+["--offline","clean","assembleRelease","bundleRelease"],root,out,"offline",env)
            apk=app/"build/outputs/apk/release/app-release-unsigned.apk"
            aab=app/"build/outputs/bundle/release/app-release.aab"
            report[phase]={"apk":inspect(apk,""),"aab":inspect(aab,"base/")}
        report["status"]="BUILD_AND_OFFLINE_REPLAY_PASS"
    except Exception as e:report["error"]=str(e)
    finally:
        shutil.rmtree(root)
        (out/"report.json").write_text(json.dumps(report,indent=2));print(json.dumps(report),flush=True)
    return 0 if report["status"]=="BUILD_AND_OFFLINE_REPLAY_PASS" else 1
if __name__=="__main__":raise SystemExit(main())
