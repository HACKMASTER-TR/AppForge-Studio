#!/bin/sh
# Only called for independently verified disposable packed Expo roots.
set -eu
core=/workspace/source/node_modules/expo-modules-core/android/src/fabric/CMakeLists.txt
main=/workspace/source/node_modules/expo-modules-core/android/CMakeLists.txt
test -f "$main" && test ! -L "$main"
ninja=/opt/appforge-device/expo-sdk-36/cmake/3.22.1/bin/ninja
test -f "$core" && test ! -L "$core"
test -f "$ninja" && test ! -L "$ninja" && test -x "$ninja"
test ! -e "$ninja.r519-original" && test ! -L "$ninja.r519-original"
test -f /workspace/runtime/r519-clang-retry.sh
test -f /workspace/runtime/r519-ninja-limit.sh
test -f /workspace/runtime/r536-native-cache.cjs
command -v timeout >/dev/null
timeout --kill-after=1s 2s /bin/sh -c 'exit 0'
test ! -e /workspace/r519-clang-events.log && test ! -L /workspace/r519-clang-events.log
# Do not replace existing project-supplied compiler launchers.
if grep -Fq R519_FABRIC_LAUNCHER "$core"; then exit 69; fi
cat >> "$core" <<'CMAKE'

# R519_FABRIC_LAUNCHER
if(TARGET fabric)
  get_target_property(r519_existing fabric CXX_COMPILER_LAUNCHER)
  if(r519_existing)
    message(FATAL_ERROR "R519 existing Fabric compiler launcher must be reviewed")
  endif()
  set_property(TARGET fabric PROPERTY CXX_COMPILER_LAUNCHER "/bin/sh;/workspace/runtime/r519-clang-retry.sh")
else()
  message(FATAL_ERROR "R519 Fabric target missing")
endif()
CMAKE
# R520: apply the same launcher to the main Expo Core target, too.
if grep -Fq R520_CORE_LAUNCHER "$main"; then exit 69; fi
cat >> "$main" <<'CMAKE'

# R520_CORE_LAUNCHER
if(TARGET expo-modules-core)
  get_target_property(r520_existing expo-modules-core CXX_COMPILER_LAUNCHER)
  if(r520_existing)
    message(FATAL_ERROR "R520 existing Expo Core compiler launcher must be reviewed")
  endif()
  set_property(TARGET expo-modules-core PROPERTY CXX_COMPILER_LAUNCHER "/bin/sh;/workspace/runtime/r519-clang-retry.sh")
else()
  message(FATAL_ERROR "R520 Expo Core target missing")
endif()
CMAKE
# The R149-verified wrapper uses absolute paths and survives a sibling rename.
cp -p "$ninja" "$ninja.r519-original"
cp /workspace/runtime/r519-ninja-limit.sh "$ninja.r519-new"
chmod 0755 "$ninja.r519-new"
mv -f "$ninja.r519-new" "$ninja"
"$ninja" --version
echo 'R523_EXPO_NATIVE_GUARD=READY NINJA_JOBS=2 RETRY_MAX=1 CXX_ATTEMPT_LIMIT_SEC=90 TARGETS=expo-modules-core,fabric'
