#!/usr/bin/env python3
"""Install only byte-pinned Rust research components into the caller's fresh work tree."""
import hashlib,importlib.util,json,pathlib,subprocess,sys,tarfile,tempfile,urllib.parse,urllib.request
ROOT=pathlib.Path(__file__).resolve().parents[1]
BASE=ROOT/"android-app/app/src/main/assets/device-build"
spec=importlib.util.spec_from_file_location("rust_installer",BASE/"install-rust-module.py")
installer=importlib.util.module_from_spec(spec);spec.loader.exec_module(installer)
def allowed(url):
    p=urllib.parse.urlsplit(url)
    return p.scheme=="https" and p.hostname=="static.rust-lang.org" and p.port in (None,443) and not p.username and not p.password
class Redirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,req,fp,code,msg,headers,newurl):
        if not allowed(newurl):raise ValueError("Rust redirect origin")
        return super().redirect_request(req,fp,code,msg,headers,newurl)
def download(row,cache):
    name=row["file"]
    if pathlib.PurePath(name).name!=name or not allowed(row["url"]):raise ValueError("Rust archive pin")
    path=cache/name;h=hashlib.sha256();size=0
    with urllib.request.build_opener(Redirect()).open(row["url"],timeout=90) as response,path.open("xb") as f:
        if not allowed(response.geturl()):raise ValueError("Rust source origin")
        while True:
            data=response.read(1024*1024)
            if not data:break
            size+=len(data)
            if size>1024**3:raise ValueError("Rust archive bound")
            h.update(data);f.write(data)
    if h.hexdigest()!=row["sha256"]:raise ValueError("Rust archive digest "+name)
    return {"file":name,"sha256":h.hexdigest(),"bytes":size}
def prepare(work,out):
    cache=work/"rust-cache";cache.mkdir()
    prefix=work/"rust-prefix"
    host=json.loads((BASE/"rust-toolchain-v1.json").read_text())
    target=json.loads((BASE/"rust-android-target-v1.json").read_text())
    if host["version"]!="1.100.1" or target["version"]!="1.100.1" or target["target"]!="aarch64-linux-android" or target["minApi"]!=26:raise ValueError("Rust manifest")
    rows=[x for x in host["artifacts"] if x["host"]=="aarch64-unknown-linux-gnu"]
    if len(rows)!=4:raise ValueError("Rust host closure")
    receipts=[download(row,cache) for row in rows+[target["artifact"]]]
    (out/"rust-archives.json").write_text(json.dumps(receipts,indent=2))
    subprocess.run([sys.executable,str(BASE/"install-rust-module.py"),"--prefix",str(prefix),"--cache",str(cache)],check=True,timeout=600)
    with tempfile.TemporaryDirectory(dir=work) as tmp:
        dest=pathlib.Path(tmp);installer.extract(cache/target["artifact"]["file"],dest)
        entries=list(dest.iterdir())
        if len(entries)!=1:raise ValueError("Target archive root")
        subprocess.run(["/bin/sh",str(entries[0]/"install.sh"),"--prefix="+str(prefix),"--disable-ldconfig"],check=True,timeout=180)
    rustc=prefix/"bin/rustc"
    version=subprocess.check_output([rustc,"--version"],text=True).strip()
    if not version.startswith("rustc 1.100.1 "):raise ValueError("Rust compiler version")
    return rustc,version
