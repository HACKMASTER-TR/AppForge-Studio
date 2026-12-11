#!/bin/sh
# Fixed offline fixtures only. Caller supplies an independent restored root.
set -eu
MODULE="$1"
ROOT=/opt/appforge-device
export LC_ALL=C APPFORGE_DEVICE_OFFLINE=1
export PATH="$ROOT/node-26.14.0/bin:$ROOT/jdk-17/bin:/usr/sbin:/usr/bin:/sbin:/bin"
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
   if [ "${APPFORGE_R539_BUNDLE:-0}" = 1 ]; then
     find "$project/app/build/outputs/bundle" -type f -name '*.aab' > /workspace/r539-aabs
     test "$(wc -l < /workspace/r539-aabs)" -eq 1
     cp "$(cat /workspace/r539-aabs)" /workspace/r539-output.aab
   fi
   ;;
 NODE_WEB)
   if [ "${APPFORGE_R539_BUNDLE:-0}" = 1 ]; then
     echo R88_STAGE=NODE_PINNED_VERSION
     node="$ROOT/node-26.14.0/bin/node"
     npm_cli="$ROOT/node-26.14.0/lib/node_modules/npm/bin/npm-cli.js"
     test -x "$node" && test -f "$npm_cli" || exit 42
     test "$("$node" --version)" = v26.14.0 || exit 42
     test "$("$node" "$npm_cli" --version)" = 12.2.3 || exit 42
     test "$(command -v node)" = "$node" || exit 42
     test "$(command -v npm)" = "$ROOT/node-26.14.0/bin/npm" || exit 42
     echo R539_PINNED_NODE=PASS
     echo R539_PINNED_NPM=PASS
   fi
   mkdir /workspace/source
   cd /workspace/source
   printf '%s\n' '{"name":"r88-node","version":"1.0.0","private":true,"scripts":{"build":"node build.cjs"}}' > package.json
   cat > build.cjs <<'R541_NODE_FIXTURE'
const fs=require('fs');
fs.mkdirSync('dist',{recursive:true});
const marker='APPFORGE_R88_NODE_'+(6*7);
fs.writeFileSync('dist/index.html','<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1"><title>R541 Node Web</title><style>html,body{margin:0;background:#07101F;color:#FFFFFF;font:16px sans-serif}main{box-sizing:border-box;min-height:100vh;display:flex;flex-direction:column;justify-content:space-between;text-align:center}header,footer{padding:12px;background:#174A63;color:#FFFFFF}p{margin:16px 8px;font-size:22px;font-weight:bold}input{margin:8px;padding:8px;max-width:80%}</style></head><body><main><header>SAFE AREA TOP</header><section><p>'+marker+'</p><input aria-label="Keyboard test" placeholder="Klavye testi"></section><footer>SAFE AREA BOTTOM</footer></main></body></html>');
R541_NODE_FIXTURE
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
   export HOME=/tmp/r88-home CARGO_HOME=/tmp/r88-cargo CARGO_NET_OFFLINE=true RUSTC="$ROOT/rust-1.100.1/bin/rustc"
   export PATH="$ROOT/rust-1.100.1/bin:$PATH"
   echo R88_STAGE=CARGO_WASM
   cargo="$ROOT/rust-1.100.1/bin/cargo"
   test -x "$cargo" && test -x "$RUSTC" || {
     echo 'APPFORGE_R539_RUST_TOOLCHAIN_MISSING' >&2
     exit 42
   }
   if [ "${APPFORGE_R539_BUNDLE:-0}" = 1 ]; then
     "$RUSTC" --version | grep -Eq '^rustc 1[.]100[.]1( |$)' || exit 42
     "$cargo" --version | grep -Eq '^cargo 1[.]100[.]1( |$)' || exit 42
     echo R539_PINNED_RUST=PASS
   fi
   "$cargo" generate-lockfile --offline
   "$cargo" build --frozen --offline --release --target wasm32-unknown-unknown
   cp target/wasm32-unknown-unknown/release/r88_probe.wasm /workspace/r88-output.wasm
   ;;
 RUST_ANDROID_NDK)
   echo R88_STAGE=RUST_ANDROID_LINK
   mkdir /tmp/r88-rust-android
   printf '%s\n' '#[no_mangle] pub extern "system" fn Java_com_appforge_r88_Native_answer(_: *mut core::ffi::c_void,_: *mut core::ffi::c_void)->i32{42}' > /tmp/r88-rust-android/lib.rs
   # Discover and functionally prove the production-pinned API26 linker before rustc.
   echo R88_STAGE=RUST_ANDROID_LINKER_PROBE
   # Only the host-authorized, seal-verified candidate matrix sets this flag.
   # discover_linker remains unchanged for legacy and installation probes.
   case "${APPFORGE_R545_NDK30_CANDIDATE:-0}" in
     0|1) ;;
     *) exit 64 ;;
   esac
   linker=$(/usr/bin/python3.12 -I -S -c 'import runpy,pathlib,sys; m=runpy.run_path("/workspace/runtime/rust-android.py"); print(m["select_linker"](pathlib.Path("/opt/appforge-device/android-sdk"),sys.argv[1]=="1"))' "${APPFORGE_R545_NDK30_CANDIDATE:-0}")
   if [ "${APPFORGE_R545_NDK30_CANDIDATE:-0}" = 1 ]; then
     test "$linker" = "$ROOT/r543-ndk30/bin/aarch64-linux-android26-clang"
     echo R545_NDK30_MATRIX_LINKER=PASS
   fi
   test -n "$linker"
   test -x "$linker"
   echo R88_STAGE=RUST_ANDROID_TARGET
   # Same target preparation as module-functional-test and normal JNI project
   # preparation: verified cached std into a fresh project-owned compiler.
   # The sealed base compiler intentionally does not contain Android std.
   prefix=/workspace/r88-rust-android-toolchain
   /usr/bin/python3.12 -I -S /workspace/runtime/rust-android.py --prepare-target \
       --prefix "$prefix" --base-prefix "$ROOT/rust-1.100.1" --cache "$ROOT/cache"
   echo R91_RUST_ANDROID_STD=PASS
   echo R88_STAGE=RUST_ANDROID_LINK
   "$prefix/bin/rustc" --version
   "$prefix/bin/rustc" --sysroot "$prefix" --print target-libdir --target aarch64-linux-android
   "$prefix/bin/rustc" --sysroot "$prefix" --edition=2021 --crate-name r88_probe --crate-type cdylib --target aarch64-linux-android -C linker="$linker" -C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384 /tmp/r88-rust-android/lib.rs -o /tmp/r88-rust-android/libr88.so
   echo R88_STAGE=RUST_ANDROID_ELF_VALIDATE
   /usr/bin/python3.12 -I -S -c 'import runpy,pathlib; m=runpy.run_path("/workspace/runtime/rust-android.py"); assert "Java_com_appforge_r88_Native_answer" in m["exports"](pathlib.Path("/tmp/r88-rust-android/libr88.so"))'
   cp /tmp/r88-rust-android/libr88.so /workspace/r88-output.so
   ;;
 WINDOWS_NATIVE)
   mkdir /workspace/source
   # R548 fixed visible Win32 probe: a zero-exit console fixture was not a
   # useful double-click acceptance test. No changes to user CMake projects.
   cat > /workspace/source/CMakeLists.txt <<'R548_CMAKE'
cmake_minimum_required(VERSION 3.16)
project(R88 LANGUAGES CXX)
add_executable(r88 WIN32 main.cpp)
target_link_libraries(r88 PRIVATE user32)
target_link_options(r88 PRIVATE -static-libgcc -static-libstdc++)
R548_CMAKE
   cat > /workspace/source/main.cpp <<'R548_WIN32'
#include <windows.h>
int WINAPI WinMain(HINSTANCE, HINSTANCE, LPSTR, int) {
    static_assert(sizeof(void*) == 8, "Windows x64 required");
    const int answer = 6 * 7;
    if (answer != 42) return 2;
    const int clicked = MessageBoxW(nullptr, L"APPFORGE_R548_WINDOWS_NATIVE_42",
        L"AppForge Windows Native x64", MB_OK | MB_ICONINFORMATION);
    return clicked == IDOK ? 0 : 3;
}
R548_WIN32
   echo R88_STAGE=CMAKE_WINDOWS
   /bin/sh /workspace/runtime/build-windows-native.sh
   test "$(cat /workspace/.appforge-windows-native-output)" = windows-native-out/r88.exe
   cp /workspace/windows-native-out/r88.exe /workspace/r88-output.exe
   ;;
 EXPO_REACT_NATIVE)
   if [ "${APPFORGE_R545_EXPO58_MATRIX:-0}" = 1 ]; then
     test "${APPFORGE_R540_TERMUX_CANDIDATE:-0}" = 1
     test "${APPFORGE_R539_BUNDLE:-0}" = 1
     test "${APPFORGE_R159_NATIVE_ONLY:-0}" = 0
     echo R88_STAGE=EXPO58_OFFLINE_NATIVE
     APPFORGE_R545_MATRIX_EXPORT=1 /bin/sh /workspace/runtime/r545-expo-candidate-smoke.sh offline
     test -s /workspace/r88-output.apk
     test -s /workspace/r539-output.aab
     echo R545_EXPO58_MATRIX_OUTPUTS=PASS
     echo R88_STAGE=ARTIFACT
     printf 'R88_PROJECT_PASS:%s\n' "$MODULE"
     exit 0
   fi
   echo R88_STAGE=EXPO_NODE_PREFLIGHT
   test -x "$ROOT/node-26.14.0/bin/node" || {
     echo 'APPFORGE_R539_EXPO_NODE_MISSING' >&2
     exit 42
   }
   if [ "${APPFORGE_R539_BUNDLE:-0}" = 1 ]; then
     test "$("$ROOT/node-26.14.0/bin/node" --version)" = v26.14.0 || exit 42
     test "$("$ROOT/node-26.14.0/bin/node" "$ROOT/node-26.14.0/lib/node_modules/npm/bin/npm-cli.js" --version)" = 12.2.3 || exit 42
     echo R539_PINNED_NODE=PASS
     echo R539_PINNED_NPM=PASS
   else
     "$ROOT/node-26.14.0/bin/node" --version
   fi
   /bin/sh /workspace/runtime/r199-expo-tools.sh
   if [ "${APPFORGE_R159_NATIVE_ONLY:-0}" = 1 ]; then
     test -s /workspace/r159-native.so
     echo R159_NATIVE_ONLY=PASS
     echo 'R159_NATIVE_PASS:EXPO_REACT_NATIVE'
     exit 0
   fi
   export ANDROID_HOME="$ROOT/expo-sdk-36" ANDROID_SDK_ROOT="$ROOT/expo-sdk-36"
   aapt2="$ROOT/android-sdk/build-tools/36.0.0/aapt2"
   mkdir /workspace/source
   cp /workspace/runtime/r88-expo-package.json /workspace/source/package.json
   cp /workspace/runtime/r88-expo-package-lock.json /workspace/source/package-lock.json
   printf '%s\n' '{"expo":{"name":"R88 Offline","slug":"r88-offline","version":"1.0.0","newArchEnabled":false,"android":{"package":"com.appforge.r88offline"}}}' > /workspace/source/app.json
   cat > /workspace/source/App.js <<'R541_EXPO_FIXTURE'
import React from "react";
import {StatusBar, Text, TextInput, View, StyleSheet} from "react-native";
const styles = StyleSheet.create({
  root: {flex: 1, backgroundColor: "#07101F", justifyContent: "space-between"},
  edge: {backgroundColor: "#174A63", padding: 12, alignItems: "center"},
  center: {alignItems: "center", padding: 12},
  text: {color: "#FFFFFF", fontSize: 16},
  answer: {color: "#FFFFFF", fontSize: 22, fontWeight: "bold"},
  input: {backgroundColor: "#FFFFFF", color: "#111111", marginTop: 12, padding: 12, width: "80%"}
});
export default function App() {
  return <View style={styles.root}>
    <StatusBar hidden={false} barStyle="light-content" />
    <View style={styles.edge}><Text style={styles.text}>SAFE AREA TOP</Text></View>
    <View style={styles.center}>
      <Text style={styles.answer}>R88 {6 * 7}</Text>
      <TextInput style={styles.input} placeholder="Klavye testi" placeholderTextColor="#555555" />
    </View>
    <View style={styles.edge}><Text style={styles.text}>SAFE AREA BOTTOM</Text></View>
  </View>;
}
R541_EXPO_FIXTURE
   # Exact locked dependencies, strictly offline. Report the real missing
   # cache key if npm fails; never substitute packages or claim a false PASS.
   echo R88_STAGE=EXPO_LOCK_CACHE
   export NPM_CONFIG_CACHE="$ROOT/npm-cache-expo54-v1"
   "$ROOT/node-26.14.0/bin/node" -e 'const l=require("/workspace/source/package-lock.json"); console.log("R90_EXPO_LOCK_ENTRIES="+Object.keys(l.packages||{}).length)'
   "$ROOT/node-26.14.0/bin/node" /workspace/runtime/r91-expo-cache.cjs
   echo R88_STAGE=EXPO_PREBUILD
   /bin/sh /workspace/runtime/build-expo.sh
   export ANDROID_HOME="$ROOT/expo-sdk-36" ANDROID_SDK_ROOT="$ROOT/expo-sdk-36" NODE_ENV=production
   project=/workspace/source/android
   # Fixed fixture only. Do not patch imported React Native projects or add
   # unpinned JS dependencies to the sealed offline graph.
   "$ROOT/node-26.14.0/bin/node" - "$project/app/src/main/java/com/appforge/r88offline/MainActivity.kt" <<'R541_EXPO_SAFE_AREA'
const fs = require('fs');
const file = process.argv[2];
const source = fs.readFileSync(file,'utf8');
const anchor = 'AppForgeExpoRuntimeProbe.mark(this, "MAIN_ACTIVITY_ONCREATE_RETURN")';
if (source.split(anchor).length !== 2) throw new Error('R541 Expo fixture activity anchor missing');
const code = `
    // APPFORGE_SAFE_AREA_V186
    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
    window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    if (android.os.Build.VERSION.SDK_INT >= 30) {
      window.setDecorFitsSystemWindows(false)
      window.insetsController?.show(android.view.WindowInsets.Type.systemBars())
      val root = findViewById<android.view.View>(android.R.id.content)
      root.setOnApplyWindowInsetsListener { v, insets ->
        val safe = insets.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.systemBars() or
            android.view.WindowInsets.Type.displayCutout())
        val ime = insets.getInsets(android.view.WindowInsets.Type.ime())
        val left=maxOf(safe.left, ime.left)
        val top=maxOf(safe.top, ime.top)
        val right=maxOf(safe.right, ime.right)
        val bottom=maxOf(safe.bottom, ime.bottom)
        v.setPadding(left, top, right, bottom)
        AppForgeExpoRuntimeProbe.mark(this, "R541_SAFE_AREA="+left+","+top+","+right+","+bottom)
        insets
      }
      root.post { root.requestApplyInsets() }
    }
`;
fs.writeFileSync(file,source.replace(anchor,anchor+'\n'+code));
R541_EXPO_SAFE_AREA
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
   cp /workspace/runtime/r199-expo-build-tools.init.gradle "$bt_init"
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
   export GRADLE_OPTS="${GRADLE_OPTS:-} -Dorg.gradle.internal.http.connectionTimeout=30000 -Dorg.gradle.internal.http.socketTimeout=60000"
   run_offline_apk() {
     set -- :app:assembleAppforgeAcceptance
     if [ "${APPFORGE_R539_BUNDLE:-0}" = 1 ]; then set -- "$@" :app:bundleAppforgeAcceptance; fi
     "$gradle" -p . "-Pandroid.aapt2FromMavenOverride=$aapt2" -Pandroid.builder.sdkDownload=false --offline --no-daemon --no-configuration-cache --console=plain --full-stacktrace --no-parallel --max-workers=2 -Porg.gradle.java.installations.auto-download=false -Porg.gradle.java.installations.paths="$JAVA_HOME" --init-script "$bt_init" --init-script "$native/appforge-agp-runtime.init.gradle" --init-script "$native/appforge-prefab-exec-shim.init.gradle" "$@" > /workspace/r109-expo-gradle.log 2>&1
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
       run_online_apk() {
         "$gradle" -p . "-Pandroid.aapt2FromMavenOverride=$aapt2" -Pandroid.builder.sdkDownload=false --no-daemon --no-configuration-cache --console=plain --full-stacktrace --no-parallel --max-workers=2 -Porg.gradle.java.installations.auto-download=false -Porg.gradle.java.installations.paths="$JAVA_HOME" --init-script "$bt_init" --init-script "$native/appforge-agp-runtime.init.gradle" --init-script "$native/appforge-prefab-exec-shim.init.gradle" :app:assembleAppforgeAcceptance --project-cache-dir "$1" > /workspace/r129-expo-warmup.log 2>&1
       }
       if run_online_apk /workspace/r340-project-cache-online; then
         warmup_ok=1
         echo R129_GRADLE_WARMUP=PASS
       else
         cp /workspace/r129-expo-warmup.log /workspace/r340-first-warmup.log
         if grep -Eiq "Read timed out|Connect timed out|Connection reset|SocketTimeoutException|expo-autolinking-plugin-shared" /workspace/r340-first-warmup.log; then
           echo R340_WARMUP_RETRY=START
           if run_online_apk /workspace/r340-project-cache-retry; then
             warmup_ok=1
             echo R340_WARMUP_RETRY=PASS
             echo R129_GRADLE_WARMUP=PASS
           else
             echo R340_WARMUP_RETRY=FAIL
           fi
         fi
         if [ "$warmup_ok" != 1 ]; then
         echo R129_GRADLE_WARMUP=FAIL
         grep '^R189_BUILD_TOOLS_MODULE=' /workspace/r129-expo-warmup.log | head -n 40 || true
         awk '/^FAILURE:|^\* Where:|^\* What went wrong:/{emit=1} /^\* Try:|^\* Exception is:/{emit=0} emit{print;count++;if(count>=70)exit}' /workspace/r129-expo-warmup.log
         grep -Ei 'Caused by:|Could not resolve|Could not find|error:' /workspace/r129-expo-warmup.log | head -n 25 || true
         tail -n 8 /workspace/r129-expo-warmup.log
         native_diagnostics ONLINE /workspace/r129-expo-warmup.log
         fi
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
       if "$gradle" -p . "-Pandroid.aapt2FromMavenOverride=$aapt2" -Pandroid.builder.sdkDownload=false --offline --rerun-tasks --no-daemon --no-configuration-cache --console=plain --full-stacktrace --no-parallel --max-workers=2 -Porg.gradle.java.installations.auto-download=false -Porg.gradle.java.installations.paths="$JAVA_HOME" --init-script "$bt_init" --init-script "$native/appforge-agp-runtime.init.gradle" --init-script "$native/appforge-prefab-exec-shim.init.gradle" :app:assembleAppforgeAcceptance > /workspace/r109-expo-gradle.log 2>&1; then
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
   if [ "${APPFORGE_R539_BUNDLE:-0}" = 1 ]; then
     find app/build/outputs/bundle -type f -name '*.aab' > /workspace/r539-aabs
     test "$(wc -l < /workspace/r539-aabs)" -eq 1
     cp "$(cat /workspace/r539-aabs)" /workspace/r539-output.aab
   fi
   ;;
 *) exit 71;;
esac
echo R88_STAGE=ARTIFACT
printf 'R88_PROJECT_PASS:%s\n' "$MODULE"
