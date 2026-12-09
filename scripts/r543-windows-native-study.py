#!/usr/bin/env python3
"""Build Windows x64 PE fixtures from byte-pinned existing MinGW and new host tools.
Ephemeral Ubuntu CI only; does not upgrade MinGW headers to v14."""
import hashlib,importlib.util,json,pathlib,platform,re,shutil,subprocess,sys,urllib.request,urllib.parse
ROOT=pathlib.Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location("archive",ROOT/"scripts/r543-archive-study.py")
a=importlib.util.module_from_spec(spec);spec.loader.exec_module(a)
spec=importlib.util.spec_from_file_location("host",ROOT/"scripts/r543-host-compatibility.py")
host=importlib.util.module_from_spec(spec);spec.loader.exec_module(host)
PKGS={"binutils-mingw-w64-x86-64","g++-mingw-w64-x86-64-posix","gcc-mingw-w64-base","gcc-mingw-w64-x86-64-posix","gcc-mingw-w64-x86-64-posix-runtime","mingw-w64-common","mingw-w64-tools","mingw-w64-x86-64-dev"}
def run(cmd,cwd,out,name):
    p=subprocess.run(list(map(str,cmd)),cwd=cwd,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=600)
    (out/(name+".log")).write_text(p.stdout)
    if p.returncode:raise RuntimeError(name+" exit "+str(p.returncode))
    return p.stdout
def download(row,work):
    module,hostarch,pkg,version,arch,digest,size,url,*_=row
    if not re.fullmatch(r"[a-z0-9+.-]+",pkg) or not re.fullmatch("[a-f0-9]{64}",digest):raise ValueError("Package pin")
    if not url.startswith("https://snapshot.ubuntu.com/ubuntu/20261018T000000Z/pool/"):raise ValueError("Source origin")
    size=int(size);target=work/(pkg+".deb");h=hashlib.sha256();n=0
    with urllib.request.urlopen(url,timeout=90) as response,target.open("xb") as f:
        if not response.geturl().startswith("https://snapshot.ubuntu.com/ubuntu/20261018T000000Z/pool/"):raise ValueError("Unexpected redirect")
        while True:
            data=response.read(1024*1024)
            if not data:break
            n+=len(data)
            if n>size:raise ValueError("Package too large")
            h.update(data);f.write(data)
    if n!=size or h.hexdigest()!=digest:raise ValueError("Package digest mismatch "+pkg)
    for field,expected in (("Package",pkg),("Version",version),("Architecture",arch)):
        if subprocess.check_output(["dpkg-deb","-f",target,field],text=True).strip()!=expected:raise ValueError("Package identity "+pkg)
    return target,{"package":pkg,"version":version,"arch":arch,"sha256":digest,"bytes":n}
def main():
    out=pathlib.Path(sys.argv[1]).resolve();out.mkdir()
    work=out/"work";work.mkdir()
    machine=platform.machine();arch={"aarch64":"arm64","x86_64":"amd64"}[machine]
    report={"scope":"WINDOWS_NATIVE_HOST_CROSS_BUILD_ONLY","activation":"NO","physicalAcceptance":"NOT_RUN","host":machine,"status":"FAIL"}
    try:
        catalog=ROOT/"android-app/app/src/main/assets/device-build/apt-module-packages-v1.tsv"
        rows=[l.split("\t") for l in catalog.read_text().splitlines() if l.startswith("WINDOWS_NATIVE\t"+arch+"\t")]
        rows=[r for r in rows if r[2] in PKGS]
        if len(rows)!=len(PKGS) or set(r[2] for r in rows)!=PKGS:raise ValueError("Pinned package closure")
        packages=[download(r,work) for r in rows]
        report["packages"]=[r for _,r in packages]
        run(["sudo","apt-get","update","-qq"],work,out,"apt-update")
        run(["sudo","apt-get","install","-y","--no-install-recommends",*[p for p,_ in packages]],work,out,"apt-install")
        for _,r in packages:
            if subprocess.check_output(["dpkg-query","-W","-f=${Version}",r["package"]],text=True)!=r["version"]:raise ValueError("Installed version mismatch")
        cxx=shutil.which("x86_64-w64-mingw32-g++-posix")
        if not cxx:raise ValueError("POSIX compiler absent")
        with pathlib.Path(cxx).open("rb") as f:
            if a.machine(f.read(20))!=machine:raise ValueError("Compiler host ABI")
        report["compiler"]=run([cxx,"--version"],work,out,"compiler").splitlines()[0]
        pins={r["file"]:r for r in json.loads((ROOT/"quality/acceptance/r539-upstream-archives.json").read_text())["archives"]}
        names={"cmake":"cmake-4.5.1-linux-"+machine+".tar.gz","ninja":"ninja-linux-aarch64.zip" if machine=="aarch64" else "ninja-linux.zip"}
        for tool,name in names.items():
            a.verify(pins[name],work,keep=True);host.unpack(work/name,work/tool)
        cmake=next((work/"cmake").glob("*/bin/cmake"))
        ninja=work/"ninja/ninja";ninja.chmod(0o755)
        src=work/"project";src.mkdir()
        (src/"CMakeLists.txt").write_text('cmake_minimum_required(VERSION 3.20)\nproject(r543_windows LANGUAGES CXX)\nadd_executable(probe main.cpp)\ntarget_compile_features(probe PRIVATE cxx_std_17)\ntarget_link_options(probe PRIVATE -static -static-libgcc -static-libstdc++)\n')
        (src/"main.cpp").write_text('#include <iostream>\n#include <thread>\n#include <stdexcept>\nint main(){int value=0;std::thread t([&]{try{throw std::runtime_error("probe");}catch(const std::exception&){value=42;}});t.join();std::cout<<"APPFORGE_R543_WINDOWS_"<<value<<"\\n";return value==42?0:1;}\n')
        run([cmake,"-S",src,"-B",work/"build","-G","Ninja","-DCMAKE_SYSTEM_NAME=Windows","-DCMAKE_CXX_COMPILER="+cxx,"-DCMAKE_MAKE_PROGRAM="+str(ninja)],work,out,"configure")
        run([cmake,"--build",work/"build"],work,out,"build")
        exe=work/"build/probe.exe";data=exe.read_bytes();pe=int.from_bytes(data[60:64],"little")
        if data[:2]!=b"MZ" or data[pe:pe+6]!=b"PE\x00\x00\x64\x86":raise ValueError("Windows x64 PE")
        imports=run(["x86_64-w64-mingw32-objdump","-p",exe],work,out,"pe-imports")
        if re.search(r"DLL Name:\s*(libwinpthread|libgcc|libstdc\+\+)",imports,re.I):raise ValueError("Dynamic compiler DLL required")
        shutil.copyfile(exe,out/"probe.exe")
        report["sha256"]=hashlib.sha256(data).hexdigest()
        report["status"]="CROSS_BUILD_PASS"
    except Exception as e:report["error"]=str(e)
    finally:
        shutil.rmtree(work)
        (out/"report.json").write_text(json.dumps(report,indent=2));print(json.dumps(report),flush=True)
    return 0 if report["status"]=="CROSS_BUILD_PASS" else 1
if __name__=="__main__":raise SystemExit(main())
