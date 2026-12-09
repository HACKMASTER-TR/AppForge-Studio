#!/usr/bin/env python3
"""R543 source audit. Never install, execute, or approve dependencies."""
import argparse
import base64
import concurrent.futures
import hashlib
import json
import pathlib
import re
import subprocess
import sys
import time
import tomllib
import urllib.parse
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
SEMVER = re.compile(r"^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-([0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*))?(?:\+[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?$")
SHA256 = re.compile(r"^[a-f0-9]{64}$")
NAME = re.compile(r"^(?:@[a-z0-9_.~-]+/)?[a-z0-9_.~-]+$", re.I)

def release_kind(version):
    match = SEMVER.fullmatch(version or "")
    if not match:
        return "UNCLASSIFIED"
    return "PRERELEASE" if match.group(4) else "STABLE_SEMVER"

def integrity_ok(value):
    if not isinstance(value, str):
        return False
    try:
        algorithm, encoded = value.split("-", 1)
        return algorithm == "sha512" and len(base64.b64decode(encoded, validate=True)) == 64
    except (ValueError, TypeError):
        return False

def registry_url(value):
    try:
        url = urllib.parse.urlsplit(value or "")
        return url.scheme == "https" and url.netloc == "registry.npmjs.org" and not url.query and not url.fragment and bool(url.path)
    except ValueError:
        return False

def npm_entries(lock):
    if lock.get("lockfileVersion") not in (2, 3) or not isinstance(lock.get("packages"), dict):
        raise ValueError("Unsupported npm lock schema")
    packages = lock["packages"]
    rows = []
    for path, item in sorted(packages.items()):
        if not path:
            continue
        name = item.get("name") or path.rsplit("node_modules/", 1)[-1]
        version = item.get("version", "")
        rows.append(dict(path=path, name=name, version=version, kind=release_kind(version),
                         source=item.get("resolved"), integrity=item.get("integrity"),
                         sourcePinValid=bool(NAME.fullmatch(name)) and registry_url(item.get("resolved")) and integrity_ok(item.get("integrity")),
                         license=item.get("license"), dev=item.get("dev", False),
                         optional=item.get("optional", False),
                         parentDeclarations=[
                             dict(path=parent or "(root)", section=section, range=details[section][name])
                             for parent, details in packages.items()
                             for section in ("dependencies", "optionalDependencies", "peerDependencies", "devDependencies")
                             if name in details.get(section, {})
                         ] if release_kind(version) != "STABLE_SEMVER" else []))
    return rows

def upstream(name, versions):
    """Registry metadata only. Latest stable means highest published SemVer,
    not a compatibility verdict or a change to a project lock."""
    if not NAME.fullmatch(name):
        return dict(name=name, status="INVALID_NAME")
    url = "https://registry.npmjs.org/" + urllib.parse.quote(name, safe="")
    for attempt in range(3):
        try:
            req = urllib.request.Request(url, headers={"Accept": "application/vnd.npm.install-v1+json", "User-Agent": "AppForge-R543-Audit/1"})
            with urllib.request.urlopen(req, timeout=25) as response:
                if not registry_url(response.geturl()):
                    raise ValueError("Registry redirect outside approved host")
                raw = response.read(24 * 1024 * 1024 + 1)
            if len(raw) > 24 * 1024 * 1024:
                raise ValueError("Metadata limit")
            obj = json.loads(raw)
            all_versions = obj["versions"]
            stable = [v for v in all_versions if release_kind(v) == "STABLE_SEMVER"]
            latest = max(stable, key=lambda v: tuple(map(int, v.split("+")[0].split(".")))) if stable else None
            def info(v):
                item = all_versions.get(v)
                if not isinstance(item, dict):
                    return None
                dist = item.get("dist", {})
                return dict(version=v, license=item.get("license"), integrity=dist.get("integrity"),
                            source=dist.get("tarball"), engines=item.get("engines"),
                            deprecated=item.get("deprecated"), dependencies=item.get("dependencies", {}),
                            peerDependencies=item.get("peerDependencies", {}))
            return dict(name=name, status="OBSERVED", latestTag=obj.get("dist-tags", {}).get("latest"),
                        latestStable=info(latest), pinned=[info(v) or dict(version=v, missing=True) for v in sorted(versions)])
        except (OSError, ValueError, KeyError, TypeError) as exc:
            if attempt == 2:
                return dict(name=name, status="UNVERIFIED", reason=type(exc).__name__)
            time.sleep(attempt + 1)

def audit(upstream_scope):
    inventory = json.loads(subprocess.check_output([sys.executable, str(ROOT / "scripts/r539-dependency-inventory.py")], cwd=ROOT))
    npm, cargo, gradle = {}, {}, {}
    targets = {}
    blockers = []
    for path, item in sorted(inventory["locks"].items()):
        lock = item["lock"]
        if path.endswith("package-lock.json"):
            rows = npm_entries(lock)
            npm[path] = dict(sha256=item["sha256"], packages=rows)
            direct = set()
            root = lock["packages"].get("", {})
            for section in ("dependencies", "devDependencies", "optionalDependencies"):
                direct.update(root.get(section, {}))
            for row in rows:
                if row["kind"] != "STABLE_SEMVER" or not row["sourcePinValid"] or not row["license"]:
                    blockers.append(dict(lock=path, package=row["path"], version=row["version"],
                                         kind=row["kind"], sourcePinValid=row["sourcePinValid"], license=row["license"]))
                if upstream_scope == "all" or (upstream_scope == "focused" and (row["name"] in direct or row["kind"] != "STABLE_SEMVER" or not row["license"])):
                    targets.setdefault(row["name"], set()).add(row["version"])
        elif path.endswith("Cargo.lock"):
            rows = tomllib.loads(lock).get("package", [])
            cargo[path] = dict(sha256=item["sha256"], packages=rows)
            for row in rows:
                source = row.get("source", "")
                if release_kind(row.get("version")) != "STABLE_SEMVER" or (source.startswith("registry+") and not SHA256.fullmatch(row.get("checksum", ""))):
                    blockers.append(dict(lock=path, package=row.get("name"), version=row.get("version"), kind="CARGO_REVIEW"))
        else:
            rows = [line for line in lock.splitlines() if line and not line.startswith("#")]
            gradle[path] = dict(sha256=item["sha256"], declarations=rows)
            for line in rows:
                if re.search(r"(?i)(?:alpha|beta|rc|snapshot|milestone|nightly|canary)[.-]?\d*", line.split("=",1)[0]):
                    blockers.append(dict(lock=path, package=line, kind="GRADLE_REVIEW"))
    apt = inventory["apt"]
    for row in apt:
        if not SHA256.fullmatch(row["sha256"]) or row["bytes"] <= 0:
            blockers.append(dict(package=row["name"], kind="APT_PIN_REVIEW"))
    # Debian revision / backport syntax is not SemVer. Inspect signed package
    # metadata and installed closure separately; never label ~ or -ubuntu beta.
    observations = []
    if targets:
        with concurrent.futures.ThreadPoolExecutor(max_workers=8) as pool:
            jobs = {pool.submit(upstream, n, v): n for n, v in targets.items()}
            observations = sorted((f.result() for f in concurrent.futures.as_completed(jobs)), key=lambda row: row["name"])
    rows = [row for lock in npm.values() for row in lock["packages"]]
    return dict(schemaVersion=1, scope="SOURCE_DECLARATIONS_ONLY", source=subprocess.check_output(["git","rev-parse","HEAD"], cwd=ROOT, text=True).strip(),
                modules=inventory["modules"], apt=apt, manifests=inventory["manifests"],
                npm=npm, cargo=cargo, gradle=gradle, blockers=blockers,
                upstreamScope=upstream_scope, upstream=observations,
                totals=dict(modules=len(inventory["modules"]), npmEntries=len(rows),
                            npmUniqueNameVersions=len({(r["name"],r["version"]) for r in rows}),
                            npmPrereleaseEntries=sum(r["kind"]=="PRERELEASE" for r in rows),
                            npmMissingLicense=sum(not r["license"] for r in rows), aptRows=len(apt),
                            cargoLocks=len(cargo), gradleLocks=len(gradle),
                            upstreamObserved=sum(r["status"]=="OBSERVED" for r in observations),
                            upstreamUnverified=sum(r["status"]!="OBSERVED" for r in observations)),
                sourceStableGate="BLOCKED" if blockers else "SOURCE_SCAN_ONLY",
                installedClosure="NOT_VERIFIED", fullLicenses="NOT_VERIFIED",
                artifactBytes="NOT_VERIFIED", physicalAcceptance="NOT_RUN", activation="NO")

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--upstream", choices=("none","focused","all"), default="none")
    parser.add_argument("--output", type=pathlib.Path, required=True)
    parser.add_argument("--require-stable-source", action="store_true")
    args = parser.parse_args()
    report = audit(args.upstream)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print(json.dumps({"totals":report["totals"], "sourceStableGate":report["sourceStableGate"],
                      "installedClosure":report["installedClosure"], "activation":"NO"}, sort_keys=True))
    if args.require_stable_source and (report["blockers"] or report["totals"]["upstreamUnverified"]):
        return 2
    return 0

if __name__ == "__main__":
    sys.exit(main())
