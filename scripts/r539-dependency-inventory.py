#!/usr/bin/env python3
"""Export what the checkout declares, including pinned transitive lock data."""
import csv
import hashlib
import json
import pathlib
import re
import subprocess

repo = pathlib.Path(__file__).resolve().parent.parent
assets = repo / "android-app/app/src/main/assets/device-build"
plan = repo / "android-app/app/src/main/java/com/appforge/studio/build/OfflineModulePlan.kt"
module_lines = [line for line in plan.read_text().splitlines() if "OfflineModuleSpec(OfflineModuleId." in line]
modules = {}
for line in module_lines:
    ids = re.findall(r"OfflineModuleId\.([A-Z_]+)", line)
    modules[ids[0]] = {"requires": ids[1:], "declaredVersions": re.findall(r'"([^"]*)"', line)[1]}
if len(modules) != 10 or any(dep not in modules for row in modules.values() for dep in row["requires"]):
    raise ValueError("Unexpected offline module graph")

def lock_files():
    paths = subprocess.check_output(["git", "ls-files", "-z"], cwd=repo).decode().split("\0")
    for name in paths:
        path = pathlib.PurePosixPath(name)
        if path.name in {"Cargo.lock", "gradle.lockfile"} or path.name.endswith("package-lock.json"):
            content = (repo / path).read_bytes()
            yield name, dict(sha256=hashlib.sha256(content).hexdigest(),
                             lock=json.loads(content) if path.name.endswith(".json") else content.decode())

packages = []
with (assets / "apt-module-packages-v1.tsv").open() as stream:
    for row in csv.reader(stream, delimiter="\t"):
        if row and not row[0].startswith("#"):
            module, host, package, version, architecture, digest, size, url, *dependencies = row
            packages.append(dict(module=module, host=host, name=package, version=version,
                                 architecture=architecture, sha256=digest, bytes=int(size),
                                 url=url, dependencies=dependencies))

manifest_names = ("verified-toolchain-sources-v4.json", "rust-toolchain-v1.json",
                  "rust-android-target-v1.json", "rust-windows-target-v1.json",
                  "rust-python-target-v1.json")
print(json.dumps(dict(schemaVersion=1, modules=modules, apt=packages,
                      locks=dict(lock_files()),
                      manifests={name: json.loads((assets / name).read_text()) for name in manifest_names},
                      scope="Source declarations only. Installed Maven, npm, wheel, and rootfs receipts require separate collection."),
                 indent=2))
