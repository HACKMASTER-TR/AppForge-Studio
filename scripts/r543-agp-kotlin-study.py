#!/usr/bin/env python3
"""Research only: AGP 9.5.3 / Kotlin 2.5.0 / Gradle 9.9.3 compatibility."""
import hashlib,importlib.util,json,os,pathlib,shutil,subprocess,sys,zipfile
ROOT=pathlib.Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location("archive",ROOT/"scripts/r543-archive-study.py")
a=importlib.util.module_from_spec(spec);spec.loader.exec_module(a)
spec=importlib.util.spec_from_file_location("host",ROOT/"scripts/r543-host-compatibility.py")
host=importlib.util.module_from_spec(spec);spec.loader.exec_module(host)
def run(cmd,cwd,out,name,env):
    with (out/(name+".log")).open("w") as f:
        p=subprocess.run(list(map(str,cmd)),cwd=cwd,env=env,stdout=f,stderr=subprocess.STDOUT,timeout=900)
    if p.returncode:raise RuntimeError(name+" exit "+str(p.returncode))
def main():
    out=pathlib.Path(sys.argv[1]).resolve();out.mkdir()
    work=out/"work";work.mkdir()
    lane=sys.argv[2]
    if lane not in ("android","kotlin"):raise ValueError("Unknown lane")
    report={"scope":"HOST_COMPATIBILITY_ONLY","lane":lane,"activation":"NO","physicalAcceptance":"NOT_RUN","gradle":"9.9.3","status":"FAIL"}
    try:
        pin=next(r for r in json.loads((ROOT/"quality/acceptance/r539-upstream-archives.json").read_text())["archives"] if r["file"]=="gradle-9.9.3-bin.zip")
        report["gradleArchive"]=a.verify(pin,work,keep=True)
        host.unpack(work/pin["file"],work/"gradle")
        executable=next((work/"gradle").glob("*/bin/gradle"));executable.chmod(0o755)
        project=work/"project";project.mkdir()
        env=os.environ.copy();env["GRADLE_USER_HOME"]=str(work/"gradle-home")
        repos="pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\ndependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }\n"
        args=[executable,"--no-daemon","--max-workers=2","--console=plain"]
        run(args+["--version"],project,out,"gradle-version",env)
        if lane=="android":
            report["agp"]="9.5.3"
            (project/"settings.gradle").write_text(repos+"rootProject.name='r543-agp-study'\ninclude ':app'\n")
            (project/"build.gradle").write_text("plugins { id 'com.android.application' version '9.5.3' apply false }\n")
            app=project/"app";app.mkdir()
            (app/"build.gradle").write_text("plugins { id 'com.android.application' }\nandroid { namespace 'com.appforge.r543.agpprobe'; compileSdk 37; defaultConfig { applicationId 'com.appforge.r543.agpprobe'; minSdk 26; targetSdk 37; versionCode 1; versionName '1.0' } }\n")
            src=app/"src/main";(src/"kotlin/com/appforge/r543/agpprobe").mkdir(parents=True)
            (src/"AndroidManifest.xml").write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application android:label="R543 AGP"><activity android:name=".Probe" android:exported="true"/></application></manifest>')
            (src/"kotlin/com/appforge/r543/agpprobe/Probe.kt").write_text('package com.appforge.r543.agpprobe\nclass Probe : android.app.Activity() { override fun onCreate(state: android.os.Bundle?) { super.onCreate(state); setContentView(android.widget.TextView(this).apply { text = "APPFORGE_R543_AGP_42" }) } }\n')
            tasks=["assembleRelease","bundleRelease"]
        else:
            report["kotlin"]="2.5.0"
            (project/"settings.gradle").write_text(repos+"rootProject.name='r543-kotlin-study'\n")
            (project/"build.gradle").write_text("plugins { id 'org.jetbrains.kotlin.jvm' version '2.5.0'; id 'application' }\napplication { mainClass = 'ProbeKt' }\n")
            src=project/"src/main/kotlin";src.mkdir(parents=True)
            (src/"Probe.kt").write_text('fun main() { check(listOf(20,22).sum()==42); println("APPFORGE_R543_KOTLIN_42") }\n')
            tasks=["run"]
        for phase in ("initial","offline"):
            run(args+(["--offline","clean"] if phase=="offline" else [])+tasks,project,out,phase,env)
            if lane=="android":
                results={}
                for kind,path,entry in (("apk",app/"build/outputs/apk/release/app-release-unsigned.apk","classes.dex"),("aab",app/"build/outputs/bundle/release/app-release.aab","base/dex/classes.dex")):
                    with zipfile.ZipFile(path) as z:
                        if z.testzip() is not None or not z.read(entry).startswith(b"dex\n"):raise ValueError("DEX/CRC verification")
                        if b"APPFORGE_R543_AGP_42" not in z.read(entry):raise ValueError("Kotlin Activity marker missing")
                    results[kind]={"bytes":path.stat().st_size,"sha256":hashlib.sha256(path.read_bytes()).hexdigest()}
                report[phase]=results
            else:
                if "APPFORGE_R543_KOTLIN_42" not in (out/(phase+".log")).read_text():raise ValueError("Kotlin execution marker missing")
                report[phase]="PASS"
        report["status"]="BUILD_AND_OFFLINE_REPLAY_PASS"
    except Exception as e:report["error"]=str(e)
    finally:
        shutil.rmtree(work)
        (out/"report.json").write_text(json.dumps(report,indent=2));print(json.dumps(report),flush=True)
    return 0 if report["status"]=="BUILD_AND_OFFLINE_REPLAY_PASS" else 1
if __name__=="__main__":raise SystemExit(main())
