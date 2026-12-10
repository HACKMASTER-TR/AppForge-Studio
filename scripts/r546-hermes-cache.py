#!/usr/bin/env python3
"""R546 research: bounded, project-private Hermes bytecode + compiler map cache."""
import argparse, fcntl, hashlib, json, os, pathlib, shutil, stat, struct, subprocess, tempfile, time
MAX=64*1024*1024
CAP=256*1024*1024
COMPILER="65ea56af989daf47db511db8070ff032cae9ef33b7a1d89f0a55462c2e0a643e"
LOCK="85159d872725b27e112e32dd51d4aacccb535e31135daf9eb74211dd1499b5d0"
FLAGS=["-emit-binary","-out","output.hbc","input.js","-O","-output-source-map"]
def sha(b):return hashlib.sha256(b).hexdigest()
def read(p,limit=MAX):
    p=pathlib.Path(p);s=p.lstat()
    if p.resolve(strict=True)!=p.absolute() or not stat.S_ISREG(s.st_mode) or not 0<s.st_size<=limit:raise ValueError("unsafe file "+p.name)
    return p.read_bytes()
def canonical(obj):return json.dumps(obj,sort_keys=True,separators=(",",":")).encode()
def validate(hbc,sm):
    if len(hbc)<12 or hbc[:8]!=bytes.fromhex("c61fbc03c103191f") or struct.unpack_from("<I",hbc,8)[0]!=99:raise ValueError("wrong HBC")
    if json.loads(sm).get("version")!=3:raise ValueError("wrong map")
def write(p,b):
    with p.open("xb") as f:f.write(b);f.flush();os.fsync(f.fileno())
def syncdir(p):
    fd=os.open(p,os.O_RDONLY|os.O_DIRECTORY);os.fsync(fd);os.close(fd)
def private(p):
    p=pathlib.Path(p).absolute();p.mkdir(mode=0o700,exist_ok=True)
    s=p.lstat()
    if p.resolve(strict=True)!=p or not stat.S_ISDIR(s.st_mode) or s.st_uid!=os.getuid() or s.st_mode&0o077:raise ValueError("private cache directory required")
    return p
def outputs(directory):
    h=read(directory/"output.hbc");m=read(directory/"output.hbc.map");validate(h,m);return h,m
def cached(root,key,identity):
    entry=root/key
    try:
        if entry.resolve(strict=True)!=entry or not entry.is_dir():return None
        h,m=outputs(entry)
        receipt=json.loads(read(entry/"receipt.json",65536))
        if receipt!={"identity":identity,"hbc":sha(h),"map":sha(m)}:return None
        return h,m
    except (OSError,ValueError,TypeError):return None
def prune(root,needed):
    rows=[];total=0
    for p in root.iterdir():
        if p.name==".lock":continue
        if len(p.name)!=64 or any(c not in "0123456789abcdef" for c in p.name) or p.is_symlink() or not p.is_dir():raise ValueError("unexpected cache entry")
        children=list(p.iterdir())
        if any(c.is_symlink() or not c.is_file() for c in children):raise ValueError("unsafe cache contents")
        n=sum(c.stat().st_size for c in children);total+=n
        rows.append((p.stat().st_mtime_ns,p.name,p,n))
    for _,__,p,n in sorted(rows):
        if total+needed<=CAP:break
        shutil.rmtree(p);total-=n
    return total+needed<=CAP
def publish(out,h,m):
    out=pathlib.Path(out).absolute()
    if out.exists() or out.is_symlink() or out.parent.resolve(strict=True)!=out.parent:raise ValueError("new output directory required")
    with tempfile.TemporaryDirectory(dir=out.parent,prefix=".r546-out-") as t:
        p=pathlib.Path(t)/"result";p.mkdir();write(p/"output.hbc",h);write(p/"output.hbc.map",m);syncdir(p);os.rename(p,out);syncdir(out.parent)
def build(compiler,js,root,out,enabled=True):
    compiler=pathlib.Path(compiler).absolute()
    if sha(read(compiler,8*1024*1024))!=COMPILER:raise ValueError("compiler pin mismatch")
    source=read(pathlib.Path(js).absolute());identity={"schema":1,"compiler":COMPILER,"lock":LOCK,"hbcVersion":99,"flags":FLAGS,"input":sha(source),"sourceName":"input.js","target":"android"}
    key=sha(canonical(identity));root=private(root)
    start=time.monotonic_ns()
    fd=os.open(root/".lock",os.O_CREAT|os.O_RDWR|os.O_NOFOLLOW,0o600)
    try:
        if not stat.S_ISREG(os.fstat(fd).st_mode):raise ValueError("bad lock")
        fcntl.flock(fd,fcntl.LOCK_EX)
        pair=cached(root,key,identity) if enabled else None
        status="HIT" if pair else "MISS" if enabled else "BYPASS"
        if pair:
            os.utime(root/key,None)
        else:
            with tempfile.TemporaryDirectory(prefix="r546-hermes-") as t:
                d=pathlib.Path(t);write(d/"input.js",source)
                subprocess.run([str(compiler),*FLAGS],cwd=d,check=True,timeout=180)
                pair=outputs(d)
            if enabled:
                old=root/key
                if old.exists():
                    if old.is_symlink() or not old.is_dir():raise ValueError("unsafe cache slot")
                    if any(x.is_symlink() or not x.is_file() for x in old.iterdir()):raise ValueError("unsafe cache slot content")
                    shutil.rmtree(old)
                receipt=canonical({"identity":identity,"hbc":sha(pair[0]),"map":sha(pair[1])})
                if prune(root,len(pair[0])+len(pair[1])+len(receipt)):
                    # Staging outside cache root, same filesystem, atomically publish complete pair.
                    with tempfile.TemporaryDirectory(dir=root.parent,prefix=".r546-cache-") as t:
                        p=pathlib.Path(t)/"entry";p.mkdir();write(p/"output.hbc",pair[0]);write(p/"output.hbc.map",pair[1]);write(p/"receipt.json",receipt);syncdir(p);os.rename(p,old);syncdir(root)
        publish(out,*pair)
        return {"status":status,"key":key,"hbc":sha(pair[0]),"map":sha(pair[1]),"elapsedMs":(time.monotonic_ns()-start)//1000000,"activation":"NO"}
    finally:os.close(fd)
def main():
    p=argparse.ArgumentParser();p.add_argument("compiler");p.add_argument("js");p.add_argument("cache");p.add_argument("output");p.add_argument("--bypass",action="store_true");a=p.parse_args()
    print(json.dumps(build(a.compiler,a.js,a.cache,a.output,not a.bypass)))
if __name__=="__main__":main()
