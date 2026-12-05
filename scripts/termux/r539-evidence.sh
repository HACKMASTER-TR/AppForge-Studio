#!/data/data/com.termux/files/usr/bin/bash
# Import the fixed-project report exported by AppForge through Android's clipboard.
set -euo pipefail
repo=$(cd -- "$(dirname -- "$0")/../.." && pwd)
out=$(realpath -m "${1:?new report directory required}")
mkdir -- "$out"
python3 "$repo/scripts/r539-dependency-inventory.py" > "$out/source-inventory.json"
git -C "$repo" rev-parse HEAD > "$out/source-sha.txt"
{
  uname -m
  getprop ro.product.cpu.abilist
  getprop ro.build.version.sdk
  df -k "$out"
} > "$out/device-inventory.txt"

status=0
termux-clipboard-get | python3 "$repo/scripts/termux/r539-import-report.py" "$out/app-report.txt" > "$out/matrix.tsv" || status=$?
(
  cd -- "$out"
  files=(matrix.tsv source-sha.txt source-inventory.json device-inventory.txt)
  [[ ! -f app-report.txt ]] || files+=(app-report.txt)
  sha256sum "${files[@]}"
) > "$out/SHA256SUMS"
summary="$(cat "$out/matrix.tsv")"
message="$(printf '%s\n\nRapor: %s\nÇıkış kodu: %s\n' "$summary" "$out" "$status")"
printf '%s\n' "$message"
# Preserve the original clipboard on bad input so the command can be retried.
if [[ "$status" != 2 ]]; then printf '%s\n' "$message" | termux-clipboard-set; fi
exit "$status"
