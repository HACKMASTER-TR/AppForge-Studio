#!/usr/bin/env python3
"""Read-only same-filesystem storage census; no cleanup or activation."""
import argparse,json,os,pathlib,stat
def census(paths):
    seen=set(); rows=[]; errors=[]
    # Reject repeated or nested roots before counting: totals must not double
    # count logical bytes or imply that overlapping roots are independent.
    normalized=[]
    labels=set()
    for name,path in paths:
        p=pathlib.Path(path)
        if not name or name in labels or not p.is_absolute() or p.is_symlink():
            raise ValueError("Unique label and real absolute root required")
        resolved=p.resolve(strict=True)
        if resolved!=p or not resolved.is_dir():raise ValueError("Canonical directory required")
        if any(resolved==old or resolved in old.parents or old in resolved.parents for _,old in normalized):
            raise ValueError("Overlapping census roots")
        labels.add(name);normalized.append((name,resolved))
    for name,path in normalized:
        p=pathlib.Path(path)
        if not p.is_absolute(): raise ValueError("Absolute root required")
        root=p.lstat()
        if not stat.S_ISDIR(root.st_mode) or p.is_symlink(): raise ValueError("Real directory required")
        row={"name":name,"root":str(p),"files":0,"logicalBytes":0,"uniqueAllocatedBytes":0,"symlinks":0,"crossDeviceSkipped":0}
        pending=[p]
        while pending:
            f=pending.pop()
            try:
                s=f.lstat()
                if s.st_dev!=root.st_dev: row["crossDeviceSkipped"]+=1;continue
                if stat.S_ISLNK(s.st_mode): row["symlinks"]+=1;continue
                if stat.S_ISDIR(s.st_mode):
                    with os.scandir(f) as entries: pending.extend(pathlib.Path(x.path) for x in entries)
                elif stat.S_ISREG(s.st_mode):
                    row["files"]+=1;row["logicalBytes"]+=s.st_size
                    key=(s.st_dev,s.st_ino)
                    if key not in seen:
                        if not hasattr(s,"st_blocks"): raise ValueError("Allocated blocks unavailable")
                        seen.add(key);row["uniqueAllocatedBytes"]+=s.st_blocks*512
            except OSError as e: errors.append({"path":str(f),"error":str(e)})
        rows.append(row)
    return {"scope":"REGULAR_FILE_ALLOCATED_BLOCKS_ONLY","activation":"NO","mutations":"NONE","complete":not errors and not any(r["crossDeviceSkipped"] for r in rows),"roots":rows,"uniqueAllocatedBytes":sum(r["uniqueAllocatedBytes"] for r in rows),"errors":errors}
def main():
    a=argparse.ArgumentParser();a.add_argument("--root",action="append",required=True,help="LABEL=/absolute/root")
    args=a.parse_args();print(json.dumps(census([x.split("=",1) for x in args.root]),indent=2))
if __name__=="__main__":main()
