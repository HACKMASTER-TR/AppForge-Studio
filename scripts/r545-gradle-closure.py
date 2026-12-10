#!/usr/bin/env python3
"""Portable Gradle dependency closure research; excludes derived/native caches."""
import argparse, hashlib, json, os, pathlib, shutil, stat
ROOTS=("caches/modules-2","wrapper/dists")
MAX_BYTES=6*1024**3
MAX_FILES=150000
def digest(p):
    h=hashlib.sha256()
    with p.open("rb") as f:
        for b in iter(lambda:f.read(1024*1024),b""):h.update(b)
    return h.hexdigest()
def root(p):
    p=pathlib.Path(p).absolute()
    if p.resolve(strict=True)!=p or not p.is_dir():raise ValueError("unsafe root")
    return p
def inventory(home):
    home=root(home); rows=[];total=0
    for sub in ROOTS:
        base=home/sub
        if base.resolve(strict=True)!=base or not base.is_dir():raise ValueError("missing/unsafe "+sub)
        for d,dirs,files in os.walk(base,followlinks=False):
            d=pathlib.Path(d)
            for n in dirs:
                if (d/n).is_symlink():raise ValueError("symlink directory")
            for n in sorted(files):
                p=d/n;st=p.lstat()
                if not stat.S_ISREG(st.st_mode):raise ValueError("nonregular cache entry")
                if n.endswith((".lock",".lck",".part")) or n=="gc.properties":continue
                total+=st.st_size
                if total>MAX_BYTES or len(rows)>=MAX_FILES:raise ValueError("cache budget")
                rows.append({"path":p.relative_to(home).as_posix(),"bytes":st.st_size,"sha256":digest(p),"mode":stat.S_IMODE(st.st_mode)&0o777})
    rows.sort(key=lambda x:x["path"])
    if not rows or not any(x["path"].startswith("caches/modules-2/files-2.1/") for x in rows):raise ValueError("empty dependency cache")
    return rows,total
def transfer(source,dest):
    source=root(source);dest=pathlib.Path(dest).absolute()
    if dest.exists() or dest.is_symlink() or dest.parent.resolve(strict=True)!=dest.parent or source in dest.parents or dest in source.parents:
        raise ValueError("separate nonexistent destination required")
    rows,total=inventory(source);dest.mkdir(mode=0o700)
    for row in rows:
        p=dest/row["path"];p.parent.mkdir(parents=True,exist_ok=True)
        shutil.copyfile(source/row["path"],p);p.chmod(row["mode"])
    if inventory(dest)!=(rows,total) or inventory(source)!=(rows,total):raise ValueError("cache transfer mismatch")
    return {"scope":"SAME_HOST_PORTABLE_GRADLE_RESEARCH","files":len(rows),"bytes":total,"entries":rows,"crossArchitecture":"NOT_RUN","activation":"NO"}
if __name__=="__main__":
    p=argparse.ArgumentParser();p.add_argument("source");p.add_argument("dest");p.add_argument("report",type=pathlib.Path);a=p.parse_args()
    r=transfer(a.source,a.dest);a.report.write_text(json.dumps(r,indent=2)+"\n")
    print("R545_GRADLE_DEPENDENCY_TRANSFER=PASS files="+str(r["files"])+" bytes="+str(r["bytes"]))
