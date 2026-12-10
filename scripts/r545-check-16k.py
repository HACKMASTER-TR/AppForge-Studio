#!/usr/bin/env python3
"""Read-only 16KiB gate for APK/AAB native libraries. No extraction."""
import argparse, hashlib, json, pathlib, re, struct, subprocess, zipfile
PAGE=16384
ABI={"arm64-v8a":183,"x86_64":62}
LIMIT=256*1024*1024
def check_elf(b, machine):
    if len(b)<64 or b[:7]!=b"\x7fELF\x02\x01\x01":
        raise ValueError("not little-endian ELF64")
    typ,arch,version=struct.unpack_from("<HHI",b,16)
    if (typ,arch,version)!=(3,machine,1):
        raise ValueError("ELF type/machine/version mismatch")
    off=struct.unpack_from("<Q",b,32)[0]
    eh,ent,num=struct.unpack_from("<HHH",b,52)
    if eh!=64 or ent!=56 or not 0<num<4096 or off<64 or off+ent*num>len(b):
        raise ValueError("invalid program header table")
    loads=[]
    for i in range(num):
        typ,flags,pos,va,pa,filesz,memsz,align=struct.unpack_from("<IIQQQQQQ",b,off+i*ent)
        if typ!=1:continue
        if filesz>memsz or pos+filesz>len(b) or va+memsz>2**64:
            raise ValueError("PT_LOAD range invalid")
        if align<PAGE or align&(align-1) or pos%align!=va%align:
            raise ValueError("PT_LOAD alignment/congruence invalid: "+str(align))
        loads.append({"alignment":align,"offset":pos,"vaddr":va})
    if not loads:raise ValueError("no PT_LOAD")
    return loads
def audit(p):
    p=pathlib.Path(p)
    if p.suffix not in (".apk",".aab"):raise ValueError("APK/AAB required")
    pattern=r"lib/(arm64-v8a|x86_64)/[^/]+\.so" if p.suffix==".apk" else r"[^/]+/lib/(arm64-v8a|x86_64)/[^/]+\.so"
    report={"kind":p.suffix[1:],"file":p.name,"libraries":[],"errors":[],"zipAlignment":"NOT_RUN","bundleConfig":"NOT_RUN"}
    with zipfile.ZipFile(p) as z:
        names=z.namelist()
        if len(names)!=len(set(names)):raise ValueError("duplicate ZIP entry")
        for info in z.infolist():
            m=re.fullmatch(pattern,info.filename)
            if not m:continue
            try:
                if not 0<info.file_size<=LIMIT:raise ValueError("native size out of bounds")
                b=z.read(info)
                loads=check_elf(b,ABI[m[1]])
                report["libraries"].append({"name":info.filename,"sha256":hashlib.sha256(b).hexdigest(),"loads":loads})
            except (ValueError,struct.error,zipfile.BadZipFile) as e:
                report["errors"].append({"name":info.filename,"error":str(e)})
    if not report["libraries"]:report["errors"].append({"error":"no valid 64-bit native library"})
    return report
def main():
    p=argparse.ArgumentParser()
    p.add_argument("archive",type=pathlib.Path)
    p.add_argument("--report",type=pathlib.Path,required=True)
    p.add_argument("--zipalign",type=pathlib.Path)
    a=p.parse_args();r=audit(a.archive)
    if a.archive.suffix==".apk":
        if not a.zipalign: r["errors"].append({"error":"zipalign missing"})
        else:
            x=subprocess.run([str(a.zipalign),"-c","-P","16","-v","4",str(a.archive)],capture_output=True,text=True)
            r["zipAlignment"]="PASS" if x.returncode==0 else "FAIL"
            if x.returncode:r["errors"].append({"error":"zipalign rejected APK"})
            print(x.stdout+x.stderr)
    else:r["bundleConfig"]="PENDING_BUNDLETOOL_VERIFICATION"
    a.report.write_text(json.dumps(r,indent=2)+"\n")
    print("R545_ELF16K="+("FAIL" if r["errors"] else "PASS")+" "+a.archive.name+" count="+str(len(r["libraries"])))
    return bool(r["errors"])
if __name__=="__main__":raise SystemExit(main())
