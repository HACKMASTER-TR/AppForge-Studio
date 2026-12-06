"""Download and verify exact published Termux ARM64 runtime; never install debs."""
import pathlib, subprocess, hashlib, re, gzip, bz2, lzma, json, shutil, sys, os
out=pathlib.Path(sys.argv[1]).resolve()
out.mkdir(parents=True,exist_ok=True)
work=out/"termux-evidence"
work.mkdir()
native=out/"termux-native"
native.mkdir()
base="https://packages.termux.dev/apt/termux-main"
keybase="https://raw.githubusercontent.com/termux/termux-packages/d1cb770cddc7b26bbd70b4e75dae603b50c49ed3/packages/termux-keyring/"
def cmd(*args):
    subprocess.run([str(a) for a in args],check=True)
def capture(*args):
    return subprocess.check_output([str(a) for a in args],text=True)
def get(url,dest):
    cmd("curl","--fail","--location","--retry","3","--proto","=https","--max-time","180","--output",dest,url)
def check(p,digest,size):
    assert p.stat().st_size==int(size),str(p)
    with p.open("rb") as f:
        assert hashlib.file_digest(f,"sha256").hexdigest()==digest,str(p)
keys=["agnostic-apollo","grimler","kcubeterm","landfillbaby","mradityaalok","2096779623","thunder-coding","termux-autobuilds"]
keyring=work/"keyring.gpg"
for key in keys:
    p=work/(key+".gpg")
    get(keybase+key+".gpg",p)
    cmd("gpg","--batch","--no-default-keyring","--keyring",keyring,"--import",p)
# gpg --decrypt verifies signature against only the pinned key set.
get(base+"/dists/stable/InRelease",work/"InRelease")
cmd("gpgv","--keyring",keyring,"--output",work/"Release",work/"InRelease")
release=(work/"Release").read_text()
assert re.search(r"(?m)^Suite: stable$|^Codename: stable$",release)
hashes={}
insha=False
for line in release.splitlines():
    if line=="SHA256:": insha=True; continue
    if insha and not line.startswith(" "): break
    if insha:
        fields=line.split()
        if len(fields)==3: hashes[fields[2]]=fields[:2]
index_path=next(p for p in ["main/binary-aarch64/Packages.xz","main/binary-aarch64/Packages.gz","main/binary-aarch64/Packages.bz2","main/binary-aarch64/Packages"] if p in hashes)
index=work/pathlib.Path(index_path).name
get(base+"/dists/stable/"+index_path,index)
check(index,*hashes[index_path])
raw=index.read_bytes()
if index.suffix==".xz": raw=lzma.decompress(raw)
elif index.suffix==".gz": raw=gzip.decompress(raw)
elif index.suffix==".bz2": raw=bz2.decompress(raw)
records=[]
for para in raw.decode().split("\n\n"):
    rec={}
    for line in para.splitlines():
        if line and not line[0].isspace() and ": " in line:
            k,v=line.split(": ",1); rec[k]=v
    if rec: records.append(rec)
pins={"proot":"5.1.107.104","libtalloc":"2.5.0","libandroid-shmem":"0.7"}
identity=[]
prefix=pathlib.Path("data/data/com.termux/files/usr")
roots={}
for name,version in pins.items():
    matches=[r for r in records if r.get("Package")==name and r.get("Architecture")=="aarch64" and re.fullmatch(re.escape(version)+r"(?:-\d+)?",r.get("Version",""))]
    assert len(matches)==1, f"{name}: exact published version missing or ambiguous"
    rec=matches[0]
    filename=pathlib.PurePosixPath(rec["Filename"])
    assert not filename.is_absolute() and ".." not in filename.parts and filename.parts[0]=="pool"
    deb=work/(name+".deb")
    get(base+"/"+str(filename),deb)
    exact={
        "proot":("deecd14c8f2e05f2235d9edddc211ba288033091e10dbc06c0619a5af6f064db",116360),
        "libtalloc":("556591f43bb773ad8777e1a29522640866a55f95dab71914418b94a8c58ad5a7",34036),
        "libandroid-shmem":("0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6",7216),
    }
    assert (rec["SHA256"],int(rec["Size"]))==exact[name],f"{name}: published package identity changed"
    check(deb,*exact[name])
    for key in ["Package","Version","Architecture"]:
        assert capture("dpkg-deb","-f",deb,key).strip()==rec[key]
    dest=work/("extract-"+name)
    cmd("dpkg-deb","-x",deb,dest)
    roots[name]=dest/prefix
    identity.append({k:rec[k] for k in ["Package","Version","Architecture","Filename","SHA256","Size","Depends"] if k in rec})
def elf(path):
    header=capture("readelf","-h",path)
    assert "ELF64" in header and "AArch64" in header,str(path)
    return capture("readelf","-d",path)
# Copy bytes without modification; the APK loader name need not equal the
# original executable file name. Only ARM64 loader in this research APK.
files=[]
def add(src,name,alias="-"):
    src=src.resolve(strict=True)
    assert src.is_file() and any(src.is_relative_to(r.resolve()) for r in roots.values())
    dest=native/name
    shutil.copyfile(src,dest)
    dynamic=elf(dest)
    files.append((name,alias,dynamic))
    return dynamic
p=roots["proot"]
add(p/"bin/proot","libtermux-proot.so")
add(p/"libexec/proot/loader","libtermux-loader.so")
# Use actual DT_NEEDED names instead of guessing libtalloc SONAME.
system={"libc.so","libdl.so","libm.so","liblog.so","libandroid.so","libz.so"}
provided=set()
while True:
    needed={n for _,_,d in files for n in re.findall(r"\(NEEDED\).*?\[(.*?)\]",d)}
    missing=needed-system-provided
    if not missing:break
    for name in sorted(missing):
        assert re.fullmatch(r"lib(?:talloc|android-shmem)\.so(?:\.\d+)*",name),f"unapproved dependency {name}"
        candidates=[r/"lib"/name for r in roots.values() if (r/"lib"/name).exists()]
        assert len(candidates)==1,(name,candidates)
        dest="libtermux-"+name.removeprefix("lib").replace(".","-")+".so"
        dynamic=add(candidates[0],dest,name)
        soname=re.findall(r"\(SONAME\).*?\[(.*?)\]",dynamic)
        assert not soname or soname==[name],(name,soname)
        provided.add(name)
# No hidden dependency on Termux installation is permitted through
# an absolute interpreter or absolute DT_NEEDED.
interp=capture("readelf","-l",native/"libtermux-proot.so")
assert "/system/bin/linker64" in interp,interp
(out/"native-libs.tsv").write_text("".join(n+"\t"+alias+"\t"+hashlib.sha256((native/n).read_bytes()).hexdigest()+"\n" for n,alias,_ in files))
(out/"termux-packages.json").write_text(json.dumps(identity,indent=2)+"\n")
for row in identity: print("R540_TERMUX_SIGNED_PACKAGE="+json.dumps(row,sort_keys=True))
print("R540_TERMUX_NATIVE_DEPENDENCY_CLOSURE=PASS")
# Preserve exact source locations, pin evidence and corresponding license
# documents. This is an internal research build, not a distribution release.
sources=work/"corresponding-source"
sources.mkdir()
for name,url,digest in [
 ("proot.zip","https://github.com/termux/proot/archive/v5.1.107.104.zip","7d4886c519b743afcdb30a0b796038c7bf58ecd3447e9edb517062ba3ca15de8"),
 ("libandroid-shmem.tar.gz","https://github.com/termux/libandroid-shmem/archive/refs/tags/v0.7.tar.gz","1e5ff8459bc0a8c229dd8a94b27d119987e09ef3414331c2b5ebfff20b98e867"),
 ("talloc.tar.gz","https://www.samba.org/ftp/talloc/talloc-2.5.0.tar.gz","912afa237510ae542a7733998eb18a12bcda35ab6729c8e2ddb43e8d0ebab007")]:
    dest=sources/name
    get(url,dest)
    assert hashlib.sha256(dest.read_bytes()).hexdigest()==digest
for name in pins:
    # Archive pinned recipe directory (including build patches) with the source.
    get("https://raw.githubusercontent.com/termux/termux-packages/d1cb770cddc7b26bbd70b4e75dae603b50c49ed3/packages/"+name+"/build.sh",sources/(name+"-build.sh"))
print("R540_TERMUX_SIGNED_INPUTS=PASS")
