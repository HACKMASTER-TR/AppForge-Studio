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
    if [ "$mode" = NORMAL ]; then
        node=/opt/appforge-device/node-26.14.0/bin/node
        if [ "${APPFORGE_R528_NATIVE_CACHE:-0}" != 1 ]; then
            event "R534B_NATIVE_HELPER=DISABLED"
            timeout --kill-after=5s 90s "$@" >"$capture" 2>&1 || rc=$?
        elif [ ! -x "$node" ]; then
            event "R534B_NATIVE_HELPER=NO_INTERPRETER"
            timeout --kill-after=5s 90s "$@" >"$capture" 2>&1 || rc=$?
        elif [ ! -f /workspace/runtime/r536-native-cache.cjs ]; then
            event "R534B_NATIVE_HELPER=NO_SCRIPT"
            timeout --kill-after=5s 90s "$@" >"$capture" 2>&1 || rc=$?
        else
            event "R534B_NATIVE_HELPER=INVOKED"
            timeout --kill-after=5s 90s "$node" /workspace/runtime/r536-native-cache.cjs "$@" >"$capture" 2>&1 || rc=$?
        fi
    else
        (
            # Increase only the soft stack limit if the current value is smaller.
            # Hard limits, ABI, sysroot, C++ language and optimization are untouched.
            before=$(ulimit -S -s)
            case "$before" in
                unlimited) ;;
                *[!0-9]*|'') ;;
                *) if [ "$before" -lt 32768 ]; then ulimit -S -s 32768 2>/dev/null || true; fi ;;
            esac
            after=$(ulimit -S -s)
            printf 'R534B_COMPILER_STACK_KIB=%s\n' "$after" >&2
            exec timeout --kill-after=5s 90s "$@"
        ) >"$capture" 2>&1 || rc=$?
    fi
    event "R523_CXX_END FILE=$source_file MODE=$mode PID=$$ EXIT=$rc"
    cat "$capture" >&2
    grep -E '^(R528_NATIVE_OBJECT=(HIT|MISS|STORED|PRESERVED|BYPASS|BYPASS_PREPROCESS|BYPASS_EXTERNAL_INPUT|BYPASS_CHANGED_INPUT)|R534B_COMPILER_STACK_KIB=([0-9]+|unlimited)|R537_CACHE_IO=(RESTORE|LOCK|PUBLISH):(EACCES|EPERM|EXDEV|ENOSYS|EOPNOTSUPP|ENOTSUP|EINVAL|ENOENT|EEXIST|ENOSPC|EROFS|EIO|EMFILE|ENFILE|EBUSY|OTHER))$' "$capture" >> /workspace/r519-clang-events.log || true
    if [ "$rc" = 124 ]; then
        event "R523_CXX_TIMEOUT FILE=$source_file MODE=$mode PID=$$ LIMIT_SEC=90"
    fi
}
run NORMAL "$@"
[ "$rc" != 0 ] || exit 0
crashed || exit "$rc"
# AF1060: stack-only recovery stalled. Try reduced debug/optimization directly,
# without changing language, target, defines, headers or ABI. Do not retry a timeout.
event "R520_CLANG_RETRY_START FILE=$source_file MODE=STACK_NODEBUG REASON=139"
run STACK_NODEBUG "$@" -g0 -O0
if [ "$rc" = 0 ]; then
    event "R520_CLANG_RETRY_PASS FILE=$source_file MODE=STACK_NODEBUG"
else
    if crashed; then
        event "R520_CLANG_RETRY_FAILED FILE=$source_file EXIT=$rc REASON=139 MODE=STACK_NODEBUG"
    else
        event "R520_CLANG_RETRY_FAILED FILE=$source_file EXIT=$rc MODE=STACK_NODEBUG"
    fi
fi
exit "$rc"
