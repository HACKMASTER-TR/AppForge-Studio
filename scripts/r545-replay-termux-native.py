#!/usr/bin/env python3
"""Replay exact native inputs of verified internal v193 CI, not a live index.
Trust anchor: immutable artifact digest and successful historical signed-index
verification (run 48248116018, job 148111562380). No new publisher signature
claim and no reuse of application code from the old APK.
"""
import hashlib, io, json, pathlib, re, subprocess, sys, zipfile
APK_ZIP_SHA="082f2f3f2e4b4dd6aee38aa8c195bbbe1ae7b27cfc695b2d610c21ce4350930a"
SOURCE_ZIP_SHA="a906b42587bcce9ce84d67513288f9107705957dc771ddf959534d3aecd9e83b"
OLD_APK="AppForgeStudio-v193-R540-UNSIGNED.apk"
PINS={
 "proot":("5.1.107.104","pool/main/p/proot/proot_5.1.107.104_aarch64.deb","deecd14c8f2e05f2235d9edddc211ba288033091e10dbc06c0619a5af6f064db",116360),
 "libtalloc":("2.5.0","pool/main/libt/libtalloc/libtalloc_2.5.0_aarch64.deb","556591f43bb773ad8777e1a29522640866a55f95dab71914418b94a8c58ad5a7",34036),
 "libandroid-shmem":("0.7","pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb","0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6",7216),
}
SOURCES={
 "proot.zip":"7d4886c519b743afcdb30a0b796038c7bf58ecd3447e9edb517062ba3ca15de8",
 "libandroid-shmem.tar.gz":"1e5ff8459bc0a8c229dd8a94b27d119987e09ef3414331c2b5ebfff20b98e867",
 "talloc.tar.gz":"912afa237510ae542a7733998eb18a12bcda35ab6729c8e2ddb43e8d0ebab007",
}
def sha(b):return hashlib.sha256(b).hexdigest()
def verified_archive(p,h):
    assert p.is_file() and not p.is_symlink() and 0<p.stat().st_size<128*1024*1024
    with p.open("rb") as f:assert hashlib.file_digest(f,"sha256").hexdigest()==h, "historical artifact digest mismatch"
    return zipfile.ZipFile(p)
def inventory(z):
    names=z.namelist()
    assert len(names)==len(set(names)),"duplicate entry"
    return set(n for n in names if not n.endswith("/"))
def read(z,n,limit):
    i=z.getinfo(n);assert 0<i.file_size<=limit,n
    return z.read(i)
def main(old,source,out):
    assert not out.exists() and not out.is_symlink()
    with verified_archive(old,APK_ZIP_SHA) as z:
        assert inventory(z)=={OLD_APK,"SHA256SUMS","ACCEPTANCE.txt"}
        receipt=read(z,"ACCEPTANCE.txt",4096).decode()
        assert "SOURCE=6caee5aab376990bbe06613f2647dad007966dd2\n" in receipt
        assert "PACKAGE=com.appforge.studio\nVERSION_CODE=719\nVERSION_NAME=v193\nAPK_SIGNED=NO\n" in receipt
        apk=read(z,OLD_APK,100*1024*1024)
        assert read(z,"SHA256SUMS",1024).decode().strip()==sha(apk)+"  "+OLD_APK
    with zipfile.ZipFile(io.BytesIO(apk)) as z:
        inventory(z)
        manifest=read(z,"assets/r540/termux-native-libs.tsv",8192)
        records=read(z,"assets/r540/termux-packages.json",8192)
        rows=json.loads(records)
        assert len(rows)==3 and {r["Package"] for r in rows}==set(PINS)
        for r in rows:
            assert r["Architecture"]=="aarch64"
            assert (r["Version"],r["Filename"],r["SHA256"],int(r["Size"]))==PINS[r["Package"]]
        lines=[s.split("\t") for s in manifest.decode().strip().splitlines()]
        assert len(lines)==4 and all(len(s)==3 for s in lines)
        assert len({s[0] for s in lines})==4
        assert {n for n,a,h in lines if a=="-"}=={"libtermux-proot.so","libtermux-loader.so"}
        aliases=[a for n,a,h in lines if a!="-"]
        assert len(aliases)==2 and len(set(aliases))==2
        assert sum(a.startswith("libtalloc.so") for a in aliases)==1
        assert sum(a.startswith("libandroid-shmem.so") for a in aliases)==1
        blobs={}
        for n,a,h in lines:
            assert re.fullmatch(r"libtermux-[a-z0-9-]+\.so",n) and re.fullmatch(r"[0-9a-f]{64}",h)
            if a!="-":
                assert re.fullmatch(r"lib(?:talloc|android-shmem)\.so(?:\.\d+)*",a)
                assert n=="libtermux-"+a.removeprefix("lib").replace(".","-")+".so"
            b=read(z,"lib/arm64-v8a/"+n,4*1024*1024)
            assert sha(b)==h and b[:7]==b"\x7fELF\x02\x01\x01" and b[18:20]==b"\xb7\x00",n
            blobs[n]=b
    with verified_archive(source,SOURCE_ZIP_SHA) as z:
        expected=set(SOURCES)|{n+"-build.sh" for n in PINS}
        assert inventory(z)==expected
        source_blobs={n:read(z,n,64*1024*1024) for n in expected}
        for n,h in SOURCES.items():assert sha(source_blobs[n])==h,n
    native=out/"jniLibs/arm64-v8a";native.mkdir(parents=True)
    assets=out/"assets/r540";assets.mkdir(parents=True)
    sources=out/"verified/termux-evidence/corresponding-source";sources.mkdir(parents=True)
    for n,b in blobs.items():
        p=native/n;p.write_bytes(b)
        header=subprocess.check_output(["readelf","-h",str(p)],text=True)
        assert "ELF64" in header and "AArch64" in header
    (assets/"termux-native-libs.tsv").write_bytes(manifest)
    (assets/"termux-packages.json").write_bytes(records)
    for n,b in source_blobs.items():(sources/n).write_bytes(b)
    print("R545_HISTORICAL_SIGNED_TERMUX_REPLAY=PASS RUN=48248116018 NATIVE_FILES=4")
    print("R540_UNIFIED_NATIVE_INPUT=PASS SOURCE_LICENSE_CLOSURE=NOT_VERIFIED ACTIVATION=NO")
if __name__=="__main__":
    assert len(sys.argv)==4
    main(*(pathlib.Path(p) for p in sys.argv[1:]))
