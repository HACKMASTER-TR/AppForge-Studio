#!/usr/bin/env python3
"""Capture actual CMake compile evidence for an SDK54 candidate, not an activation grant."""
import hashlib
import json
import pathlib
import re
import shlex
import subprocess
import sys

def sha_file(path):
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(131072), b""):
            h.update(chunk)
    return h.hexdigest()

def normalized(value, roots):
    for old, new in roots:
        value = value.replace(str(old), new)
    return value

def inventory(commands, roots, expected_core):
    records = []
    for entry in commands:
        source = pathlib.Path(entry["file"])
        directory = pathlib.Path(entry["directory"])
        if not source.is_absolute():
            source = directory / source
        source = source.resolve(strict=True)
        if not source.is_relative_to(expected_core):
            raise ValueError("unexpected source outside exact Expo Core package")
        if source.suffix not in (".c", ".cc", ".cpp", ".cxx", ".C"):
            raise ValueError("unexpected translation unit")
        args = entry.get("arguments")
        if args is None:
            args = shlex.split(entry["command"])
        if not isinstance(args, list) or not all(isinstance(x, str) for x in args):
            raise ValueError("invalid compiler command")
        targets = [x for x in args if x.startswith("--target=")]
        if len(targets) != 1 or not re.fullmatch(r"--target=aarch64(?:-none)?-linux-android[0-9]+", targets[0]):
            raise ValueError("unverified Android ARM64 compile target")
        if "-c" not in args:
            raise ValueError("noncompile command")
        records.append({"source":str(source.relative_to(expected_core)),
                        "sha256":sha_file(source),
                        "target":targets[0],
                        "arguments":[normalized(x,roots) for x in args]})
    if not records or not any(r["source"].endswith("ExpoViewShadowNode.cpp") for r in records) or not any(r["source"].endswith("ExpoViewEventEmitter.cpp") for r in records):
        raise ValueError("expected Fabric translation units missing")
    if len({r["source"] for r in records}) != len(records):
        raise ValueError("duplicate translation unit")
    return sorted(records, key=lambda r:r["source"])

def main():
    work, out = (pathlib.Path(x).resolve(strict=True) for x in sys.argv[1:3])
    clang, cmake = (pathlib.Path(x).absolute() for x in sys.argv[3:])
    core = (work/"node_modules/expo-modules-core").resolve(strict=True)
    manifest = json.loads((out/"candidate.json").read_text())
    if manifest.get("status") != "UNVERIFIED_CANDIDATE_ONLY":
        raise ValueError("not an R523 candidate")
    # AGP normally writes one compile database in the module's arm64-v8a CMake directory.
    databases = [p for p in (core/"android").rglob("compile_commands.json")
                 if "arm64-v8a" in p.parts and "Debug" in p.parts]
    if len(databases) != 1:
        raise ValueError("exactly one Debug ARM64 compile database required: "+str(len(databases)))
    db = databases[0]
    cache = db.parent/"CMakeCache.txt"
    if not cache.is_file():
        raise ValueError("CMakeCache missing")
    # Normalize only actual known root paths, retain every argument in its original order.
    ndk = clang.parents[5]
    if ndk.name != "27.1.12297006" or ndk.parent.name != "ndk":
        raise ValueError("unexpected NDK toolchain path")
    sdk = ndk.parents[1]
    roots = sorted([(work,"$PROJECT"),(ndk,"$NDK"),(sdk,"$SDK"),
                    (pathlib.Path.home()/".gradle","$GRADLE_HOME")],key=lambda r:-len(str(r[0])))
    records = inventory(json.loads(db.read_text()),roots,core)
    actual = {}
    for line in cache.read_text().splitlines():
        match = re.match(r"^(ANDROID_ABI|ANDROID_PLATFORM|ANDROID_STL|CMAKE_ANDROID_ARCH_ABI|CMAKE_ANDROID_NDK|CMAKE_BUILD_TYPE|CMAKE_CXX_COMPILER|CMAKE_CXX_FLAGS|CMAKE_CXX_FLAGS_DEBUG|CMAKE_MAKE_PROGRAM|CMAKE_SYSTEM_VERSION):[^=]+=(.*)$",line)
        if match:
            actual[match[1]]=normalized(match[2],roots)
    if actual.get("ANDROID_ABI",actual.get("CMAKE_ANDROID_ARCH_ABI")) != "arm64-v8a":
        raise ValueError("CMake ABI mismatch")
    if actual.get("CMAKE_BUILD_TYPE") != "Debug":
        raise ValueError("CMake build type mismatch")
    actual_compiler=actual.get("CMAKE_CXX_COMPILER","")
    if actual_compiler not in {normalized(str(clang),roots), normalized(str(clang.resolve(strict=True)),roots)}:
        # The official NDK clang++ is commonly a symlink to clang.
        raise ValueError("CMake compiler not the specified NDK compiler")
    evidence={"schemaVersion":1,"status":"CANDIDATE_EVIDENCE_ONLY",
              "compilerVersion":subprocess.check_output([str(clang),"--version"],text=True).strip(),
              "cmakeVersion":subprocess.check_output([str(cmake),"--version"],text=True).splitlines()[0],
              "compilerSha256":sha_file(clang),
              "cmakeSha256":sha_file(cmake),
              "cmakeCache":actual,"translationUnits":records,
              "candidateManifestSha256":sha_file(out/"candidate.json"),
              "limitations":["Not a full transitive header digest or Prefab ABI proof",
                             "Not proof of physical runtime acceptance or reproducible binary equality",
                             "Never grants permission to import or share cached native output"]}
    payload=json.dumps(evidence,sort_keys=True,indent=2)+"\n"
    (out/"compile-evidence.json").write_text(payload)
    (out/"compile-evidence.sha256").write_text(hashlib.sha256(payload.encode()).hexdigest()+"\n")
    print("R524_COMPILE_EVIDENCE=PASS TRANSLATION_UNITS="+str(len(records))+" ACTIVATION=BLOCKED")

if __name__ == "__main__":
    main()
