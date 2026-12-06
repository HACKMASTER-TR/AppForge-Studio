"""Pack a disposable, already-tested guest fixture, never an active AppForge root."""
import json, os, pathlib, posixpath, stat, sys, zipfile
root=pathlib.Path(sys.argv[1]).resolve()
out=pathlib.Path(sys.argv[2]).resolve()
assert root.name=="txn-base" and out.name=="android-probe-input"
records=[]
with zipfile.ZipFile(out/"fixture.zip","w",compression=zipfile.ZIP_DEFLATED,compresslevel=6) as z:
    for folder, dirs, files in os.walk(root,followlinks=False):
        for name in sorted(dirs+files):
            p=pathlib.Path(folder)/name
            rel=p.relative_to(root).as_posix()
            if rel.split("/")[0] in ("dev","proc","sys","run"):
                continue
            assert rel and not rel.startswith("/") and ".." not in pathlib.PurePosixPath(rel).parts
            s=p.lstat()
            if stat.S_ISLNK(s.st_mode):
                target=os.readlink(p)
                if target.startswith("/"):
                    target=posixpath.relpath(target.lstrip("/"),posixpath.dirname(rel) or ".")
                normalized=posixpath.normpath(posixpath.join(posixpath.dirname(rel),target))
                assert not normalized.startswith("../") and normalized!=".." and not normalized.startswith("/"),rel
                records.append({"p":rel,"link":target})
            elif stat.S_ISDIR(s.st_mode):
                records.append({"p":rel,"dir":True,"mode":s.st_mode&0o1777})
            elif stat.S_ISREG(s.st_mode):
                z.write(p,rel)
                records.append({"p":rel,"mode":s.st_mode&0o777,"bytes":s.st_size})
            else:
                raise RuntimeError("Unexpected fixture file: "+rel)
(out/"fixture.json").write_text(json.dumps(records,separators=(",",":")))
assert sum(r.get("bytes",0) for r in records)<512*1024*1024
print("R540_ANDROID_FIXTURE_FILES",len(records))
