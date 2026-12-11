"""Host-only independent parity and negative tests for the JDK device archive gate."""
import importlib.util, json, pathlib, struct, subprocess, sys, tempfile, warnings, zipfile
ROOT=pathlib.Path(__file__).resolve().parents[2]
ASSET=ROOT/"android-app/app/src/main/assets/device-build"
GATE=ASSET/"R547ExpoArchiveCheck.java"
spec=importlib.util.spec_from_file_location("old",ASSET/"r545-check-16k.py")
old=importlib.util.module_from_spec(spec);spec.loader.exec_module(old)
def elf(align=16384,machine=183):
    b=bytearray(128);b[:7]=b"\x7fELF\x02\x01\x01"
    struct.pack_into("<HHI",b,16,3,machine,1)
    struct.pack_into("<Q",b,32,64)
    struct.pack_into("<HHH",b,52,64,56,1)
    struct.pack_into("<IIQQQQQQ",b,64,1,5,0,0,0,len(b),len(b),align)
    return bytes(b)
def fixture(path,align=16384,machine=183,hbc=99,duplicate=False,missing=False):
    prefix="base/" if path.suffix==".aab" else ""
    with zipfile.ZipFile(path,"w",compression=zipfile.ZIP_STORED) as z:
        name=prefix+"lib/arm64-v8a/libhermes.so"
        if not missing:z.writestr(name,elf(align,machine))
        z.writestr(prefix+"assets/index.android.bundle",bytes.fromhex("c61fbc03c103191f")+struct.pack("<I",hbc))
        z.writestr("fixture.txt",b"CRC_PROOF_DATA")
        if duplicate:
            with warnings.catch_warnings():
                warnings.simplefilter("ignore");z.writestr("fixture.txt",b"duplicate")
def run(args,ok=True):
    p=subprocess.run(args,capture_output=True,text=True)
    assert (p.returncode==0)==ok,(args,p.returncode,p.stdout,p.stderr)
    return p
with tempfile.TemporaryDirectory() as d:
    root=pathlib.Path(d)
    run(["java","--source","17",str(GATE),"--preflight"])
    run(["javac","-d",d,str(GATE)])
    def audit(path,ok=True,zipalign=None,source=False):
        report=path.with_suffix(".json")
        cmd=["java","--source","17",str(GATE)] if source else ["java","-cp",d,"R547ExpoArchiveCheck"]
        result=run(cmd+["audit",str(path),str(report)]+([zipalign] if zipalign else []),ok)
        assert report.exists()==ok
        if ok:
            j=json.loads(report.read_text());ref=old.audit(path)
            assert not ref["errors"] and j["libraries"]==ref["libraries"],(j,ref)
            assert j["zipAlignment"]==("PASS" if zipalign else "NOT_RUN")
            return j
        return result
    good=root/"good.aab";fixture(good);audit(good,source=True)
    for name,kw in [("unaligned",{"align":4096}),("wrong_machine",{"machine":62}),("wrong_hbc",{"hbc":98}),("duplicate",{"duplicate":True}),("missing",{"missing":True})]:
        p=root/(name+".aab");fixture(p,**kw);audit(p,False)
    p=root/"badcrc.aab";fixture(p);p.write_bytes(p.read_bytes().replace(b"CRC_PROOF_DATA",b"CRC_FAIL__DATA",1));audit(p,False)
    if len(sys.argv)>1:
        za=sys.argv[1];raw=root/"raw.apk";aligned=root/"aligned.apk";fixture(raw)
        run([za,"-f","-P","16","4",str(raw),str(aligned)])
        audit(aligned,zipalign=za,source=True)
        audit(raw,False,zipalign=za)
    print("R547_EXPO_ARCHIVE_GATE_HOST=PASS")
