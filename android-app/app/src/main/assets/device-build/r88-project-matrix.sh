#!/bin/sh
# Fixed offline fixtures only. Caller supplies an independent restored root.
set -eu
MODULE="$1"
ROOT=/opt/appforge-device
export LC_ALL=C APPFORGE_DEVICE_OFFLINE=1
export PATH="$ROOT/node-22.23.3/bin:$ROOT/jdk-17/bin:/usr/sbin:/usr/bin:/sbin:/bin"
export JAVA_HOME="$ROOT/jdk-17" GRADLE_USER_HOME=/root/.gradle-appforge
export ANDROID_HOME="$ROOT/android-sdk" ANDROID_SDK_ROOT="$ROOT/android-sdk"
export CI=1 EXPO_NO_TELEMETRY=1 NPM_CONFIG_OFFLINE=true
cd /workspace
echo R88_STAGE=SOURCE
case "$MODULE" in
 ANDROID_CORE|PYTHON_ANDROID)
   mode=android
   if [ "$MODULE" = PYTHON_ANDROID ]; then mode=python; fi
   echo R88_STAGE=GRADLE_APK
   /bin/sh /workspace/runtime/prepare-offline-pack.sh "$mode"
   project="/workspace/.appforge-offline-prewarm/$mode"
   find "$project/app/build/outputs/apk/debug" -type f -name '*.apk' > /workspace/r88-apks
   test "$(wc -l < /workspace/r88-apks)" -eq 1
   cp "$(cat /workspace/r88-apks)" /workspace/r88-output.apk
   ;;
 NODE_WEB)
   mkdir /workspace/source
   cd /workspace/source
   printf '%s\n' '{"name":"r88-node","version":"1.0.0","private":true,"scripts":{"build":"node build.cjs"}}' > package.json
   printf '%s\n' "const fs=require('fs'); fs.mkdirSync('dist',{recursive:true});fs.writeFileSync('dist/index.html','<!doctype html><html><body>APPFORGE_R88_NODE_'+(6*7)+'</body></html>');" > build.cjs
   echo R88_STAGE=NODE_BUILD
   /bin/sh /workspace/runtime/build-node.sh
   test "$(cat /workspace/.appforge-web-output)" = dist
   cp dist/index.html /workspace/r88-output.html
   ;;
 RUST)
   mkdir -p /workspace/r88-rust/src
   cd /workspace/r88-rust
   printf '%s\n' '[package]' 'name="r88_probe"' 'version="0.1.0"' 'edition="2021"' '[lib]' 'crate-type=["cdylib"]' > Cargo.toml
   printf '%s\n' '#[no_mangle] pub extern "C" fn answer()->i32{42}' > src/lib.rs
   mkdir -p /tmp/r88-cargo /tmp/r88-home
   export HOME=/tmp/r88-home CARGO_HOME=/tmp/r88-cargo CARGO_NET_OFFLINE=true RUSTC="$ROOT/rust-1.85.1/bin/rustc"
   export PATH="$ROOT/rust-1.85.1/bin:$PATH"
   echo R88_STAGE=CARGO_WASM
   cargo generate-lockfile --offline
   cargo build --frozen --offline --release --target wasm32-unknown-unknown
   cp target/wasm32-unknown-unknown/release/r88_probe.wasm /workspace/r88-output.wasm
   ;;
 RUST_ANDROID_NDK)
   echo R88_STAGE=RUST_ANDROID_LINK
   mkdir /tmp/r88-rust-android
   printf '%s\n' '#[no_mangle] pub extern "system" fn Java_com_appforge_r88_Native_answer(_: *mut core::ffi::c_void,_: *mut core::ffi::c_void)->i32{42}' > /tmp/r88-rust-android/lib.rs
   # Discover and functionally prove the production-pinned API26 linker before rustc.
   echo R88_STAGE=RUST_ANDROID_LINKER_PROBE
   linker=$(/usr/bin/python3.12 -I -S -c 'import runpy,pathlib; m=runpy.run_path("/workspace/runtime/rust-android.py"); print(m["discover_linker"](pathlib.Path("/opt/appforge-device/android-sdk")))')
   test -n "$linker"
   test -x "$linker"
   echo R88_STAGE=RUST_ANDROID_TARGET
   prefix="$ROOT/rust-1.85.1"
   target="$prefix/lib/rustlib/aarch64-linux-android/lib"
   if ! find "$target" -maxdepth 1 -name 'libstd-*.rlib' -type f 2>/dev/null | grep -q .; then
     # Only mutate this independently restored disposable root.
     cache="$ROOT/cache"
     archive="$cache/rust-std-1.85.1-aarch64-linux-android.tar.xz"
     expected=3a165858f18b13d5eeed93a57c7c658f4a7ab03ce3e47239e932a59d1b2b454f
     mkdir -p "$cache"
     if ! printf '%s  %s\n' "$expected" "$archive" | sha256sum -c --status; then
       test "${APPFORGE_R91_NETWORK:-0}" = 1
       tmp="$archive.r91.part"
       rm -f "$tmp"
       curl --fail --silent --show-error --location --proto '=https' --proto-redir '=https' --max-filesize 134217728 --connect-timeout 30 --max-time 600 --retry 2 -o "$tmp" 'https://static.rust-lang.org/dist/2025-03-18/rust-std-1.85.1-aarch64-linux-android.tar.xz'
       printf '%s  %s\n' "$expected" "$tmp" | sha256sum -c
       mv "$tmp" "$archive"
     fi
     /usr/bin/python3.12 -I -S /workspace/runtime/rust-android.py --prepare-target --prefix "$prefix" --cache "$cache"
   fi
   find "$target" -maxdepth 1 -name 'libstd-*.rlib' -type f | grep -q .
   echo R91_RUST_ANDROID_STD=PASS
   echo R88_STAGE=RUST_ANDROID_LINK
   "$ROOT/rust-1.85.1/bin/rustc" --version
   "$ROOT/rust-1.85.1/bin/rustc" --print target-libdir --target aarch64-linux-android
   "$ROOT/rust-1.85.1/bin/rustc" --edition=2021 --crate-name r88_probe --crate-type cdylib --target aarch64-linux-android -C linker="$linker" -C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384 /tmp/r88-rust-android/lib.rs -o /tmp/r88-rust-android/libr88.so
   echo R88_STAGE=RUST_ANDROID_ELF_VALIDATE
   /usr/bin/python3.12 -I -S -c 'import runpy,pathlib; m=runpy.run_path("/workspace/runtime/rust-android.py"); assert "Java_com_appforge_r88_Native_answer" in m["exports"](pathlib.Path("/tmp/r88-rust-android/libr88.so"))'
   cp /tmp/r88-rust-android/libr88.so /workspace/r88-output.so
   ;;
 WINDOWS_NATIVE)
   mkdir /workspace/source
   printf '%s\n' 'cmake_minimum_required(VERSION 3.16)' 'project(R88 LANGUAGES CXX)' 'add_executable(r88 main.cpp)' > /workspace/source/CMakeLists.txt
   printf '%s\n' '#include <windows.h>' 'int main(){return sizeof(void*)==8?0:1;}' > /workspace/source/main.cpp
   echo R88_STAGE=CMAKE_WINDOWS
   /bin/sh /workspace/runtime/build-windows-native.sh
   test "$(cat /workspace/.appforge-windows-native-output)" = windows-native-out/r88.exe
   cp /workspace/windows-native-out/r88.exe /workspace/r88-output.exe
   ;;
 EXPO_REACT_NATIVE)
   echo R88_STAGE=EXPO_NINJA_NAMESPACE
   # The acceptance root is an independent restored copy. Never patch the
   # retained source module, nor user's project. The R139 failure is in the
   # isolated host-tool explicit-loader ninja path, not compiler discovery.
   sdk_ninja="$ROOT/expo-sdk-36/cmake/3.22.1/bin/ninja"
   prefix="$ROOT/ndk-host-v7"
   signed_ninja="$prefix/sysroot/usr/bin/ninja"
   test -x "$sdk_ninja"
   ninja_probe=$(mktemp -d "$ROOT/.r149-ninja.XXXXXXXX")
   mkdir -p "$ninja_probe/CMakeFiles/CMakeScratch/TryCompile-probe"
   ninja_work="$ninja_probe/CMakeFiles/CMakeScratch/TryCompile-probe"
   cat > "$ninja_work/build.ninja" <<'NINJA'
rule proof
  command = /bin/sh -c 'printf R149_NINJA_REAL_BUILD > proof.txt'
build proof.txt: proof
default proof.txt
NINJA
   probe_ninja() {
     rm -f "$ninja_work/proof.txt"
     "$1" -C "$ninja_work" -t recompact &&
     "$1" -C "$ninja_work" -t restat build.ninja &&
     "$1" -C "$ninja_work" &&
     test "$(cat "$ninja_work/proof.txt")" = R149_NINJA_REAL_BUILD
   }
   if [ -f "$signed_ninja" ] && [ ! -L "$signed_ninja" ] && [ -x "$signed_ninja" ]; then
     # Source bytes were authenticated at module install and by the R87 seal.
     # Prefer ordinary ELF exec so PRoot handles guest filesystem syscalls.
     file "$signed_ninja" | grep -Eqi 'aarch64|ARM aarch64'
     candidate="$ninja_probe/ninja-direct"
     cat > "$candidate" <<'NINJA_LAUNCH'
#!/bin/sh
set -eu
prefix=/opt/appforge-device/ndk-host-v7
unset PROROOT_GUEST_EXE CMAKE_ROOT
export LD_LIBRARY_PATH="/usr/lib/aarch64-linux-gnu:/lib/aarch64-linux-gnu:$prefix/sysroot/usr/lib/aarch64-linux-gnu:$prefix/sysroot/lib/aarch64-linux-gnu:$prefix/sysroot/usr/lib/llvm-18/lib"
exec "$prefix/sysroot/usr/bin/ninja" "$@"
NINJA_LAUNCH
     chmod 0755 "$candidate"
     if probe_ninja "$candidate" > /workspace/r149-ninja-private.log 2>&1; then
       echo R149_NINJA_LAUNCH=PRIVATE_ELF_DIRECT
     else
       echo R149_NINJA_PRIVATE_DIRECT=FAIL
       tail -n 12 /workspace/r149-ninja-private.log
       # The same strategy used for previously verified guest Clang/LLD/ar:
       # only a byte-identical signed ELF at the fixed guest path, no overwrite.
       guest=/usr/bin/ninja
       if [ -e "$guest" ] || [ -L "$guest" ]; then
         test -f "$guest" && test ! -L "$guest" && cmp -s "$guest" "$signed_ninja"
       else
         cp -p "$signed_ninja" "$guest"
       fi
       test -x "$guest"
       cmp -s "$guest" "$signed_ninja"
       sed 's|exec "$prefix/sysroot/usr/bin/ninja"|exec /usr/bin/ninja|' "$candidate" > "$candidate.guest"
       chmod 0755 "$candidate.guest"
       if ! probe_ninja "$candidate.guest" > /workspace/r149-ninja-guest.log 2>&1; then
         echo R149_NINJA_GUEST_DIRECT=FAIL
         tail -n 20 /workspace/r149-ninja-guest.log
         exit 69
       fi
       mv "$candidate.guest" "$candidate"
       echo R149_NINJA_LAUNCH=GUEST_ELF_DIRECT
     fi
     # The SDK wrapper is not a signed archive: it is the installed local
     # compatibility script. Replace only this fixed regular path in the clone.
     test -f "$sdk_ninja"
     test ! -L "$sdk_ninja"
     cp -p "$sdk_ninja" "$ninja_probe/original-wrapper"
     cp -p "$candidate" "$sdk_ninja.r149"
     mv -f "$sdk_ninja.r149" "$sdk_ninja"
   else
     echo R149_NINJA_LAUNCH=EXISTING_HOST
   fi
   if ! probe_ninja "$sdk_ninja" > /workspace/r149-ninja-sdk.log 2>&1; then
     echo R149_NINJA_NAMESPACE=FAIL
     tail -n 20 /workspace/r149-ninja-sdk.log
     exit 69
   fi
   echo R149_NINJA_NAMESPACE=PASS
   rm -rf -- "$ninja_probe"
   export ANDROID_HOME="$ROOT/expo-sdk-36" ANDROID_SDK_ROOT="$ROOT/expo-sdk-36"
   echo R88_STAGE=EXPO_CMAKE_ABI_PROBE
   # Real C and C++ ABI try_compile with the same SDK and NDK as Expo,
   # in the same rootfs-native namespace. Do not force compiler flags to PASS.
   abi_root=$(mktemp -d "$ROOT/.r159-abi.XXXXXXXX")
   abi_src="$abi_root/source"
   abi_build="$abi_root/build"
   mkdir "$abi_src"
   cat > "$abi_src/CMakeLists.txt" <<'CMAKE'
cmake_minimum_required(VERSION 3.22)
project(AppForgeR149 LANGUAGES C CXX)
add_library(r149 SHARED probe.c probe.cpp)
CMAKE
   printf '%s\n' 'int r149_c(void) {return 42;}' > "$abi_src/probe.c"
   printf '%s\n' 'extern "C" int r149_cpp(void) {return 43;}' > "$abi_src/probe.cpp"
   ndk="$ANDROID_HOME/ndk/27.1.12297006"
   cmake="$ANDROID_HOME/cmake/3.22.1/bin/cmake"
   if ! "$cmake" -S "$abi_src" -B "$abi_build" -G Ninja \
       "-DCMAKE_MAKE_PROGRAM=$sdk_ninja" \
       "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" \
       -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-24 -DANDROID_STL=c++_shared \
       > /workspace/r149-cmake-probe.log 2>&1; then
     echo R149_CMAKE_ABI=FAIL
     tail -n 60 /workspace/r149-cmake-probe.log | sed 's/^/R139_NATIVE PROBE: /'
     exit 69
   fi
   echo R149_CMAKE_ABI=PASS
   if ! "$cmake" --build "$abi_build" > /workspace/r149-cmake-build.log 2>&1; then
     echo R149_CMAKE_LINK=FAIL
     tail -n 60 /workspace/r149-cmake-build.log | sed 's/^/R139_NATIVE PROBE: /'
     exit 69
   fi
   test -s "$abi_build/libr149.so"
   "$ROOT/node-22.23.3/bin/node" -e 'const b=require("fs").readFileSync(process.argv[1]);if(b.length<64||b.subarray(0,6).toString("hex")!=="7f454c460201"||b.readUInt16LE(16)!==3||b.readUInt16LE(18)!==183)process.exit(69)' "$abi_build/libr149.so"
   echo R149_CMAKE_LINK=PASS
   echo R88_STAGE=EXPO_PACKAGING_TOOLS
   # The real DeviceBuildEngine already sets the verified ARM64 SDK aapt2
   # override. R88 omitted it and AGP selected the Maven Linux x86_64 tool.
   aapt2="$ROOT/android-sdk/build-tools/36.0.0/aapt2"
   test -x "$aapt2"
   printf '%s  %s\n' 7512ff7e381bea6fd310b6f6e347422c8fda21e07c6e3f0162742e95eb9d7f98 "$aapt2" | sha256sum -c -
   "$aapt2" version
   mkdir -p /workspace/r179-res/values /workspace/r179-compiled
   printf '%s\n' '<resources><string name="probe">AppForge</string></resources>' > /workspace/r179-res/values/probe.xml
   "$aapt2" compile -o /workspace/r179-compiled /workspace/r179-res/values/probe.xml
   test -s /workspace/r179-compiled/values_probe.arsc.flat
   echo R179_AAPT2_COMPILE=PASS
   # Verify the actual daemon handshake and clean exit, not just --version.
   if ! printf 'quit\n\n' | timeout 20 "$aapt2" daemon > /workspace/r179-aapt2-daemon.log 2>&1; then
     cat /workspace/r179-aapt2-daemon.log
     echo R179_AAPT2_DAEMON=FAIL
     exit 69
   fi
   grep -q '^Ready' /workspace/r179-aapt2-daemon.log
   echo R179_AAPT2_DAEMON=PASS
   # Existing llvm-strip bridge uses explicit glibc loader, like old Ninja.
   # Only the restored disposable root may receive this verified route.
   strip_host="$ROOT/ndk-host-v7"
   strip_elf="$strip_host/sysroot/usr/lib/llvm-18/bin/llvm-strip"
   strip_wrapper="$strip_host/bin/llvm-strip"
   strip_sdk="$ROOT/android-sdk/ndk/27.1.12297006/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
   if [ -x "$strip_elf" ]; then
     strip_real=$(readlink -f "$strip_elf")
     case "$strip_real" in "$strip_host/sysroot/usr/lib/llvm-18/bin/"*) ;; *) exit 69;; esac
     test -f "$strip_real"
     file -L "$strip_elf" | grep -Eqi 'aarch64|ARM aarch64'
     test -f "$strip_wrapper"
     test ! -L "$strip_wrapper"
     cat > "$strip_wrapper.r179" <<'STRIP'
#!/bin/sh
set -eu
prefix=/opt/appforge-device/ndk-host-v7
unset PROROOT_GUEST_EXE CMAKE_ROOT
export LD_LIBRARY_PATH="/usr/lib/aarch64-linux-gnu:/lib/aarch64-linux-gnu:$prefix/sysroot/usr/lib/aarch64-linux-gnu:$prefix/sysroot/lib/aarch64-linux-gnu:$prefix/sysroot/usr/lib/llvm-18/lib"
exec "$prefix/sysroot/usr/lib/llvm-18/bin/llvm-strip" "$@"
STRIP
     chmod 0755 "$strip_wrapper.r179"
     mv -f "$strip_wrapper.r179" "$strip_wrapper"
   fi
   test -x "$strip_sdk"
   "$strip_sdk" --strip-debug -o /workspace/r179-stripped.so "$abi_build/libr149.so"
   test -s /workspace/r179-stripped.so
   cp "$abi_build/libr149.so" /workspace/r179-strip-input.so
   "$strip_sdk" --strip-debug /workspace/r179-strip-input.so
   "$ROOT/node-22.23.3/bin/node" -e 'const fs=require("fs");for(const p of process.argv.slice(1)){const b=fs.readFileSync(p);if(b.length<64||b.subarray(0,6).toString("hex")!=="7f454c460201"||b.readUInt16LE(16)!==3||b.readUInt16LE(18)!==183)process.exit(69)}' /workspace/r179-stripped.so /workspace/r179-strip-input.so
   echo R179_LLVM_STRIP=PASS
   if [ "${APPFORGE_R159_NATIVE_ONLY:-0}" = 1 ]; then
     cp "$abi_build/libr149.so" /workspace/r159-native.so
     echo R159_NATIVE_ONLY=PASS
     echo 'R159_NATIVE_PASS:EXPO_REACT_NATIVE'
     exit 0
   fi
   rm -rf -- "$abi_root"
   mkdir /workspace/source
   cp /workspace/runtime/r88-expo-package.json /workspace/source/package.json
   cp /workspace/runtime/r88-expo-package-lock.json /workspace/source/package-lock.json
   printf '%s\n' '{"expo":{"name":"R88 Offline","slug":"r88-offline","version":"1.0.0","newArchEnabled":false,"android":{"package":"com.appforge.r88offline"}}}' > /workspace/source/app.json
   printf '%s\n' 'import React from "react";import {Text,View} from "react-native";export default function App(){return <View><Text>R88 42</Text></View>}' > /workspace/source/App.js
   # Exact locked dependencies, strictly offline. Report the real missing
   # cache key if npm fails; never substitute packages or claim a false PASS.
   echo R88_STAGE=EXPO_LOCK_CACHE
   export NPM_CONFIG_CACHE="$ROOT/npm-cache-expo54-v1"
   "$ROOT/node-22.23.3/bin/node" -e 'const l=require("/workspace/source/package-lock.json"); console.log("R90_EXPO_LOCK_ENTRIES="+Object.keys(l.packages||{}).length)'
   "$ROOT/node-22.23.3/bin/node" /workspace/runtime/r91-expo-cache.cjs
   echo R88_STAGE=EXPO_PREBUILD
   /bin/sh /workspace/runtime/build-expo.sh
   export ANDROID_HOME="$ROOT/expo-sdk-36" ANDROID_SDK_ROOT="$ROOT/expo-sdk-36" NODE_ENV=production
   project=/workspace/source/android
   printf 'sdk.dir=%s\n' "$ANDROID_HOME" > "$project/local.properties"
   # Match normal project dispatch, and repeat as a CLI property so
   # a generated gradle.properties cannot select a Maven host executable.
   props="$project/gradle.properties"
   test -f "$props"
   sed '/^[[:space:]]*android\.aapt2FromMavenOverride[[:space:]]*=/d; /^[[:space:]]*android\.builder\.sdkDownload[[:space:]]*=/d' "$props" > "$props.r179"
   printf '\nandroid.aapt2FromMavenOverride=%s\nandroid.builder.sdkDownload=false\n' "$aapt2" >> "$props.r179"
   mv "$props.r179" "$props"
   echo R179_AAPT2_OVERRIDE=SET
   echo R88_STAGE=EXPO_NATIVE_DISCOVERY
   native=$(grep -oE '/opt/appforge-device/expo-native-gradle-work/[0-9]+' "$project/build.gradle" | sort -u)
   test -n "$native"
   test "$(printf '%s\n' "$native" | wc -l)" -eq 1
   test -d "$native"
   test -s "$native/appforge-agp-runtime.init.gradle"
   test -s "$native/appforge-prefab-exec-shim.init.gradle"
   echo "R99_EXPO_NATIVE_ROOT=$native"
   export APPFORGE_EXPO_NATIVE_ROOT="$native"
   echo R88_STAGE=EXPO_BUILD_TOOLS
   bt="$ANDROID_HOME/build-tools/36.0.0"
   test -d "$bt"
   grep -Eq '^Pkg.Revision[[:space:]]*=[[:space:]]*36\.0\.0[[:space:]]*$' "$bt/source.properties"
   test -x "$bt/aapt2"
   test -x "$bt/aidl"
   test -x "$bt/zipalign"
   test -s "$bt/lib/d8.jar"
   # AGP 8.11 defaults to Build Tools 35.0.0, which is not installed in
   # this sealed SDK. Select the real installed revision through the
   # public Android Components DSL lifecycle, after module build files
   # have been evaluated, before AGP creates variants and tasks.
   bt_init="$native/appforge-r189-build-tools.init.gradle"
   cat > "$bt_init" <<'GRADLE'
gradle.beforeProject { p ->
    ["com.android.application", "com.android.library", "com.android.dynamic-feature", "com.android.test"].each { pluginId ->
        p.pluginManager.withPlugin(pluginId) {
            def components = p.extensions.getByName("androidComponents")
            components.finalizeDsl { dsl ->
                def previous = dsl.buildToolsVersion
                dsl.buildToolsVersion = "36.0.0"
                if (dsl.buildToolsVersion != "36.0.0") {
                    throw new GradleException("R189_BUILD_TOOLS_SELECTION_FAILED:" + p.path)
                }
                println("R189_BUILD_TOOLS_MODULE=" + p.path + " PREVIOUS=" + previous + " SELECTED=" + dsl.buildToolsVersion)
            }
        }
    }
}
GRADLE
   echo R189_BUILD_TOOLS_INIT=READY
   echo R88_STAGE=EXPO_GRADLE_VERSION
   gradleVersion=$(sed -n 's|.*gradle-\([0-9][0-9.]*\)-[a-z]*\.zip.*|\1|p' "$project/gradle/wrapper/gradle-wrapper.properties")
   echo "R99_EXPO_GRADLE_VERSION=$gradleVersion"
   case "$gradleVersion" in 8.14.3|9.3.1) ;; *) echo R88_STAGE=EXPO_GRADLE_VERSION;exit 71;; esac
   test -x "$ROOT/gradle-$gradleVersion/bin/gradle"
   echo R88_STAGE=EXPO_GRADLE_APK
   cd "$project"
   # Do not discard the first compiler failure behind a Gradle stacktrace.
   native_diagnostics() {
     phase="$1"
     logfile="$2"
     echo "R139_NATIVE PHASE=$phase"
     if [ -f "$logfile" ]; then
       # Include the following lines; CMake's actual reason is often on a separate line.
       grep -Ei -A 14 -B 2 'CMake Error|C compiler.*not able|CXX compiler.*not able|FAILED:|ld.lld: error|clang: error|ninja: error|Exec format error|Permission denied|No such file or directory|cannot execute|try_compile' "$logfile" | head -n 70 | sed 's/^/R139_NATIVE GRADLE: /' || true
     fi
     # Read only known disposable native CMake/AGP log files. Never scan user projects.
     find "$native/cxx" "$project/app/.cxx" -type f \( -name CMakeError.log -o -name CMakeConfigureLog.yaml -o -name configure_stderr.txt -o -name configure_stdout.txt -o -name build_command.txt -o -name CMakeOutput.log \) 2>/dev/null | head -n 16 > /workspace/r139-native-logs
     while IFS= read -r log; do
       [ -f "$log" ] || continue
       echo "R139_NATIVE FILE=$log"
       case "$log" in
         *CMakeError.log|*configure_stderr.txt) tail -n 35 "$log";;
         *) grep -Ei -A 8 -B 1 'error|failed|not able|cannot execute|try_compile|clang|ld.lld|ninja' "$log" | tail -n 12 || true;;
       esac | cut -c 1-900 | sed 's/^/R139_NATIVE LOG: /'
     done < /workspace/r139-native-logs
     echo "R139_NATIVE END=$phase"
   }
   # Keep the actual failure in a small dedicated output block, not a stacktrace tail.
   # Only the disposable fixed fixture may acquire missing dependencies.
   # Keep the real plugin and use the installed JDK; do not disable TLS,
   # change plugin versions, or bypass the device download policy.
   gradle="$ROOT/gradle-$gradleVersion/bin/gradle"
   run_offline_apk() {
     "$gradle" -p . "-Pandroid.aapt2FromMavenOverride=$aapt2" -Pandroid.builder.sdkDownload=false --offline --no-daemon --no-configuration-cache --console=plain --stacktrace --init-script "$bt_init" --init-script "$native/appforge-agp-runtime.init.gradle" --init-script "$native/appforge-prefab-exec-shim.init.gradle" :app:assembleAppforgeAcceptance > /workspace/r109-expo-gradle.log 2>&1
   }
   apk_ok=0
   if run_offline_apk; then
     apk_ok=1
     echo R129_EXPO_OFFLINE_BUILD=PASS
   elif grep -Eiq 'No cached version|not available for offline mode|could not resolve plugin artifact|was not found in any of the following sources' /workspace/r109-expo-gradle.log; then
     echo R129_EXPO_DEPENDENCY_CLOSURE=OFFLINE_MISSING
     if [ "${APPFORGE_R91_NETWORK:-0}" = 1 ]; then
       echo R129_GRADLE_WARMUP=ONLINE_FIXED_FIXTURE
       export APPFORGE_DEVICE_OFFLINE=0
       # Resolve the actual APK task graph and artifacts, not just Gradle help.
       warmup_ok=0
       if "$gradle" -p . "-Pandroid.aapt2FromMavenOverride=$aapt2" -Pandroid.builder.sdkDownload=false --no-daemon --no-configuration-cache --console=plain --stacktrace -Porg.gradle.java.installations.auto-download=false -Porg.gradle.java.installations.paths="$JAVA_HOME" --init-script "$bt_init" --init-script "$native/appforge-agp-runtime.init.gradle" --init-script "$native/appforge-prefab-exec-shim.init.gradle" :app:assembleAppforgeAcceptance > /workspace/r129-expo-warmup.log 2>&1; then
         warmup_ok=1
         echo R129_GRADLE_WARMUP=PASS
       else
         echo R129_GRADLE_WARMUP=FAIL
         grep '^R189_BUILD_TOOLS_MODULE=' /workspace/r129-expo-warmup.log | head -n 40 || true
         awk '/^FAILURE:|^\* Where:|^\* What went wrong:/{emit=1} /^\* Try:|^\* Exception is:/{emit=0} emit{print;count++;if(count>=70)exit}' /workspace/r129-expo-warmup.log
         grep -Ei 'Caused by:|Could not resolve|Could not find|error:' /workspace/r129-expo-warmup.log | head -n 25 || true
         tail -n 8 /workspace/r129-expo-warmup.log
         native_diagnostics ONLINE /workspace/r129-expo-warmup.log
       fi
       export APPFORGE_DEVICE_OFFLINE=1
       # A failed real online build is already a negative result. Do not
       # repeat the entire task graph just to reproduce the same failure.
       if [ "$warmup_ok" != 1 ]; then
         cp /workspace/r129-expo-warmup.log /workspace/r109-expo-gradle.log
         echo R179_OFFLINE_RETRY=SKIPPED_ONLINE_FAILURE
         exit 1
       fi
       # Never accept an APK produced by the online warmup itself.
       rm -rf "$project/app/build/outputs/apk"
       echo R129_EXPO_OFFLINE_RETRY=START
       if "$gradle" -p . "-Pandroid.aapt2FromMavenOverride=$aapt2" -Pandroid.builder.sdkDownload=false --offline --rerun-tasks --no-daemon --no-configuration-cache --console=plain --stacktrace --init-script "$bt_init" --init-script "$native/appforge-agp-runtime.init.gradle" --init-script "$native/appforge-prefab-exec-shim.init.gradle" :app:assembleAppforgeAcceptance > /workspace/r109-expo-gradle.log 2>&1; then
         apk_ok=1
         echo R129_EXPO_OFFLINE_RETRY=PASS
       else
         echo R129_EXPO_OFFLINE_RETRY=FAIL
       fi
     else
       echo R129_GRADLE_WARMUP=DENIED_BY_POLICY
     fi
   fi
   if [ "$apk_ok" = 1 ]; then
     # Require real final DSL selection in the app and the exact failing
     # Expo module, from the successful offline task graph.
     grep -Eq '^R189_BUILD_TOOLS_MODULE=:app PREVIOUS=.* SELECTED=36\.0\.0$' /workspace/r109-expo-gradle.log
     grep -Eq '^R189_BUILD_TOOLS_MODULE=:expo PREVIOUS=.* SELECTED=36\.0\.0$' /workspace/r109-expo-gradle.log
     grep '^R189_BUILD_TOOLS_MODULE=' /workspace/r109-expo-gradle.log | head -n 40
     echo R189_BUILD_TOOLS_SELECTION=PASS
     tail -n 16 /workspace/r109-expo-gradle.log
   else
     rc=1
     echo R109_GRADLE_FAILURE_BEGIN
     grep '^R189_BUILD_TOOLS_MODULE=' /workspace/r109-expo-gradle.log | head -n 40 || true
     awk '/^FAILURE:|^\* Where:|^\* What went wrong:/{emit=1} /^\* Try:|^\* Exception is:/{emit=0} emit{print;count++;if(count>=100)exit}' /workspace/r109-expo-gradle.log
     grep -Ei 'Caused by:|Could not resolve|Could not find|No cached version|error:' /workspace/r109-expo-gradle.log | head -n 40 || true
     tail -n 12 /workspace/r109-expo-gradle.log
     echo R109_GRADLE_FAILURE_END
     native_diagnostics OFFLINE /workspace/r109-expo-gradle.log
     exit "$rc"
   fi
   find app/build/outputs/apk -type f -name '*.apk' > /workspace/r88-apks
   test "$(wc -l < /workspace/r88-apks)" -eq 1
   cp "$(cat /workspace/r88-apks)" /workspace/r88-output.apk
   ;;
 *) exit 71;;
esac
echo R88_STAGE=ARTIFACT
printf 'R88_PROJECT_PASS:%s\n' "$MODULE"
