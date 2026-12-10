#!/bin/sh
set -eu

SOURCE="${APPFORGE_WINDOWS_NATIVE_SOURCE:-/workspace/source}"
BUILD_ROOT="/tmp/appforge-windows-native-$$"
BUILD="$BUILD_ROOT/build"
OUT="$BUILD_ROOT/out"
EXPORT="/workspace/windows-native-out"
MARKER="/workspace/.appforge-windows-native-output"
TOOLCHAIN="$BUILD_ROOT/windows-native-mingw-x64.cmake"

cleanup() {
  rm -rf "$BUILD_ROOT"
}

trap cleanup EXIT INT TERM

case "$SOURCE" in
  /workspace|/workspace/*) ;;
  *)
    echo "APPFORGE_WINDOWS_NATIVE_SOURCE_ESCAPE" >&2
    exit 71
    ;;
esac

case "$SOURCE" in
  *"/../"*|*/..|*"/./"*|*/.)
    echo "APPFORGE_WINDOWS_NATIVE_SOURCE_TRAVERSAL" >&2
    exit 71
    ;;
esac

test -f "$SOURCE/CMakeLists.txt" || {
  echo "APPFORGE_WINDOWS_NATIVE_CMAKELISTS_MISSING:$SOURCE" >&2
  exit 72
}

BUILD_TOOLS=/opt/appforge-device/windows-native-v1/cmake-4.5.1-ninja-1.13.2
test -x "$BUILD_TOOLS/bin/cmake" && test -x "$BUILD_TOOLS/bin/ninja" || {
  echo 'APPFORGE_WINDOWS_NATIVE_OFFLINE_TOOLCHAIN_MISSING' >&2
  exit 42
}
export PATH="$BUILD_TOOLS/bin:$PATH"
command -v x86_64-w64-mingw32-g++-posix >/dev/null
command -v x86_64-w64-mingw32-windres >/dev/null

rm -rf "$BUILD_ROOT" "$EXPORT" "$MARKER"
mkdir -p "$BUILD" "$OUT" "$EXPORT"

echo "APPFORGE_WINDOWS_NATIVE_BUILD_ROOT=/tmp"
echo "APPFORGE_WINDOWS_NATIVE_TRY_COMPILE=EXECUTABLE"

cat > "$TOOLCHAIN" <<'EOF'
set(CMAKE_SYSTEM_NAME Windows)
set(CMAKE_SYSTEM_PROCESSOR x86_64)
set(CMAKE_C_COMPILER x86_64-w64-mingw32-gcc-posix)
set(CMAKE_CXX_COMPILER x86_64-w64-mingw32-g++-posix)
set(CMAKE_RC_COMPILER x86_64-w64-mingw32-windres)
set(CMAKE_TRY_COMPILE_TARGET_TYPE EXECUTABLE)
EOF

configure_started=$(date +%s)
cmake \
  -S "$SOURCE" \
  -B "$BUILD" \
  -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN" \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_RUNTIME_OUTPUT_DIRECTORY="$OUT" \
  -DAPPFORGE_WINDOWS_NATIVE=ON

echo "R544_WINDOWS_CONFIGURE_SEC=$(( $(date +%s) - configure_started ))"
build_started=$(date +%s)
cmake --build "$BUILD" --parallel 2
echo "R544_WINDOWS_BUILD_SEC=$(( $(date +%s) - build_started ))"

LIST="$BUILD_ROOT/.appforge-native-exes.txt"
find "$OUT" -type f -iname '*.exe' -print | sort > "$LIST"
COUNT="$(wc -l < "$LIST" | tr -d ' ')"

if [ "$COUNT" -eq 0 ]; then
  echo "APPFORGE_WINDOWS_NATIVE_EXE_NOT_FOUND" >&2
  exit 73
fi

if [ "$COUNT" -ne 1 ]; then
  echo "APPFORGE_WINDOWS_NATIVE_EXE_AMBIGUOUS:$COUNT" >&2
  cat "$LIST" >&2
  echo "V1 için tek executable CMake target üret. Çoklu target seçimi sonraki kontratta açılacak." >&2
  exit 74
fi

EXE="$(cat "$LIST")"
test -s "$EXE"

file "$EXE" | grep -q 'PE32+ executable' || {
  echo "APPFORGE_WINDOWS_NATIVE_NOT_X64_PE" >&2
  file "$EXE" >&2 || true
  exit 75
}

NAME="$(basename "$EXE")"

case "$NAME" in
  ""|"."|".."|*"/"*|*"\\"*)
    echo "APPFORGE_WINDOWS_NATIVE_OUTPUT_ESCAPE" >&2
    exit 76
    ;;
esac

TARGET="$EXPORT/$NAME"

cp "$EXE" "$TARGET.part"
test -s "$TARGET.part"
cmp -s "$EXE" "$TARGET.part"
mv "$TARGET.part" "$TARGET"

test -s "$TARGET"

file "$TARGET" | grep -q 'PE32+ executable' || {
  echo "APPFORGE_WINDOWS_NATIVE_EXPORT_NOT_X64_PE" >&2
  exit 77
}

REL="windows-native-out/$NAME"

printf '%s\n' "$REL" > "$MARKER"

echo "APPFORGE_WINDOWS_NATIVE_BUILD=PASS"
echo "APPFORGE_WINDOWS_NATIVE_OUTPUT=$REL"
