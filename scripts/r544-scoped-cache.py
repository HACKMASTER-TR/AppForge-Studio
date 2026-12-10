#!/usr/bin/env python3
"""Bounded exact-scope cache snapshot for disposable host research.
Never install packages, execute cached code, remove a previous slot or touch
the source project. Caller owns a stopped, private workspace.
"""
import hashlib,json,os,pathlib,re,shutil,stat,sys,tempfile,time
MAX_BYTES=256*1024*1024
MAX_ENTRIES=20000
def require(ok,message):
    if not ok:raise ValueError(message)
def safe(path):
    path=pathlib.Path(path)
    require(path.is_absolute() and path.resolve()==path,"Noncanonical or symlink path")
    return path
def inventory(root):
    root=safe(root);require(root.is_dir(),"Cache directory missing")
    rows={};total=0
    for directory,dirs,files in os.walk(root,followlinks=False):
        for name in sorted(dirs+files):
            p=pathlib.Path(directory)/name
            rel=p.relative_to(root).as_posix()
            require(len(rel)<=1024 and not any(c in rel for c in "\r\n\t\\\0"),"Unsafe path")
            require(len(rows)<MAX_ENTRIES,"Cache entry limit")
            before=p.lstat()
            mode=stat.S_IMODE(before.st_mode)
            require(mode&0o7000==0,"Special permissions")
            if stat.S_ISDIR(before.st_mode):
                rows[rel]={"type":"dir","mode":mode}
            else:
                require(stat.S_ISREG(before.st_mode),"Unsupported cache entry")
                total+=before.st_size;require(total<=MAX_BYTES,"Cache byte limit")
                with p.open("rb") as stream:digest=hashlib.file_digest(stream,"sha256").hexdigest()
                after=p.lstat()
                require((before.st_ino,before.st_size,before.st_mtime_ns,before.st_mode)==(after.st_ino,after.st_size,after.st_mtime_ns,after.st_mode),"Cache file changed")
                rows[rel]={"type":"file","mode":mode,"bytes":before.st_size,"sha256":digest,"mtimeNs":before.st_mtime_ns}
    require(rows,"Empty cache")
    return rows,total
def check_scope(scope):
    require(re.fullmatch(r"[a-f0-9]{64}",scope) is not None,"Invalid scope")
def disjoint(a,b):
    require(not a.is_relative_to(b) and not b.is_relative_to(a),"Overlapping cache paths")
def copy_tree(source,destination,rows):
    destination.mkdir(mode=0o700)
    for name,item in sorted(rows.items(),key=lambda x:(x[0].count("/"),x[0])):
        src=source/name;dst=destination/name
        if item["type"]=="dir":dst.mkdir(mode=0o700)
        else:
            require(src.is_file() and not src.is_symlink(),"Cache source changed")
            shutil.copy2(src,dst,follow_symlinks=False)
    for name,item in sorted(rows.items(),key=lambda x:x[0].count("/"),reverse=True):
        if item["type"]=="dir":(destination/name).chmod(item["mode"])
def publish(source,slot,scope):
    source,slot=safe(source),safe(slot);check_scope(scope);disjoint(source,slot)
    require(slot.parent.is_dir() and not slot.exists(),"Fresh cache slot required")
    rows,total=inventory(source)
    require(shutil.disk_usage(slot.parent).free>total+32*1024*1024,"Insufficient cache space")
    stage=pathlib.Path(tempfile.mkdtemp(prefix=".r544-cache-",dir=slot.parent))
    try:
        copy_tree(source,stage/"data",rows)
        require(inventory(source)==(rows,total) and inventory(stage/"data")== (rows,total),"Cache publication changed")
        (stage/"manifest.json").write_text(json.dumps({"schema":1,"scope":scope,"rows":rows,"bytes":total},sort_keys=True))
        require(not slot.exists(),"Existing cache slot")
        stage.rename(slot)
    finally:
        if stage.exists():shutil.rmtree(stage)
    return {"status":"STORED","files":sum(x["type"]=="file" for x in rows.values()),"bytes":total}
def restore(slot,destination,scope):
    slot,destination=safe(slot),safe(destination);check_scope(scope);disjoint(slot,destination)
    require(destination.parent.is_dir() and not destination.exists(),"Fresh restore destination required")
    manifest=slot/"manifest.json"
    require(manifest.is_file() and not manifest.is_symlink() and manifest.stat().st_size<=16*1024*1024,"Invalid cache manifest")
    doc=json.loads(manifest.read_text())
    require(doc.get("schema")==1 and doc.get("scope")==scope,"Cache scope mismatch")
    rows,total=inventory(slot/"data")
    require(rows==doc.get("rows") and total==doc.get("bytes"),"Cache integrity mismatch")
    require(shutil.disk_usage(destination.parent).free>total+32*1024*1024,"Insufficient restore space")
    stage=pathlib.Path(tempfile.mkdtemp(prefix=".r544-restore-",dir=destination.parent))
    try:
        copy_tree(slot/"data",stage/"data",rows)
        require(inventory(stage/"data")== (rows,total) and inventory(slot/"data")== (rows,total),"Cache restore changed")
        require(not destination.exists(),"Restore destination appeared")
        (stage/"data").rename(destination)
    finally:
        if stage.exists():shutil.rmtree(stage)
    return {"status":"HIT","files":sum(x["type"]=="file" for x in rows.values()),"bytes":total}
def main():
    require(len(sys.argv)==5 and sys.argv[1] in ("publish","restore"),"Usage: publish SOURCE SLOT SCOPE or restore SLOT DEST SCOPE")
    started=time.monotonic_ns()
    result=globals()[sys.argv[1]](pathlib.Path(sys.argv[2]),pathlib.Path(sys.argv[3]),sys.argv[4])
    result["ms"]=(time.monotonic_ns()-started)//1000000
    print(json.dumps(result,sort_keys=True))
if __name__=="__main__":main()
