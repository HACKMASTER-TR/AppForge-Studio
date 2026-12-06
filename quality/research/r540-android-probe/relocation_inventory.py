"""Raw, no-follow inventory for disposable Linux root relocation research."""
import hashlib, json, os, pathlib, stat, sys
root=pathlib.Path(sys.argv[1]).absolute()
assert root.name in ("txn-l2s","txn-clone","txn-relocated")
assert root.is_dir() and not root.is_symlink()
entries={}
stale=0
for folder, dirs, files in os.walk(root,followlinks=False):
    for name in sorted(dirs+files):
        p=pathlib.Path(folder)/name
        rel=p.relative_to(root).as_posix()
        s=p.lstat()
        if stat.S_ISLNK(s.st_mode):
            target=os.readlink(p)
            entries[rel]=["L",target]
            if target.startswith("/") and "/.l2s/" in target and not target.startswith(str(root)+"/.l2s/"):
                stale+=1
        elif stat.S_ISDIR(s.st_mode):
            entries[rel]=["D",stat.S_IMODE(s.st_mode)]
        elif stat.S_ISREG(s.st_mode):
            with p.open("rb") as f:
                digest=hashlib.file_digest(f,"sha256").hexdigest()
            entries[rel]=["F",stat.S_IMODE(s.st_mode),s.st_size,digest]
        elif stat.S_ISCHR(s.st_mode) and rel in ("dev/null","dev/zero","dev/random","dev/urandom"):
            entries[rel]=["C",s.st_rdev,stat.S_IMODE(s.st_mode)]
        else:
            raise RuntimeError("Unexpected special file "+rel)
if "--stale" in sys.argv:
    print("R540_RAW_STALE_L2S_LINKS="+str(stale))
else:
    print(json.dumps(entries,sort_keys=True,separators=(",",":")))
