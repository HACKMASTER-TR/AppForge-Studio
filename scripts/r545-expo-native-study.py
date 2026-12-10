#!/usr/bin/env python3
"""Native Expo host research; artifact evidence only, no deployment or activation."""
import hashlib,json,pathlib,re,shutil,struct,sys,zipfile
LOCK="85159d872725b27e112e32dd51d4aacccb535e31135daf9eb74211dd1499b5d0"
HERMES=bytes.fromhex("c61fbc03c103191f")
def sha(p):
    h=hashlib.sha256()
    with p.open("rb") as f:
        for block in iter(lambda:f.read(1024*1024),b""):h.update(block)
    return h.hexdigest()
def check_lock(root):
    if sha(root/"package-lock.json")!=LOCK or (root/"node_modules/gensync").exists():
        raise ValueError("Unexpected npm closure")
def fixture(root,example):
    check_lock(root)
    package=json.loads((root/"package.json").read_text())
    package["main"]="index.js"
    (root/"package.json").write_text(json.dumps(package,indent=2)+"\n")
    config={"expo":{"name":"R545 Native Research","slug":"r545-native-research","version":"1.0.0",
        "jsEngine":"hermes","newArchEnabled":True,"android":{"package":"com.appforge.research.r545"},
        "plugins":["./withRustTurbo.cjs"]}}
    (root/"app.json").write_text(json.dumps(config,indent=2)+"\n")
    for name in ("Cargo.toml","Cargo.lock","withRustTurbo.cjs","App.js"):shutil.copyfile(example/name,root/name)
    for name in ("native","src"):shutil.copytree(example/name,root/name)
    (root/"index.js").write_text('import {registerRootComponent} from "expo";\nimport App from "./App";\nregisterRootComponent(App);\n')
    (root/"original-dependencies.json").write_text(json.dumps({k:package.get(k,{}) for k in ("dependencies","devDependencies","optionalDependencies","peerDependencies")},sort_keys=True))
def prebuild(root):
    check_lock(root)
    package=json.loads((root/"package.json").read_text())
    expected=json.loads((root/"original-dependencies.json").read_text())
    if any(package.get(k,{})!=v for k,v in expected.items()):
        raise ValueError("Expo prebuild changed dependency declarations; review required")
    android=root/"android"
    for name in ("RustTurboModule.h","RustTurboModule.cpp","OnLoad.cpp","CMakeLists.txt"):
        if sha(root/"native"/name)!=sha(android/"app/src/main/jni"/name):
            raise ValueError("Native binding mismatch "+name)
    if "APPFORGE_AUTHORED_RUST_TURBO" not in (android/"app/build.gradle").read_text():
        raise ValueError("Native registration missing")
    props=(android/"gradle.properties").read_text()
    if not re.search(r"(?m)^hermesEnabled=true\s*$",props):raise ValueError("Hermes not enabled")
    if re.search(r"(?m)^newArchEnabled=false\s*$",props):raise ValueError("New architecture disabled")
    wrapper=(android/"gradle/wrapper/gradle-wrapper.properties").read_text()
    match=re.search(r"gradle-(\d+\.\d+(?:\.\d+)?)-(?:bin|all)\.zip",wrapper)
    if not match:raise ValueError("Expected stable exact Gradle distribution")
    print("R545_NATIVE_PREBUILD=PASS GRADLE="+match.group(1))
def inspect(root,phase,out):
    check_lock(root)
    results={}
    for kind,glob in (("apk","**/outputs/apk/release/*.apk"),("aab","**/outputs/bundle/release/*.aab")):
        paths=list((root/"android/app/build").glob(glob))
        if len(paths)!=1:raise ValueError("Missing or ambiguous "+kind)
        p=paths[0]
        prefix="" if kind=="apk" else "base/"
        with zipfile.ZipFile(p) as z:
            if z.testzip() is not None:raise ValueError("Corrupt "+kind)
            names=set(z.namelist())
            libs={n for n in names if n.startswith(prefix+"lib/arm64-v8a/") and n.endswith(".so")}
            for name in ("libappforge_jsi.so","libappmodules.so","libhermes.so"):
                n=prefix+"lib/arm64-v8a/"+name
                if n not in libs:raise ValueError("Missing native lib "+n)
                with z.open(n) as f:head=f.read(64)
                if head[:6]!=b"\x7fELF\x02\x01" or struct.unpack_from("<H",head,18)[0]!=183:
                    raise ValueError("Expected ARM64 ELF "+n)
            bundle=prefix+"assets/index.android.bundle"
            with z.open(bundle) as f:
                if f.read(8)!=HERMES:raise ValueError("Expected Hermes bytecode")
            with z.open(prefix+"lib/arm64-v8a/libappforge_jsi.so") as f:
                if b"appforge_jsi_answer" not in f.read():raise ValueError("Rust export missing")
            results[kind]={"sha256":sha(p),"bytes":p.stat().st_size,"arm64Libraries":sorted(libs)}
    data={"phase":phase,"scope":"EXPO_NATIVE_HOST_RESEARCH","lockSha256":LOCK,"artifacts":results,
          "runtimeInvocation":"NOT_RUN","fullGradleStableAdmission":"PENDING","activation":"NO"}
    out.write_text(json.dumps(data,indent=2)+"\n")
    print("R545_NATIVE_ARTIFACTS=PASS PHASE="+phase+" RUNTIME_INVOCATION=NOT_RUN ACTIVATION=NO")
if __name__=="__main__":
    mode=sys.argv[1]
    if mode=="fixture":fixture(pathlib.Path(sys.argv[2]),pathlib.Path(sys.argv[3]))
    elif mode=="prebuild":prebuild(pathlib.Path(sys.argv[2]))
    elif mode=="inspect":inspect(pathlib.Path(sys.argv[2]),sys.argv[3],pathlib.Path(sys.argv[4]))
    else:raise SystemExit("Unknown mode")
