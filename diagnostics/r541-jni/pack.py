#!/usr/bin/env python3
"""Bind the independent diagnostic shell to the exact v190 Rust artifact."""
import hashlib, pathlib, struct, sys, zipfile
template, source, output=map(pathlib.Path,sys.argv[1:])
APK_SHA="ade5e3689799953902c7157960eb686cbb93176bf5699c88e757dbb1e719a136"
SO_SHA="23f77920127a06a7de9cd067a684efb62e504922e6ecf1fd6ab934fc6a0ba375"
LIB="lib/arm64-v8a/libr88.so"
def sha(b):return hashlib.sha256(b).hexdigest()
assert sha(source.read_bytes())==APK_SHA,"R541_ORIGINAL_APK_HASH"
with zipfile.ZipFile(source) as z:
    payload=z.read(LIB)
assert sha(payload)==SO_SHA,"R541_ORIGINAL_SO_HASH"
def put(z,name,data,alignment):
    entry=zipfile.ZipInfo(name)
    entry.compress_type=zipfile.ZIP_STORED
    offset=z.fp.tell()+30+len(name.encode("utf-8"))
    if offset%alignment:
        padding=(-offset-6)%alignment
        entry.extra=struct.pack("<HHH",0xd935,padding+2,alignment)+bytes(padding)
    z.writestr(entry,data)
with zipfile.ZipFile(template) as z,zipfile.ZipFile(output,"x") as out:
    names=z.namelist()
    assert len(names)==len(set(names))
    assert {"AndroidManifest.xml","classes.dex"}.issubset(names)
    assert not any(n.startswith(("META-INF/","lib/")) for n in names)
    for name in names:
        if not name.endswith("/"):put(out,name,z.read(name),4)
    put(out,LIB,payload,16384)
with zipfile.ZipFile(output) as z,output.open("rb") as stream:
    assert z.testzip() is None and sha(z.read(LIB))==SO_SHA
    entry=z.getinfo(LIB);stream.seek(entry.header_offset+26)
    n,x=struct.unpack("<HH",stream.read(4))
    offset=entry.header_offset+30+n+x
    assert offset%16384==0 and entry.compress_type==0
    print("NATIVE_SHA256=PASS")
    print("NATIVE_ZIP_ALIGNMENT=16384")
    print("NATIVE_EXTRACT_MODE=DIRECT")
    print("ORIGINAL_APK_BINDING=PASS")
