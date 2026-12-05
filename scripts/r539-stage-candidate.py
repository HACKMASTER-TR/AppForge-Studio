#!/usr/bin/env python3
"""Stage verified R539 archives as local, content-addressed R2 objects."""
import argparse
import hashlib
import json
import pathlib
import re
import shutil

REPO = pathlib.Path(__file__).resolve().parent.parent
ASSETS = REPO / "android-app/app/src/main/assets/device-build"


def sha256(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def pins():
    node_script = (ASSETS / "install-node-module.sh").read_text()
    version = re.search(r"^VERSION=([0-9.]+)$", node_script, re.M)[1]
    for architecture, digest in re.findall(r"ARCH=(arm64|x64); SHA=([0-9a-f]{64})", node_script):
        name = f"node-v{version}-linux-{architecture}.tar.xz"
        yield dict(file=name, sha256=digest, url=f"https://nodejs.org/dist/v{version}/{name}")
    npm_script = (ASSETS / "r539-node-npm.sh").read_text()
    npm_version = re.search(r"^APPFORGE_NPM_VERSION=([0-9.]+)$", npm_script, re.M)[1]
    npm_digest = re.search(r"^APPFORGE_NPM_SHA256=([0-9a-f]{64})$", npm_script, re.M)[1]
    npm_name = f"npm-{npm_version}.tgz"
    yield dict(file=npm_name, sha256=npm_digest, url=f"https://registry.npmjs.org/npm/-/{npm_name}")
    yield from json.loads((ASSETS / "rust-toolchain-v1.json").read_text())["artifacts"]
    for platform in ("android", "windows"):
        yield json.loads((ASSETS / f"rust-{platform}-target-v1.json").read_text())["artifact"]
    google = REPO / "quality/acceptance/r539-upstream-archives.json"
    yield from json.loads(google.read_text())["archives"]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("archives", type=pathlib.Path)
    parser.add_argument("output", type=pathlib.Path)
    parser.add_argument("--resume", action="store_true",
                        help="reuse existing content-addressed objects after re-verifying them")
    args = parser.parse_args()
    if args.resume and (not args.output.is_dir() or args.output.is_symlink()):
        raise ValueError("Resume requires an existing local staging directory")

    # Verify the entire input set before writing an object or manifest.
    verified = {}
    sources = {}
    for record in pins():
        name = record["file"]
        digest = record["sha256"]
        if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._+-]*", name) or not re.fullmatch(r"[0-9a-f]{64}", digest):
            raise ValueError("Invalid candidate archive pin")
        key = f"objects/sha256/{digest[:2]}/{digest}"
        source = args.archives / name
        if args.resume and not source.exists():
            source = args.output / key
        if not source.is_file() or source.is_symlink() or sha256(source) != digest:
            raise ValueError(f"Missing or invalid pinned archive: {name}")
        if "bytes" in record and source.stat().st_size != record["bytes"]:
            raise ValueError(f"Size mismatch: {source.name}")
        previous = verified.get(digest)
        if previous and previous["file"] != name:
            raise ValueError(f"Conflicting names for digest: {digest}")
        sources[digest] = source
        verified[digest] = dict(file=name, sha256=digest, bytes=source.stat().st_size,
                                upstream=record["url"], key=key)

    if not args.resume:
        args.output.mkdir(parents=True, exist_ok=False)
    for record in verified.values():
        dest = args.output / record["key"]
        dest.parent.mkdir(parents=True, exist_ok=True)
        if dest.is_symlink() or dest.resolve() != args.output.resolve() / record["key"]:
            raise ValueError(f"Invalid staging path: {dest}")
        if not dest.exists():
            shutil.copyfile(sources[record["sha256"]], dest)
        if sha256(dest) != record["sha256"]:
            raise ValueError(f"Staged archive verification failed: {record['file']}")
    manifest = dict(schemaVersion=1, scope="R539 verified toolchain candidate and reference archives",
                    productionEligible=False, installerManifest=False,
                    objects=sorted(verified.values(), key=lambda row: row["key"]))
    temporary = args.output / "candidate-objects.json.tmp"
    with temporary.open("x") as stream:
        stream.write(json.dumps(manifest, indent=2) + "\n")
    temporary.replace(args.output / "candidate-objects.json")


if __name__ == "__main__":
    main()
