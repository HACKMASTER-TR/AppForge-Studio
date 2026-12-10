#!/usr/bin/env python3
"""R543 local-only candidate assembly. No network, package manager install,
shared libc mutation, active selection, signed manifest or release authority.
Callers MUST separately authorize inputs and own a disposable candidate root.
"""
import hashlib,json,os,pathlib,shutil,stat,subprocess,sys,tempfile,zipfile
LLVM=[["clang-21","1:21.1.8~++20251221032922+2078da43e25a-1~exp1~20251221153059.70","arm64","062cc8ce33ac7843e2f2003e81cbd910b15d253b1945120f213ab2b5a9c4ce8d",173210],["libclang-common-21-dev","1:21.1.8~++20251221032922+2078da43e25a-1~exp1~20251221153059.70","arm64","541f4219ebe67121bc27d73a080d3edf3e941cd2a9d285bbac259757f3b55e11",800352],["libclang-cpp21","1:21.1.8~++20251221032922+2078da43e25a-1~exp1~20251221153059.70","arm64","b109f02d127e51a8a02a208984eadff5533bf7990e480e208cf71804a7e78384",13619016],["libclang1-21","1:21.1.8~++20251221032922+2078da43e25a-1~exp1~20251221153059.70","arm64","0e168b04880555f98dfdecb7f1c2b8902273af27c9c18de5cab11433ed513caa",8020426],["libllvm21","1:21.1.8~++20251221032922+2078da43e25a-1~exp1~20251221153059.70","arm64","2bc992694becabaae59598eaaae5f3a88235b800606eeecb915da0cf4de3632e",29617544],["lld-21","1:21.1.8~++20251221032922+2078da43e25a-1~exp1~20251221153059.70","arm64","15ec5a962446f904076c18b2d0b9f7fd3439f21248e4c30a12e00d34f37062cf",1516864],["llvm-21-linker-tools","1:21.1.8~++20251221032922+2078da43e25a-1~exp1~20251221153059.70","arm64","ef774ba71917b8380320b5f79497646d50a3e1512bb73d13cbff38b15b82ea5d",1306198]]
UBUNTU=[["libbsd0","0.12.1-1build1.1","arm64","cdf9ff601244e64482584d9d9b98aa54a573c081ab5956227c737307196c1ce3",40970],["libedit2","3.1-20230828-1build1","arm64","cf642fec16d86517e0e715520c3a7cdaee650e7ae8a4993f82d0e1e7a5883efb",97526],["libgcc-s1","14.2.0-4ubuntu2~24.04.1","arm64","5b191f79ad985a9a653dbba45214619f729f9178a9bdf92f7c68db06c50d070b",61884],["libicu74","74.2-1ubuntu3.1","arm64","48f93acf50dcf237a8d58ce366730a28438ce52d3f06d7a2a88b51261dd791f7",10806898],["liblzma5","5.6.1+really5.4.5-1ubuntu0.3","arm64","2f58fd7de725efd0dbebe9d4442049fdacd7c2e8242f4288a13a688d50507245",125976],["libstdc++6","14.2.0-4ubuntu2~24.04.1","arm64","f84a05ac45a6884109b6527e911081a38263b89e042fc94a338cf975f61a330c",750976],["libxml2","2.9.14+dfsg-1.3ubuntu3.10","arm64","a80d5bb7f41abae8cf3bd822672f732bd91eef8f2fabdadec3beab02acd1ca01",735876],["zlib1g","1:1.3.dfsg-3.1ubuntu2.2","arm64","e55ab3b4fb7b6edc4a628e28ec13f8780b08abe427d33ae148f030d8586d0e9a",61898]]
NDK_SHA="753611f410d002cfcd3f3dc2ef49aad532089d3180b436c060a90bf0fcb64df2"
NDK_BYTES=738633529
BINARIES={"clang":"1237c84eedc56625e2d6e54cbd510c395dd1f4879b1d9431d5ec114086b9a183","clang++":"1237c84eedc56625e2d6e54cbd510c395dd1f4879b1d9431d5ec114086b9a183","ld.lld":"5073fc4c1c252ce1d97081b966aa8165f53f082cc708cce05c73d27928f4a67b"}
def need(ok,message):
    if not ok:raise ValueError(message)
def sha(path):
    with path.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()
def verify(path,digest,size):
    need(path.is_file() and not path.is_symlink() and path.stat().st_size==size and sha(path)==digest,"R543_INPUT_INTEGRITY:"+path.name)
def other_target(rel):
    # This candidate exclusively serves aarch64-linux-android. Preserve shared
    # headers/resources and all unknown paths; omit only known foreign ABI libs.
    parts=pathlib.PurePosixPath(rel).parts
    if len(parts)>=4 and parts[:3]==("sysroot","usr","lib"):
        return parts[3] in {"arm-linux-androideabi","i686-linux-android","x86_64-linux-android","riscv64-linux-android"}
    if len(parts)>=5 and parts[:4]==("lib","clang","21","lib") and parts[4]=="linux":
        if len(parts)>=6 and parts[5] in {"arm","i386","x86_64","riscv64"}:return True
        if len(parts)==6 and parts[5].startswith("libclang_rt."):
            return any(("-"+arch+"-android.") in parts[5] for arch in ("arm","i686","i386","x86_64","riscv64"))
    return False

def extract_target(archive,dest):
    prefix="android-ndk-r30/toolchains/llvm/prebuilt/linux-x86_64/"
    total=0;count=0;omitted=0;omitted_bytes=0
    with zipfile.ZipFile(archive) as z:
        for member in z.infolist():
            if not member.filename.startswith(prefix):continue
            rel=member.filename[len(prefix):]
            if not rel.startswith(("sysroot/","lib/clang/")):continue
            p=pathlib.PurePosixPath(rel)
            need(not p.is_absolute() and ".." not in p.parts and "\\" not in rel and not stat.S_ISLNK(member.external_attr>>16),"Unsafe NDK member")
            if other_target(rel):
                omitted+=1;omitted_bytes+=member.file_size;continue
            total+=member.file_size;count+=1
            need(total<=2347519582 and count<=10134,"NDK extraction budget")
            target=dest.joinpath(*p.parts)
            if member.is_dir():target.mkdir(parents=True,exist_ok=True);continue
            target.parent.mkdir(parents=True,exist_ok=True)
            with z.open(member) as src,target.open("xb") as output:shutil.copyfileobj(src,output,1024*1024)
    need((dest/"sysroot/usr/include/jni.h").is_file(),"Missing target JNI headers")
    for rel,digest in (
      ("lib/clang/21/lib/linux/libclang_rt.builtins-aarch64-android.a","7e900bcdd0bb6f05824fd7e96c9309ee9c47c22751a1b3c98242d1f4902e4632"),
      ("lib/clang/21/lib/linux/aarch64/libunwind.a","bfbe474acf75b59fd2f19f0b7210588aa662410d5d8d0996812fe50e9e0143ab")):
        need(sha(dest/rel)==digest,"Target runtime pin mismatch")
    return {"entries":count,"bytes":total,"foreignAbiEntriesOmitted":omitted,"foreignAbiBytesOmitted":omitted_bytes}
def wrapper_text():
    # Relative to the verified assembled prefix, never PATH-selected clang.
    return r'''#!/bin/sh
# APPFORGE_R543_NDK30_API26_LINKER_V1
set -eu
prefix=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd -P)
bin="$prefix/llvm/usr/lib/llvm-21/bin"
target="$prefix/target"
export LD_LIBRARY_PATH="$prefix/llvm/usr/lib/aarch64-linux-gnu:$prefix/llvm/usr/lib/llvm-21/lib:$prefix/system/usr/lib/aarch64-linux-gnu:$prefix/system/lib/aarch64-linux-gnu"
unset PROROOT_GUEST_EXE
exec "$bin/clang" --target=aarch64-linux-android26 --sysroot="$target/sysroot" \
 -resource-dir="$target/lib/clang/21" --ld-path="$bin/ld.lld" \
 --rtlib=compiler-rt --unwindlib=libunwind -L"$target/lib/clang/21/lib/linux/aarch64" \
 -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384 -Wl,--no-undefined "$@"
'''

def verified_linker(prefix):
    need(prefix.is_absolute() and prefix.resolve()==prefix and prefix.is_dir(),"Private candidate prefix required")
    marker=prefix/"assembly.json"
    need(marker.is_file() and not marker.is_symlink() and marker.stat().st_size<=8192,"Candidate assembly receipt missing")
    receipt=json.loads(marker.read_text())
    need(receipt.get("schema")==1 and receipt.get("scope")=="LOCAL_CANDIDATE_ASSEMBLY_ONLY" and
         receipt.get("ndkSha256")==NDK_SHA and receipt.get("packageCount")==15 and
         receipt.get("packageHashes")==[p[3] for p in LLVM+UBUNTU] and
         receipt.get("activation")=="NO" and receipt.get("runtimeAdmission")=="BLOCKED","Candidate assembly receipt mismatch")
    linker=prefix/"bin/aarch64-linux-android26-clang"
    need(linker.resolve()==linker and linker.is_file() and os.access(linker,os.X_OK) and
         linker.stat().st_size<=4096 and linker.read_text()==wrapper_text(),"Candidate linker wrapper mismatch")
    for name,digest in BINARIES.items():
        binary=(prefix/"llvm/usr/lib/llvm-21/bin"/name).resolve()
        need(binary.is_relative_to(prefix/"llvm") and binary.is_file() and sha(binary)==digest,"Candidate LLVM binary mismatch")
    for rel,digest in (
      ("lib/clang/21/lib/linux/libclang_rt.builtins-aarch64-android.a","7e900bcdd0bb6f05824fd7e96c9309ee9c47c22751a1b3c98242d1f4902e4632"),
      ("lib/clang/21/lib/linux/aarch64/libunwind.a","bfbe474acf75b59fd2f19f0b7210588aa662410d5d8d0996812fe50e9e0143ab")):
        p=prefix/"target"/rel
        need(p.resolve()==p and p.is_file() and sha(p)==digest,"Candidate Android runtime mismatch")
    return linker

def assemble(debs,archive,prefix):
    need(prefix.is_absolute() and prefix.parent.resolve()==prefix.parent and not prefix.exists() and not prefix.is_symlink(),"Fresh private prefix required")
    need(debs.is_dir() and debs.resolve()==debs,"Private package directory required")
    need(archive.resolve()==archive,"Private NDK archive required")
    # Preverify ALL source bytes before any extraction.
    verify(archive,NDK_SHA,NDK_BYTES)
    for pkg,version,arch,digest,size in LLVM+UBUNTU:
        path=debs/(digest+".deb")
        verify(path,digest,size)
        for key,value in (("Package",pkg),("Version",version),("Architecture",arch)):
            need(subprocess.check_output(["dpkg-deb","-f",str(path),key],text=True,timeout=30).strip()==value,"Deb identity mismatch "+pkg)
    stage=pathlib.Path(tempfile.mkdtemp(prefix=".r543-ndk30-",dir=prefix.parent))
    try:
        for group,records in (("llvm",LLVM),("system",UBUNTU)):
            target=stage/group;target.mkdir()
            for pkg,version,arch,digest,size in records:
                subprocess.run(["dpkg-deb","-x",str(debs/(digest+".deb")),str(target)],check=True,timeout=180)
        for name,digest in BINARIES.items():
            executable=(stage/"llvm/usr/lib/llvm-21/bin"/name).resolve()
            need(executable.is_relative_to(stage/"llvm") and executable.is_file() and sha(executable)==digest,"LLVM binary pin "+name)
            with executable.open("rb") as f:header=f.read(20)
            need(header[:6]==b"\x7fELF\x02\x01" and int.from_bytes(header[18:20],"little")==183,"LLVM ARM64 ELF")
        target=stage/"target";target.mkdir()
        sizes=extract_target(archive,target)
        receipt={"schema":1,"scope":"LOCAL_CANDIDATE_ASSEMBLY_ONLY","llvm":"21.1.8","ndk":"r30","packageCount":15,
                 "packageHashes":[p[3] for p in LLVM+UBUNTU],"target":sizes,"ndkSha256":NDK_SHA,
                 "physicalAcceptance":"NOT_RUN","runtimeAdmission":"BLOCKED","activation":"NO"}
        (stage/"assembly.json").write_text(json.dumps(receipt,sort_keys=True)+"\n")
        (stage/"bin").mkdir()
        linker=stage/"bin/aarch64-linux-android26-clang"
        linker.write_text(wrapper_text());linker.chmod(0o700)
        verified_linker(stage)
        need(not prefix.exists() and not prefix.is_symlink(),"Candidate prefix already exists")
        stage.rename(prefix)
        return receipt
    finally:
        if stage.exists():shutil.rmtree(stage)
def main():
    if len(sys.argv)!=4:raise SystemExit("usage: r543-ndk30-candidate.py DEB_DIR NDK_ARCHIVE NEW_PRIVATE_PREFIX")
    print(json.dumps(assemble(*map(pathlib.Path,sys.argv[1:])),sort_keys=True))
if __name__=="__main__":main()
