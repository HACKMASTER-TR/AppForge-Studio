#!/usr/bin/env bash
# CI only. Retain exact SDK versions and sdkmanager's validation.
set -euo pipefail
: "${ANDROID_HOME:?ANDROID_HOME required}"
: "${RUNNER_TEMP:?RUNNER_TEMP required}"
SDKMANAGER="$(find "$ANDROID_HOME/cmdline-tools" -type f -name sdkmanager | sort -V | tail -1)"
test -n "$SDKMANAGER" && test -x "$SDKMANAGER"
packages=('platforms;android-37.0' 'ndk;28.2.13676358' 'cmake;3.22.1')
if [ "${1:-}" = "--build-tools" ]; then
    packages+=('build-tools;36.0.0')
elif [ "$#" -ne 0 ]; then
    exit 2
fi
log="$(mktemp "$RUNNER_TEMP/r548-sdk.XXXXXX")"
trap 'rm -f "$log"' EXIT
for package in "${packages[@]}"; do
    for attempt in 1 2 3; do
        if "$SDKMANAGER" --channel=3 "$package" 2>&1 | tee "$log"; then
            echo "R548_SDK_PACKAGE_OK=$package"
            break
        else
            result=${PIPESTATUS[0]}
            if [ "$result" -eq 0 ]; then exit 1; fi
        fi
        # Retry only the observed invalid ZIP / truncated transport failure.
        # Explicit trust, license, disk or checksum errors are never retried.
        if [ "$attempt" -eq 3 ] ||
           ! grep -Eqi 'Error on ZipFile unknown archive|unexpected end of (file|stream)|premature (end|EOF)' "$log" ||
           grep -Eqi 'checksum|hash mismatch|signature invalid|PKIX|SSLHandshakeException|license.*not accepted|No space left|Permission denied' "$log"; then
            exit "$result"
        fi
        echo "R548_SDK_ARCHIVE_RETRY=$package ATTEMPT=$attempt"
        sleep "$((attempt * 20))"
    done
done
# Successful exit alone is insufficient; check the exact installed revision
# and required executable / platform files. No removal or version substitution.
for dir in ndk/28.2.13676358 cmake/3.22.1; do
    revision="${dir#*/}"
    grep -Eq "^Pkg[.]Revision[[:space:]]*=[[:space:]]*${revision//./[.]}[[:space:]]*$" "$ANDROID_HOME/$dir/source.properties"
done
test -x "$ANDROID_HOME/ndk/28.2.13676358/ndk-build"
test -x "$ANDROID_HOME/cmake/3.22.1/bin/cmake"
test -s "$ANDROID_HOME/platforms/android-37.0/android.jar"
if [ "${1:-}" = "--build-tools" ]; then
    test -x "$ANDROID_HOME/build-tools/36.0.0/apksigner"
    test -x "$ANDROID_HOME/build-tools/36.0.0/aapt2"
fi
if [ ! -e "$ANDROID_HOME/platforms/android-37" ]; then
    ln -s android-37.0 "$ANDROID_HOME/platforms/android-37"
fi
test -s "$ANDROID_HOME/platforms/android-37/android.jar"
echo R548_PINNED_SDK=PASS
