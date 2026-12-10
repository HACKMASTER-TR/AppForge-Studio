#!/usr/bin/env python3
"""Prepare unsigned extension request only from existing signed base and live R2 bytes.
The original pinned signer is external; never create or substitute a key.
"""
import hashlib,json,pathlib,runpy,sys
ROOT=pathlib.Path(__file__).resolve().parents[1]
def need(ok,message):
    if not ok:raise ValueError(message)
def main():
    if len(sys.argv)!=3:raise SystemExit("usage: r543-ndk30-release-request.py VERIFIED_DEBS NEW_OUTPUT")
    debs,out=map(pathlib.Path,sys.argv[1:])
    need(debs.resolve()==debs and debs.is_dir() and not out.exists() and not out.is_symlink(),"Private readback and fresh output required")
    m=runpy.run_path(str(ROOT/"quality/tools/appforge_v9_release_bundle.py"))
    base=ROOT/"android-app/app/src/debug/assets/v9-r2"
    raw=(base/"release-v1.json").read_bytes()
    m["verify_bundle"](raw,(base/"release-v1.sig").read_bytes())
    original=json.loads(raw)
    pins=runpy.run_path(str(ROOT/"android-app/app/src/main/assets/device-build/r543-ndk30-candidate.py"))
    records={x["sha256"]:x for x in original["objects"]}
    for pkg,version,arch,digest,size in pins["LLVM"]+pins["UBUNTU"]:
        pins["verify"](debs/(digest+".deb"),digest,size)
    for pkg,version,arch,digest,size in pins["UBUNTU"]:
        need(records[digest]["size"]==size and records[digest]["kind"]=="deb","Existing signed base does not admit Ubuntu dependency")
    extension={"schema":"appforge.ndk30.extension.v1","channel":"candidate","sequence":2026121001,
      "baseManifestSha256":hashlib.sha256(raw).hexdigest(),"baseSequence":original["sequence"],
      "module":"RUST_ANDROID_NDK","ndkSha256":pins["NDK_SHA"],"ndkBytes":pins["NDK_BYTES"],"activation":"NO",
      "objects":sorted([{"sha256":p[3],"bytes":p[4],"kind":"deb","key":"objects/sha256/"+p[3][:2]+"/"+p[3]} for p in pins["LLVM"]],key=lambda x:x["key"])}
    payload=m["canonical"](extension)
    out.mkdir()
    m["create_once"](out/"extension-unsigned.json",payload)
    m["create_once"](out/"signing-input.bin",m["DOMAIN"]+payload)
    m["create_once"](out/"request.json",m["canonical"]({"extensionSha256":hashlib.sha256(payload).hexdigest(),
      "signingInputSha256":hashlib.sha256(m["DOMAIN"]+payload).hexdigest(),"baseSignature":"VERIFIED",
      "remoteObjectsVerified":15,"signerSpkiSha256":m["SPKI_SHA"],"signature":"MISSING",
      "runtimeAdmission":"BLOCKED","activation":"NO"}))
    print("R543_EXTENSION_REQUEST=PREPARED BASE_SIGNATURE=PASS R2_OBJECTS=15 SIGNATURE=MISSING ACTIVATION=NO")
if __name__=="__main__":main()
