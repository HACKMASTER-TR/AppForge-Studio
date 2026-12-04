#!/bin/sh
# Compiler launcher for one known Expo Fabric translation unit. No altered flags.
set -eu
target=/workspace/source/node_modules/expo-modules-core/common/cpp/fabric/ExpoViewShadowNode.cpp
matched=0
compile=0
for arg do
    [ "$arg" != "$target" ] || matched=1
    [ "$arg" != -c ] || compile=1
done
if [ "$matched" != 1 ] || [ "$compile" != 1 ]; then exec "$@"; fi
umask 077
capture=$(mktemp /tmp/r519-clang.XXXXXXXX)
trap 'rm -f -- "$capture"' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
rc=0
"$@" >"$capture" 2>&1 || rc=$?
if [ "$rc" = 0 ]; then cat "$capture"; exit 0; fi
cat "$capture" >&2
if [ "$rc" != 139 ] && ! grep -Fq 'clang frontend command failed with exit code 139' "$capture"; then exit "$rc"; fi
event() {
    printf '%s\n' "$1" >&2
    printf '%s\n' "$1" >> /workspace/r519-clang-events.log || true
}
event 'R519_CLANG_RETRY_START FILE=ExpoViewShadowNode.cpp REASON=139'
rc=0
"$@" >"$capture" 2>&1 || rc=$?
cat "$capture" >&2
if [ "$rc" = 0 ]; then
    event 'R519_CLANG_RETRY_PASS FILE=ExpoViewShadowNode.cpp'
else
    event "R519_CLANG_RETRY_FAILED FILE=ExpoViewShadowNode.cpp EXIT=$rc"
fi
exit "$rc"
