#!/usr/bin/env python3
"""Stage only the fixed R540 ARM64 delta. Never publish a release manifest."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
from urllib.parse import quote, urlsplit

ROOT = Path(__file__).resolve().parents[1]
BUCKET = "appforge-packages-staging"
CATALOG = ROOT / "quality/acceptance/r540-arm64-stage-plan.json"
REFERENCE = ROOT / "quality/acceptance/r539-staged-objects.json"
HOSTS = {"github.com", "nodejs.org", "registry.npmjs.org", "static.rust-lang.org"}
NAMES = {
    "OpenJDK17U-jdk_aarch64_linux_hotspot_17.0.21.1_2.tar.gz",
    "node-v26.14.0-linux-arm64.tar.xz", "npm-12.2.3.tgz",
    "rustc-1.100.1-aarch64-unknown-linux-gnu.tar.xz",
    "cargo-1.100.1-aarch64-unknown-linux-gnu.tar.xz",
    "rust-std-1.100.1-aarch64-unknown-linux-gnu.tar.xz",
    "rust-std-1.100.1-wasm32-unknown-unknown.tar.xz",
    "rust-std-1.100.1-aarch64-linux-android.tar.xz",
    "cmake-4.5.1-linux-aarch64.tar.gz", "ninja-linux-aarch64.zip",
}


def load_plan():
    plan = json.loads(CATALOG.read_text())
    reference = json.loads(REFERENCE.read_text())
    assert plan["schema"] == 1 and plan["bucket"] == BUCKET
    assert plan["productionEligible"] is False and plan["installerManifest"] is False
    rows = plan["objects"]
    assert len(rows) == len(NAMES) and {r["file"] for r in rows} == NAMES
    assert len({r["sha256"] for r in rows}) == len(rows)
    for r in rows:
        assert r in reference["objects"]
        digest = r["sha256"]
        assert re.fullmatch(r"[a-f0-9]{64}", digest)
        assert r["key"] == f"objects/sha256/{digest[:2]}/{digest}"
        assert type(r["bytes"]) is int and 0 < r["bytes"] <= 300_000_000
        u = urlsplit(r["upstream"])
        assert u.scheme == "https" and u.hostname in HOSTS
        assert not (u.username or u.password or u.query or u.fragment)
        assert u.port in (None, 443)
    return rows


def verify(path, row):
    if not path.is_file() or path.stat().st_size != row["bytes"]:
        raise ValueError("SIZE_MISMATCH")
    with path.open("rb") as f:
        if hashlib.file_digest(f, "sha256").hexdigest() != row["sha256"]:
            raise ValueError("SHA256_MISMATCH")


def curl(args, output, auth=None, timeout=900):
    # The bearer is passed through stdin, not command line or output.
    command = ["curl", "--disable", "--silent", "--show-error", "--proto", "=https",
               "--connect-timeout", "30", "--max-time", str(timeout),
               "--output", str(output), "--write-out", "%{http_code}"]
    config = None
    if auth is not None:
        assert re.fullmatch(r"[A-Za-z0-9_.-]+", auth)
        command += ["--config", "-"]
        config = 'header = "Authorization: Bearer ' + auth + '"\n'
    result = subprocess.run(command + args, input=config, text=True,
                            capture_output=True, check=False)
    if result.returncode or not re.fullmatch(r"[0-9]{3}", result.stdout):
        raise RuntimeError(f"CURL_FAILED_{result.returncode}")
    return int(result.stdout)


def stage(row, account, token, directory):
    archive = directory / "source"
    remote = directory / "remote"
    key = quote(row["key"], safe="")
    url = f"https://api.cloudflare.com/client/v4/accounts/{account}/r2/buckets/{BUCKET}/objects/{key}"
    status = curl(["--max-filesize", str(row["bytes"]), url], remote, token)
    if status == 200:
        verify(remote, row)
        return "REUSED_VERIFIED"
    if status != 404:
        raise RuntimeError(f"R2_READ_HTTP_{status}")
    status = curl(["--location", "--proto-redir", "=https", "--max-redirs", "5",
                   "--max-filesize", str(row["bytes"]), row["upstream"]], archive)
    if status != 200:
        raise RuntimeError(f"UPSTREAM_HTTP_{status}")
    verify(archive, row)
    # Only the hash-addressed staging key is writable. Never replace a known
    # existing object, never delete, and never upload unverified bytes.
    status = curl(["--request", "PUT", "--header", "Content-Type: application/octet-stream",
                   "--header", "If-None-Match: *", "--upload-file", str(archive), url],
                  directory / "put-response", token)
    if status not in (200, 201, 204, 412):
        raise RuntimeError(f"R2_PUT_HTTP_{status}")
    status = curl(["--max-filesize", str(row["bytes"]), url], remote, token)
    if status != 200:
        raise RuntimeError(f"R2_READBACK_HTTP_{status}")
    verify(remote, row)
    return "READBACK_VERIFIED"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--upload-staging", action="store_true")
    args = parser.parse_args()
    rows = load_plan()
    print(f"R540_PLAN_OBJECTS={len(rows)} BYTES={sum(r['bytes'] for r in rows)}", flush=True)
    if not args.upload_staging:
        return
    account = os.environ.get("CLOUDFLARE_ACCOUNT_ID", "")
    token = os.environ.get("CLOUDFLARE_API_TOKEN", "")
    if not re.fullmatch(r"[a-f0-9]{32}", account) or not token:
        raise SystemExit("R540_STAGING_CREDENTIALS_UNAVAILABLE")
    count = 0
    for row in rows:
        try:
            with tempfile.TemporaryDirectory(prefix="r540-object-") as tmp:
                state = stage(row, account, token, Path(tmp))
            print(f"R540_OBJECT={row['file']} STATE={state} SHA256={row['sha256']}", flush=True)
            count += 1
        except Exception as e:
            # Do not print URLs, token-bearing request config or response bodies.
            print(f"R540_OBJECT={row['file']} STATE=FAILED TYPE={type(e).__name__}", flush=True)
            if isinstance(e, (ValueError, RuntimeError)):
                print(str(e), flush=True)
            print(f"R540_REMOTE_VERIFIED={count}/{len(rows)}", flush=True)
            raise SystemExit(1)
    print(f"R540_REMOTE_VERIFIED={count}/{len(rows)} INSTALLER_MANIFEST=NO MAIN=UNCHANGED PRODUCTION=NO", flush=True)


if __name__ == "__main__":
    main()
