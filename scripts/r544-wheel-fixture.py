"""Original two-wheel fixture, no PyPI network or build backend.
Both wheels are pure Python with a pinned transitive dependency.
"""
import base64,csv,hashlib,io,pathlib,zipfile
def wheel(root,name,version,source,requires=None):
    stem=name+"-"+version
    dist=stem+".dist-info/"
    entries={
        name+"/__init__.py":source.encode(),
        dist+"METADATA":("Metadata-Version: 2.1\nName: "+name+"\nVersion: "+version+"\n"+("Requires-Dist: "+requires+"\n" if requires else "")+"\n").encode(),
        dist+"WHEEL":b"Wheel-Version: 1.0\nGenerator: appforge-r544-fixture\nRoot-Is-Purelib: true\nTag: py3-none-any\n"}
    record=io.StringIO(newline="")
    writer=csv.writer(record,lineterminator="\n")
    for path,body in sorted(entries.items()):
        writer.writerow([path,"sha256="+base64.urlsafe_b64encode(hashlib.sha256(body).digest()).decode().rstrip("="),len(body)])
    writer.writerow([dist+"RECORD","",""])
    entries[dist+"RECORD"]=record.getvalue().encode()
    out=root/(stem+"-py3-none-any.whl")
    with zipfile.ZipFile(out,"x",compression=zipfile.ZIP_DEFLATED) as z:
        for path,body in sorted(entries.items()):
            info=zipfile.ZipInfo(path,(2026,1,1,0,0,0));info.compress_type=zipfile.ZIP_DEFLATED
            z.writestr(info,body)
    return hashlib.sha256(out.read_bytes()).hexdigest()
def fixture(root):
    root.mkdir()
    dep=wheel(root,"appforge_r544_dep","1.0","MARKER = 'APPFORGE_R544_WHEEL_DEP_42'\n")
    top=wheel(root,"appforge_r544_top","1.0","from appforge_r544_dep import MARKER\n","appforge-r544-dep == 1.0")
    return "appforge-r544-dep==1.0 --hash=sha256:"+dep+"\nappforge-r544-top==1.0 --hash=sha256:"+top+"\n"
def inspect_archive(path,prefix):
    # Chaquopy packages requirements as nested ZIPs in assets/chaquopy.
    # Check both imports exist in actual packaged bytecode/source, not only logs.
    names=set()
    with zipfile.ZipFile(path) as outer:
        for item in outer.infolist():
            if not item.filename.startswith(prefix+"assets/chaquopy/") or item.file_size>128*1024*1024:
                continue
            if item.filename.endswith((".imy",".zip")):
                data=io.BytesIO(outer.read(item))
                if zipfile.is_zipfile(data):
                    with zipfile.ZipFile(data) as inner:names.update(inner.namelist())
            else:names.add(item.filename)
    for module in ("appforge_r544_dep","appforge_r544_top"):
        assert any(module+"/__init__." in name for name in names),(module,sorted(names)[:30])
