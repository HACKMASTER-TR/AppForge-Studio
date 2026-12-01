#!/bin/sh
# Shared verified Expo tools; invoke only inside independent scratch root.
set -eu
ROOT=/opt/appforge-device
export LC_ALL=C
export PATH="$ROOT/node-22.23.3/bin:$ROOT/jdk-17/bin:/usr/sbin:/usr/bin:/sbin:/bin"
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
   fi
   rm -rf -- "$abi_root"
   echo R199_SHARED_EXPO_TOOLS=PASS
