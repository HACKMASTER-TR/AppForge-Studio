#!/usr/bin/env python3
"""Read-only, standard-library verification of a full R541 diagnostic ZIP.
Not an execution result, trusted signature, or activation credential."""
import argparse
import hashlib
import os
import re
import stat
import sys
import zipfile

MAX_FILE = 1024**3
MAX_TOTAL = 4 * MAX_FILE
MAX_TEXT = 2 * 1024**2
SHA = r"[0-9a-f]{64}"
STAGE = r"stage-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"
OWNERS = {
    "FAST_HTML": ("html-output.apk",),
    "LINUX_RUNTIME": ("linux-runtime.txt",),
    "NODE_WEB": ("r88-output.html", "r541-node-android.apk"),
    "ANDROID_CORE": ("r88-output.apk", "r539-output.aab"),
    "PYTHON_ANDROID": ("r88-output.apk", "r539-output.aab"),
    "EXPO_REACT_NATIVE": ("r88-output.apk", "r539-output.aab"),
    "RUST": ("r88-output.wasm",),
    "RUST_ANDROID_NDK": ("r88-output.so", "r541-rust-jni.apk"),
    "WINDOWS_PORTABLE": ("windows-portable.exe",),
    "WINDOWS_NATIVE": ("r88-output.exe",),
}
ARTIFACTS = {f"{owner}/{name}" for owner, names in OWNERS.items() for name in names}
INPUTS = {"ROOT_" + owner for owner in OWNERS if owner not in ("FAST_HTML", "WINDOWS_PORTABLE")}
INPUTS |= {"HTML_APK", "HTML_AAB", "WINDOWS_HOST", "STUDIO_APK"}


def require(ok, reason):
    if not ok:
        raise ValueError(reason)


def fingerprint(f):
    s = os.fstat(f.fileno())
    return (s.st_dev, s.st_ino, s.st_size, s.st_mtime_ns, s.st_ctime_ns)


def open_regular(path):
    fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
    try:
        require(stat.S_ISREG(os.fstat(fd).st_mode), "NOT_REGULAR")
        return os.fdopen(fd, "rb")
    except BaseException:
        os.close(fd)
        raise


def digest(stream, expected):
    h = hashlib.sha256()
    size = 0
    while True:
        chunk = stream.read(1024 * 1024)
        if not chunk:
            break
        size += len(chunk)
        require(size <= expected, "SIZE_OVERFLOW")
        h.update(chunk)
    require(size == expected, "SIZE_MISMATCH")
    return h.hexdigest()


def inspect_report(report, expected_stage):
    rows = report.splitlines()
    require(report.endswith("\n") and "\r" not in report and "\x00" not in report, "REPORT_FORMAT")
    require(rows[0:1] == ["APPFORGE_R540_CANDIDATE_EVIDENCE_V1"] and
            rows[-1:] == ["APPFORGE_R540_CANDIDATE_EVIDENCE_END"], "REPORT_BOUNDARY")

    def one(prefix):
        values = [r[len(prefix):] for r in rows if r.startswith(prefix)]
        require(len(values) == 1, "REPORT_FIELD:" + prefix)
        return values[0]

    stage = one("R540_STAGE=")
    require(re.fullmatch(STAGE, stage) and (expected_stage is None or stage == expected_stage), "STAGE_MISMATCH")
    for prefix, value in (("R540_BUILD_MATRIX=", "PASS"), ("R541_INTEGRATION_BUILD=", "PASS"),
                          ("PHYSICAL_ARTIFACT_EXECUTION=", "NOT_RUN"), ("R540_STABLE_CLOSURE=", "NOT_VERIFIED"),
                          ("R540_ACTIVATION=", "NOT_AUTHORIZED")):
        require(one(prefix) == value, "REPORT_STATUS:" + prefix)
    inputs = {}
    input_rows = [r for r in rows if r.startswith("R540_INPUT_")]
    for row in input_rows:
        m = re.fullmatch(r"R540_INPUT_([A-Z_]+)=(" + SHA + ")", row)
        require(m and m[1] not in inputs, "INPUT_RECORD")
        inputs[m[1]] = m[2]
    require(set(inputs) == INPUTS and input_rows == sorted(input_rows), "INPUT_SET")
    outcomes = [r for r in rows if re.match(r"^[A-Z_]+ PROJECT=(PASS|FAIL)( |$)", r)]
    require(len(outcomes) == len(OWNERS), "PROJECT_COUNT")
    proof = {}
    for owner, names in OWNERS.items():
        line = one(owner + " PROJECT=")
        require(line.startswith("PASS "), "PROJECT_NOT_PASS:" + owner)
        m = re.search(r"(?:^| )ARTIFACT=([^ ]+) BYTES=([1-9][0-9]*) SHA256=(" + SHA + r")(?: |$)", line)
        require(m and m[1] == names[0], "PROJECT_ARTIFACT:" + owner)
        if owner not in ("FAST_HTML", "LINUX_RUNTIME", "WINDOWS_PORTABLE"):
            require(" ORIGINAL_SEAL=PASS " in line, "ORIGINAL_SEAL:" + owner)
        proof[owner + "/" + m[1]] = (int(m[2]), m[3])
        if "r539-output.aab" in names:
            m = re.search(r"(?:^| )AAB_BYTES=([1-9][0-9]*) AAB_SHA256=(" + SHA + r")(?: |$)", line)
            require(m, "AAB_PROOF:" + owner)
            proof[owner + "/r539-output.aab"] = (int(m[1]), m[2])
    integration = [r for r in rows if r.startswith("R541_INTEGRATION_ARTIFACT=")]
    require(len(integration) == 2, "INTEGRATION_COUNT")
    for path in ("NODE_WEB/r541-node-android.apk", "RUST_ANDROID_NDK/r541-rust-jni.apk"):
        value = one("R541_INTEGRATION_ARTIFACT=" + path + " ")
        m = re.fullmatch(r"BYTES=([1-9][0-9]*) SHA256=(" + SHA + ")", value)
        require(m, "INTEGRATION_PROOF:" + path)
        proof[path] = (int(m[1]), m[2])
    require(set(proof) == ARTIFACTS and all(0 < n <= MAX_FILE for n, _ in proof.values()), "PROOF_SET")
    require(sum(n for n, _ in proof.values()) <= MAX_TOTAL, "PROOF_SIZE")
    return stage, inputs, proof


def verify(path, studio=None, stage=None):
    with open_regular(path) as raw:
        initial = fingerprint(raw)
        require(0 < initial[2] <= MAX_TOTAL + 8 * 1024**2, "ZIP_SIZE")
        with zipfile.ZipFile(raw) as z:
            entries = z.infolist()
            names = [e.filename for e in entries]
            require(len(names) == 17 and set(names) == ARTIFACTS | {"build-evidence.txt", "SHA256SUMS"}, "ENTRY_SET")
            for e in entries:
                mode = e.external_attr >> 16
                require(e.orig_filename == e.filename and not e.is_dir() and
                        stat.S_IFMT(mode) in (0, stat.S_IFREG) and not e.flag_bits & 1 and
                        e.compress_type in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED), "ENTRY_TYPE")
            for name in ("build-evidence.txt", "SHA256SUMS"):
                require(0 < z.getinfo(name).file_size <= MAX_TEXT, "TEXT_SIZE")
            report = z.read("build-evidence.txt").decode("utf-8", errors="strict")
            stage_id, inputs, proof = inspect_report(report, stage)
            manifest = "".join(f"{proof[name][1]}  {name}\n" for name in sorted(proof)).encode()
            require(z.read("SHA256SUMS") == manifest, "MANIFEST_MISMATCH")
            for name, (length, sha) in sorted(proof.items()):
                require(z.getinfo(name).file_size == length, "ENTRY_SIZE:" + name)
                with z.open(name) as stream:
                    require(digest(stream, length) == sha, "ENTRY_HASH:" + name)
        raw.seek(0)
        archive_sha = digest(raw, initial[2])
        require(fingerprint(raw) == initial, "ARCHIVE_CHANGED")
    if studio is not None:
        with open_regular(studio) as f:
            before = fingerprint(f)
            require(0 < before[2] <= MAX_FILE, "STUDIO_SIZE")
            require(digest(f, before[2]) == inputs["STUDIO_APK"], "STUDIO_APK_MISMATCH")
            require(fingerprint(f) == before, "STUDIO_CHANGED")
    return stage_id, inputs, proof, archive_sha, initial[2]


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("archive")
    p.add_argument("--studio-apk", help="Exact signed Studio APK used on the device")
    p.add_argument("--stage")
    a = p.parse_args()
    try:
        stage, inputs, proof, sha, size = verify(a.archive, a.studio_apk, a.stage)
        print("=== R548 INDEPENDENT PHYSICAL EXPORT REVIEW ===")
        print("STAGE=" + stage)
        print("ARCHIVE_SHA256=" + sha)
        print("ARCHIVE_BYTES=" + str(size))
        print("STUDIO_APK_SHA256=" + inputs["STUDIO_APK"])
        print("STUDIO_APK_MATCH=" + ("PASS" if a.studio_apk else "NOT_CHECKED"))
        for path, (length, digest_value) in sorted(proof.items()):
            print(f"ARTIFACT={path} BYTES={length} SHA256={digest_value}")
        print("ARTIFACT_INTEGRITY=15/15")
        print("PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN")
        print("SIGNER_POLICY=NOT_CHECKED")
        print("ACTIVATION=NOT_AUTHORIZED")
        print("R548_EXPORT_REVIEW=PASS")
    except (OSError, ValueError, zipfile.BadZipFile, RuntimeError, OverflowError) as e:
        print("R548_EXPORT_REVIEW=FAIL")
        print("ERROR=" + str(e), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
