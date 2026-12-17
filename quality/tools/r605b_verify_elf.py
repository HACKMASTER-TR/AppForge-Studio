"""Check exactly the packaged native research ELF, not unrelated guest files."""
import pathlib, struct, sys, zipfile, hashlib, subprocess, re
lib=pathlib.Path(sys.argv[1])
data=lib.read_bytes()
assert data[:6]==b"\x7fELF\x02\x01"
etype,machine=struct.unpack_from("<HH",data,16)
assert (etype,machine)==(3,183)
phoff=struct.unpack_from("<Q",data,32)[0]
entsize,num=struct.unpack_from("<HH",data,54)
assert entsize==56 and 0<num<128
headers=[struct.unpack_from("<IIQQQQQQ",data,phoff+i*entsize) for i in range(num)]
loads=[p for p in headers if p[0]==1]
assert loads and all(p[7]>=16384 and p[7]%16384==0 and p[2]%16384==p[3]%16384 for p in loads)
assert any(p[0]==0x6474e552 for p in headers)
assert all((p[1]&3)!=3 for p in loads), "writable executable segment"
if len(sys.argv)>2:
    readelf=sys.argv[2]
    dynamic=subprocess.check_output([readelf,"-d",str(lib)],text=True)
    assert not re.search(r"\((?:RPATH|RUNPATH|TEXTREL)\)",dynamic)
    needed=set(re.findall(r"\(NEEDED\).*?\[([^]]+)\]",dynamic))
    assert needed <= {"libc.so","libdl.so","libm.so","liblog.so"},needed
    print("R605B_NEEDED="+",".join(sorted(needed)))
if len(sys.argv)>3:
    with zipfile.ZipFile(sys.argv[3]) as z:
        assert z.read("lib/arm64-v8a/libappforge_r605b.so")==data
        assert len([n for n in z.namelist() if n.endswith("/libappforge_r605b.so")])==1
        assert any(n.startswith("assets/r605b-licenses/") and not n.endswith("/") for n in z.namelist())
print("R605B_ELF16K_RELRO=PASS SHA256="+hashlib.sha256(data).hexdigest())
