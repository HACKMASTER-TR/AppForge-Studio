#!/usr/bin/env bash
set -euo pipefail
root="$(mktemp -d)"
trap 'rm -rf "$root"' EXIT
export ANDROID_HOME="$root/sdk" RUNNER_TEMP="$root/temp"
mkdir -p "$RUNNER_TEMP" "$ANDROID_HOME/cmdline-tools/latest/bin" "$root/bin"
export PATH="$root/bin:$PATH"
printf '#!/bin/sh\nexit 0\n' > "$root/bin/sleep"
chmod +x "$root/bin/sleep"
cat > "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" <<'MOCK'
#!/usr/bin/env bash
set -eu
test "$1" = --channel=3
echo "$2" >> "$RUNNER_TEMP/calls"
case "$2" in
    'platforms;android-37.0')
        mkdir -p "$ANDROID_HOME/platforms/android-37.0"
        echo test > "$ANDROID_HOME/platforms/android-37.0/android.jar";;
    'ndk;28.2.13676358')
        if [ "${MODE:-}" = checksum ]; then echo 'Error on ZipFile unknown archive: checksum mismatch'; exit 1; fi
        if [ "${MODE:-}" = persistent ] || [ ! -f "$RUNNER_TEMP/tried" ]; then
            touch "$RUNNER_TEMP/tried"; echo 'Error on ZipFile unknown archive'; exit 1
        fi
        mkdir -p "$ANDROID_HOME/ndk/28.2.13676358"
        echo 'Pkg.Revision = 28.2.13676358' > "$ANDROID_HOME/ndk/28.2.13676358/source.properties"
        touch "$ANDROID_HOME/ndk/28.2.13676358/ndk-build"; chmod +x "$ANDROID_HOME/ndk/28.2.13676358/ndk-build";;
    'cmake;3.22.1')
        mkdir -p "$ANDROID_HOME/cmake/3.22.1/bin"
        echo 'Pkg.Revision = 3.22.1' > "$ANDROID_HOME/cmake/3.22.1/source.properties"
        touch "$ANDROID_HOME/cmake/3.22.1/bin/cmake"; chmod +x "$ANDROID_HOME/cmake/3.22.1/bin/cmake";;
    'build-tools;36.0.0')
        mkdir -p "$ANDROID_HOME/build-tools/36.0.0"
        touch "$ANDROID_HOME/build-tools/36.0.0/"{apksigner,aapt2}
        chmod +x "$ANDROID_HOME/build-tools/36.0.0/"{apksigner,aapt2};;
    *) exit 2;;
esac
MOCK
chmod +x "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
bash quality/tools/r548_pinned_sdk.sh --build-tools > "$root/result"
grep -Fx 'R548_PINNED_SDK=PASS' "$root/result"
test "$(grep -c '^ndk;28.2.13676358$' "$RUNNER_TEMP/calls")" = 2
: > "$RUNNER_TEMP/calls"
if MODE=checksum bash quality/tools/r548_pinned_sdk.sh > "$root/result"; then exit 1; fi
test "$(grep -c '^ndk;28.2.13676358$' "$RUNNER_TEMP/calls")" = 1
: > "$RUNNER_TEMP/calls"
if MODE=persistent bash quality/tools/r548_pinned_sdk.sh > "$root/result"; then exit 1; fi
test "$(grep -c '^ndk;28.2.13676358$' "$RUNNER_TEMP/calls")" = 3
echo R548_SDK_RETRY_TEST=PASS
