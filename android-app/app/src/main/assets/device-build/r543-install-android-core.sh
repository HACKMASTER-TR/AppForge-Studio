#!/bin/sh
# Only run inside the new Android Core candidate root after baseline acceptance.
set -eu
test "${APPFORGE_R543_ANDROID_CANDIDATE:-0}" = 1
test "${APPFORGE_DEVICE_OFFLINE:-0}" = 0
ROOT=/opt/appforge-device
SDK="$ROOT/android-sdk"
CACHE="$ROOT/cache"
export JAVA_HOME="$ROOT/jdk-17"
export PATH="$JAVA_HOME/bin:$PATH"
export ANDROID_HOME="$SDK" ANDROID_SDK_ROOT="$SDK"
test -s "$ROOT/.android-sdk-license-20260428" || test -f "$ROOT/.android-sdk-license-20260428"
test -s "$SDK/licenses/android-sdk-license"
test -x "$ROOT/gradle-9.3.1/bin/gradle"
test -x "$SDK/build-tools/36.0.0/aapt2"
test -s "$SDK/platforms/android-37.0/android.jar"
gradle="$CACHE/gradle-9.9.3-bin.zip"
platform="$CACHE/platform-37.2_r02.zip"
printf '%s  %s\n' '4f2135b741f272acc88c168a52202a0a63fceee0cd61ee753da79694cd2b1e4b' "$gradle" | sha256sum -c -
printf '%s  %s\n' '17af98ec1427a1fed9ea278184aba71e53b87eca103655602f9fc64ef11ea4d3' "$platform" | sha256sum -c -
test ! -e "$ROOT/gradle-9.9.3" && test ! -L "$ROOT/gradle-9.9.3"
test ! -e "$SDK/platforms/android-37.2" && test ! -L "$SDK/platforms/android-37.2"
stage=$(mktemp -d "$ROOT/.r543-android.XXXXXXXX")
trap 'rm -rf -- "$stage"' EXIT
unzip -q "$gradle" -d "$stage"
test -x "$stage/gradle-9.9.3/bin/gradle"
mv "$stage/gradle-9.9.3" "$ROOT/gradle-9.9.3"
"$ROOT/gradle-9.9.3/bin/gradle" --version
# SDK Manager supplies valid minor API package metadata after approved license.
"$SDK/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$SDK" --channel=3 'platforms;android-37.2'
unzip -q "$platform" -d "$stage/platform"
jar=$(find "$stage/platform" -type f -name android.jar)
test -n "$jar"
source=$(dirname "$jar")
dest="$SDK/platforms/android-37.2"
test -s "$dest/package.xml"
cmp "$source/android.jar" "$dest/android.jar"
cmp "$source/source.properties" "$dest/source.properties"
# Use exact verified archive contents, retaining SDK Manager package metadata.
cp -a "$source"/. "$dest/"
"$SDK/build-tools/36.0.0/aapt2" dump resources "$dest/android.jar" >/dev/null
echo APPFORGE_R543_ANDROID_ARCHIVES=PASS
