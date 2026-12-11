#!/bin/sh
# Candidate-only, read-only compiler compatibility check; no global installs.
set -eu
test "$#" -eq 1
BUNDLE="$1"
HERE="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
test "$(uname -m)" = aarch64
node "$HERE/r545-hermes-arm64-admit.cjs" verify "$BUNDLE"
getconf GNU_LIBC_VERSION
if [ "${APPFORGE_R540_TERMUX_CANDIDATE:-0}" = 1 ];then
  work="$(mktemp -d /opt/appforge-device/.r547-hermes-proof.XXXXXXXX)"
else
  work="$(mktemp -d)"
fi
trap 'rm -rf -- "$work"' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
cp "$BUNDLE/hermesc" "$work/hermesc"
chmod 700 "$work/hermesc"
printf '%s  %s\n' 65ea56af989daf47db511db8070ff032cae9ef33b7a1d89f0a55462c2e0a643e "$work/hermesc" | sha256sum -c -
ldd "$work/hermesc" > "$work/ldd.txt"
cat "$work/ldd.txt"
if grep -F 'not found' "$work/ldd.txt"; then exit 1; fi
cd "$work"
./hermesc -version
printf '%s\n' 'function sum(a,b){return a+b;} print("R545_HERMES_"+sum(19,23));' > fixture.js
./hermesc -emit-binary -out fixture.hbc fixture.js -O -output-source-map
printf '%s  fixture.hbc\n' 67ebb5678804115d6f7894e953c1c85443bdd78dd5b63915f21e48a2eb7df632 | sha256sum -c -
test -s fixture.hbc.map
echo R545_HERMES_GLIBC_SMOKE=PASS PHYSICAL_SCOPE_CALLER_MUST_VERIFY ACTIVATION=NO
