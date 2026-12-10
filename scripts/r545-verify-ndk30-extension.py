#!/usr/bin/env python3
"""Verify a genuine external signer response without private-key access or writes.
An absent signature is a blocked readiness result, never an admission.
"""
import hashlib,json,pathlib,runpy,sys
ROOT=pathlib.Path(__file__).resolve().parents[1]
def require(ok,message):
    if not ok:raise ValueError(message)
def expected():
    m=runpy.run_path(str(ROOT/"quality/tools/appforge_v9_release_bundle.py"))
    base=ROOT/"android-app/app/src/debug/assets/v9-r2"
    raw=(base/"release-v1.json").read_bytes()
    m["verify_bundle"](raw,(base/"release-v1.sig").read_bytes())
    original=json.loads(raw)
    pins=runpy.run_path(str(ROOT/"android-app/app/src/main/assets/device-build/r543-ndk30-candidate.py"))
    records={x["sha256"]:x for x in original["objects"]}
    for _,_,_,digest,size in pins["UBUNTU"]:
        require(records[digest]["size"]==size and records[digest]["kind"]=="deb","Base dependency mismatch")
    return m,m["canonical"]({"schema":"appforge.ndk30.extension.v1","channel":"candidate","sequence":2026121001,
      "baseManifestSha256":hashlib.sha256(raw).hexdigest(),"baseSequence":original["sequence"],
      "module":"RUST_ANDROID_NDK","ndkSha256":pins["NDK_SHA"],"ndkBytes":pins["NDK_BYTES"],"activation":"NO",
      "objects":sorted([{"sha256":p[3],"bytes":p[4],"kind":"deb","key":"objects/sha256/"+p[3][:2]+"/"+p[3]} for p in pins["LLVM"]],key=lambda x:x["key"])})
def verify(payload,signature):
    m,wanted=expected()
    require(payload==wanted,"Extension bytes do not match exact request")
    require(len(signature)==64,"Invalid signature size")
    m["verify_signature"](payload,signature)
    return {"signature":"VERIFIED","extensionSha256":hashlib.sha256(payload).hexdigest(),
            "runtimeAdmission":"PENDING_DEVICE_INSTALLER","activation":"NO"}
def main():
    if len(sys.argv)!=3:raise SystemExit("usage: r545-verify-ndk30-extension.py EXTENSION_JSON EXTENSION_SIG")
    paths=[pathlib.Path(p) for p in sys.argv[1:]]
    for p,limit in zip(paths,(32768,64)):
        require(p.is_file() and not p.is_symlink() and p.stat().st_size in range(1,limit+1),"Missing or unsafe signer response")
    print(json.dumps(verify(*(p.read_bytes() for p in paths)),sort_keys=True))
if __name__=="__main__":main()
