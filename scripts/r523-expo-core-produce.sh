#!/usr/bin/env bash
# Developer-side candidate producer only; never called by the Android device engine.
set -euo pipefail
umask 077
repo=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
[[ $# = 1 ]] || { echo "Usage: bash scripts/r523-expo-core-produce.sh NEW_OUTPUT_DIRECTORY" >&2; exit 64; }
[[ $(uname -s) = Linux && $(uname -m) = x86_64 ]] || { echo "R523_OFFICIAL_NDK_LINUX_X86_64_REQUIRED" >&2; exit 65; }
sdk=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}
[[ -n $sdk && -d $sdk ]] || { echo "R523_ANDROID_SDK_REQUIRED" >&2; exit 65; }
sdk=$(realpath "$sdk")
export ANDROID_HOME="$sdk" ANDROID_SDK_ROOT="$sdk"
ndk="$sdk/ndk/27.1.12297006"
cmake="$sdk/cmake/3.22.1"
grep -Eq '^Pkg.Revision[[:space:]]*=[[:space:]]*27\.1\.12297006[[:space:]]*$' "$ndk/source.properties"
test -x "$cmake/bin/cmake"
test -x "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
test -f "$sdk/platforms/android-36/android.jar"
test -d "$sdk/build-tools/36.0.0"
[[ $(node -v) = v22.23.3 ]]
java -version 2>&1 | grep -E 'version "17[.]' >/dev/null
out=$(realpath -m "$1")
[[ ! -e "$out" ]] || { echo "R523_OUTPUT_MUST_BE_NEW" >&2; exit 65; }
work=$(mktemp -d)
stage=
trap 'rm -rf -- "$work"; if [[ -n $stage ]]; then rm -rf -- "$stage"; fi' EXIT
test -d "$(dirname "$out")"
cp "$repo/examples/rust-expo-turbo/package.json" "$repo/examples/rust-expo-turbo/package-lock.json" "$work/"
cd "$work"
export CI=1 EXPO_NO_TELEMETRY=1 npm_config_audit=false npm_config_fund=false
# Network use, if needed, is confined to this developer machine. No device runtime changes.
npm ci --ignore-scripts --no-audit --no-fund
node - <<'NODE'
const assert=require('node:assert/strict');
const fs=require('node:fs');
const lock=require('./package-lock.json');
for(const [p,v] of Object.entries({expo:'54.0.22','react-native':'0.81.5','expo-modules-core':'3.0.24',react:'19.1.0'})){
  assert.equal(lock.packages['node_modules/'+p].version,v);
  assert.equal(require(p+'/package.json').version,v);
}
fs.writeFileSync('app.json',JSON.stringify({expo:{name:'AppForge Core Producer',slug:'appforge-core-producer',version:'1.0.0',newArchEnabled:true,android:{package:'com.appforge.coreproducer'}}}));
fs.writeFileSync('App.js','export default function App(){return null;}\n');
NODE
./node_modules/.bin/expo prebuild --platform android --no-install --clean
grep -Fq 'gradle-8.14.3-' android/gradle/wrapper/gradle-wrapper.properties
printf 'sdk.dir=%s\n' "$sdk" > android/local.properties
# Build the library module, not the application. No user credentials or signing.
(cd android && bash gradlew --no-daemon --no-configuration-cache --console=plain \
    -Pandroid.builder.sdkDownload=false -PreactNativeArchitectures=arm64-v8a \
    -PnewArchEnabled=true -PhermesEnabled=true :expo-modules-core:assembleDebug)
# Keep incomplete candidates invisible; publish only after all evidence is present.
stage=$(mktemp -d "$(dirname "$out")/.r524-core.XXXXXXXX")
python3 "$repo/scripts/r523-expo-core-candidate.py" "$work" "$stage" "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
python3 "$repo/scripts/r524-expo-core-evidence.py" "$work" "$stage" "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/clang++" "$cmake/bin/cmake"
# Do not replace an existing output, including one created during this build.
mv -T --no-clobber "$stage" "$out"
test ! -e "$stage"
stage=
echo "R524_PREBUILT_CANDIDATE_ONLY=$out"
