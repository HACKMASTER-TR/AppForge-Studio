#!/usr/bin/env python3
"""ARM64 research: new SDK platform with existing verified native ARM64 tools.
Does not relabel the old host tools as Build Tools 37 or install anything."""
import hashlib,importlib.util,json,pathlib,platform,shutil,subprocess,sys,urllib.request,zipfile
ROOT=pathlib.Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location("archive",ROOT/"scripts/r543-archive-study.py")
a=importlib.util.module_from_spec(spec);spec.loader.exec_module(a)
BASE="https://github.com/Commit451/android-arm-build-tools/releases/download/platform-tools-36.0.0/"
TOOLS={"aapt2":"7512ff7e381bea6fd310b6f6e347422c8fda21e07c6e3f0162742e95eb9d7f98",
"zipalign":"e8856fb24b10095eb6e940c577ce96d89ddbfc45aa0f7eeaef1597ef68f11a12"}
def fetch_tool(name,target):
    opener=urllib.request.build_opener(a.RestrictedRedirect())
    h=hashlib.sha256();size=0
    with opener.open(BASE+name,timeout=60) as resp,target.open("xb") as f:
        if not a.allowed(resp.geturl()):raise ValueError("Tool origin")
        while True:
            chunk=resp.read(1024*1024)
            if not chunk:break
            size+=len(chunk)
            if size>128*1024**2:raise ValueError("Tool size limit")
            h.update(chunk);f.write(chunk)
    with target.open("rb") as f:arch=a.machine(f.read(20))
    if h.hexdigest()!=TOOLS[name] or arch!="aarch64":raise ValueError("Native tool identity")
    target.chmod(0o755)
    return {"sha256":h.hexdigest(),"machine":arch,"bytes":size,"release":"36.0.0"}
def member(z,suffix,target):
    candidates=[x for x in z.infolist() if x.filename.endswith(suffix) and not x.is_dir()]
    if len(candidates)!=1:raise ValueError("Ambiguous archive member "+suffix)
    with z.open(candidates[0]) as src,target.open("xb") as dst:shutil.copyfileobj(src,dst)
def run(cmd,out,name,cwd):
    with (out/(name+".log")).open("w") as f:
        p=subprocess.run(list(map(str,cmd)),cwd=cwd,stdout=f,stderr=subprocess.STDOUT,timeout=180)
    if p.returncode:raise RuntimeError(name+" exit "+str(p.returncode))
def main():
    out=pathlib.Path(sys.argv[1]).resolve();out.mkdir()
    work=out/"work";work.mkdir()
    report={"scope":"ARM64_UBUNTU_SDK_MIXED_VERSION_RESEARCH","activation":"NO","physicalAcceptance":"NOT_RUN","status":"FAIL","tools":{}}
    try:
        if platform.machine()!="aarch64":raise ValueError("Native ARM64 runner required")
        pins={x["file"]:x for x in json.loads((ROOT/"quality/acceptance/r539-upstream-archives.json").read_text())["archives"]}
        for n in ("platform-37.2_r02.zip","build-tools_r37_linux.zip"):
            report[n]=a.verify(pins[n],work,keep=True)
        with zipfile.ZipFile(work/"platform-37.2_r02.zip") as z:member(z,"/android.jar",work/"android.jar")
        with zipfile.ZipFile(work/"build-tools_r37_linux.zip") as z:member(z,"/lib/d8.jar",work/"d8.jar")
        for n in TOOLS:report["tools"][n]=fetch_tool(n,work/n)
        # Direct resource parse and minimal Android class/dex/package build.
        run([work/"aapt2","version"],out,"aapt2-version",work)
        run([work/"aapt2","dump","resources",work/"android.jar"],out,"platform-resources",work)
        (work/"AndroidManifest.xml").write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.appforge.r543.sdkprobe"><uses-sdk android:minSdkVersion="26" android:targetSdkVersion="37"/><application android:label="@string/app_name"><activity android:name=".MainActivity" android:exported="true"/></application></manifest>')
        res=work/"res/values";res.mkdir(parents=True)
        (res/"strings.xml").write_text('<resources><string name="app_name">APPFORGE_R543_42</string></resources>')
        run([work/"aapt2","compile","--dir",work/"res","-o",work/"compiled.zip"],out,"resource-compile",work)
        run([work/"aapt2","link","-I",work/"android.jar","--manifest",work/"AndroidManifest.xml","-o",work/"base.apk",work/"compiled.zip"],out,"resource-link",work)
        (work/"MainActivity.java").write_text('package com.appforge.r543.sdkprobe; public class MainActivity extends android.app.Activity { public void onCreate(android.os.Bundle state) { super.onCreate(state); android.widget.TextView text = new android.widget.TextView(this); text.setText("APPFORGE_R543_42"); setContentView(text); }}')
        classes=work/"classes";classes.mkdir()
        run(["javac","--release","17","-cp",work/"android.jar","-d",classes,work/"MainActivity.java"],out,"javac",work)
        dex=work/"dex";dex.mkdir()
        run(["java","-cp",work/"d8.jar","com.android.tools.r8.D8","--lib",work/"android.jar","--min-api","26","--output",dex,classes/"com/appforge/r543/sdkprobe/MainActivity.class"],out,"d8",work)
        with zipfile.ZipFile(work/"base.apk","a") as z:z.write(dex/"classes.dex","classes.dex")
        run([work/"zipalign","-f","4",work/"base.apk",work/"aligned.apk"],out,"zipalign",work)
        run([work/"zipalign","-c","4",work/"aligned.apk"],out,"zipalign-check",work)
        with zipfile.ZipFile(work/"aligned.apk") as z:
            if z.testzip() is not None or not {"AndroidManifest.xml","resources.arsc","classes.dex"}<=set(z.namelist()):raise ValueError("APK content")
            if not z.read("classes.dex").startswith(b"dex\n"):raise ValueError("DEX header")
        report["apkSha256"]=hashlib.sha256((work/"aligned.apk").read_bytes()).hexdigest()
        report["apkSigned"]="NO";report["status"]="HOST_APK_BUILD_PASS"
    except Exception as e:report["error"]=str(e)
    finally:
        # Resource dumps can be large; preserve a bounded diagnostic excerpt.
        log=out/"platform-resources.log"
        if log.exists() and log.stat().st_size>65536:
            with log.open("rb") as f:head=f.read(32768);f.seek(-32768,2);tail=f.read()
            log.write_bytes(head+b"\n... bounded ...\n"+tail)
        shutil.rmtree(work)
        (out/"report.json").write_text(json.dumps(report,indent=2));print(json.dumps(report),flush=True)
    return 0 if report["status"]=="HOST_APK_BUILD_PASS" else 1
if __name__=="__main__":raise SystemExit(main())
