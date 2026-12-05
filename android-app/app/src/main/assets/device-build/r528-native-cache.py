#!/usr/bin/env python3
"""Conservative on-device object cache for Expo Core/Fabric only.
Never imports .so, never skips linking, never stores failed compiler output.
Unknown invocations use the existing bounded compiler path unchanged."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import stat
import struct
import subprocess
import sys
import tempfile
import fcntl

CACHE = Path("/workspace/r528-native-cache")
LIMIT = 64 * 1024 * 1024
MAX_OBJECT = 8 * 1024 * 1024
MAX_PP = 96 * 1024 * 1024
# Foreground inner watchdogs remain in the launcher's outer process group.
TIMEOUT = ["timeout", "--foreground", "--kill-after=5s", "90s"]
BLOCKED = ("@", "-save-temps", "-fmodules", "-fmodule", "-fprofile", "-fplugin",
           "-Xclang", "-include-pch", "-ftime-trace", "-fcoverage", "-MJ", "-Wa,",
           "-Wp,", "-Xpreprocessor", "-Xassembler", "-fpass-plugin", "-gsplit-dwarf",
           "-flto", "-fdebug-compilation-dir", "-fdiagnostics-serialization-file",
           "-fmacro-prefix-map", "-fdebug-prefix-map", "-ffile-prefix-map", "-fembed-bitcode",
           "-foptimization-record", "-fsave-optimization-record", "-fthinlto", "--config", "-resource-dir=",
           "--serialize-diagnostics", "-fstack-usage", "-frecord-command-line")

def event(value):
    print("R528_NATIVE_OBJECT=" + value, flush=True)

def regular(p):
    try:
        return stat.S_ISREG(p.lstat().st_mode)
    except OSError:
        return False

def elf(p):
    if not regular(p) or not 64 <= p.stat().st_size <= MAX_OBJECT:
        return False
    with p.open("rb") as f:
        h = f.read(64)
    return h[:6] == b"\x7fELF\x02\x01" and struct.unpack_from("<HH", h, 16) == (1, 183)

def parse(args):
    if len(args) < 4 or args.count("-c") != 1:
        return None
    if any(x.startswith(BLOCKED) for x in args[1:]):
        return None
    if args.count("-o") != 1 or args.count("-MF") != 1 or not os.path.isabs(args[0]):
        return None
    if ("-MD" in args) == ("-MMD" in args):
        return None
    if args.count("-MT") + args.count("-MQ") != 1:
        return None
    targets = [x for x in args if x.startswith("--target=")]
    if len(targets) != 1 or not targets[0].startswith(("--target=aarch64-none-linux-android","--target=aarch64-linux-android")):
        return None
    srcs = [x for x in args[1:] if x.endswith((".cpp",".cxx",".cc",".C"))]
    if len(srcs) != 1:
        return None
    source=Path(srcs[0]).resolve()
    core=Path("/workspace/source/node_modules/expo-modules-core")
    if not any(source.is_relative_to((core / part).resolve()) for part in ("android","common/cpp")):
        return None
    output=Path(args[args.index("-o")+1])
    dep=Path(args[args.index("-MF")+1])
    cwd=Path.cwd().resolve()
    if output.suffix != ".o" or dep.suffix != ".d":
        return None
    if any(not p.resolve().is_relative_to(cwd) or p.is_symlink() for p in (output,dep)):
        return None
    return source,output,dep

def hash_file(h,p,limit):
    size=p.stat().st_size
    if not 0 < size <= limit:
        raise ValueError("input limit")
    with p.open("rb") as f:
        for block in iter(lambda:f.read(131072),b""):
            h.update(block)

def atomic_copy(src,dst):
    fd,name=tempfile.mkstemp(prefix=".r528-",dir=str(dst.parent))
    try:
        with os.fdopen(fd,"wb") as out, src.open("rb") as inp:
            shutil.copyfileobj(inp,out,131072)
        os.replace(name,dst)
    finally:
        if os.path.exists(name):
            os.unlink(name)

def run(args):
    rc=subprocess.call(TIMEOUT+args)
    return rc if rc>=0 else 128-rc

def main(args):
    try:
        parsed=parse(args)
    except (OSError,ValueError,IndexError):
        parsed=None
    if parsed is None or not CACHE.is_dir() or CACHE.is_symlink():
        event("BYPASS")
        return run(args)
    source,output,dep=parsed
    try:
        with tempfile.TemporaryDirectory(prefix="r528-preprocess-") as tmp:
            pp=Path(tmp)/"source.ii"
            deps=Path(tmp)/"source.d"
            preprocess=args.copy()
            preprocess[preprocess.index("-c")]="-E"
            preprocess[preprocess.index("-o")+1]=str(pp)
            preprocess[preprocess.index("-MF")+1]=str(deps)
            # Include real headers, system headers, target macros and actual compiler argv.
            # On any preprocessing error, compile normally. Exact paths intentionally remain.
            result=subprocess.run(["timeout","--foreground","--kill-after=2s","20s"]+preprocess,
                                  stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
            if result.returncode or not regular(pp) or not regular(deps) or deps.stat().st_size>2*1024*1024:
                event("BYPASS_PREPROCESS")
                return run(args)
            h=hashlib.sha256()
            h.update(json.dumps(["r528-v1",str(Path.cwd()),args,
                                  sorted((k,v) for k,v in os.environ.items() if k not in ("_","SHLVL"))],
                                 ensure_ascii=True,separators=(",",":")).encode())
            hash_file(h,pp,MAX_PP)
            pre_digest=hashlib.sha256()
            hash_file(pre_digest,pp,MAX_PP)
            expected_pre=pre_digest.digest()
            # Dependency list is produced for the current invocation even on hits.
            # Reject inline assembler file inputs and explicit volatile compiler state.
            with pp.open("rb") as f:
                for line in f:
                    if b".incbin" in line or b"#pragma clang __debug" in line or b"__TIMESTAMP__" in line:
                        event("BYPASS_EXTERNAL_INPUT")
                        return run(args)
            key=h.hexdigest()
            entry=CACHE/key
            if elf(entry):
                try:
                    atomic_copy(entry,output)
                    atomic_copy(deps,dep)
                    event("HIT")
                    return 0
                except OSError:
                    output.unlink(missing_ok=True)
                    dep.unlink(missing_ok=True)
            event("MISS")
    except (OSError,ValueError,IndexError):
        event("BYPASS")
        return run(args)
    rc=run(args)
    if rc!=0 or not elf(output) or not regular(dep):
        return rc
    # Ensure the real compilation did not straddle a change to preprocessor inputs
    # (including expanded time macros). A mismatch disables publication.
    try:
        with tempfile.TemporaryDirectory(prefix="r528-recheck-") as tmp:
            pp=Path(tmp)/"source.ii"
            deps=Path(tmp)/"source.d"
            preprocess[preprocess.index("-o")+1]=str(pp)
            preprocess[preprocess.index("-MF")+1]=str(deps)
            result=subprocess.run(["timeout","--foreground","--kill-after=2s","20s"]+preprocess,
                                  stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
            if result.returncode or not regular(pp):
                event("BYPASS_CHANGED_INPUT")
                return rc
            after=hashlib.sha256()
            hash_file(after,pp,MAX_PP)
            if after.digest()!=expected_pre:
                event("BYPASS_CHANGED_INPUT")
                return rc
    except (OSError,ValueError,IndexError):
        event("BYPASS_CHANGED_INPUT")
        return rc
    # Lock only short cache publication, never compiler execution.
    try:
        with (CACHE/".r528-lock").open("a+b") as lock:
            fcntl.flock(lock,fcntl.LOCK_EX)
            used=sum(p.stat().st_size for p in CACHE.iterdir()
                     if len(p.name)==64 and regular(p))
            if not entry.exists() and used+output.stat().st_size<=LIMIT:
                atomic_copy(output,entry)
                event("STORED")
    except OSError:
        event("PRESERVED")
    return rc

if __name__=="__main__":
    sys.exit(main(sys.argv[1:]))
