#!/usr/bin/env python3
"""R545 Expo Android JS/Hermes export evidence. Never publish or activate."""
import hashlib,json,pathlib,sys,tarfile
MAGIC=bytes.fromhex("c61fbc03c103191f")
MARKER="APPFORGE_R545_METRO_FIXTURE_20261210"
LOCK="85159d872725b27e112e32dd51d4aacccb535e31135daf9eb74211dd1499b5d0"
ARCHIVE="ed4454118b4c9321fded5da82e7ace6adf7248e8b947eecb76cfcf5bfd8fbf5c"
def digest(p):
    h=hashlib.sha256()
    with p.open("rb") as f:
        for chunk in iter(lambda:f.read(1024*1024),b""):h.update(chunk)
    return h.hexdigest()
def fixture(root):
    p=root/"package.json"
    data=json.loads(p.read_text())
    data["main"]="index.js"
    p.write_text(json.dumps(data,indent=2)+"\n")
    (root/"app.json").write_text(json.dumps({"expo":{"name":"AppForge R545 Research","slug":"appforge-r545-research","version":"1.0.0","jsEngine":"hermes","android":{"package":"com.appforge.research.r545"}}},indent=2)+"\n")
    (root/"index.js").write_text('import {registerRootComponent} from "expo";\nimport React from "react";\nimport {Text,View} from "react-native";\nimport {message} from "./fixture";\nfunction App(){return <View><Text>{message}</Text></View>;}\nregisterRootComponent(App);\n')
    (root/"fixture.ts").write_text('export const message: string = "'+MARKER+'";\n')
    if digest(root/"package-lock.json")!=LOCK:raise ValueError("Lock changed")
def verify(root,js,hbc,out):
    if digest(root/"package-lock.json")!=LOCK:raise ValueError("Lock changed")
    if (root/"node_modules/gensync").exists():raise ValueError("Unexpected beta")
    archive=root/"vendor/babel-core-7.29.17-appforge.1.tgz"
    if digest(archive)!=ARCHIVE:raise ValueError("Derived archive mismatch")
    def collect(folder,bytecode):
        matches=[]
        maps=[]
        for p in sorted(folder.rglob("*")):
            if p.is_symlink():raise ValueError("Unexpected output symlink")
            if not p.is_file():continue
            if p.suffix==".map":
                obj=json.loads(p.read_text())
                if obj.get("version")!=3:raise ValueError("Unexpected sourcemap")
                maps.append({"path":str(p.relative_to(folder)),"sha256":digest(p),"bytes":p.stat().st_size})
            with p.open("rb") as f:header=f.read(8)
            if bytecode and header==MAGIC:
                matches.append(p)
            elif not bytecode and p.suffix in (".js",".bundle") and MARKER.encode() in p.read_bytes():
                matches.append(p)
        if len(matches)!=1 or not maps:raise ValueError("Missing or ambiguous JS/Hermes bundle or source map")
        p=matches[0]
        return {"path":str(p.relative_to(folder)),"bytes":p.stat().st_size,"sha256":digest(p),"maps":maps}
    licenses=[]
    with tarfile.open(archive,"r:gz") as tar:
        for member in tar:
            name=member.name
            if name in ("package/LICENSE","package/LICENSE.md","package/LICENSE.txt","package/APPFORGE-RESEARCH-NOTICE.txt"):
                if not member.isfile() or member.size>256*1024:raise ValueError("Invalid license evidence")
                data=tar.extractfile(member).read()
                target=out.parent/("license-"+pathlib.PurePosixPath(name).name)
                target.write_bytes(data)
                licenses.append({"path":name,"sha256":digest(target)})
    if len(licenses)<2:raise ValueError("Missing upstream license or derived notice")
    report={"scope":"EXPO_ANDROID_EXPORT_HOST_RESEARCH","metro":collect(js,False),"hermes":collect(hbc,True),
            "lockSha256":LOCK,"derivedArchiveSha256":ARCHIVE,"licenses":licenses,
            "licenseAdmission":"PENDING","nativeBuild":"NOT_RUN","physicalAcceptance":"NOT_RUN","activation":"NO"}
    out.write_text(json.dumps(report,indent=2)+"\n")
    print("R545_METRO_ANDROID_EXPORT=PASS R545_HERMES_BYTECODE=PASS NATIVE_BUILD=NOT_RUN ACTIVATION=NO")
if __name__=="__main__":
    if sys.argv[1]=="fixture" and len(sys.argv)==3:fixture(pathlib.Path(sys.argv[2]))
    elif sys.argv[1]=="verify" and len(sys.argv)==6:verify(*map(pathlib.Path,sys.argv[2:]))
    else:raise SystemExit("usage: fixture ROOT | verify ROOT JS_EXPORT HERMES_EXPORT REPORT")
