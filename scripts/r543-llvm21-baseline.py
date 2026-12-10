#!/usr/bin/env python3
"""Exact AppForge Ubuntu ARM64 base compatibility, isolated host container only.
No Android/PRoot acceptance, no release authorization, no system libc replacement.
"""
import hashlib,importlib.util,json,os,pathlib,re,subprocess,tarfile,urllib.request
ROOT=pathlib.Path(__file__).resolve().parents[1]
URL="https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.4-base-arm64.tar.gz"
SHA="04207713ece899c3740823d33690441ad3a7f0ded1101aca744e2b0f37ac7ff2"
CAT="77efb669105e5c17fda85dbd653b78b22b0614eaf70c4db8c7d00a8bb4df9e2f"
BASE_ONLY={"libffi8","libzstd1","libtinfo6","libmd0"}
COVERED={"libedit2","libgcc-s1","libstdc++6","libxml2","libicu74","libbsd0","liblzma5","zlib1g"}
def check(ok,why):
    if not ok:raise ValueError(why)
def run(cmd):
    return subprocess.check_output(list(map(str,cmd)),stderr=subprocess.STDOUT,timeout=240,text=True)
def load_module(path):
    spec=importlib.util.spec_from_file_location("appforge_study",path)
    module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module);return module
def main(work,out,llvm,target):
    root=work/"baseline-proof";root.mkdir()
    archive=root/"ubuntu.tar.gz"
    digest=hashlib.sha256();total=0
    with urllib.request.urlopen(URL,timeout=60) as response,archive.open("xb") as f:
        check(response.geturl()==URL,"Unexpected Ubuntu base redirect")
        while True:
            data=response.read(1024*1024)
            if not data:break
            total+=len(data);check(total<=96*1024*1024,"Rootfs size bound")
            digest.update(data);f.write(data)
    check(digest.hexdigest()==SHA,"Rootfs SHA-256 mismatch")
    with tarfile.open(archive,"r:gz") as tar:
        members=[m for m in tar.getmembers() if m.name.removeprefix("./")=="var/lib/dpkg/status"]
        check(len(members)==1 and members[0].isfile() and members[0].size<8*1024*1024,"Vendor status missing")
        status=tar.extractfile(members[0]).read().decode()
    installed={}
    for section in status.split("\n\n"):
        fields=dict(line.split(": ",1) for line in section.splitlines() if ": " in line and not line.startswith((" ","\t")))
        if fields.get("Status")=="install ok installed":
            installed[fields["Package"]]=fields["Version"]
    report={"scope":"EXACT_UBUNTU_BASE_CONTAINER_HOST_RESEARCH","rootfsSha256":SHA,"rootfsBytes":total,
            "baselineVersions":{n:installed.get(n,"ABSENT") for n in sorted(BASE_ONLY|COVERED|{"libc6"})},
            "physicalAcceptance":"NOT_RUN","activation":"NO","status":"FAIL"}
    (out/"baseline-report.json").write_text(json.dumps(report,indent=2))
    check(installed.get("libc6")=="2.39-0ubuntu8.7","Physical baseline libc6 mismatch")
    check(BASE_ONLY<=installed.keys(),"Required base-only dependencies absent")
    cat=ROOT/"android-app/app/src/main/assets/device-build/apt-module-packages-v1.tsv"
    check(hashlib.sha256(cat.read_bytes()).hexdigest()==CAT,"Catalog digest mismatch")
    rows=[line.split("\t") for line in cat.read_text().splitlines()]
    download=load_module(ROOT/"scripts/r543-windows-native-study.py").download
    system=root/"private-system";system.mkdir()
    receipts=[]
    for name in sorted(COVERED):
        matches=[r for r in rows if r[1:3]==["arm64",name]]
        # Existing module catalog can contain a shared identity under multiple owners.
        ids={tuple(r[2:8]) for r in matches}
        check(len(ids)==1,"Ambiguous or absent pinned system package "+name)
        deb,receipt=download(matches[0],root)
        run(["dpkg-deb","-x",deb,system]);deb.unlink()
        receipts.append(receipt)
    report["privateSystemPackages"]=receipts
    report["baselineOnly"]={n:installed[n] for n in sorted(BASE_ONLY|{"libc6"})}
    image=run(["sudo","docker","import",archive]).strip()
    check(re.fullmatch(r"sha256:[0-9a-f]{64}",image),"Invalid imported image ID")
    try:
        source=root/"probe.c";source.write_text('#include <jni.h>\n#include <unistd.h>\nJNIEXPORT jint JNICALL Java_com_appforge_r543_Baseline_value(JNIEnv *e,jclass c){return getpid()>0?42:0;}\n')
        resources=[p.name for p in (target/"lib/clang").iterdir() if (p/"include/stddef.h").is_file()]
        check(resources==["21"],"Unexpected target resource directory")
        # Docker contains only the hash-verified vendor base, private pinned libs and tools.
        # No host /usr mounts, no external network, no write to base or tool roots.
        sh=r'''
set -eu
export LD_LIBRARY_PATH=/candidate/usr/lib/aarch64-linux-gnu:/candidate/usr/lib/llvm-21/lib:/system/usr/lib/aarch64-linux-gnu:/system/lib/aarch64-linux-gnu
cc=/candidate/usr/lib/llvm-21/bin/clang
ld=/candidate/usr/lib/llvm-21/bin/ld.lld
test "$(dpkg-query -W -f='${Version}' libc6)" = 2.39-0ubuntu8.7
test "$(cat /proc/net/route | wc -l)" = 1
/lib/ld-linux-aarch64.so.1 --list "$cc"
/lib/ld-linux-aarch64.so.1 --list "$ld"
"$cc" --version
"$ld" --version
"$cc" --target=aarch64-linux-android26 --sysroot=/target/sysroot -resource-dir=/target/lib/clang/21 \
 --ld-path="$ld" --rtlib=compiler-rt --unwindlib=libunwind -L/target/lib/clang/21/lib/linux/aarch64 \
 -shared -fPIC -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384 -Wl,--no-undefined /work/probe.c -o /work/probe.so
echo R543_BASELINE_JNI_LINK=PASS
'''
        cmd=["sudo","docker","run","--rm","--network=none","--read-only","--cap-drop=ALL",
             "--security-opt=no-new-privileges","--user",str(os.getuid())+":"+str(os.getgid()),
             "--tmpfs","/tmp:rw,nosuid,nodev,size=64m",
             "--mount",f"type=bind,src={llvm},dst=/candidate,readonly",
             "--mount",f"type=bind,src={system},dst=/system,readonly",
             "--mount",f"type=bind,src={target},dst=/target,readonly",
             "--mount",f"type=bind,src={root},dst=/work",
             "--entrypoint","/bin/sh",image,"-ec",sh]
        result=run(cmd);(out/"baseline-container.log").write_text(result)
        check("R543_BASELINE_JNI_LINK=PASS" in result,"Baseline JNI marker missing")
        report["status"]="BASELINE_CONTAINER_LINK_PASS"
        report["network"]="NONE";report["libcReplacement"]="NO"
        report["outputSha256"]=hashlib.sha256((root/"probe.so").read_bytes()).hexdigest()
        (out/"baseline-report.json").write_text(json.dumps(report,indent=2)+"\n")
        print(json.dumps(report),flush=True)
        return root/"probe.so"
    finally:
        run(["sudo","docker","image","rm",image])
