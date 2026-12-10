#!/usr/bin/env python3
"""Combined ARM64 Android Gradle research. No active toolchain writes."""
import hashlib, importlib.util, json, os, pathlib, platform, shutil, subprocess, sys, time, zipfile
ROOT=pathlib.Path(__file__).resolve().parents[1]
def module(name,file):
    spec=importlib.util.spec_from_file_location(name,ROOT/"scripts"/file)
    m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m);return m
a=module("archive","r543-archive-study.py")
h=module("host","r543-host-compatibility.py")
sdkstudy=module("sdkstudy","r543-arm64-sdk-study.py")
def sha(path):
    with path.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()
def run(cmd,cwd,env,log):
    start=time.monotonic_ns()
    with log.open("w") as f:
        result=subprocess.run(list(map(str,cmd)),cwd=cwd,env=env,stdout=f,stderr=subprocess.STDOUT,timeout=900)
    if result.returncode:
        print(log.read_text()[-12000:],flush=True)
        raise RuntimeError(log.name+" exit "+str(result.returncode))
    return (time.monotonic_ns()-start)//1000000
def main():
    out=pathlib.Path(sys.argv[1]).resolve();out.mkdir()
    jdk=sys.argv[2];assert jdk in ("17","27")
    work=out/"work";work.mkdir()
    report={"scope":"ARM64_COMBINED_ANDROID_HOST_RESEARCH","jdk":jdk,"gradle":"9.9.3","agp":"9.5.3","compileSdk":"37.2","buildTools":"36.0.0","activation":"NO","physicalAcceptance":"NOT_RUN","status":"FAIL","archives":{}}
    try:
        assert platform.machine()=="aarch64"
        pins={x["file"]:x for x in json.loads((ROOT/"quality/acceptance/r539-upstream-archives.json").read_text())["archives"]}
        jdkname=next(n for n in pins if n.startswith("OpenJDK"+jdk+"U-jdk_aarch64"))
        for name in (jdkname,"gradle-9.9.3-bin.zip","platform-37.2_r02.zip"):
            report["archives"][name]=a.verify(pins[name],work,keep=True)
        h.unpack(work/jdkname,work/"jdk")
        h.unpack(work/"gradle-9.9.3-bin.zip",work/"gradle")
        java=next((work/"jdk").glob("*/bin/java"))
        gradle=next((work/"gradle").glob("*/bin/gradle"));gradle.chmod(0o755)
        sdk=work/"sdk";sdk.mkdir()
        # ARM64 GitHub runners do not ship an Android SDK. Bootstrap the
        # existing AppForge-pinned Java command-line tools into private scratch.
        import urllib.request
        name="commandlinetools-linux-15859902_latest.zip"
        url="https://dl.google.com/android/repository/"+name
        expected="4e4c464f145a7512b57d088ac6c278c03c9eea610886b35a5e0804e74eedf583"
        archive=work/name
        opener=urllib.request.build_opener(a.RestrictedRedirect())
        total=0
        with opener.open(url,timeout=60) as response,archive.open("xb") as dest:
            assert a.allowed(response.geturl())
            while True:
                block=response.read(1024*1024)
                if not block:break
                total+=len(block)
                assert total<=512*1024**2,"Command-line tools size bound"
                dest.write(block)
        assert sha(archive)==expected,"Command-line tools SHA256 mismatch"
        h.unpack(archive,work/"cmdline")
        manager=work/"cmdline/cmdline-tools/bin/sdkmanager"
        manager.chmod(0o755)
        report["commandLineTools"]={"sha256":expected,"bytes":total,"source":"PINNED_PRIVATE_BOOTSTRAP"}
        env=os.environ.copy()
        env.update(JAVA_HOME=str(java.parent.parent),PATH=str(java.parent)+":"+env["PATH"],
                   ANDROID_HOME=str(sdk),ANDROID_SDK_ROOT=str(sdk),GRADLE_USER_HOME=str(work/"gradle-home"))
        sdk_env=env|{"JAVA_HOME":os.environ["JAVA_HOME"],"PATH":os.environ["PATH"]}
        # CI-only SDK Manager license workflow, not a fabricated device license
        # marker and not an acceptance decision for any AppForge end user.
        with (out/"sdk-licenses.log").open("w") as log:
            result=subprocess.run([str(manager),"--sdk_root="+str(sdk),"--licenses"],
                input="y\n"*100,text=True,cwd=work,env=sdk_env,stdout=log,stderr=subprocess.STDOUT,timeout=300)
        assert result.returncode==0 and (sdk/"licenses/android-sdk-license").is_file(),"SDK manager license setup failed"
        run([manager,"--sdk_root="+str(sdk),"--channel=3","platforms;android-37.2","build-tools;36.0.0"],work,sdk_env,out/"sdk.log")
        platformdir=sdk/"platforms/android-37.2"
        with zipfile.ZipFile(work/"platform-37.2_r02.zip") as z:
            sdkstudy.member(z,"/android.jar",work/"pinned-android.jar")
        assert sha(platformdir/"android.jar")==sha(work/"pinned-android.jar"),"Platform archive mismatch"
        assert (platformdir/"package.xml").is_file(),"SDK metadata missing"
        tools=sdk/"build-tools/36.0.0"
        baseline=json.loads((ROOT/"android-app/app/src/main/assets/device-build/verified-toolchain-sources-v4.json").read_text())
        bt=next(x for x in baseline if x["file"]=="build-tools_r36_linux.zip")
        report["archives"][bt["file"]]=a.verify(bt,work,keep=True)
        with zipfile.ZipFile(work/bt["file"]) as z:
            for jar in ("d8.jar","apksigner.jar"):
                pinned=work/("pinned-"+jar)
                sdkstudy.member(z,"/lib/"+jar,pinned)
                assert sha(tools/"lib"/jar)==sha(pinned),"Build Tools jar mismatch: "+jar
        # Only explicitly verified ARM64 host tools; never label them BT37.
        sdkstudy.TOOLS.update({"aidl":"8c97356b8bba8f7aad44cfd408e3ee24c66a1258244b5d08af1c9249f50dd659","split-select":"fb7f0c3c87dbd4243d7e1277ba64ded2399389244058b6a4c969cc615360766c"})
        report["nativeTools"]={}
        for name in sdkstudy.TOOLS:
            target=work/("native-"+name)
            report["nativeTools"][name]=sdkstudy.fetch_tool(name,target)
            shutil.copy2(target,tools/name)
        project=work/"project";project.mkdir()
        (project/"settings.gradle.kts").write_text('pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\ndependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }\nrootProject.name="R543AndroidCombined"\ninclude(":app")\n')
        (project/"build.gradle.kts").write_text('plugins { id("com.android.application") version "9.5.3" apply false }\n')
        (project/"gradle.properties").write_text("android.aapt2FromMavenOverride="+str(tools/"aapt2")+"\nandroid.builder.sdkDownload=false\norg.gradle.workers.max=2\nkotlin.compiler.execution.strategy=in-process\n")
        app=project/"app";app.mkdir()
        (app/"build.gradle.kts").write_text('plugins { id("com.android.application") }\nandroid { namespace="com.appforge.r543.combined"; compileSdk { version=release(37) { minorApiLevel=2 } }; buildToolsVersion="36.0.0"; defaultConfig { applicationId="com.appforge.r543.combined"; minSdk=26; targetSdk=37; versionCode=1; versionName="1.0" } }\n')
        src=app/"src/main";kotlin=src/"kotlin/com/appforge/r543/combined";kotlin.mkdir(parents=True)
        (src/"AndroidManifest.xml").write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application android:label="@string/app_name"><activity android:name=".MainActivity" android:exported="true"/></application></manifest>')
        res=src/"res/values";res.mkdir(parents=True);(res/"strings.xml").write_text('<resources><string name="app_name">AppForge R543</string></resources>')
        activity=kotlin/"MainActivity.kt"
        activity.write_text('package com.appforge.r543.combined\nclass MainActivity : android.app.Activity() { override fun onCreate(state: android.os.Bundle?) { super.onCreate(state); setContentView(android.widget.TextView(this).apply { text = "APPFORGE_R543_COMBINED_42" }) } }\n')
        args=[str(gradle),"--no-daemon","--max-workers=2","--console=plain"]
        tasks=["assembleRelease","bundleRelease"]
        report["prepareMs"]=run(args+tasks,project,env,out/"prepare.log")
        for phase in ("cold","repeat","changed"):
            marker="APPFORGE_R543_COMBINED_42"
            if phase=="changed":
                marker="APPFORGE_R543_COMBINED_43"
                activity.write_text(activity.read_text().replace("APPFORGE_R543_COMBINED_42",marker))
            check='python3 -c "import socket,os,json,subprocess; assert os.geteuid()!=0 and os.readlink(\\"/proc/self/ns/net\\")!=os.environ[\\"R543_HOST_NETNS\\"]; assert sorted(n for _,n in socket.if_nameindex())==[\\"lo\\"]; routes=[r for f in (\\"-4\\",\\"-6\\") for r in json.loads(subprocess.check_output([\\"ip\\",\\"-j\\",f,\\"route\\",\\"show\\",\\"table\\",\\"all\\"]))]; assert all(r.get(\\"dev\\")==\\"lo\\" and r.get(\\"dst\\")!=\\"default\\" and not any(k in r for k in (\\"gateway\\",\\"via\\",\\"multipath\\")) for r in routes),routes"; exec "$@"'
            cmd=["sudo","unshare","--net","--","bash","-euc",'ip link set dev lo up; exec "$@"',"bash",
                 "runuser","-u",os.environ["USER"],"--","env","R543_HOST_NETNS="+os.readlink("/proc/self/ns/net"),
                 *[k+"="+env[k] for k in ("JAVA_HOME","PATH","HOME","ANDROID_HOME","ANDROID_SDK_ROOT","GRADLE_USER_HOME")],
                 "bash","-euc",check,"bash",*args,"--offline",*(["clean"] if phase!="repeat" else []),*tasks]
            ms=run(cmd,project,env,out/(phase+".log"))
            result={"ms":ms}
            for kind,path,entry in (("apk",app/"build/outputs/apk/release/app-release-unsigned.apk","classes.dex"),("aab",app/"build/outputs/bundle/release/app-release.aab","base/dex/classes.dex")):
                with zipfile.ZipFile(path) as z:
                    assert z.testzip() is None and z.read(entry).startswith(b"dex\n") and marker.encode() in z.read(entry)
                result[kind]={"bytes":path.stat().st_size,"sha256":sha(path)}
            report[phase]=result
        report["status"]="COMBINED_HOST_PASS"
    except Exception as e:report["error"]=str(e)
    finally:
        shutil.rmtree(work,ignore_errors=True)
        (out/"report.json").write_text(json.dumps(report,indent=2)+"\n")
        print(json.dumps(report),flush=True)
    return 0 if report["status"]=="COMBINED_HOST_PASS" else 1
if __name__=="__main__":raise SystemExit(main())
