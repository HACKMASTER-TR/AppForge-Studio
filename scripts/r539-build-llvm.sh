#!/bin/sh
# Run in an aarch64 Ubuntu build environment with preinstalled CMake,
# Ninja, Python, and a compatible host C++ compiler. No network operations.
set -eu
archive=$(realpath "${1:?path to llvm-project-23.1.7.src.tar.xz required}")
output=$(realpath -m "${2:?new output directory required}")
jobs=${3:-2}
case "$jobs" in ''|*[!0-9]*|0) exit 64;; esac
[ "$(uname -m)" = aarch64 ]
printf '%s  %s\n' dad1251bcc0b96000c6dc68097b571b7de9794cb77c30c0adbd35d297de6923c "$archive" | sha256sum -c -
mkdir "$output"
mkdir "$output/source"
tar --no-same-owner --no-same-permissions -xf "$archive" --strip-components=1 -C "$output/source"
cmake -S "$output/source/llvm" -B "$output/build" -G Ninja \
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$output/prefix" \
  -DLLVM_ENABLE_PROJECTS='clang;lld' -DLLVM_TARGETS_TO_BUILD=AArch64 \
  -DLLVM_INCLUDE_TESTS=OFF -DLLVM_INCLUDE_EXAMPLES=OFF -DLLVM_INCLUDE_BENCHMARKS=OFF \
  -DLLVM_ENABLE_TERMINFO=OFF -DLLVM_INSTALL_TOOLCHAIN_ONLY=ON
cmake --build "$output/build" --parallel "$jobs"
cmake --install "$output/build"
"$output/prefix/bin/clang" --version
"$output/prefix/bin/ld.lld" --version
file "$output/prefix/bin/clang-23"
