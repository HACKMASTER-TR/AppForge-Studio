#!/usr/bin/env python3
"""Inventory an exact fixture's generated AAR; never signs or publishes a module."""
import hashlib
import json
import pathlib
import struct
import subprocess
import sys
import zipfile

def sha(data):
    return hashlib.sha256(data).hexdigest()

def validate_elf(data):
    if len(data) < 64 or data[:6] != b"\x7fELF\x02\x01":
        raise ValueError("not a little-endian ELF64")
    if struct.unpack_from("<HH", data, 16) != (3, 183):
        raise ValueError("not an AArch64 shared ELF")

def main():
    work, out, readelf = map(pathlib.Path, sys.argv[1:])
    core = work / "node_modules/expo-modules-core"
    aars = sorted((core / "android/build/outputs/aar").glob("*debug.aar"))
    if len(aars) != 1:
        raise RuntimeError("exactly one debug AAR required")
    aar = aars[0].read_bytes()
    records = []
    with zipfile.ZipFile(aars[0]) as z:
        names = z.namelist()
        if len(names) != len(set(names)):
            raise ValueError("duplicate AAR entries")
        native = sorted(n for n in names if n.startswith("jni/") and n.endswith(".so"))
        if not native or "jni/arm64-v8a/libexpo-modules-core.so" not in native:
            raise ValueError("Expo Core ARM64 shared library missing")
        for n in native:
            parts = pathlib.PurePosixPath(n).parts
            if len(parts) != 3 or parts[1] != "arm64-v8a" or not parts[2].startswith("lib") or parts[2].count(".") != 1:
                raise ValueError("unexpected ABI or library name")
            data = z.read(n)
            validate_elf(data)
            dest = out / parts[2]
            if dest.exists():
                raise ValueError("duplicate library")
            dest.write_bytes(data)
            dynamic = subprocess.check_output([str(readelf), "-d", str(dest)], text=True)
            records.append({"name":parts[2],"sha256":sha(data),"bytes":len(data),
                            "needed":[line.strip() for line in dynamic.splitlines() if "(NEEDED)" in line]})
    (out/"expo-modules-core-debug.aar").write_bytes(aar)
    manifest = {"schemaVersion":1,"status":"UNVERIFIED_CANDIDATE_ONLY","expo":"54.0.22",
                "reactNative":"0.81.5","expoModulesCore":"3.0.24","ndk":"27.1.12297006",
                "cmakeRequested":"3.22.1","variant":"debug","abi":"arm64-v8a",
                "newArchitectureRequested":True,"hermesRequested":True,
                "lockSha256":sha((work/"package-lock.json").read_bytes()),
                "aarSha256":sha(aar),"libraries":records,
                "requiredBeforeActivation":["actual CMake flags and API/STL/Prefab ABI match",
                    "source and header closure verification","trusted signed module manifest",
                    "physical offline JSI and TurboModule runtime acceptance"]}
    (out/"candidate.json").write_text(json.dumps(manifest,indent=2)+"\n")
    print("R523_CANDIDATE_INVENTORY=PASS ACTIVATION=BLOCKED")

if __name__ == "__main__":
    main()
