#!/usr/bin/env python3
"""Verify R539 research archives without promoting or extracting them."""
import argparse, hashlib, json, pathlib, re, tarfile, urllib.parse, urllib.request, zipfile
ROOT=pathlib.Path(__file__).resolve().parents[1]
ALLOWED={"dl.google.com","github.com","release-assets.githubusercontent.com","objects.githubusercontent.com",
         "github-releases.githubusercontent.com","services.gradle.org","downloads.gradle.org"}
def allowed(url):
    p=urllib.parse.urlsplit(url)
    return p.scheme=="https" and p.hostname in ALLOWED and not p.username and not p.password and p.port in (None,443)
class RestrictedRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,req,fp,code,msg,headers,newurl):
        if not allowed(newurl): raise ValueError("Archive redirect not allowed")
        return super().redirect_request(req,fp,code,msg,headers,newurl)
def machine(data):
    if data[:4]!=b"\x7fELF" or len(data)<20: return None
    if data[5] not in (1,2): raise ValueError("ELF endian marker")
    return {62:"x86_64",183:"aarch64",40:"arm",3:"x86"}.get(int.from_bytes(data[18:20],"little" if data[5]==1 else "big"),"other")
def relevant(name):
    return bool(re.search(r"(?:^|/)(?:bin/(?:java|clang(?:-[0-9]+)?|cmake|ninja)|(?:aapt2|zipalign|ninja))$",name))
def inspect(path):
    entries=0; expanded=0; binaries=[]
    def record(name,size,read):
        nonlocal entries,expanded
        entries+=1; expanded+=size
        if entries>300000 or expanded>20*1024**3: raise ValueError("Archive inventory limit")
        if relevant(name) and len(binaries)<128:
            m=machine(read())
            if m: binaries.append({"path":name,"machine":m})
    if zipfile.is_zipfile(path):
        with zipfile.ZipFile(path) as z:
            for i in z.infolist():
                def read():
                    with z.open(i) as f: return f.read(20)
                record(i.filename,i.file_size,read)
    else:
        with tarfile.open(path,"r:*") as t:
            for i in t:
                def read():
                    if not i.isfile(): return b""
                    with t.extractfile(i) as f: return f.read(20)
                record(i.name,i.size,read)
    return {"entries":entries,"expandedBytes":expanded,"elf":binaries}
def verify(row,out,keep=False):
    name=row["file"]; size=row["bytes"]; url=row["url"]
    if pathlib.PurePath(name).name!=name or not allowed(url) or not 0<size<=2*1024**3 or not re.fullmatch("[0-9a-f]{64}",row["sha256"]): raise ValueError("Invalid pin")
    target=out/name; h=hashlib.sha256(); legacy=hashlib.sha1(); total=0
    verified=False
    try:
        opener=urllib.request.build_opener(RestrictedRedirect())
        with opener.open(urllib.request.Request(url,headers={"User-Agent":"AppForge-R543-Archive-Audit/1"}),timeout=60) as response,target.open("xb") as f:
            if not allowed(response.geturl()): raise ValueError("Unexpected origin")
            while True:
                chunk=response.read(1024*1024)
                if not chunk: break
                total+=len(chunk)
                if total>size: raise ValueError("Archive exceeds pinned size")
                h.update(chunk); legacy.update(chunk); f.write(chunk)
        if total!=size or h.hexdigest()!=row["sha256"]: raise ValueError("Archive SHA256/size mismatch")
        if row.get("legacySha1") and legacy.hexdigest()!=row["legacySha1"]: raise ValueError("Publisher SHA1 mismatch")
        result={"file":name,"sha256":h.hexdigest(),"bytes":total,"status":"ARCHIVE_VERIFIED",**inspect(target)}
        verified=True
        return result
    finally:
        if not (verified and keep): target.unlink(missing_ok=True)
def main():
    ap=argparse.ArgumentParser(); ap.add_argument("--shard",type=int,required=True); ap.add_argument("--count",type=int,default=4); ap.add_argument("--out",type=pathlib.Path,required=True)
    a=ap.parse_args()
    if not 0<=a.shard<a.count: raise ValueError("Shard")
    doc=json.loads((ROOT/"quality/acceptance/r539-upstream-archives.json").read_text())
    if doc["active"] is not False: raise ValueError("Research manifest unexpectedly active")
    a.out.mkdir(parents=True,exist_ok=False); results=[]
    for row in doc["archives"][a.shard::a.count]:
        try: r=verify(row,a.out)
        except Exception as e: r={"file":row["file"],"status":"FAIL","error":str(e)}
        results.append(r); print(json.dumps(r),flush=True)
        (a.out/"report.json").write_text(json.dumps({"scope":"ARCHIVE_BYTES_AND_ELF_INVENTORY_ONLY","activation":"NO","results":results},indent=2))
    return 0 if results and all(r["status"]=="ARCHIVE_VERIFIED" for r in results) else 1
if __name__=="__main__": raise SystemExit(main())
