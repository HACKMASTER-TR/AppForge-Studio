#!/usr/bin/env python3
"""Trusted candidate CI, GET only, exact existing pinned Debian objects.
No secret passed to compiler, no upload, no public access changes.
"""
import hashlib,importlib.util,json,os,pathlib,re,subprocess,sys
from urllib.parse import quote
ROOT=pathlib.Path(__file__).resolve().parents[1]
CAT=ROOT/"android-app/app/src/main/assets/device-build/apt-module-packages-v1.tsv"
CAT_SHA="77efb669105e5c17fda85dbd653b78b22b0614eaf70c4db8c7d00a8bb4df9e2f"
NAMES={"libedit2","libgcc-s1","libstdc++6","libxml2","libicu74","libbsd0","liblzma5","zlib1g"}
def check(ok,why):
    if not ok:raise ValueError(why)
def main():
    check(os.environ.get("GITHUB_ACTIONS")=="true" and os.environ.get("GITHUB_REPOSITORY")=="HACKMASTER-TR/AppForge-Studio" and os.environ.get("GITHUB_REF")=="refs/heads/candidate/r539-unified-stable-engines","Trusted CI branch required")
    account=os.environ.get("CLOUDFLARE_ACCOUNT_ID","")
    token=os.environ.get("CLOUDFLARE_API_TOKEN","")
    check(re.fullmatch(r"[a-f0-9]{32}",account) and re.fullmatch(r"[A-Za-z0-9_.-]+",token),"R2 read credential unavailable")
    out=pathlib.Path(sys.argv[1]).resolve()
    temp=pathlib.Path(os.environ["RUNNER_TEMP"]).resolve()
    check(out.is_relative_to(temp) and out!=temp and not out.exists(),"Fresh runner-private directory required")
    raw=CAT.read_bytes();check(hashlib.sha256(raw).hexdigest()==CAT_SHA,"Catalog mismatch")
    rows=[line.split("\t") for line in raw.decode().splitlines()]
    out.mkdir(mode=0o700)
    spec=importlib.util.spec_from_file_location("r540_stage",ROOT/"scripts/r540-stage-arm64.py")
    stage=importlib.util.module_from_spec(spec);spec.loader.exec_module(stage)
    receipts=[]
    selected=[]
    for name in sorted(NAMES):
        matches=[r for r in rows if r[1:3]==["arm64",name]]
        identities={tuple(r[2:8]) for r in matches}
        check(len(identities)==1,"Ambiguous catalog identity "+name)
        selected.append(next(iter(identities))[:5])
    pins=json.loads((ROOT/"quality/acceptance/r543-llvm21-arm64-package-study.json").read_text())
    check(pins["productionEligible"] is False and pins["activation"]=="NO" and len(pins["packages"])==7,"LLVM candidate pin scope")
    selected.extend((p["package"],p["version"],p["arch"],p["sha256"],p["bytes"]) for p in pins["packages"])
    check(len(selected)==15 and len({p[3] for p in selected})==15,"Candidate package inventory")
    for pkg,version,arch,digest,size in selected:
        name=pkg
        size=int(size)
        check(re.fullmatch(r"[a-f0-9]{64}",digest) and 0<size<=128*1024*1024 and arch in ("arm64","all"),"Invalid pin")
        key=quote(f"objects/sha256/{digest[:2]}/{digest}",safe="")
        url=f"https://api.cloudflare.com/client/v4/accounts/{account}/r2/buckets/{stage.BUCKET}/objects/{key}"
        part=out/(digest+".part")
        # No redirect, GET only, bearer on stdin through existing curl transport.
        status=stage.curl(["--request","GET","--max-filesize",str(size),url],part,token)
        if status!=200:
            part.unlink(missing_ok=True)
            raise RuntimeError("R543_R2_READ_"+name+"_HTTP_"+str(status))
        stage.verify(part,{"bytes":size,"sha256":digest})
        for field,value in (("Package",pkg),("Version",version),("Architecture",arch)):
            check(subprocess.check_output(["dpkg-deb","-f",str(part),field],text=True,timeout=30).strip()==value,"Deb identity mismatch")
        part.rename(out/(digest+".deb"))
        receipts.append({"package":pkg,"version":version,"arch":arch,"sha256":digest,"bytes":size})
        print("R543_R2_PRIVATE_READ="+name+" SHA256="+digest+" PASS",flush=True)
    (out/"receipt.json").write_text(json.dumps({"scope":"CI_GET_ONLY","packages":receipts,"activation":"NO"},indent=2))
    print("R543_R2_PRIVATE_READ=15/15_PASS UPLOAD=NO ACTIVATION=NO",flush=True)
if __name__=="__main__":main()
