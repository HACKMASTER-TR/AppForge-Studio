#!/data/data/com.termux/files/usr/bin/bash
# Collect explicitly exported Android-side evidence. Only reviewed local
# fixture drivers are executed. This never installs or replaces an APK.
set -euo pipefail
repo=$(cd -- "$(dirname -- "$0")/../.." && pwd)
exports=$(realpath "${1:?R538D/fixture export directory required}")
out=$(realpath -m "${2:?new report directory required}")
[[ -d "$exports" ]]
mkdir -- "$out"
python3 "$repo/scripts/r539-dependency-inventory.py" > "$out/source-inventory.json"
git -C "$repo" rev-parse HEAD > "$out/source-sha.txt"
{
  uname -m
  getprop ro.product.cpu.abilist
  getprop ro.build.version.sdk
  df -k "$out"
} > "$out/device-inventory.txt"

if [[ -f "$exports/r538d.log" ]]; then
  cp -- "$exports/r538d.log" "$out/r538d.log"
else
  printf '%s\n' 'USER_REPORTED: LIBUNWIND=PASS CLANG21_COMPILE=PASS NDK_LINK=PASS ELF64 AArch64 DYN EXIT_CODE=0' \
    'Scope: compiler/linker probe only. Raw device log not supplied.' > "$out/r538d-user-reported.txt"
fi

if command -v apksigner >/dev/null &&
   [[ -f "$exports/original.apk" && -f "$exports/r539.apk" ]]; then
  for name in original r539; do
    if apksigner verify --print-certs "$exports/$name.apk" > "$out/$name-signing.txt" 2>&1; then
      sha256sum "$exports/$name.apk" >> "$out/$name-signing.txt"
    else
      printf '%s\n' 'APK_VERIFICATION_FAILED' >> "$out/$name-signing.txt"
    fi
  done
else
  printf '%s\n' 'SIGNATURE_CHECK=NOT_RUN' > "$out/signature-status.txt"
fi

printf 'module\tdriver\tartifact\n' > "$out/matrix.tsv"
for module in FAST_HTML LINUX_RUNTIME ANDROID_CORE NODE_WEB PYTHON_ANDROID EXPO_REACT_NATIVE WINDOWS_PORTABLE WINDOWS_NATIVE RUST RUST_ANDROID_NDK; do
  fixture="$exports/$module"
  if [[ ! -x "$fixture/run" ]]; then
    printf '%s\tNOT_RUN\tMISSING_DRIVER\n' "$module" >> "$out/matrix.tsv"
    continue
  fi
  mkdir -- "$out/$module"
  # Each trusted driver runs the real fixture or gathers the corresponding
  # in-app run via the app's export flow. It supplies artifact/runtime evidence.
  if (cd -- "$fixture" && APPFORGE_DEVICE_OFFLINE=1 ./run "$out/$module") > "$out/$module.log" 2>&1; then
    printf '%s\tEXIT_0_REVIEW_REQUIRED\tSEE_EVIDENCE\n' "$module" >> "$out/matrix.tsv"
  else
    result=$?
    printf '%s\tEXIT_%s\tSEE_LOG\n' "$module" "$result" >> "$out/matrix.tsv"
  fi
done
(cd -- "$out" && find . -type f ! -name SHA256SUMS -print0 | sort -z | xargs -0 sha256sum) > "$out/SHA256SUMS"
cat -- "$out/matrix.tsv"
