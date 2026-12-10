#!/usr/bin/env python3
"""Build Windows x64 PE fixtures from byte-pinned existing MinGW and new host tools.
Ephemeral Ubuntu CI only; does not upgrade MinGW headers to v14."""
import hashlib,importlib.util,json,pathlib,platform,re,shutil,subprocess,sys,urllib.request,urllib.parse,urllib.error,time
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
    size=int(size);target=work/(pkg+".deb")
    relative=url.split("/pool/",1)[1]
    origins=[url,"https://ports.ubuntu.com/ubuntu-ports/pool/"+relative] if hostarch=="arm64" else [url,"https://archive.ubuntu.com/ubuntu/pool/"+relative]
    if arch=="all":origins.append("https://archive.ubuntu.com/ubuntu/pool/"+relative)
    def allowed(candidate):
        p=urllib.parse.urlsplit(candidate)
        return p.scheme=="https" and p.hostname in {"snapshot.ubuntu.com","ports.ubuntu.com","archive.ubuntu.com"} and p.port in (None,443) and not p.username and not p.password
    class Redirect(urllib.request.HTTPRedirectHandler):
        def redirect_request(self,req,fp,code,msg,headers,newurl):
            if not allowed(newurl):raise ValueError("Unexpected package redirect")
            return super().redirect_request(req,fp,code,msg,headers,newurl)
    errors=[];chosen=None
    for origin in dict.fromkeys(origins):
        for attempt in range(3):
            h=hashlib.sha256();n=0
            try:
                with urllib.request.build_opener(Redirect()).open(origin,timeout=45) as response,target.open("xb") as f:
                    if not allowed(response.geturl()):raise ValueError("Unexpected package source")
                    while True:
                        data=response.read(1024*1024)
                        if not data:break
                        n+=len(data)
                        if n>size:raise ValueError("Package exceeds pin")
                        h.update(data);f.write(data)
                if n!=size or h.hexdigest()!=digest:raise ValueError("Package digest mismatch "+pkg)
                chosen=origin;break
            except (OSError,ValueError) as e:
                target.unlink(missing_ok=True);errors.append({"origin":origin,"attempt":attempt+1,"error":str(e)})
                print("PACKAGE_RETRY "+pkg+" "+str(e),flush=True)
                if isinstance(e,ValueError) or getattr(e,"code",None) in (403,404):break
                if attempt<2:time.sleep(2**attempt)
        if chosen:break
    if not chosen:raise RuntimeError("Exact pinned package unavailable "+pkg+" "+json.dumps(errors))
    for field,expected in (("Package",pkg),("Version",version),("Architecture",arch)):
        if subprocess.check_output(["dpkg-deb","-f",target,field],text=True).strip()!=expected:raise ValueError("Package identity "+pkg)
    return target,{"package":pkg,"version":version,"arch":arch,"sha256":digest,"bytes":n,"source":chosen,"priorErrors":errors}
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
        start=time.monotonic_ns()
        run([cmake,"--build",work/"build"],work,out,"build")
        report["coldBuildMs"]=(time.monotonic_ns()-start)//1000000
        exe=work/"build/probe.exe"
        initial=hashlib.sha256(exe.read_bytes()).hexdigest()
        mtime=exe.stat().st_mtime_ns
        start=time.monotonic_ns()
        repeat=run(["sudo","unshare","--net","--","runuser","-u",__import__("getpass").getuser(),"--",cmake,"--build",work/"build"],work,out,"offline-repeat")
        report["repeatBuildMs"]=(time.monotonic_ns()-start)//1000000
        if "no work to do" not in repeat.lower() or exe.stat().st_mtime_ns!=mtime or hashlib.sha256(exe.read_bytes()).hexdigest()!=initial:
            raise ValueError("Unchanged native build unexpectedly rebuilt")
        original=(src/"main.cpp").read_text()
        changed=original.replace("value=42","value=43").replace("value==42","value==43")
        if changed==original:raise ValueError("Fixture source unchanged")
        (src/"main.cpp").write_text(changed)
        start=time.monotonic_ns()
        run(["sudo","unshare","--net","--","runuser","-u",__import__("getpass").getuser(),"--",cmake,"--build",work/"build"],work,out,"offline-changed")
        report["changedBuildMs"]=(time.monotonic_ns()-start)//1000000
        changed_digest=hashlib.sha256(exe.read_bytes()).hexdigest()
        if changed_digest==initial:raise ValueError("Changed source did not rebuild")
        shutil.copyfile(exe,out/"probe-changed.exe")
        report["changedSha256"]=changed_digest
        (src/"main.cpp").write_text(original)
        run(["sudo","unshare","--net","--","runuser","-u",__import__("getpass").getuser(),"--",cmake,"--build",work/"build"],work,out,"offline-restore")
        report["offlineRepeat"]="PASS";report["offlineChanged"]="PASS"
        data=exe.read_bytes();pe=int.from_bytes(data[60:64],"little")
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
