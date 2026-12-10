#!/usr/bin/env python3
"""Hash-addressed R543 LLVM staging, never an installer/production manifest.
Read-only plan by default. Explicit staging uses existing verified R2 transport.
"""
import argparse, hashlib, importlib.util, json, os, pathlib, re, tempfile
from urllib.parse import urlsplit
ROOT=pathlib.Path(__file__).resolve().parents[1]
SPEC=importlib.util.spec_from_file_location("r540_stage",ROOT/"scripts/r540-stage-arm64.py")
stage=importlib.util.module_from_spec(SPEC);SPEC.loader.exec_module(stage)
PINS=ROOT/"quality/acceptance/r543-llvm21-arm64-package-study.json"
CATALOG=ROOT/"android-app/app/src/main/assets/device-build/apt-module-packages-v1.tsv"
CAT_SHA="77efb669105e5c17fda85dbd653b78b22b0614eaf70c4db8c7d00a8bb4df9e2f"
NAMES={"clang-21","lld-21","libllvm21","libclang-cpp21","libclang1-21","libclang-common-21-dev","llvm-21-linker-tools"}
# Actual external loader dependencies from run 48523038664, artifact 16392362699.
SYSTEM={"libc6","libgcc-s1","libstdc++6","libffi8","libedit2","zlib1g","libzstd1","libxml2","libtinfo6","libbsd0","libicu74","liblzma5","libmd0"}
def plan():
    pins=json.loads(PINS.read_text())
    assert pins["schema"]==1 and pins["productionEligible"] is False and pins["activation"]=="NO"
    assert pins["signer"]=="6084F3CF814B57C1CF12EFD515CF4D18AF4F7421"
    packages=pins["packages"]
    assert len(packages)==len(NAMES) and {p["package"] for p in packages}==NAMES
    assert len({p["sha256"] for p in packages})==len(NAMES)
    objects=[]
    for p in packages:
        assert p["arch"]=="arm64" and p["version"]==pins["version"]
        sha=p["sha256"];assert re.fullmatch(r"[0-9a-f]{64}",sha)
        assert type(p["bytes"]) is int and 0<p["bytes"]<=256*1024*1024
        u=urlsplit(p["url"])
        assert u.scheme=="https" and u.hostname=="apt.llvm.org" and u.port in (None,443)
        assert not (u.username or u.password or u.query or u.fragment)
        assert u.path.startswith("/noble/pool/main/l/llvm-toolchain-21/"+p["package"]+"_") and u.path.endswith("_arm64.deb")
        objects.append({"file":p["package"]+".deb","sha256":sha,"bytes":p["bytes"],"upstream":p["url"],"key":f"objects/sha256/{sha[:2]}/{sha}"})
    assert sum(x["bytes"] for x in objects)==pins["bytes"]==55053610
    raw=CATALOG.read_bytes();assert hashlib.sha256(raw).hexdigest()==CAT_SHA
    rows=[line.split("\t") for line in raw.decode().splitlines()]
    covered={};missing=[]
    for name in sorted(SYSTEM):
        matches=[r for r in rows if len(r)>=8 and r[1]=="arm64" and r[2]==name]
        identities={(r[3],r[4],r[5],r[6],r[7]) for r in matches}
        if not identities:
            missing.append(name);continue
        # Catalogue membership is not ownership or admission in a specific root.
        covered[name]={"owners":sorted({r[0] for r in matches}),"identities":[list(x) for x in sorted(identities)]}
    return {"schema":1,"bucket":stage.BUCKET,"productionEligible":False,"installerManifest":False,
            "objects":objects,"bytes":pins["bytes"],"observedRuntimePackages":sorted(SYSTEM),
            "catalogCovered":covered,"catalogMissing":missing,"runtimeAdmission":"BLOCKED",
            "physicalAcceptance":"NOT_RUN","activation":"NO"}
def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--upload-staging",action="store_true")
    args=parser.parse_args()
    result=plan()
    print(json.dumps(result,sort_keys=True),flush=True)
    if not args.upload_staging:
        print("R543_LLVM21_STAGE_PLAN=PASS REMOTE_UPLOAD=NO RUNTIME_ADMISSION=BLOCKED ACTIVATION=NO")
        return
    account=os.environ.get("CLOUDFLARE_ACCOUNT_ID","")
    token=os.environ.get("CLOUDFLARE_API_TOKEN","")
    if not re.fullmatch(r"[a-f0-9]{32}",account) or not token:
        raise SystemExit("R543_STAGING_CREDENTIALS_UNAVAILABLE")
    verified=0
    for row in result["objects"]:
        try:
            with tempfile.TemporaryDirectory(prefix="r543-llvm-object-") as tmp:
                status=stage.stage(row,account,token,pathlib.Path(tmp))
            verified+=1
            print("R543_LLVM_OBJECT="+row["file"]+" STATE="+status+" SHA256="+row["sha256"],flush=True)
        except Exception as e:
            print("R543_LLVM_STAGE_FAILED="+row["file"]+" TYPE="+type(e).__name__,flush=True)
            raise SystemExit(1)
    print(f"R543_LLVM_REMOTE_VERIFIED={verified}/7 INSTALLER_MANIFEST=NO RUNTIME_ADMISSION=BLOCKED ACTIVATION=NO")
if __name__=="__main__":main()
