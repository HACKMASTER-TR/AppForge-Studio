#!/usr/bin/env python3
"""R545 isolated derived Babel archive and beta-free research lock. No release."""
import base64
import gzip
import hashlib
import io
import json
import pathlib
import posixpath
import re
import sys
import tarfile
import urllib.request

ROOT=pathlib.Path(__file__).resolve().parent
BASE_LOCK="00b1bb1e0322e7d5b3ecb89f9087de64864ebc2544f6a9259ea0894ba13f4f5d"
CORE="node_modules/@babel/core"
BETA="node_modules/gensync"
VERSION="7.29.17"
DERIVED=VERSION+"+appforge.1"
ARCHIVE="vendor/babel-core-7.29.17-appforge.1.tgz"
STABLE=re.compile(r"\d+\.\d+\.\d+(?:\+[0-9A-Za-z.-]+)?")
IMPORT=re.compile(rb"""require\((["'])gensync\1\)""")
MAX=32*1024*1024
def sha(data):return hashlib.sha256(data).hexdigest()
def sri(data):return "sha512-"+base64.b64encode(hashlib.sha512(data).digest()).decode()
def canonical(data):return (json.dumps(data,indent=2,sort_keys=True)+"\n").encode()
def patch_archive(raw,runtime):
    files={}
    total=0
    with tarfile.open(fileobj=io.BytesIO(raw),mode="r:gz") as archive:
        for member in archive:
            name=member.name.rstrip("/")
            path=pathlib.PurePosixPath(name)
            if not path.parts or path.parts[0]!="package" or ".." in path.parts or path.is_absolute() or str(path)!=name:
                raise ValueError("Unsafe archive path")
            if member.isdir():continue
            if not member.isfile() or name in files:raise ValueError("Unsupported or duplicate archive entry")
            total+=member.size
            if total>MAX or len(files)>=10000:raise ValueError("Expanded archive limit")
            files[name]=(archive.extractfile(member).read(),member.mode&0o777)
    pkg=json.loads(files["package/package.json"][0])
    if pkg["name"]!="@babel/core" or pkg["version"]!=VERSION or pkg["dependencies"].get("gensync")!="^1.0.0-beta.2":
        raise ValueError("Unexpected upstream package identity")
    if not any(re.fullmatch(r"package/(LICENSE|LICENSE\.md|LICENSE\.txt)",n,re.I) for n in files):
        raise ValueError("Upstream license text required")
    del pkg["dependencies"]["gensync"]
    pkg["version"]=DERIVED
    files["package/package.json"]=(canonical(pkg),files["package/package.json"][1])
    dest="package/lib/appforge-dual-mode.cjs"
    if dest in files:raise ValueError("Local implementation path collision")
    patches=[]
    for name,(before,mode) in sorted(files.items()):
        if name.startswith("package/lib/") and name.endswith(".js"):
            rel=posixpath.relpath(dest,posixpath.dirname(name))
            if not rel.startswith("."):rel="./"+rel
            after=IMPORT.sub(lambda _:b"require("+json.dumps(rel).encode()+b")",before)
            if before!=after:
                files[name]=(after,mode)
                patches.append({"path":name,"before":sha(before),"after":sha(after)})
    if not patches:raise ValueError("No known import rewritten")
    files[dest]=(runtime,0o644)
    files["package/APPFORGE-RESEARCH-NOTICE.txt"]=(b"Derived AppForge research artifact; not an official Babel release. Original upstream license retained. Independent runtime license and release admission pending. Not for distribution.\n",0o644)
    output=io.BytesIO()
    with gzip.GzipFile(fileobj=output,mode="wb",filename="",mtime=0) as gz:
        with tarfile.open(fileobj=gz,mode="w",format=tarfile.PAX_FORMAT) as tar:
            for name,(data,mode) in sorted(files.items()):
                info=tarfile.TarInfo(name);info.size=len(data);info.mode=mode
                info.uid=info.gid=info.mtime=0
                tar.addfile(info,io.BytesIO(data))
    return output.getvalue(),patches
def prepare(source,target):
    raw_lock=(source/"package-lock.json").read_bytes()
    if sha(raw_lock)!=BASE_LOCK:raise ValueError("Comparator lock hash")
    lock=json.loads(raw_lock);packages=lock["packages"]
    core=packages[CORE]
    if core["version"]!=VERSION or core["resolved"]!="https://registry.npmjs.org/@babel/core/-/core-7.29.17.tgz":
        raise ValueError("Unexpected core source")
    if [p for p,v in packages.items() if p and not STABLE.fullmatch(v.get("version",""))]!=[BETA]:
        raise ValueError("Unexpected prerelease closure")
    if packages[BETA]["version"]!="1.0.0-beta.2":raise ValueError("Unexpected beta")
    consumers=[(p,f) for p,v in packages.items() for f in ("dependencies","devDependencies","optionalDependencies","peerDependencies") if "gensync" in v.get(f,{})]
    if consumers!=[(CORE,"dependencies")] or core["dependencies"]["gensync"]!="^1.0.0-beta.2":raise ValueError("Unexpected consumers")
    with urllib.request.urlopen(core["resolved"],timeout=60) as response:
        if response.geturl()!=core["resolved"]:raise ValueError("Unexpected archive redirect")
        raw=response.read(MAX+1)
    if len(raw)>MAX or sri(raw)!=core["integrity"]:raise ValueError("Upstream integrity mismatch")
    upstream_sri=core["integrity"]
    runtime=(ROOT/"r545-dual-mode.cjs").read_bytes()
    derived,patches=patch_archive(raw,runtime)
    if patch_archive(raw,runtime)[0]!=derived:raise ValueError("Nondeterministic archive")
    target.mkdir()
    (target/"vendor").mkdir()
    (target/ARCHIVE).write_bytes(derived)
    (target/"package.json").write_bytes((source/"package.json").read_bytes())
    del packages[BETA]
    del core["dependencies"]["gensync"]
    core.update(version=DERIVED,resolved="file:"+ARCHIVE,integrity=sri(derived))
    for p,v in packages.items():
        if not p:continue
        if not STABLE.fullmatch(v["version"]) or not v.get("license"):raise ValueError("Remaining version/license blocker")
        if p!=CORE and not v.get("resolved","").startswith("https://registry.npmjs.org/"):raise ValueError("Unexpected external source")
    new_lock=canonical(lock)
    (target/"package-lock.json").write_bytes(new_lock)
    proof={"scope":"LOCAL_DERIVED_RESEARCH_ONLY","upstreamIntegrity":upstream_sri,
           "upstreamSha256":sha(raw),"runtimeSha256":sha(runtime),"derivedArchiveSha256":sha(derived),
           "derivedArchiveIntegrity":sri(derived),"derivedVersion":DERIVED,"sourceLockSha256":BASE_LOCK,
           "lockSha256":sha(new_lock),"entries":len(packages)-1,"prereleases":0,"patches":patches,
           "licenseReview":"PENDING","productionAdmission":"BLOCKED","activation":"NO"}
    (target/"provenance.json").write_bytes(canonical(proof))
    print(json.dumps(proof,sort_keys=True))
if __name__=="__main__":
    if len(sys.argv)!=3:raise SystemExit("usage: r545-expo-derived-lock.py SOURCE TARGET")
    prepare(pathlib.Path(sys.argv[1]),pathlib.Path(sys.argv[2]))
