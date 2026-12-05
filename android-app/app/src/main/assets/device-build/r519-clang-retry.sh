#!/bin/sh
# R520: all C++ translation units of the two Expo Core targets.
# Only a confirmed frontend crash allows bounded replay; normal errors propagate.
set -eu
compile=0
source_file=
for arg do
    case "$arg" in
        -c) compile=1;;
        *.cpp|*.cxx|*.cc|*.C) source_file=${arg##*/};;
    esac
done
if [ "$compile" != 1 ] || [ -z "$source_file" ]; then exec "$@"; fi
case "$source_file" in *[!A-Za-z0-9_.-]*) source_file=unknown;; esac
umask 077
capture=$(mktemp /tmp/r520-clang.XXXXXXXX)
trap 'rm -f -- "$capture"' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
event() {
    printf '%s\n' "$1" >&2
    printf '%s\n' "$1" >> /workspace/r519-clang-events.log || true
}
crashed() {
    [ "$rc" != 124 ] && [ "$rc" != 137 ] && { [ "$rc" = 139 ] || grep -Fq 'clang frontend command failed with exit code 139' "$capture"; }
}
run() {
    mode=$1
    shift
    event "R523_CXX_BEGIN FILE=$source_file MODE=$mode PID=$$"
    rc=0
    if [ "$mode" = NORMAL ] && [ "${APPFORGE_R528_NATIVE_CACHE:-0}" = 1 ] && [ -x /usr/bin/python3.12 ]; then
        timeout --kill-after=5s 90s /usr/bin/python3.12 -I -S /workspace/runtime/r528-native-cache.py "$@" >"$capture" 2>&1 || rc=$?
    else
        timeout --kill-after=5s 90s "$@" >"$capture" 2>&1 || rc=$?
    fi
    event "R523_CXX_END FILE=$source_file MODE=$mode PID=$$ EXIT=$rc"
    cat "$capture" >&2
    grep -E '^R528_NATIVE_OBJECT=(HIT|MISS|STORED|PRESERVED|BYPASS|BYPASS_PREPROCESS|BYPASS_EXTERNAL_INPUT|BYPASS_CHANGED_INPUT)$' "$capture" >> /workspace/r519-clang-events.log || true
    if [ "$rc" = 124 ]; then
        event "R523_CXX_TIMEOUT FILE=$source_file MODE=$mode PID=$$ LIMIT_SEC=90"
    fi
}
run NORMAL "$@"
[ "$rc" != 0 ] || exit 0
crashed || exit "$rc"
event "R520_CLANG_RETRY_START FILE=$source_file MODE=IDENTICAL REASON=139"
run IDENTICAL "$@"
if [ "$rc" = 0 ]; then
    event "R520_CLANG_RETRY_PASS FILE=$source_file MODE=IDENTICAL"
    exit 0
fi
if ! crashed; then
    event "R520_CLANG_RETRY_FAILED FILE=$source_file EXIT=$rc MODE=IDENTICAL"
    exit "$rc"
fi
# Keep the same verified compiler, target, headers, ABI and optimization flags.
# A separate cc1 process is a candidate workaround, not a proven compiler fix.
event "R520_CLANG_RETRY_START FILE=$source_file MODE=SEPARATE_CC1 REASON=139"
run SEPARATE_CC1 "$@" -fno-integrated-cc1
if [ "$rc" = 0 ]; then
    event "R520_CLANG_RETRY_PASS FILE=$source_file MODE=SEPARATE_CC1"
else
    if crashed; then
        event "R520_CLANG_RETRY_FAILED FILE=$source_file EXIT=$rc REASON=139 MODE=SEPARATE_CC1"
    else
        event "R520_CLANG_RETRY_FAILED FILE=$source_file EXIT=$rc MODE=SEPARATE_CC1"
    fi
fi
exit "$rc"
