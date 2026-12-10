#!/usr/bin/env python3
"""Authenticated LLVM 21 ARM64 package evidence and isolated extraction.
Not an R2 manifest or permission to replace the device's installed compiler.
"""
import hashlib,json,os,pathlib,re,subprocess,sys,urllib.parse,urllib.request

VERSION="1:21.1.8~++20251221032922+2078da43e25a-1~exp1~20251221153059.70"
FPR="6084F3CF814B57C1CF12EFD515CF4D18AF4F7421"
SUITE="llvm-toolchain-noble-21"
ORIGIN="https://apt.llvm.org/noble/"
NAMES={"clang-21","lld-21","libllvm21","libclang-cpp21","libclang1-21",
       "libclang-common-21-dev","llvm-21-linker-tools"}
MAX_INDEX=64*1024*1024
MAX_TOTAL=512*1024*1024

def require(ok,message):
    if not ok:raise ValueError(message)
def sha(path):
    with path.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()
def run(args,env=None):
    return subprocess.check_output(list(map(str,args)),env=env,timeout=180)
def allowed(url):
    p=urllib.parse.urlsplit(url)
    return p.scheme=="https" and p.hostname=="apt.llvm.org" and p.port in (None,443) and not p.username and not p.password and p.path.startswith("/noble/") and ".." not in urllib.parse.unquote(p.path).split("/")
class Redirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,req,fp,code,msg,headers,newurl):
        require(allowed(newurl),"LLVM redirect origin")
        return super().redirect_request(req,fp,code,msg,headers,newurl)
def rows(data):
    for section in data.decode("utf-8","strict").split("\n\n"):
        fields={}
        for line in section.splitlines():
            if line.startswith((" ","\t")):continue
            if ":" not in line:continue
            key,val=line.split(":",1)
            require(key not in fields,"Duplicate package field")
            fields[key]=val.strip()
        if fields:yield fields
def fetch(row,target):
    rel=row["Filename"]
    require(rel.startswith("pool/") and ".." not in rel.split("/") and not re.search(r"[\x00-\x20\\?#]",rel),"Unsafe package path")
    url=ORIGIN+urllib.parse.quote(rel,safe="/+~.-_")
    require(allowed(url),"LLVM package origin")
    expected=int(row["Size"]);received=0
    with urllib.request.build_opener(Redirect()).open(url,timeout=90) as response,target.open("xb") as f:
        require(allowed(response.geturl()),"LLVM response origin")
        while True:
            chunk=response.read(1024*1024)
            if not chunk:break
            received+=len(chunk)
            require(received<=expected,"Package size bound")
            f.write(chunk)
    require(received==expected and sha(target)==row["SHA256"],"Package bytes differ from authenticated index")
    for name in ("Package","Version","Architecture"):
        require(run(["dpkg-deb","-f",target,name]).decode().strip()==row[name],"Deb identity mismatch")
    return url
def main():
    out=pathlib.Path(sys.argv[1]).resolve();out.mkdir()
    prefix=pathlib.Path(sys.argv[2]).resolve()
    require(not prefix.exists(),"Fresh extraction required")
    require(run(["dpkg","--print-architecture"]).strip()==b"arm64","ARM64 host required")
    lists=pathlib.Path("/var/lib/apt/lists")
    matches=list(lists.glob("apt.llvm.org_noble_dists_"+SUITE+"_InRelease"))
    require(len(matches)==1,"Expected exactly one LLVM signed release")
    release=matches[0]
    key=pathlib.Path("/usr/share/keyrings/appforge-r543-llvm.asc")
    keyring=out/"llvm-keyring.gpg"
    subprocess.run(["gpg","--batch","--yes","--dearmor","-o",keyring,key],check=True,timeout=30)
    info=run(["gpg","--batch","--show-keys","--with-colons",keyring]).decode().splitlines()
    require(sum(line.startswith("pub:") for line in info)==1 and next(line.split(":")[9] for line in info if line.startswith("fpr:"))==FPR,"LLVM key mismatch")
    result=subprocess.run(["gpgv","--status-fd=2","--keyring",keyring,"--output","-",release],capture_output=True,timeout=30)
    signatures=[line.split() for line in result.stderr.decode().splitlines() if line.startswith("[GNUPG:] VALIDSIG ")]
    require(result.returncode==0 and len(signatures)==1 and (signatures[0][2]==FPR or signatures[0][-1]==FPR),"LLVM signature mismatch")
    signed=result.stdout.decode("utf-8","strict")
    require(len(signed)<2*1024*1024,"Release size bound")
    fields=dict(line.split(": ",1) for line in signed.splitlines() if ": " in line and not line.startswith(" "))
    require(SUITE in (fields.get("Suite"),fields.get("Codename")),"LLVM release suite mismatch")
    table=signed.split("\nSHA256:\n",1)
    require(len(table)==2,"Signed SHA256 table missing")
    wanted=[]
    for line in table[1].splitlines():
        if not line.startswith(" "):break
        cols=line.split()
        if len(cols)==3 and cols[2]=="main/binary-arm64/Packages":wanted.append(cols)
    require(len(wanted)==1,"Signed uncompressed ARM64 Packages entry missing")
    digest,size,_=wanted[0];size=int(size)
    require(re.fullmatch(r"[a-f0-9]{64}",digest) and 0<size<=MAX_INDEX,"Signed index bounds")
    files=list(lists.glob("apt.llvm.org_noble_dists_"+SUITE+"_main_binary-arm64_Packages*"))
    require(len(files)==1,"Expected one authenticated APT index")
    data=run(["/usr/lib/apt/apt-helper","cat-file",files[0]])
    require(len(data)==size and hashlib.sha256(data).hexdigest()==digest,"APT index differs from signed Release")
    (out/"InRelease").write_bytes(release.read_bytes())
    (out/"Packages").write_bytes(data)
    selected=[row for row in rows(data) if row.get("Package") in NAMES and row.get("Version")==VERSION and row.get("Architecture") in ("arm64","all")]
    require(len(selected)==len(NAMES) and {x["Package"] for x in selected}==NAMES,"LLVM exact package set unavailable")
    require(all(re.fullmatch(r"[a-f0-9]{64}",x["SHA256"]) and x["Size"].isdecimal() and int(x["Size"])>0 for x in selected),"Invalid signed package pin")
    require(sum(int(x["Size"]) for x in selected)<=MAX_TOTAL,"LLVM package budget exceeded")
    pin_path=pathlib.Path(__file__).resolve().parents[1]/"quality/acceptance/r543-llvm21-arm64-package-study.json"
    pins=json.loads(pin_path.read_text())
    require(pins["productionEligible"] is False and pins["signer"]==FPR and pins["version"]==VERSION,"Research pin identity")
    exact={(p["package"],p["version"],p["arch"],p["sha256"],p["bytes"]) for p in pins["packages"]}
    observed={(p["Package"],p["Version"],p["Architecture"],p["SHA256"],int(p["Size"])) for p in selected}
    require(observed==exact and len(exact)==len(NAMES),"LLVM exact retained pin drift")
    prefix.mkdir()
    receipts=[]
    for row in sorted(selected,key=lambda x:x["Package"]):
        target=prefix.parent/(row["Package"]+".deb")
        url=fetch(row,target)
        try:
            installed=run(["dpkg-query","-W","-f=${Version}",row["Package"]]).decode()
        except subprocess.CalledProcessError:installed="NOT_INSTALLED"
        receipts.append({"package":row["Package"],"version":row["Version"],"arch":row["Architecture"],"bytes":int(row["Size"]),"sha256":row["SHA256"],
                         "url":url,"depends":row.get("Depends",""),"preDepends":row.get("Pre-Depends",""),"installedVersion":installed})
        subprocess.run(["dpkg-deb","-x",target,prefix],check=True,timeout=180)
        target.unlink()
    # Do not copy system libc, loader, apt state or run maintainer scripts.
    libpath=str(prefix/"usr/lib/aarch64-linux-gnu")+":"+str(prefix/"usr/lib/llvm-21/lib")
    env=dict(os.environ,LD_LIBRARY_PATH=libpath)
    bin_dir=prefix/"usr/lib/llvm-21/bin"
    binaries={}
    for name in ("clang","clang++","ld.lld"):
        f=bin_dir/name;resolved=f.resolve()
        require(resolved.is_relative_to(prefix) and resolved.is_file(),"Private LLVM binary missing")
        with resolved.open("rb") as stream:
            header=stream.read(20)
        require(header[:6]==b"\x7fELF\x02\x01" and int.from_bytes(header[18:20],"little")==183,"Not native ARM64 ELF")
        version=run([f,"--version"],env).decode().splitlines()[0]
        require("21.1.8" in version,"Private compiler version mismatch")
        deps=run(["ldd",f],env).decode()
        require("not found" not in deps,"Unresolved host library")
        (out/(name+"-ldd.txt")).write_text(deps)
        binaries[name]={"sha256":sha(resolved),"version":version}
    report={"status":"PRIVATE_LLVM_PACKAGE_SET_PASS","source":"SIGNED_APT_RELEASE_AND_INDEX","signer":FPR,
            "releaseSha256":sha(release),"indexSha256":digest,"indexBytes":size,"version":VERSION,
            "packages":receipts,"bytes":sum(x["bytes"] for x in receipts),"binaries":binaries,
            "hostSystemDependencyClosure":"NOT_YET_ADMITTED_R2","physicalAcceptance":"NOT_RUN","activation":"NO"}
    (out/"report.json").write_text(json.dumps(report,indent=2)+"\n")
    print(json.dumps(report),flush=True)
if __name__=="__main__":main()
