"""Validate the AppForge report envelope and summarize reported evidence."""
import re
import sys
from pathlib import Path

MODULES = {
    "FAST_HTML": "html-output.apk",
    "LINUX_RUNTIME": "linux-runtime.txt",
    "ANDROID_CORE": "r88-output.apk",
    "NODE_WEB": "r88-output.html",
    "PYTHON_ANDROID": "r88-output.apk",
    "EXPO_REACT_NATIVE": "r88-output.apk",
    "WINDOWS_PORTABLE": "windows-portable.exe",
    "WINDOWS_NATIVE": "r88-output.exe",
    "RUST": "r88-output.wasm",
    "RUST_ANDROID_NDK": "r88-output.so",
}


def main(destination):
    raw = sys.stdin.buffer.read(1024 * 1024 + 1)
    lines = raw.decode("utf-8", errors="replace").splitlines()
    if (
        len(raw) > 1024 * 1024
        or not lines
        or lines[0] != "APPFORGE_R539_OFFLINE_EVIDENCE_V1"
        or lines[-1] != "APPFORGE_R539_OFFLINE_EVIDENCE_END"
    ):
        print("APP_REPORT_REQUIRED")
        print("AppForge Depolama ekranında R539 testini çalıştırıp rapor panodayken tekrar dene.")
        return 2

    with Path(destination).open("xb") as stream:
        stream.write(raw)
    print("module\tproject\tartifact\tbytes\tsha256\telapsed_ms\taab_bytes\taab_sha256")
    incomplete = False
    for module, filename in MODULES.items():
        rows = [line for line in lines if line.startswith(f"{module} PROJECT=")]
        timings = [line for line in lines if line.startswith(f"R99_FIXTURE_ELAPSED_MS={module} ")]
        digest = re.compile(
            rf"{module} PROJECT=PASS (?:(?:PACKED_ORIGINAL|ORIGINAL_SEAL)=PASS )?ARTIFACT={re.escape(filename)}"
            r" BYTES=([1-9][0-9]*) SHA256=([0-9a-f]{64})"
        )
        if module in {"ANDROID_CORE", "PYTHON_ANDROID", "EXPO_REACT_NATIVE"}:
            digest = re.compile(digest.pattern + r" AAB_BYTES=([1-9][0-9]*) AAB_SHA256=([0-9a-f]{64})")
        result = digest.fullmatch(rows[0]) if len(rows) == 1 else None
        elapsed = timings[0].rsplit(" ", 1)[-1] if len(timings) == 1 else ""
        if result and re.fullmatch(r"[0-9]+", elapsed):
            # Clipboard evidence is a device report, not independent proof.
            bundle = "\t".join(result.groups()[2:] or ("-", "-"))
            print(f"{module}\tAPP_REPORTED_BUILD_OK\t{filename}\t{result[1]}\t{result[2]}\t{elapsed}\t{bundle}")
        else:
            incomplete = True
            state = "APP_REPORTED_FAIL" if len(rows) == 1 and rows[0].startswith(f"{module} PROJECT=FAIL ") else "INCOMPLETE"
            print(f"{module}\t{state}\t-\t-\t-\t{elapsed}\t-\t-")
    print("PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN")
    return int(incomplete)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
