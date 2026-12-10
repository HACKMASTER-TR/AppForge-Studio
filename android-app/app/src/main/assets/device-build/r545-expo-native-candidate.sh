#!/bin/sh
# Fixed candidate only; fail closed on an unsupported native host bridge.
set -eu
test "$APPFORGE_R540_TERMUX_CANDIDATE" = 1
test "$#" -eq 1
mode="$1"
ROOT=/opt/appforge-device
PREFIX="$ROOT/r545-expo-candidate"
export JAVA_HOME="$ROOT/jdk-17"
export PATH="$ROOT/node-26.14.0/bin:$JAVA_HOME/bin:$PATH"
export ANDROID_HOME="$ROOT/android-sdk" ANDROID_SDK_ROOT="$ROOT/android-sdk"
export GRADLE_USER_HOME="$PREFIX/gradle-home"
export NODE_ENV=production CI=1 EXPO_NO_TELEMETRY=1
test -x "$JAVA_HOME/bin/java"
test -s "$ANDROID_HOME/platforms/android-37.0/android.jar"
test -s "$ANDROID_HOME/platforms/android-36/android.jar"
test -s "$ANDROID_HOME/licenses/android-sdk-license"
test -s "$ANDROID_HOME/build-tools/36.0.0/source.properties"
grep -Eq '^Pkg\.Revision[[:space:]]*=[[:space:]]*36\.0\.0[[:space:]]*
test -x "$ANDROID_HOME/cmake/3.22.1/bin/ninja"
test -s "$ANDROID_HOME/ndk/27.1.12297006/source.properties"
aapt2="$ANDROID_HOME/build-tools/36.0.0/aapt2"
printf '%s  %s\n' 7512ff7e381bea6fd310b6f6e347422c8fda21e07c6e3f0162742e95eb9d7f98 "$aapt2" | sha256sum -c -
"$aapt2" version
archive="$ROOT/cache/gradle-9.4.1-bin.zip"
test "$(wc -c < "$archive" | tr -d ' ')" = 137878901
printf '%s  %s\n' 2ab2958f2a1e51120c326cad6f385153bb11ee93b3c216c5fccebfdfbb7ec6cb "$archive" | sha256sum -c -
gradle="$PREFIX/gradle-9.4.1/bin/gradle"
if [ "$mode" = warm ]; then
  test ! -e "$PREFIX/gradle-9.4.1" && test ! -L "$PREFIX/gradle-9.4.1"
  stage="$(mktemp -d "$PREFIX/.gradle-unpack.XXXXXXXX")"
  trap 'rm -rf -- "$stage"' EXIT
  unzip -q "$archive" -d "$stage"
  test -x "$stage/gradle-9.4.1/bin/gradle"
  mv "$stage/gradle-9.4.1" "$PREFIX/"
  rm -rf -- "$stage"
  trap - EXIT
elif [ "$mode" != offline ]; then exit 64
fi
test -x "$gradle"
"$gradle" --version
node /workspace/runtime/r545-expo-native-prebuild.cjs
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > android/local.properties
cd android
set -- --no-daemon --no-configuration-cache --no-build-cache --rerun-tasks --max-workers=2 --console=plain --stacktrace --init-script /workspace/runtime/r199-expo-build-tools.init.gradle "-Pandroid.aapt2FromMavenOverride=$aapt2" -Pandroid.builder.sdkDownload=false -PreactNativeArchitectures=arm64-v8a
if [ "$mode" = offline ]; then set -- "$@" --offline; fi
log="/workspace/r545-expo-native-$mode.log"
echo "R545_EXPO58_NATIVE_GRADLE_MODE=$mode BUILD_TOOLS=36.0.0"
if "$gradle" "$@" :app:assembleRelease :app:bundleRelease > "$log" 2>&1; then
  grep -Eq '^R189_BUILD_TOOLS_MODULE=:app PREVIOUS=.* SELECTED=36\.0\.0
apk=app/build/outputs/apk/release/app-release.apk
aab=app/build/outputs/bundle/release/app-release.aab
test -s "$apk" && test -s "$aab"
python3 /workspace/runtime/r545-check-16k.py "$apk" --zipalign "$ANDROID_HOME/build-tools/36.0.0/zipalign" --report apk-16k.json
python3 /workspace/runtime/r545-check-16k.py "$aab" --report aab-16k.json
python3 - "$apk" "$aab" <<'PY'
import struct,sys,zipfile
for name in sys.argv[1:]:
    with zipfile.ZipFile(name) as z:
        assert z.testzip() is None
        prefix="base/" if name.endswith(".aab") else ""
        b=z.read(prefix+"assets/index.android.bundle")
        assert b[:8]==bytes.fromhex("c61fbc03c103191f") and struct.unpack_from("<I",b,8)[0]==99
        names=z.namelist()
        assert any(prefix+"lib/arm64-v8a/"+n in names for n in ("libhermesvm.so","libhermes.so"))
PY
# Export only a new offline matrix output from this disposable workspace.
if [ "$mode" = offline ] && [ "$APPFORGE_DEVICE_OFFLINE" = 1 ] && [ "${APPFORGE_R545_MATRIX_EXPORT:-0}" = 1 ]; then
  "$aapt2" dump badging "$apk" > /workspace/r545-expo-matrix-badging.txt
  grep -F "package: name='com.appforge.r88offline'" /workspace/r545-expo-matrix-badging.txt
  python3 - "$apk" "$aab" <<'COPY'
import pathlib,shutil,sys
pairs=[(pathlib.Path(sys.argv[1]),pathlib.Path("/workspace/r88-output.apk")),(pathlib.Path(sys.argv[2]),pathlib.Path("/workspace/r539-output.aab"))]
assert all(s.is_file() and not s.is_symlink() and not d.exists() and not d.is_symlink() for s,d in pairs)
for src,dst in pairs:
    with src.open("rb") as i,dst.open("xb") as o:shutil.copyfileobj(i,o,1024*1024)
COPY
fi
echo "R545_EXPO58_DEVICE_NATIVE_BUILD=PASS MODE=$mode RUNTIME_INVOCATION=NOT_RUN AAB_CONFIG=PENDING ACTIVATION=NO"
 "$ANDROID_HOME/build-tools/36.0.0/source.properties"
test -s /workspace/runtime/r199-expo-build-tools.init.gradle
echo R545_EXPO_BUILD_TOOLS_PREFLIGHT=PASS
test -x "$ANDROID_HOME/cmake/3.22.1/bin/cmake"
test -x "$ANDROID_HOME/cmake/3.22.1/bin/ninja"
test -s "$ANDROID_HOME/ndk/27.1.12297006/source.properties"
aapt2="$ANDROID_HOME/build-tools/36.0.0/aapt2"
printf '%s  %s\n' 7512ff7e381bea6fd310b6f6e347422c8fda21e07c6e3f0162742e95eb9d7f98 "$aapt2" | sha256sum -c -
"$aapt2" version
archive="$ROOT/cache/gradle-9.4.1-bin.zip"
test "$(wc -c < "$archive" | tr -d ' ')" = 137878901
printf '%s  %s\n' 2ab2958f2a1e51120c326cad6f385153bb11ee93b3c216c5fccebfdfbb7ec6cb "$archive" | sha256sum -c -
gradle="$PREFIX/gradle-9.4.1/bin/gradle"
if [ "$mode" = warm ]; then
  test ! -e "$PREFIX/gradle-9.4.1" && test ! -L "$PREFIX/gradle-9.4.1"
  stage="$(mktemp -d "$PREFIX/.gradle-unpack.XXXXXXXX")"
  trap 'rm -rf -- "$stage"' EXIT
  unzip -q "$archive" -d "$stage"
  test -x "$stage/gradle-9.4.1/bin/gradle"
  mv "$stage/gradle-9.4.1" "$PREFIX/"
  rm -rf -- "$stage"
  trap - EXIT
elif [ "$mode" != offline ]; then exit 64
fi
test -x "$gradle"
"$gradle" --version
node /workspace/runtime/r545-expo-native-prebuild.cjs
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > android/local.properties
cd android
set -- --no-daemon --no-configuration-cache --no-build-cache --rerun-tasks --max-workers=2 --console=plain --stacktrace "-Pandroid.aapt2FromMavenOverride=$aapt2" -Pandroid.builder.sdkDownload=false -PreactNativeArchitectures=arm64-v8a
if [ "$mode" = offline ]; then set -- "$@" --offline; fi
"$gradle" "$@" :app:assembleRelease :app:bundleRelease
apk=app/build/outputs/apk/release/app-release.apk
aab=app/build/outputs/bundle/release/app-release.aab
test -s "$apk" && test -s "$aab"
python3 /workspace/runtime/r545-check-16k.py "$apk" --zipalign "$ANDROID_HOME/build-tools/36.0.0/zipalign" --report apk-16k.json
python3 /workspace/runtime/r545-check-16k.py "$aab" --report aab-16k.json
python3 - "$apk" "$aab" <<'PY'
import struct,sys,zipfile
for name in sys.argv[1:]:
    with zipfile.ZipFile(name) as z:
        assert z.testzip() is None
        prefix="base/" if name.endswith(".aab") else ""
        b=z.read(prefix+"assets/index.android.bundle")
        assert b[:8]==bytes.fromhex("c61fbc03c103191f") and struct.unpack_from("<I",b,8)[0]==99
        names=z.namelist()
        assert any(prefix+"lib/arm64-v8a/"+n in names for n in ("libhermesvm.so","libhermes.so"))
PY
# Export only a new offline matrix output from this disposable workspace.
if [ "$mode" = offline ] && [ "$APPFORGE_DEVICE_OFFLINE" = 1 ] && [ "${APPFORGE_R545_MATRIX_EXPORT:-0}" = 1 ]; then
  "$aapt2" dump badging "$apk" > /workspace/r545-expo-matrix-badging.txt
  grep -F "package: name='com.appforge.r88offline'" /workspace/r545-expo-matrix-badging.txt
  python3 - "$apk" "$aab" <<'COPY'
import pathlib,shutil,sys
pairs=[(pathlib.Path(sys.argv[1]),pathlib.Path("/workspace/r88-output.apk")),(pathlib.Path(sys.argv[2]),pathlib.Path("/workspace/r539-output.aab"))]
assert all(s.is_file() and not s.is_symlink() and not d.exists() and not d.is_symlink() for s,d in pairs)
for src,dst in pairs:
    with src.open("rb") as i,dst.open("xb") as o:shutil.copyfileobj(i,o,1024*1024)
COPY
fi
echo "R545_EXPO58_DEVICE_NATIVE_BUILD=PASS MODE=$mode RUNTIME_INVOCATION=NOT_RUN AAB_CONFIG=PENDING ACTIVATION=NO"
 "$log"
  grep -Eq '^R189_BUILD_TOOLS_MODULE=:expo PREVIOUS=.* SELECTED=36\.0\.0
apk=app/build/outputs/apk/release/app-release.apk
aab=app/build/outputs/bundle/release/app-release.aab
test -s "$apk" && test -s "$aab"
python3 /workspace/runtime/r545-check-16k.py "$apk" --zipalign "$ANDROID_HOME/build-tools/36.0.0/zipalign" --report apk-16k.json
python3 /workspace/runtime/r545-check-16k.py "$aab" --report aab-16k.json
python3 - "$apk" "$aab" <<'PY'
import struct,sys,zipfile
for name in sys.argv[1:]:
    with zipfile.ZipFile(name) as z:
        assert z.testzip() is None
        prefix="base/" if name.endswith(".aab") else ""
        b=z.read(prefix+"assets/index.android.bundle")
        assert b[:8]==bytes.fromhex("c61fbc03c103191f") and struct.unpack_from("<I",b,8)[0]==99
        names=z.namelist()
        assert any(prefix+"lib/arm64-v8a/"+n in names for n in ("libhermesvm.so","libhermes.so"))
PY
# Export only a new offline matrix output from this disposable workspace.
if [ "$mode" = offline ] && [ "$APPFORGE_DEVICE_OFFLINE" = 1 ] && [ "${APPFORGE_R545_MATRIX_EXPORT:-0}" = 1 ]; then
  "$aapt2" dump badging "$apk" > /workspace/r545-expo-matrix-badging.txt
  grep -F "package: name='com.appforge.r88offline'" /workspace/r545-expo-matrix-badging.txt
  python3 - "$apk" "$aab" <<'COPY'
import pathlib,shutil,sys
pairs=[(pathlib.Path(sys.argv[1]),pathlib.Path("/workspace/r88-output.apk")),(pathlib.Path(sys.argv[2]),pathlib.Path("/workspace/r539-output.aab"))]
assert all(s.is_file() and not s.is_symlink() and not d.exists() and not d.is_symlink() for s,d in pairs)
for src,dst in pairs:
    with src.open("rb") as i,dst.open("xb") as o:shutil.copyfileobj(i,o,1024*1024)
COPY
fi
echo "R545_EXPO58_DEVICE_NATIVE_BUILD=PASS MODE=$mode RUNTIME_INVOCATION=NOT_RUN AAB_CONFIG=PENDING ACTIVATION=NO"
 "$ANDROID_HOME/build-tools/36.0.0/source.properties"
test -s /workspace/runtime/r199-expo-build-tools.init.gradle
echo R545_EXPO_BUILD_TOOLS_PREFLIGHT=PASS
test -x "$ANDROID_HOME/cmake/3.22.1/bin/cmake"
test -x "$ANDROID_HOME/cmake/3.22.1/bin/ninja"
test -s "$ANDROID_HOME/ndk/27.1.12297006/source.properties"
aapt2="$ANDROID_HOME/build-tools/36.0.0/aapt2"
printf '%s  %s\n' 7512ff7e381bea6fd310b6f6e347422c8fda21e07c6e3f0162742e95eb9d7f98 "$aapt2" | sha256sum -c -
"$aapt2" version
archive="$ROOT/cache/gradle-9.4.1-bin.zip"
test "$(wc -c < "$archive" | tr -d ' ')" = 137878901
printf '%s  %s\n' 2ab2958f2a1e51120c326cad6f385153bb11ee93b3c216c5fccebfdfbb7ec6cb "$archive" | sha256sum -c -
gradle="$PREFIX/gradle-9.4.1/bin/gradle"
if [ "$mode" = warm ]; then
  test ! -e "$PREFIX/gradle-9.4.1" && test ! -L "$PREFIX/gradle-9.4.1"
  stage="$(mktemp -d "$PREFIX/.gradle-unpack.XXXXXXXX")"
  trap 'rm -rf -- "$stage"' EXIT
  unzip -q "$archive" -d "$stage"
  test -x "$stage/gradle-9.4.1/bin/gradle"
  mv "$stage/gradle-9.4.1" "$PREFIX/"
  rm -rf -- "$stage"
  trap - EXIT
elif [ "$mode" != offline ]; then exit 64
fi
test -x "$gradle"
"$gradle" --version
node /workspace/runtime/r545-expo-native-prebuild.cjs
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > android/local.properties
cd android
set -- --no-daemon --no-configuration-cache --no-build-cache --rerun-tasks --max-workers=2 --console=plain --stacktrace "-Pandroid.aapt2FromMavenOverride=$aapt2" -Pandroid.builder.sdkDownload=false -PreactNativeArchitectures=arm64-v8a
if [ "$mode" = offline ]; then set -- "$@" --offline; fi
"$gradle" "$@" :app:assembleRelease :app:bundleRelease
apk=app/build/outputs/apk/release/app-release.apk
aab=app/build/outputs/bundle/release/app-release.aab
test -s "$apk" && test -s "$aab"
python3 /workspace/runtime/r545-check-16k.py "$apk" --zipalign "$ANDROID_HOME/build-tools/36.0.0/zipalign" --report apk-16k.json
python3 /workspace/runtime/r545-check-16k.py "$aab" --report aab-16k.json
python3 - "$apk" "$aab" <<'PY'
import struct,sys,zipfile
for name in sys.argv[1:]:
    with zipfile.ZipFile(name) as z:
        assert z.testzip() is None
        prefix="base/" if name.endswith(".aab") else ""
        b=z.read(prefix+"assets/index.android.bundle")
        assert b[:8]==bytes.fromhex("c61fbc03c103191f") and struct.unpack_from("<I",b,8)[0]==99
        names=z.namelist()
        assert any(prefix+"lib/arm64-v8a/"+n in names for n in ("libhermesvm.so","libhermes.so"))
PY
# Export only a new offline matrix output from this disposable workspace.
if [ "$mode" = offline ] && [ "$APPFORGE_DEVICE_OFFLINE" = 1 ] && [ "${APPFORGE_R545_MATRIX_EXPORT:-0}" = 1 ]; then
  "$aapt2" dump badging "$apk" > /workspace/r545-expo-matrix-badging.txt
  grep -F "package: name='com.appforge.r88offline'" /workspace/r545-expo-matrix-badging.txt
  python3 - "$apk" "$aab" <<'COPY'
import pathlib,shutil,sys
pairs=[(pathlib.Path(sys.argv[1]),pathlib.Path("/workspace/r88-output.apk")),(pathlib.Path(sys.argv[2]),pathlib.Path("/workspace/r539-output.aab"))]
assert all(s.is_file() and not s.is_symlink() and not d.exists() and not d.is_symlink() for s,d in pairs)
for src,dst in pairs:
    with src.open("rb") as i,dst.open("xb") as o:shutil.copyfileobj(i,o,1024*1024)
COPY
fi
echo "R545_EXPO58_DEVICE_NATIVE_BUILD=PASS MODE=$mode RUNTIME_INVOCATION=NOT_RUN AAB_CONFIG=PENDING ACTIVATION=NO"
 "$log"
  grep '^R189_BUILD_TOOLS_MODULE=' "$log" | head -n 40
  tail -n 15 "$log"
else
  grep -Ei 'R189_BUILD_TOOLS_MODULE=|What went wrong|Failed to find Build Tools|CMake Error|Caused by:|error:' "$log" | head -n 65 || true
  tail -n 30 "$log"
  exit 1
fi
apk=app/build/outputs/apk/release/app-release.apk
aab=app/build/outputs/bundle/release/app-release.aab
test -s "$apk" && test -s "$aab"
python3 /workspace/runtime/r545-check-16k.py "$apk" --zipalign "$ANDROID_HOME/build-tools/36.0.0/zipalign" --report apk-16k.json
python3 /workspace/runtime/r545-check-16k.py "$aab" --report aab-16k.json
python3 - "$apk" "$aab" <<'PY'
import struct,sys,zipfile
for name in sys.argv[1:]:
    with zipfile.ZipFile(name) as z:
        assert z.testzip() is None
        prefix="base/" if name.endswith(".aab") else ""
        b=z.read(prefix+"assets/index.android.bundle")
        assert b[:8]==bytes.fromhex("c61fbc03c103191f") and struct.unpack_from("<I",b,8)[0]==99
        names=z.namelist()
        assert any(prefix+"lib/arm64-v8a/"+n in names for n in ("libhermesvm.so","libhermes.so"))
PY
# Export only a new offline matrix output from this disposable workspace.
if [ "$mode" = offline ] && [ "$APPFORGE_DEVICE_OFFLINE" = 1 ] && [ "${APPFORGE_R545_MATRIX_EXPORT:-0}" = 1 ]; then
  "$aapt2" dump badging "$apk" > /workspace/r545-expo-matrix-badging.txt
  grep -F "package: name='com.appforge.r88offline'" /workspace/r545-expo-matrix-badging.txt
  python3 - "$apk" "$aab" <<'COPY'
import pathlib,shutil,sys
pairs=[(pathlib.Path(sys.argv[1]),pathlib.Path("/workspace/r88-output.apk")),(pathlib.Path(sys.argv[2]),pathlib.Path("/workspace/r539-output.aab"))]
assert all(s.is_file() and not s.is_symlink() and not d.exists() and not d.is_symlink() for s,d in pairs)
for src,dst in pairs:
    with src.open("rb") as i,dst.open("xb") as o:shutil.copyfileobj(i,o,1024*1024)
COPY
fi
echo "R545_EXPO58_DEVICE_NATIVE_BUILD=PASS MODE=$mode RUNTIME_INVOCATION=NOT_RUN AAB_CONFIG=PENDING ACTIVATION=NO"
 "$ANDROID_HOME/build-tools/36.0.0/source.properties"
test -s /workspace/runtime/r199-expo-build-tools.init.gradle
echo R545_EXPO_BUILD_TOOLS_PREFLIGHT=PASS
test -x "$ANDROID_HOME/cmake/3.22.1/bin/cmake"
test -x "$ANDROID_HOME/cmake/3.22.1/bin/ninja"
test -s "$ANDROID_HOME/ndk/27.1.12297006/source.properties"
aapt2="$ANDROID_HOME/build-tools/36.0.0/aapt2"
printf '%s  %s\n' 7512ff7e381bea6fd310b6f6e347422c8fda21e07c6e3f0162742e95eb9d7f98 "$aapt2" | sha256sum -c -
"$aapt2" version
archive="$ROOT/cache/gradle-9.4.1-bin.zip"
test "$(wc -c < "$archive" | tr -d ' ')" = 137878901
printf '%s  %s\n' 2ab2958f2a1e51120c326cad6f385153bb11ee93b3c216c5fccebfdfbb7ec6cb "$archive" | sha256sum -c -
gradle="$PREFIX/gradle-9.4.1/bin/gradle"
if [ "$mode" = warm ]; then
  test ! -e "$PREFIX/gradle-9.4.1" && test ! -L "$PREFIX/gradle-9.4.1"
  stage="$(mktemp -d "$PREFIX/.gradle-unpack.XXXXXXXX")"
  trap 'rm -rf -- "$stage"' EXIT
  unzip -q "$archive" -d "$stage"
  test -x "$stage/gradle-9.4.1/bin/gradle"
  mv "$stage/gradle-9.4.1" "$PREFIX/"
  rm -rf -- "$stage"
  trap - EXIT
elif [ "$mode" != offline ]; then exit 64
fi
test -x "$gradle"
"$gradle" --version
node /workspace/runtime/r545-expo-native-prebuild.cjs
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > android/local.properties
cd android
set -- --no-daemon --no-configuration-cache --no-build-cache --rerun-tasks --max-workers=2 --console=plain --stacktrace "-Pandroid.aapt2FromMavenOverride=$aapt2" -Pandroid.builder.sdkDownload=false -PreactNativeArchitectures=arm64-v8a
if [ "$mode" = offline ]; then set -- "$@" --offline; fi
"$gradle" "$@" :app:assembleRelease :app:bundleRelease
apk=app/build/outputs/apk/release/app-release.apk
aab=app/build/outputs/bundle/release/app-release.aab
test -s "$apk" && test -s "$aab"
python3 /workspace/runtime/r545-check-16k.py "$apk" --zipalign "$ANDROID_HOME/build-tools/36.0.0/zipalign" --report apk-16k.json
python3 /workspace/runtime/r545-check-16k.py "$aab" --report aab-16k.json
python3 - "$apk" "$aab" <<'PY'
import struct,sys,zipfile
for name in sys.argv[1:]:
    with zipfile.ZipFile(name) as z:
        assert z.testzip() is None
        prefix="base/" if name.endswith(".aab") else ""
        b=z.read(prefix+"assets/index.android.bundle")
        assert b[:8]==bytes.fromhex("c61fbc03c103191f") and struct.unpack_from("<I",b,8)[0]==99
        names=z.namelist()
        assert any(prefix+"lib/arm64-v8a/"+n in names for n in ("libhermesvm.so","libhermes.so"))
PY
# Export only a new offline matrix output from this disposable workspace.
if [ "$mode" = offline ] && [ "$APPFORGE_DEVICE_OFFLINE" = 1 ] && [ "${APPFORGE_R545_MATRIX_EXPORT:-0}" = 1 ]; then
  "$aapt2" dump badging "$apk" > /workspace/r545-expo-matrix-badging.txt
  grep -F "package: name='com.appforge.r88offline'" /workspace/r545-expo-matrix-badging.txt
  python3 - "$apk" "$aab" <<'COPY'
import pathlib,shutil,sys
pairs=[(pathlib.Path(sys.argv[1]),pathlib.Path("/workspace/r88-output.apk")),(pathlib.Path(sys.argv[2]),pathlib.Path("/workspace/r539-output.aab"))]
assert all(s.is_file() and not s.is_symlink() and not d.exists() and not d.is_symlink() for s,d in pairs)
for src,dst in pairs:
    with src.open("rb") as i,dst.open("xb") as o:shutil.copyfileobj(i,o,1024*1024)
COPY
fi
echo "R545_EXPO58_DEVICE_NATIVE_BUILD=PASS MODE=$mode RUNTIME_INVOCATION=NOT_RUN AAB_CONFIG=PENDING ACTIVATION=NO"
