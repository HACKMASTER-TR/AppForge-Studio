#!/usr/bin/env bash
set -euo pipefail
repo=$(cd "$(dirname "$0")/.." && pwd)
helper="$repo/android-app/app/src/main/assets/device-build/r534a-stream-source.sh"
sh -n "$helper"
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/source/dir" "$T/source/node_modules" "$T/source/.git" "$T/old" "$T/new"
printf 'hello\n' > "$T/source/dir/a.txt"
printf 'ignored\n' > "$T/source/node_modules/x"
printf 'ignored\n' > "$T/source/.git/x"
chmod 755 "$T/source/dir/a.txt"
ln -s dir/a.txt "$T/source/link"
dd if=/dev/zero of="$T/source/large" bs=128K count=3 status=none
(cd "$T/source"; tar --exclude='./node_modules' --exclude='./.git' -cf "$T/old.tar" .)
tar -xf "$T/old.tar" -C "$T/old"
sh "$helper" "$T/source" "$T/new" --exclude='./node_modules' --exclude='./.git'
diff -r "$T/old" "$T/new"
test "$(stat -c '%a' "$T/new/dir/a.txt")" = 755
test "$(readlink "$T/new/link")" = dir/a.txt
mkdir "$T/bad"
if sh "$helper" "$T/source" "$T/bad" --definitely-invalid-tar-option >/dev/null 2>&1; then
  echo FAIL; exit 1
fi
echo 'R534A_STREAM_REFERENCE=PASS'
