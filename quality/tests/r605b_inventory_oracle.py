"""Independent POSIX host oracle for the Rust diagnostic's JVM manifest format."""
from pathlib import Path
import hashlib
import os
import stat
import struct
import subprocess
import sys
import tempfile

exe = Path(sys.argv[1]).resolve(strict=True)
BITS = [(0o010,"GROUP_EXECUTE"),(0o040,"GROUP_READ"),(0o020,"GROUP_WRITE"),
        (0o001,"OTHERS_EXECUTE"),(0o004,"OTHERS_READ"),(0o002,"OTHERS_WRITE"),
        (0o100,"OWNER_EXECUTE"),(0o400,"OWNER_READ"),(0o200,"OWNER_WRITE")]

def oracle(root, *, records=False):
    rows = {}
    fields = {}
    total = 0
    def visit(path, key):
        nonlocal total
        info = path.lstat()
        mode = info.st_mode
        if stat.S_ISLNK(mode):
            kind, size, digest, executable, permissions = "link",0,os.readlink(path),False,""
        else:
            kind = "directory" if stat.S_ISDIR(mode) else "file"
            assert kind == "directory" or stat.S_ISREG(mode)
            size = 0 if kind == "directory" else info.st_size
            digest = "" if kind == "directory" else hashlib.sha256(path.read_bytes()).hexdigest()
            executable = os.access(path, os.X_OK)
            permissions = ",".join(name for bit,name in BITS if mode & bit)
        rows[key] = f"{key}\tEntry(kind={kind}, size={size}, digest={digest}, executable={str(executable).lower()}, permissions={permissions})"
        fields[key]=(kind,size,digest,executable,permissions)
        total += size
        if kind == "directory":
            for p in path.iterdir():
                visit(p, f"{key}/{p.name}" if key else p.name)
    visit(root, "")
    order = sorted(rows, key=lambda s:s.encode("utf-16-be"))
    digest = hashlib.sha256("\n".join(rows[key] for key in order).encode()).hexdigest()
    if records: return [(key,*fields[key]) for key in order]
    return f"OK {digest} {len(rows)} {total}"

def decode_wire(blob):
    assert blob[:4]==b"AFP1" and len(blob)>=20
    assert 0 < int.from_bytes(blob[4:12],"big") < 2**63
    blob=blob[12:]
    assert blob[:4]==b"AFI2"
    offset=4
    def take(n):
        nonlocal offset
        assert 0<=n<=len(blob)-offset
        result=blob[offset:offset+n]
        offset+=n
        return result
    def number(n):
        return int.from_bytes(take(n),"big")
    def string():
        size=number(4)
        assert size<=65536
        return take(size).decode("utf-8",errors="strict")
    count=number(4)
    assert 1<=count<=250000
    records=[]
    for _ in range(count):
        path=string()
        kind=("directory","file","link")[number(1)]
        size=number(8)
        digest=string()
        executable=number(1)
        assert executable in (0,1)
        mask=number(2)
        assert mask<=0o777
        mode=",".join(name for bit,name in BITS if mask & bit)
        records.append((path,kind,size,digest,bool(executable),mode))
    assert offset==len(blob)
    return records

with tempfile.TemporaryDirectory(prefix="r605b-oracle-") as folder:
    top = Path(folder)
    root = top / "root"
    root.mkdir()
    root.chmod(0o751)
    (root/"ü").mkdir()
    (root/"ü").chmod(0o750)
    for i, n in enumerate([0,1,63,64,65,65535,65536,65537,2_040_003]):
        p=root/"ü"/f"f{i}"
        p.write_bytes((b"appforge\x00\xff"* ((n+9)//10))[:n])
        p.chmod((0o640,0o751,0o600)[i%3])
    for name in ["\U00010000","\ue000","tab\tfile","line\nfile"]:
        (root/name).write_text(name, encoding="utf-8")
    (top/"external").write_bytes(b"OUTSIDE NOT PART OF INVENTORY")
    (root/"external-link").symlink_to(top/"external")
    (root/"directory-link").symlink_to("ü",target_is_directory=True)
    (root/"broken").symlink_to("does-not-exist")
    (root/"tricky-link").symlink_to("line\nwith\t, permissions=\u00fc)")
    expected=oracle(root)
    for workers in (1,2,4,8):
        actual=subprocess.check_output([exe,root,str(workers)],text=True).strip()
        assert actual==expected,(workers,actual,expected)
        wire=subprocess.check_output([exe,root,str(workers),"wire"])
        assert decode_wire(wire)==oracle(root,records=True),workers
    assert oracle(root)==expected
    (root/"unsupported").touch()
    (root/"unsupported").unlink()
    os.mkfifo(root/"unsupported")
    assert subprocess.run([exe,root,"4"],capture_output=True).returncode!=0
    assert subprocess.run([exe,root,"4","wire"],capture_output=True).returncode!=0
    (root/"unsupported").unlink()
    fd=os.open(os.fsencode(root)+b"/bad-\xff",os.O_CREAT|os.O_WRONLY,0o600)
    os.close(fd)
    assert subprocess.run([exe,root,"4"],capture_output=True).returncode!=0
    assert subprocess.run([exe,root,"4","wire"],capture_output=True).returncode!=0
    os.unlink(os.fsencode(root)+b"/bad-\xff")
    alias=top/"alias"
    alias.symlink_to(root,target_is_directory=True)
    assert subprocess.run([exe,alias,"4"],capture_output=True).returncode!=0
    assert subprocess.run([exe,alias,"4","wire"],capture_output=True).returncode!=0
    assert subprocess.run([exe,root,"99"],capture_output=True).returncode!=0
    assert oracle(root)==expected
print("R605B_HOST_ORACLE=PASS WORKERS=1,2,4,8 SYMLINKS=NO_FOLLOW UTF16=PASS NEGATIVE=PASS")

print("R605C_FULL_WIRE_ORACLE=PASS ENTRY_PARITY=PASS UNICODE_AND_DELIMITERS=PASS NEGATIVE=PASS")
