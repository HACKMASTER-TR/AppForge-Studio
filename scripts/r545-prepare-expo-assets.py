#!/usr/bin/env python3
"""Prepare only the exact two verified CI artifacts for a future debug APK."""
import hashlib,pathlib,sys,shutil
PINS={
    "expo/package-lock.json": (245676,"85159d872725b27e112e32dd51d4aacccb535e31135daf9eb74211dd1499b5d0"),
    "expo/package.json": (241,"ee47b1972801d8d11b74a09f30ebd1e45ed1d9b045fe364673c8341e17ccb3c2"),
    "expo/provenance.json": (3647,"db89ed0125ee1ee13d4047cc2540405ff678f0d39231492e1e98b95d8725cf98"),
    "expo/vendor/babel-core-7.29.17-appforge.1.tgz": (192846,"ed4454118b4c9321fded5da82e7ace6adf7248e8b947eecb76cfcf5bfd8fbf5c"),
    "hermes/LICENSE": (1088,"da6d3703ed11cbe42bd212c725957c98da23cbff1998c05fa4b3d976d1a58e93"),
    "hermes/hermesc": (3777216,"65ea56af989daf47db511db8070ff032cae9ef33b7a1d89f0a55462c2e0a643e"),
    "hermes/source-pin.json": (648,"13e84dda0a1d59e9e3a56da53fc36dd783afb057183643a7bd45f26cc810afcf"),
}
def validate(path,size,digest):
    if path.is_symlink() or not path.is_file() or path.resolve(strict=True)!=path.absolute() or path.stat().st_size!=size:
        raise ValueError("invalid input "+str(path))
    if hashlib.sha256(path.read_bytes()).hexdigest()!=digest:raise ValueError("digest mismatch "+str(path))
def prepare(expo,hermes,out):
    roots={"expo":pathlib.Path(expo).absolute(),"hermes":pathlib.Path(hermes).absolute()}
    out=pathlib.Path(out).absolute()
    if out.exists() or out.is_symlink() or out.parent.resolve(strict=True)!=out.parent:raise ValueError("new destination required")
    for key,root in roots.items():
        if root.resolve(strict=True)!=root or not root.is_dir():raise ValueError("unsafe source")
        expected={p.split("/",1)[1] for p in PINS if p.startswith(key+"/")}
        paths=list(root.rglob("*"))
        if any(p.is_symlink() or not (p.is_file() or p.is_dir()) for p in paths):raise ValueError("unsafe entry")
        if {p.relative_to(root).as_posix() for p in paths if p.is_file()}!=expected:raise ValueError("unexpected source inventory")
    for name,(n,h) in PINS.items():
        key,rel=name.split("/",1);validate(roots[key]/rel,n,h)
    out.mkdir()
    for name,(n,h) in PINS.items():
        key,rel=name.split("/",1);p=out/name;p.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(roots[key]/rel,p);validate(p,n,h)
    print("R545_EXPO_DEBUG_ASSET_PREPARATION=PASS files="+str(len(PINS))+" bytes="+str(sum(n for n,h in PINS.values()))+" APK_BUILT=NO")
if __name__=="__main__":
    if len(sys.argv)!=4:raise SystemExit("usage: prepare-expo-assets EXPO_ARTIFACT HERMES_ARTIFACT NEW_ASSET_DIRECTORY")
    prepare(*sys.argv[1:])
