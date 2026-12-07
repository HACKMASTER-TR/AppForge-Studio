#!/bin/sh
set -eu
if [ -f /workspace/runtime/module-download-telemetry.sh ]; then
  . /workspace/runtime/module-download-telemetry.sh
fi

ROOT="/opt/appforge-device"
SDK="$ROOT/android-sdk"
READY="$ROOT/.ready-v5"
JAVA_HOME="$ROOT/jdk-17"
NODE_VERSION="26.14.0"
NODE_HOME="$ROOT/node-$NODE_VERSION"
ENGINE="${1:-webview-static}"
if [ "$ENGINE" = rust-native ];then READY="$ROOT/.rust-android-ndk-ready";fi
if [ -z "${APPFORGE_MODULE_ID:-}" ];then
 if [ "$ENGINE" = python-android ];then APPFORGE_MODULE_ID=PYTHON_ANDROID
 elif [ "$ENGINE" = rust-native ];then APPFORGE_MODULE_ID=RUST_ANDROID_NDK
 elif [ "$ENGINE" = expo ];then APPFORGE_MODULE_ID=EXPO_REACT_NATIVE
 else APPFORGE_MODULE_ID=ANDROID_CORE;fi
 export APPFORGE_MODULE_ID
fi
OFFLINE="${APPFORGE_DEVICE_OFFLINE:-0}"
SDK_LICENSE_ACCEPTED="${APPFORGE_ANDROID_SDK_LICENSE_ACCEPTED:-0}"
SDK_LICENSE_MARKER="$ROOT/.android-sdk-license-20260428"
HOST_ARCH="$(uname -m)"
REUSE_ANDROID_CORE="${APPFORGE_ANDROID_CORE_PREPARED:-0}"
EXPO_ARM64_CMAKE_MARKER="$ROOT/.expo-arm64-cmake-host-v2"
EXPO_ARM64_NDK_VERSION="27.1.12297006"
EXPO_ARM64_NDK_RELEASE="r27b"
EXPO_ARM64_NDK_SHA1="6fc476b2e57d7c01ac0c95817746b927035b9749"
EXPO_ARM64_NDK_MARKER="$ROOT/.expo-arm64-ndk-host-v3"
# Rust NDK and Expo ARM64 use a private, signed, pinned host prefix.
# No shared libc6 upgrade: preserve the verified 2.39-0ubuntu8.7 baseline.
NDK_HOST_ISOLATED=0
case "$ENGINE:$HOST_ARCH" in rust-native:aarch64|rust-native:arm64|expo:aarch64|expo:arm64) NDK_HOST_ISOLATED=1;;esac

CMDLINE_TOOLS_VERSION="15859902"
CMDLINE_TOOLS_SHA256="4e4c464f145a7512b57d088ac6c278c03c9eea610886b35a5e0804e74eedf583"

pinned_jdk_ready() {
  [ -x "$JAVA_HOME/bin/java" ] && [ -x "$JAVA_HOME/bin/javac" ] &&
  grep -Fxq 'JAVA_VERSION="17.0.21.1"' "$JAVA_HOME/release"
}

if [ "$OFFLINE" != 1 ]; then
mkdir -p "$ROOT"

cat > "$ROOT/ensure-gradle" <<'EOF'
#!/bin/sh
set -eu

version="${1:?Gradle version required}"
if [ -f /workspace/runtime/module-download-telemetry.sh ]; then
  . /workspace/runtime/module-download-telemetry.sh
fi
root="/opt/appforge-device"
dest="$root/gradle-$version"

if [ -x "$dest/bin/gradle" ]; then
  printf '%s\n' "$dest/bin/gradle"
  exit 0
fi

zip="$root/cache/gradle-$version-bin.zip"
sha="$root/cache/gradle-$version-bin.zip.sha256"

mkdir -p "$root/cache"

valid_cache=0

if [ -s "$zip" ] && [ -s "$sha" ]; then
  expected="$(tr -d '[:space:]' < "$sha")"

  if printf '%s  %s\n' "$expected" "$zip" |
       sha256sum -c - >/dev/null 2>&1; then
    valid_cache=1
  fi
fi

if [ "$valid_cache" -ne 1 ]; then

  if [ "${APPFORGE_DEVICE_OFFLINE:-0}" = "1" ]; then
    echo "APPFORGE_OFFLINE_GRADLE_MISSING: Gradle $version" >&2
    echo "Gerekli Gradle sürümü yerel önbellekte bulunamadı." >&2
    exit 42
  fi

  tmpzip="$zip.part.$$"
  tmpsha="$sha.part.$$"

  trap 'rm -f "$tmpzip" "$tmpsha"' 0

  curl -fL --retry 4 \
    "https://services.gradle.org/distributions/gradle-$version-bin.zip" \
    -o "$tmpzip"

  curl -fL --retry 4 \
    "https://services.gradle.org/distributions/gradle-$version-bin.zip.sha256" \
    -o "$tmpsha"

  expected="$(tr -d '[:space:]' < "$tmpsha")"

  printf '%s  %s\n' "$expected" "$tmpzip" |
    sha256sum -c -

  mv "$tmpzip" "$zip"
  mv "$tmpsha" "$sha"

  trap - 0
fi

unzip -q "$zip" -d "$root"

test -x "$dest/bin/gradle"

printf '%s\n' "$dest/bin/gradle"
EOF

chmod 0755 "$ROOT/ensure-gradle"
fi

if [ -f "$READY" ] \
   && [ "${APPFORGE_MODULE_REFRESH:-0}" != 1 ] \
   && [ -f "$SDK_LICENSE_MARKER" ] \
   && [ -x "$SDK/build-tools/36.0.0/aapt2" ] \
   && [ -f "$SDK/platforms/android-37.0/android.jar" ] \
   && [ -s "$SDK/platforms/android-37.0/package.xml" ] \
   && [ -s "$SDK/licenses/android-sdk-license" ] \
   && [ -x "$ROOT/gradle-9.3.1/bin/gradle" ] \
   && pinned_jdk_ready \
   && { [ "$ENGINE" != rust-native ] || {
        [ -f "$SDK/ndk/27.1.12297006/source.properties" ] &&
        [ -x "$SDK/cmake/3.22.1/bin/cmake" ] &&
        /usr/bin/python3.12 -I -S /workspace/runtime/rust-android.py --probe-linker --sdk "$SDK";
      }; } \
   && { [ "$ENGINE" != "node-web" ] || {
        [ "$("$NODE_HOME/bin/node" --version)" = "v$NODE_VERSION" ] &&
        [ "$("$NODE_HOME/bin/node" "$NODE_HOME/lib/node_modules/npm/bin/npm-cli.js" --version)" = 12.2.3 ];
      }; } \
   && { [ "$ENGINE" != "expo" ] || {
        [ -f "$SDK/platforms/android-36/android.jar" ] &&
        [ -f "$ROOT/expo-sdk-36/.appforge-expo-sdk36-view-v1" ] &&
        [ -f "$ROOT/expo-sdk-36/platforms/android-36/android.jar" ] &&
        [ ! -e "$ROOT/expo-sdk-36/platforms/android-37.0" ] &&
        [ ! -e "$ROOT/expo-sdk-36/platforms/android-37.0-2" ] &&
        [ -x "$NODE_HOME/bin/node" ] &&
        [ "$("$NODE_HOME/bin/node" --version)" = "v$NODE_VERSION" ] &&
        [ "$("$NODE_HOME/bin/node" "$NODE_HOME/lib/node_modules/npm/bin/npm-cli.js" --version)" = 12.2.3 ] &&
        {
          case "$HOST_ARCH" in
            aarch64|arm64)
              [ -f "$EXPO_ARM64_CMAKE_MARKER" ] &&
              [ -f "$EXPO_ARM64_NDK_MARKER" ] &&
              [ -x "$SDK/ndk/$EXPO_ARM64_NDK_VERSION/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" ] &&
              [ -x "$SDK/ndk/$EXPO_ARM64_NDK_VERSION/toolchains/llvm/prebuilt/linux-x86_64/bin/clang++" ] &&
              [ -x "$SDK/ndk/$EXPO_ARM64_NDK_VERSION/toolchains/llvm/prebuilt/linux-x86_64/bin/clang-18" ] &&
              grep -q 'APPFORGE_EXPO_ARM64_NDK_CLANG18_WRAPPER_V3'                 "$SDK/ndk/$EXPO_ARM64_NDK_VERSION/toolchains/llvm/prebuilt/linux-x86_64/bin/clang-18" &&
              "$SDK/ndk/$EXPO_ARM64_NDK_VERSION/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"                 --version >/dev/null 2>&1 &&
              [ -x "$SDK/cmake/3.22.1/bin/cmake" ] &&
              [ -x "$SDK/cmake/3.22.1/bin/ninja" ] &&
              "$SDK/cmake/3.22.1/bin/cmake" --version >/dev/null 2>&1 &&
              "$SDK/cmake/3.22.1/bin/ninja" --version >/dev/null 2>&1
              ;;
            *)
              true
              ;;
          esac
        };
      }; } \
   && { [ "$ENGINE" != "python-android" ] || {
        [ -x /usr/bin/python3.12 ] &&
        /usr/bin/python3.12 -c 'import sys; assert sys.version_info[:2] == (3, 12)' &&
        python3 -m pip --version >/dev/null 2>&1;
      }; } \
   && "$SDK/build-tools/36.0.0/aapt2" version >/dev/null 2>&1; then
  echo "APPFORGE_DEVICE_TOOLCHAIN_READY"
  exit 0
fi

if [ "$OFFLINE" = "1" ]; then
  echo "APPFORGE_OFFLINE_TOOLCHAIN_MISSING: Yerel Android araçları eksik veya hazır değil." >&2
  echo "İnternetsiz derleme için doğrulanmış SDK/JDK/Gradle ve ilgili dil araçları önceden hazırlanmalı." >&2
  exit 42
fi

if [ ! -f "$SDK_LICENSE_MARKER" ] &&
   [ "$SDK_LICENSE_ACCEPTED" != "1" ]; then
  echo "APPFORGE_ANDROID_SDK_LICENSE_REQUIRED" >&2
  echo "Android SDK kurulumu için lisans koşulları uygulama içinden açıkça kabul edilmeli." >&2
  exit 43
fi

export DEBIAN_FRONTEND=noninteractive
# A previous AppForge device-build attempt may have left Ubuntu's
# OpenJDK packages unpacked but unconfigured. Never purge a healthy
# installation; remove only broken/partial OpenJDK package states.
repair_broken_openjdk() {
  for pkg in \
    openjdk-17-jdk \
    openjdk-17-jdk-headless \
    openjdk-17-jre \
    openjdk-17-jre-headless
  do
    status="$(
      dpkg-query \
        -W \
        -f='${db:Status-Abbrev}' \
        "$pkg" \
        2>/dev/null \
        || true
    )"

    case "$status" in
      ""|ii*)
        ;;
      *)
        echo "APPFORGE_REPAIR_BROKEN_PACKAGE:$pkg:$status"
        dpkg \
          --purge \
          --force-all \
          "$pkg" \
          >/dev/null 2>&1 \
          || true
        ;;
    esac
  done
}

# Repairs change dpkg state too. They belong to the isolated module generation,
# never to an ordinary project build operating on the shared active runtime.
if [ "${APPFORGE_APT_MANAGED_INSTALL:-0}" != 1 ];then
 echo 'APPFORGE_APT_MODULAR_INSTALL_REQUIRED: prepare missing tools from the package manager' >&2
 exit 60
fi
if [ "$NDK_HOST_ISOLATED" != 1 ];then repair_broken_openjdk;fi

# Older AppForge device-toolchain revisions installed Node/npm
# unconditionally. A failed installation can leave dozens of
# node-* packages in unpacked/half-configured state inside the
# persistent Ubuntu rootfs. Even an Android-only build can then
# trigger dpkg configuration of those stale packages during the
# next unrelated apt transaction.
#
# Preserve every healthy package. Remove only stale/broken Node/npm
# package states when the current source engine does not need Node.
repair_stale_node_packages() {
  [ "$ENGINE" = "node-web" ] && return 0

  dpkg-query \
    -W \
    -f='${binary:Package}\t${db:Status-Abbrev}\n' \
    'node-*' \
    'npm' \
    2>/dev/null \
  | while IFS="$(printf '\t')" read -r pkg status
    do
      [ -n "$pkg" ] || continue

      case "$status" in
        ii*)
          # Healthy package: leave it untouched.
          ;;

        *)
          echo "APPFORGE_REPAIR_STALE_NODE:$pkg:$status"

          dpkg \
            --purge \
            --force-all \
            "$pkg" \
            >/dev/null 2>&1 \
            || true
          ;;
      esac
    done

  # Clear stale package metadata/dependency state left by a
  # previously interrupted universal Node installation.
  dpkg --audit || true

  /bin/sh /opt/appforge-device/telemetry-bin/apt-get \
    -f install \
    -y \
    --no-install-recommends \
    >/dev/null 2>&1 \
    || true
}

if [ "$NDK_HOST_ISOLATED" != 1 ];then repair_stale_node_packages;fi

/bin/sh /opt/appforge-device/telemetry-bin/apt-get update
if [ "$NDK_HOST_ISOLATED" = 1 ];then
  # No apt-get install or dpkg mutation. Ubuntu-signed R2 objects stay in a
  # dedicated host prefix. Runtime NDK C/C++ link probes remain mandatory.
  /bin/sh /workspace/runtime/install-ndk-host-isolated-v7.sh
  export PATH="/opt/appforge-device/ndk-host-v7/bin:$PATH"
else
if [ "$REUSE_ANDROID_CORE" != 1 ]; then
/bin/sh /opt/appforge-device/telemetry-bin/apt-get install -y --no-install-recommends \
  ca-certificates curl unzip zip xz-utils tar \
  git file \
  libstdc++6 zlib1g libpng16-16 \
  fontconfig libfreetype6
fi

if [ "$ENGINE" = "expo" ] || [ "$ENGINE" = rust-native ]; then
  case "$HOST_ARCH" in
    aarch64|arm64)
      /bin/sh /opt/appforge-device/telemetry-bin/apt-get install -y --no-install-recommends \
        cmake \
        ninja-build \
        clang \
        lld \
        llvm
      ;;
  esac
fi

case "$ENGINE" in
  node-web)
    /bin/sh /opt/appforge-device/telemetry-bin/apt-get install -y --no-install-recommends nodejs npm
    ;;
  python-android)
    /bin/sh /opt/appforge-device/telemetry-bin/apt-get install -y --no-install-recommends       python3       python3-pip       python3-venv python3.12 python3.12-minimal libpython3.12-minimal libpython3.12-stdlib

    test -x /usr/bin/python3.12

    /usr/bin/python3.12 -c       'import sys; assert sys.version_info[:2] == (3, 12)'

    echo "APPFORGE_PYTHON_BUILD_RUNTIME=3.12"
    ;;
esac
fi # end shared APT installation; isolated Rust NDK / Expo never modify dpkg

mkdir -p "$ROOT" "$SDK/platforms" "$SDK/build-tools" "$ROOT/cache"

# Legacy call sites retain their vendor SHA-1 as a secondary check only.
# Trust is now additionally pinned to SHA-256 of the reviewed official archive.
download_sha1() {
  compat_sha1="$2"; compat_out="$3"
  case "$1" in
    https://dl.google.com/android/repository/platform-37.0_r02.zip) compat_sha256="840b23e827f96e64aea4c89a1194aac3dc5f6bad37edb231c5c795d890330e8d" ;;
    https://dl.google.com/android/repository/platform-36_r02.zip) compat_sha256="37607369a28c5b640b3a7998868d45898ebcb777565a0e85f9acf36f29631d2e" ;;
    https://dl.google.com/android/repository/build-tools_r36_linux.zip) compat_sha256="5d9ac77fb6ff43d9da518a337b4fcf8f9097113df531d99ccefe80ef7ce8250b" ;;
    https://dl.google.com/android/repository/android-ndk-r27b-linux.zip) compat_sha256="33e16af1a6bbabe12cad54b2117085c07eab7e4fa67cdd831805f0e94fd826c1" ;;
    *) echo "Unreviewed archive: no SHA-256 pin" >&2; return 42 ;;
  esac
  download_sha256 "$1" "$compat_sha256" "$compat_out"
  echo "$compat_sha1  $compat_out" | sha1sum -c -
}

download_sha256() {
  url="$1"; sha="$2"; out="$3"
  if [ -s "$out" ] && echo "$sha  $out" | sha256sum -c - >/dev/null 2>&1; then return; fi
  rm -f "$out"
  if [ -n "${APPFORGE_NATIVE_DOWNLOAD_BROKER:-}" ]; then
    . /workspace/runtime/native-download-broker.sh
    appforge_native_download "$url" "$sha" "$out"
  else
    curl -fL --retry 4 --connect-timeout 20 "$url" -o "$out"
  fi
  echo "$sha  $out" | sha256sum -c -
}

ensure_node_runtime() {
  # npm/npx use /usr/bin/env node, including standalone Expo bootstrap.
  export PATH="$NODE_HOME/bin:$PATH"
  if [ -x "$NODE_HOME/bin/node" ] &&
     [ -x "$NODE_HOME/bin/npm" ] &&
     [ "$("$NODE_HOME/bin/node" "$NODE_HOME/lib/node_modules/npm/bin/npm-cli.js" --version)" = 12.2.3 ]; then
    "$NODE_HOME/bin/node" --version
    return 0
  fi

  arch="$(uname -m)"

  case "$arch" in
    aarch64|arm64)
      node_file="node-v26.14.0-linux-arm64.tar.xz"
      node_sha="99064162db575e6a4cf77a6c34ea278b41d535808078766ec6ebd833915e872b"
      ;;

    x86_64|amd64)
      node_file="node-v26.14.0-linux-x64.tar.xz"
      node_sha="9d71dc178e15eb59247e7acfc863b1ad501d0c8feffbec81ff775d43cfb0e8f1"
      ;;

    *)
      echo "Unsupported Node host architecture: $arch" >&2
      exit 54
      ;;
  esac

  archive="$ROOT/cache/$node_file"

  download_sha256 \
    "https://nodejs.org/dist/v26.14.0/$node_file" \
    "$node_sha" \
    "$archive"

  rm -rf "$NODE_HOME"
  mkdir -p "$NODE_HOME"

  tar \
    -xJf "$archive" \
    -C "$NODE_HOME" \
    --strip-components=1

  test -x "$NODE_HOME/bin/node"
  test -x "$NODE_HOME/bin/npm"
  . /workspace/runtime/r539-node-npm.sh
  appforge_install_npm "$NODE_HOME" "$ROOT/cache"

  "$NODE_HOME/bin/node" --version
  "$NODE_HOME/bin/npm" --version

  echo "APPFORGE_NODE26_READY"
}


ensure_jdk() {
  [ "${APPFORGE_MODULE_REFRESH:-0}" != 1 ] \
    && pinned_jdk_ready \
    && return

  arch="$(uname -m)"

  case "$arch" in
    aarch64|arm64)
      jdk_url="https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/OpenJDK17U-jdk_aarch64_linux_hotspot_17.0.21.1_2.tar.gz"
      jdk_sha="1d808f4b558e9de63d8ba3ead21ffc8b9de204894eff3c19d52c1480aa17cc58"
      ;;

    x86_64|amd64)
      jdk_url="https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/OpenJDK17U-jdk_x64_linux_hotspot_17.0.21.1_2.tar.gz"
      jdk_sha="0b0ac5eab6db6abaec68c9913bcddb31321e5da411c45073d520d9c125e6f7b4"
      ;;

    *)
      echo "Unsupported device JDK architecture: $arch" >&2
      exit 41
      ;;
  esac

  archive="$ROOT/cache/temurin-jdk17-$arch.tar.gz"

  download_sha256 \
    "$jdk_url" \
    "$jdk_sha" \
    "$archive"

  rm -rf "$JAVA_HOME"
  mkdir -p "$JAVA_HOME"

  tar \
    -xzf "$archive" \
    -C "$JAVA_HOME" \
    --strip-components=1

  pinned_jdk_ready
}

ensure_gradle() {
  version="$1"
  dest="$ROOT/gradle-$version"
  [ "${APPFORGE_MODULE_REFRESH:-0}" != 1 ] && [ -x "$dest/bin/gradle" ] && return
  zip="$ROOT/cache/gradle-$version-bin.zip"
  sha_file="$ROOT/cache/gradle-$version-bin.zip.sha256"
  case "$version" in
    9.3.1) expected="b266d5ff6b90eada6dc3b20cb090e3731302e553a27c5d3e4df1f0d76beaff06" ;;
    8.14.3) expected="bd71102213493060956ec229d946beee57158dbd89d0e62b91bca0fa2c5f3531" ;;
    *) echo "Unreviewed core Gradle version" >&2;return 42 ;;
  esac
  download_sha256 "https://services.gradle.org/distributions/gradle-$version-bin.zip" "$expected" "$zip"
  printf '%s\n' "$expected" > "$sha_file"
  rm -rf "$dest"
  unzip -q "$zip" -d "$ROOT"
  test -x "$dest/bin/gradle"
}


#
# APPFORGE_EXPO_ARM64_CMAKE_HOST_V2
#
# Google's SDK Linux CMake payload is not usable as an ARM64 Linux-host
# executable in the AppForge device rootfs. Keep AGP's expected SDK path
# while delegating execution to verified ARM64 Ubuntu CMake and Ninja.
#
ensure_expo_arm64_cmake_host() {
  { [ "$ENGINE" = "expo" ] || [ "$ENGINE" = rust-native ]; } || return 0

  case "$HOST_ARCH" in
    aarch64|arm64)

      cmake_host=/usr/bin/cmake
      ninja_host=/usr/bin/ninja
      cmake_image=/usr/bin/cmake
      ninja_image=/usr/bin/ninja
      if [ "$NDK_HOST_ISOLATED" = 1 ];then
        cmake_host="$ROOT/ndk-host-v7/bin/cmake"
        ninja_host="$ROOT/ndk-host-v7/bin/ninja"
        cmake_image="$ROOT/ndk-host-v7/sysroot/usr/bin/cmake"
        ninja_image="$ROOT/ndk-host-v7/sysroot/usr/bin/ninja"
      fi
      test -x "$cmake_host"
      test -x "$ninja_host"

      file -L "$cmake_image" |
        grep -Eqi 'aarch64|ARM aarch64' || {
          echo "APPFORGE_EXPO_CMAKE_HOST_ABI_MISMATCH" >&2
          file /usr/bin/cmake >&2 || true
          exit 61
        }

      file -L "$ninja_image" |
        grep -Eqi 'aarch64|ARM aarch64' || {
          echo "APPFORGE_EXPO_NINJA_HOST_ABI_MISMATCH" >&2
          file /usr/bin/ninja >&2 || true
          exit 62
        }

      cmake_dir="$SDK/cmake/3.22.1"
      cmake_bin="$cmake_dir/bin"

      mkdir -p "$cmake_bin"

      cat > "$cmake_bin/cmake" <<EOF
#!/bin/sh
exec "$cmake_host" "\$@"
EOF

      cat > "$cmake_bin/ninja" <<EOF
#!/bin/sh
exec "$ninja_host" "\$@"
EOF

      chmod 0755 \
        "$cmake_bin/cmake" \
        "$cmake_bin/ninja"

      cat > "$cmake_dir/source.properties" <<'EOF'
Pkg.Desc=AppForge ARM64 Host CMake Compatibility
Pkg.Revision=3.22.1
EOF

      test -x "$cmake_bin/cmake"
      test -x "$cmake_bin/ninja"

      "$cmake_bin/cmake" --version
      "$cmake_bin/ninja" --version

      touch "$EXPO_ARM64_CMAKE_MARKER"

      echo "APPFORGE_EXPO_ARM64_CMAKE_HOST=PASS"
      echo "APPFORGE_EXPO_ARM64_CMAKE_PATH=$cmake_bin/cmake"
      echo "APPFORGE_EXPO_ARM64_NINJA_PATH=$cmake_bin/ninja"
      ;;

    *)
      echo "APPFORGE_EXPO_ARM64_CMAKE_HOST=NOT_REQUIRED:$HOST_ARCH"
      ;;
  esac
}


#
# APPFORGE_EXPO_ARM64_NDK_HOST_V3
#
# Google's official Linux NDK payload is an x86_64-host package.
# AppForge keeps its official sysroot, target libraries, headers,
# CMake files and Android target data, but replaces host-executed
# LLVM binaries with ARM64 Ubuntu LLVM wrappers.
#
# ARM64 installation deliberately avoids sdkmanager for the NDK:
# some package processing paths can reach the x86_64 clang payload
# before AppForge has installed the ARM64 compatibility wrappers.
#
ensure_expo_arm64_ndk_host() {
  { [ "$ENGINE" = "expo" ] || [ "$ENGINE" = rust-native ]; } || return 0

  case "$HOST_ARCH" in
    aarch64|arm64)

      ndk_host_bin=/usr/bin
      ndk_clang_image=/usr/bin/clang
      if [ "$NDK_HOST_ISOLATED" = 1 ];then
        ndk_host_bin="$ROOT/ndk-host-v7/bin"
        ndk_clang_image="$ROOT/ndk-host-v7/sysroot/usr/lib/llvm-18/bin/clang"
      fi
      for tool in clang clang++ ld.lld llvm-ar llvm-ranlib llvm-strip llvm-nm llvm-objcopy llvm-readelf;do
        test -x "$ndk_host_bin/$tool"
      done

      file -L "$ndk_clang_image" |
        grep -Eqi 'aarch64|ARM aarch64' || {
          echo "APPFORGE_EXPO_HOST_CLANG_ABI_MISMATCH" >&2
          file -L /usr/bin/clang >&2 || true
          exit 63
        }

      ndk="$SDK/ndk/$EXPO_ARM64_NDK_VERSION"
      host="$ndk/toolchains/llvm/prebuilt/linux-x86_64"
      bin="$host/bin"

      payload_ready=0

      if [ -f "$ndk/source.properties" ] &&
         grep -q "$EXPO_ARM64_NDK_VERSION" "$ndk/source.properties" &&
         [ -d "$host/sysroot" ] &&
         [ -d "$host/lib/clang" ]; then

        if [ -e "$bin/clang-18" ] ||
           [ -L "$bin/clang-18" ]; then
          payload_ready=1
        fi
      fi

      if [ "$payload_ready" -eq 1 ]; then
        echo "APPFORGE_EXPO_NDK_PAYLOAD_REUSE=PASS"
      else
        archive="$ROOT/cache/android-ndk-$EXPO_ARM64_NDK_RELEASE-linux.zip"
        stage="$ROOT/expo-ndk-$EXPO_ARM64_NDK_RELEASE-unpack"

        echo "APPFORGE_EXPO_NDK_DIRECT_DOWNLOAD_START=$EXPO_ARM64_NDK_RELEASE"

        download_sha1 \
          "https://dl.google.com/android/repository/android-ndk-$EXPO_ARM64_NDK_RELEASE-linux.zip" \
          "$EXPO_ARM64_NDK_SHA1" \
          "$archive"

        rm -rf "$stage"
        mkdir -p "$stage"

        unzip -q \
          "$archive" \
          -d "$stage"

        source_ndk="$stage/android-ndk-$EXPO_ARM64_NDK_RELEASE"

        test -f "$source_ndk/source.properties"

        grep -q \
          "$EXPO_ARM64_NDK_VERSION" \
          "$source_ndk/source.properties"

        test -d \
          "$source_ndk/toolchains/llvm/prebuilt/linux-x86_64/sysroot"

        test -e \
          "$source_ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/clang-18"

        rm -rf "$ndk"
        mkdir -p "$(dirname "$ndk")"

        mv \
          "$source_ndk" \
          "$ndk"

        rm -rf "$stage"

        host="$ndk/toolchains/llvm/prebuilt/linux-x86_64"
        bin="$host/bin"

        echo "APPFORGE_EXPO_NDK_DIRECT_INSTALL=PASS"
      fi

      resource_dir="$(
        find "$host/lib/clang" \
          -mindepth 1 \
          -maxdepth 1 \
          -type d \
          -print |
        sort -V |
        tail -n 1
      )"

      test -n "$resource_dir"
      test -d "$resource_dir"

      test -f         "$resource_dir/lib/linux/libclang_rt.builtins-aarch64-android.a"

      test -f         "$resource_dir/lib/linux/aarch64/libunwind.a"

      echo "APPFORGE_EXPO_ARM64_NDK_COMPILER_RT_FILE=PASS"
      echo "APPFORGE_EXPO_ARM64_NDK_LIBUNWIND_FILE=PASS"

      backup="$ROOT/expo-ndk-host-originals/$EXPO_ARM64_NDK_VERSION-v2/bin"

      mkdir -p "$backup"

      require_ndk_entry() {
        path="$1"

        if [ ! -e "$path" ] &&
           [ ! -L "$path" ]; then
          echo "APPFORGE_EXPO_NDK_ENTRY_MISSING:$path" >&2
          exit 66
        fi
      }

      preserve_ndk_entry() {
        name="$1"
        source="$bin/$name"
        target="$backup/$name"

        require_ndk_entry "$source"

        if [ ! -e "$target" ] &&
           [ ! -L "$target" ]; then
          mv "$source" "$target"
        else
          rm -f "$source"
        fi
      }

      write_clang_wrapper() {
        name="$1"
        executable="$2"
        marker="$3"

        preserve_ndk_entry "$name"

        cat > "$bin/$name" <<EOF
#!/bin/sh
# $marker

appforge_linking=1
appforge_runtime=1

for appforge_arg in "\$@"; do
  case "\$appforge_arg" in
    -c|-S|-E|-M|-MM|-fsyntax-only|--version|-dumpversion|-dumpmachine|-print-*|-###)
      appforge_linking=0
      ;;
    -nostdlib|-nodefaultlibs)
      appforge_runtime=0
      ;;
  esac
done

if [ "\$appforge_linking" -eq 1 ] &&
   [ "\$appforge_runtime" -eq 1 ]; then
  exec $executable \
    -resource-dir="$resource_dir" \
    -B"$bin" \
    --rtlib=compiler-rt \
    --unwindlib=libunwind \
    -L"$resource_dir/lib/linux/aarch64" \
    "\$@" \
    --ld-path=/usr/lib/llvm-18/bin/ld.lld
fi

# R46: if caller suppressed default runtime linking, still route a true
# link to the already authenticated guest-native Ubuntu ARM64 LLD.
if [ "\$appforge_linking" -eq 1 ]; then
  exec $executable \
    -resource-dir="$resource_dir" \
    "\$@" \
    --ld-path=/usr/lib/llvm-18/bin/ld.lld
fi

exec $executable \
  -resource-dir="$resource_dir" \
  "\$@"
EOF

        chmod 0755 "$bin/$name"
      }

      write_tool_wrapper() {
        name="$1"
        executable="$2"
        marker="$3"

        preserve_ndk_entry "$name"

        cat > "$bin/$name" <<EOF
#!/bin/sh
# $marker
exec $executable "\$@"
EOF

        chmod 0755 "$bin/$name"
      }

      write_clang_wrapper \
        clang-18 \
        $ndk_host_bin/clang \
        APPFORGE_EXPO_ARM64_NDK_CLANG18_WRAPPER_V3

      write_clang_wrapper \
        clang \
        $ndk_host_bin/clang \
        APPFORGE_EXPO_ARM64_NDK_CLANG_WRAPPER_V3

      write_clang_wrapper \
        clang++ \
        $ndk_host_bin/clang++ \
        APPFORGE_EXPO_ARM64_NDK_CLANGXX_WRAPPER_V3

      # R45: R44 verified a byte-identical guest-native LLD executable and
      # link, but the NDK wrapper still chained through the older host-tool.
      # Use the already authenticated guest ELF directly from this NDK entry;
      # never change the shared loader, guest /usr, other tools or user files.
      r45_signed_lld="$ROOT/ndk-host-v7/sysroot/usr/lib/llvm-18/bin/lld"
      r45_guest_lld=/usr/lib/llvm-18/bin/lld
      r45_guest_link=/usr/lib/llvm-18/bin/ld.lld
      r45_mode="$ROOT/ndk-host-v7/lld-launch-mode-r44"
      [ -f "$r45_mode" ] && [ ! -L "$r45_mode" ] &&
      [ "$(cat "$r45_mode")" = guest-lld-direct ] &&
      [ -f "$r45_signed_lld" ] && [ ! -L "$r45_signed_lld" ] &&
      [ -f "$r45_guest_lld" ] && [ ! -L "$r45_guest_lld" ] &&
      [ -x "$r45_guest_lld" ] &&
      [ -L "$r45_guest_link" ] &&
      [ "$(readlink "$r45_guest_link")" = lld ] &&
      cmp -s "$r45_signed_lld" "$r45_guest_lld" || {
        echo 'APPFORGE_R45_NDK_LLD_GUEST_IDENTITY=FAILED' >&2; exit 69;
      }
      echo 'APPFORGE_R45_NDK_LLD_GUEST_IDENTITY=PASS'

      preserve_ndk_entry ld.lld
      cat > "$bin/ld.lld" <<'R45_LLD_ENTRY'
#!/bin/sh
# APPFORGE_EXPO_ARM64_NDK_LLD_WRAPPER_V2
# APPFORGE_EXPO_ARM64_NDK_LLD_GUEST_DIRECT_R45
set -eu
prefix=/opt/appforge-device/ndk-host-v7
[ -f "$prefix/lld-launch-mode-r44" ] &&
[ ! -L "$prefix/lld-launch-mode-r44" ] &&
[ "$(cat "$prefix/lld-launch-mode-r44")" = guest-lld-direct ] &&
[ -f /usr/lib/llvm-18/bin/lld ] &&
[ ! -L /usr/lib/llvm-18/bin/lld ] &&
[ -L /usr/lib/llvm-18/bin/ld.lld ] &&
[ "$(readlink /usr/lib/llvm-18/bin/ld.lld)" = lld ] || exit 69
unset PROROOT_GUEST_EXE CMAKE_ROOT
LD_LIBRARY_PATH="/usr/lib/aarch64-linux-gnu:/usr/lib/llvm-18/lib:/lib/aarch64-linux-gnu:$prefix/sysroot/usr/lib/llvm-18/lib:$prefix/sysroot/usr/lib/aarch64-linux-gnu:$prefix/sysroot/lib/aarch64-linux-gnu"
export LD_LIBRARY_PATH
exec /usr/lib/llvm-18/bin/ld.lld "$@"
R45_LLD_ENTRY
      chmod 0755 "$bin/ld.lld"

      # R43: -fuse-ld=lld must resolve the signed ARM64 LLD wrapper. The
      # private NDK bin directory is passed with -B to the genuine Clang
      # linker-driver; no linker replacement and no false READY.
      [ -f "$bin/ld.lld" ] && [ ! -L "$bin/ld.lld" ] &&
      [ -x "$bin/ld.lld" ] || {
        echo 'APPFORGE_R43_NDK_LLD_WRAPPER_MISSING' >&2; exit 69;
      }
      # R46: the original NDK-bin shell entry is rejected by this PRoot
      # launcher (R45 confirmed errno 22). Record it, but do not mistake
      # this rejection for a failure of the already SHA-verified guest ELF.
      # The following C and C++ probes must genuinely link before READY.
      r45_lld_log="$ROOT/r45-ndk-lld-version.log"
      r46_sdk_wrapper_ok=0
      if "$bin/ld.lld" --version >"$r45_lld_log" 2>&1;then
        [ -s "$r45_lld_log" ] || {
          echo 'APPFORGE_R45_NDK_LLD_EMPTY_VERSION=FAILED' >&2; exit 69;
        }
        echo 'APPFORGE_R45_NDK_LLD_DIRECT_EXECUTION=PASS'
        echo 'APPFORGE_R43_NDK_LLD_EXECUTION=PASS'
        r46_sdk_wrapper_ok=1
      else
        echo 'APPFORGE_R45_NDK_LLD_DIRECT_EXECUTION=FAILED' >&2
        if [ -s "$r45_lld_log" ];then
          sed -n '1,12p' "$r45_lld_log" | cut -c 1-240 | \
            while IFS= read -r r45_error;do
              echo "APPFORGE_R45_LLD_STDERR=$r45_error" >&2
            done
        else
          echo 'APPFORGE_R45_LLD_STDERR=EMPTY' >&2
        fi
        echo 'APPFORGE_R43_NDK_LLD_EXECUTION=FAILED' >&2
        echo 'APPFORGE_R46_NDK_BIN_LLD=REJECTED_BY_PROOT' >&2
      fi
      # Historical R43 search mode was:
      # APPFORGE_R43_NDK_LLD_SEARCH_PATH=EXPLICIT_PRIVATE_BIN
      # The R46 compiler path bypasses that rejected SDK-bin shell entry.
      r46_guest_version="$ROOT/r46-guest-lld-version.log"
      if ! LD_LIBRARY_PATH="/usr/lib/aarch64-linux-gnu:/usr/lib/llvm-18/lib:/lib/aarch64-linux-gnu" \
        /usr/lib/llvm-18/bin/ld.lld --version >"$r46_guest_version" 2>&1;then
        echo 'APPFORGE_R46_VERIFIED_GUEST_LLD=FAILED' >&2
        sed -n '1,12p' "$r46_guest_version" | cut -c 1-220 | \
          while IFS= read -r r46_error;do
            echo "APPFORGE_R46_LLD_STDERR=$r46_error" >&2
          done
        exit 69
      fi
      grep -F 'LLD' "$r46_guest_version" >/dev/null || {
        echo 'APPFORGE_R46_GUEST_LLD_VERSION_INVALID' >&2; exit 69;
      }
      grep -F -- '--ld-path=/usr/lib/llvm-18/bin/ld.lld' "$bin/clang" >/dev/null &&
      grep -F -- '--ld-path=/usr/lib/llvm-18/bin/ld.lld' "$bin/clang++" >/dev/null || {
        echo 'APPFORGE_R46_CLANG_LINKER_ROUTE_MISSING' >&2; exit 69;
      }
      echo 'APPFORGE_R46_VERIFIED_GUEST_LLD=PASS'
      echo 'APPFORGE_R46_CLANG_LINKER_ROUTE=SIGNED_GUEST_ABSOLUTE_PATH'

      write_tool_wrapper \
        llvm-ar \
        $ndk_host_bin/llvm-ar \
        APPFORGE_EXPO_ARM64_NDK_AR_WRAPPER_V2

      write_tool_wrapper \
        llvm-ranlib \
        $ndk_host_bin/llvm-ranlib \
        APPFORGE_EXPO_ARM64_NDK_RANLIB_WRAPPER_V2

      write_tool_wrapper \
        llvm-strip \
        $ndk_host_bin/llvm-strip \
        APPFORGE_EXPO_ARM64_NDK_STRIP_WRAPPER_V2

      write_tool_wrapper \
        llvm-nm \
        $ndk_host_bin/llvm-nm \
        APPFORGE_EXPO_ARM64_NDK_NM_WRAPPER_V2

      write_tool_wrapper \
        llvm-objcopy \
        $ndk_host_bin/llvm-objcopy \
        APPFORGE_EXPO_ARM64_NDK_OBJCOPY_WRAPPER_V2

      write_tool_wrapper \
        llvm-readelf \
        $ndk_host_bin/llvm-readelf \
        APPFORGE_EXPO_ARM64_NDK_READELF_WRAPPER_V2

      grep -q \
        'APPFORGE_EXPO_ARM64_NDK_CLANG18_WRAPPER_V3' \
        "$bin/clang-18"

      "$bin/clang" --version
      "$bin/clang++" --version

      # R55: run -### only after a fixed AppForge-owned probe has failed.
      # This emits diagnostics, never reruns a link or a user project.
      r55_link_failure() {
        r55_phase="$1"
        r55_driver="$2"
        shift 2
        echo "APPFORGE_R55_FAILED_STAGE=$r55_phase" >&2
        r55_file_state() {
          r55_label="$1"
          r55_path="$2"
          if [ -L "$r55_path" ]; then r55_state=SYMLINK_REJECTED
          elif [ -f "$r55_path" ]; then r55_state=PRESENT
          else r55_state=ABSENT
          fi
          printf 'APPFORGE_R55_%s=%s\n' "$r55_label" "$r55_state" >&2
        }
        r55_lib="$host/sysroot/usr/lib/aarch64-linux-android/26"
        r55_file_state API26_HEADER "$host/sysroot/usr/include/unistd.h"
        r55_file_state API26_CRTBEGIN "$r55_lib/crtbegin_so.o"
        r55_file_state API26_CRTEND "$r55_lib/crtend_so.o"
        r55_file_state API26_LIBC "$r55_lib/libc.so"
        r55_file_state API26_LIBDL "$r55_lib/libdl.so"
        # -### is Clang's print-only driver mode. Bound fixed-probe output.
        "$r55_driver" -### "$@" 2>&1 |
          grep -E 'ld[.]lld|--sysroot|crtbegin|crtend|-L' |
          tail -n 5 | cut -c 1-500 |
          while IFS= read -r r55_line; do
            printf 'APPFORGE_R55_CLANG_DRIVER=%s\n' "$r55_line" >&2
          done
      }

      probe="$ROOT/expo-ndk-arm64-probe-v2"

      rm -rf "$probe"
      mkdir -p "$probe"

      cat > "$probe/probe.c" <<'EOF'
int main(void) {
  return 0;
}
EOF

      [ -s "$probe/probe.c" ] || {
        echo "APPFORGE_NDK_C_PROBE_SOURCE_MISSING" >&2;exit 67;
      }
      if ! "$bin/clang" \
        --target=aarch64-linux-android24 \
        --sysroot="$host/sysroot" \
        -fuse-ld=lld \
        "$probe/probe.c" \
        -o "$probe/probe";then
        r55_link_failure C_API24 "$bin/clang" \
          --target=aarch64-linux-android24 --sysroot="$host/sysroot" \
          -fuse-ld=lld "$probe/probe.c" -o "$probe/probe"
        echo 'APPFORGE_R43_NDK_C_LLD_LINK=FAILED' >&2; exit 69
      fi
      echo 'APPFORGE_R43_NDK_C_LLD_LINK=PASS'
      echo 'APPFORGE_R46_REAL_C_GUEST_LLD_LINK=PASS'

      file "$probe/probe" |
        grep -Eqi 'aarch64|ARM aarch64' || {
          echo "APPFORGE_EXPO_NDK_C_PROBE_ABI_FAIL" >&2
          file "$probe/probe" >&2 || true
          exit 67
        }

      cat > "$probe/probe.cpp" <<'EOF'
#include <cstddef>

extern "C" int appforge_cpp_probe() {
  return sizeof(void*) == 8 ? 0 : 1;
}

int main() {
  return appforge_cpp_probe();
}
EOF

      [ -s "$probe/probe.cpp" ] && [ ! -L "$probe/probe.cpp" ] || {
        echo 'APPFORGE_R47_CPP_SOURCE_MISSING=FAILED' >&2; exit 69;
      }
      echo 'APPFORGE_R47_CPP_SOURCE_PRESENT=PASS'
      r47_cpp_log="$ROOT/r47-guest-clangxx-compile.log"
      if ! "$bin/clang++" \
        --target=aarch64-linux-android24 \
        --sysroot="$host/sysroot" \
        -stdlib=libc++ \
        -fPIC \
        -c \
        "$probe/probe.cpp" \
        -o "$probe/probe.o" >"$r47_cpp_log" 2>&1;then
        echo 'APPFORGE_R47_GUEST_CPP_COMPILE=FAILED' >&2
        sed -n '1,16p' "$r47_cpp_log" | cut -c 1-220 | \
          while IFS= read -r r47_error;do
            echo "APPFORGE_R47_CPP_STDERR=$r47_error" >&2
          done
        exit 69
      fi
      test -s "$probe/probe.o" || {
        echo 'APPFORGE_R47_CPP_OBJECT_MISSING=FAILED' >&2;exit 69;
      }
      echo 'APPFORGE_R47_GUEST_CPP_COMPILE=PASS'

      file "$probe/probe.o" |
        grep -Eqi 'aarch64|ARM aarch64' || {
          echo "APPFORGE_EXPO_NDK_CPP_PROBE_ABI_FAIL" >&2
          file "$probe/probe.o" >&2 || true
          exit 68
        }

      r47_ar_log="$ROOT/r47-llvm-ar.log"
      if ! "$bin/llvm-ar" \
        rcs \
        "$probe/libappforge-probe.a" \
        "$probe/probe.o" >"$r47_ar_log" 2>&1;then
        echo 'APPFORGE_R47_LLVM_AR=FAILED' >&2
        sed -n '1,16p' "$r47_ar_log" | cut -c 1-220 | \
          while IFS= read -r r47_error;do
            echo "APPFORGE_R47_AR_STDERR=$r47_error" >&2
          done
        exit 69
      fi
      test -s "$probe/libappforge-probe.a" || {
        echo 'APPFORGE_R47_LLVM_AR_EMPTY=FAILED' >&2;exit 69;
      }
      echo 'APPFORGE_R47_LLVM_AR=PASS'
      echo 'APPFORGE_R48_GUEST_AR_REAL_OBJECT_ARCHIVE=PASS'

      if ! "$bin/clang++"         --target=aarch64-linux-android24         --sysroot="$host/sysroot"         -stdlib=libc++         -fuse-ld=lld         "$probe/probe.cpp"         -o "$probe/probe-cpp";then
        r55_link_failure CPP_API24 "$bin/clang++" \
          --target=aarch64-linux-android24 --sysroot="$host/sysroot" \
          -stdlib=libc++ -fuse-ld=lld "$probe/probe.cpp" -o "$probe/probe-cpp"
        echo 'APPFORGE_R43_NDK_CPP_LLD_LINK=FAILED' >&2; exit 69
      fi
      echo 'APPFORGE_R43_NDK_CPP_LLD_LINK=PASS'
      echo 'APPFORGE_R46_REAL_CPP_GUEST_LLD_LINK=PASS'

      file "$probe/probe-cpp" |
        grep -Eqi 'aarch64|ARM aarch64' || {
          echo "APPFORGE_EXPO_NDK_CPP_LINK_ABI_FAIL" >&2
          file "$probe/probe-cpp" >&2 || true
          exit 69
        }

      echo "APPFORGE_EXPO_ARM64_NDK_COMPILER_RT_LINK=PASS"
      echo "APPFORGE_EXPO_ARM64_NDK_CXX_LINK=PASS"

      # R50: do not change the proven C/C++ toolchain or its wrappers.
      # Rust/Cargo needs a dedicated, pinned API26 target and Android sysroot
      # because the replaced Ubuntu host Clang does not automatically locate
      # the NDK's bionic headers / API26 CRT and libraries.
      r50_sysroot="$host/sysroot"
      r50_rust_linker="$bin/appforge-rust-aarch64-linux-android26-clang"
      if [ ! -f "$r50_sysroot/usr/include/unistd.h" ];then
        echo 'APPFORGE_R50_SYSROOT_UNISTD=NOT_FOUND' >&2
        exit 69
      fi
      if [ ! -d "$r50_sysroot/usr/lib/aarch64-linux-android/26" ];then
        echo 'APPFORGE_R50_SYSROOT_API26_LIBS=NOT_FOUND' >&2
        exit 69
      fi
      [ ! -L "$r50_sysroot" ] && [ -x "$bin/clang" ] || {
        echo 'APPFORGE_R50_SYSROOT_OR_CLANG_UNSAFE' >&2;exit 69;
      }
      if [ -e "$r50_rust_linker" ] || [ -L "$r50_rust_linker" ];then
        # This is a staged, privately installed toolchain; never overwrite
        # an unexpected pre-existing linker file.
        grep -Fx '# APPFORGE_R50_RUST_API26_SYSROOT_WRAPPER_V1' \
          "$r50_rust_linker" >/dev/null 2>&1 &&
        [ ! -L "$r50_rust_linker" ] || {
          echo 'APPFORGE_R50_RUST_LINKER_COLLISION' >&2;exit 69;
        }
      fi
      cat > "$r50_rust_linker" <<EOF
#!/bin/sh
# APPFORGE_R50_RUST_API26_SYSROOT_WRAPPER_V1
set -eu
exec "$bin/clang" --target=aarch64-linux-android26 --sysroot="$r50_sysroot" "\$@"
EOF
      chmod 0755 "$r50_rust_linker"
      "$r50_rust_linker" --version >/dev/null 2>&1 || {
        echo 'APPFORGE_R50_RUST_LINKER_VERSION=FAILED' >&2;exit 69;
      }
      echo 'APPFORGE_R50_SYSROOT_UNISTD=PASS'
      echo 'APPFORGE_R50_SYSROOT_API26_LIBS=PASS'
      echo 'APPFORGE_R50_RUST_LINKER_WRAPPER=PASS'
      # R51: Ubuntu Clang respects --sysroot for headers but its generic
      # Android driver does not infer the API26 CRT and Bionic library paths.
      # Keep R50's verified launcher unchanged; chain through it from a
      # private, byte-verified Rust-specific API26 linker only.
      r51_api26_dir="$r50_sysroot/usr/lib/aarch64-linux-android/26"
      r51_common_dir="$r50_sysroot/usr/lib/aarch64-linux-android"
      for r51_obj in crtbegin_so.o crtend_so.o libc.so libdl.so;do
        [ -f "$r51_api26_dir/$r51_obj" ] &&
        [ ! -L "$r51_api26_dir/$r51_obj" ] || {
          echo "APPFORGE_R51_CRT_MISSING=$r51_obj" >&2;exit 69;
        }
      done
      [ -d "$r51_api26_dir" ] && [ ! -L "$r51_api26_dir" ] &&
      [ -d "$r51_common_dir" ] && [ ! -L "$r51_common_dir" ] &&
      [ -f "$r50_rust_linker" ] && [ ! -L "$r50_rust_linker" ] || {
        echo 'APPFORGE_R51_API26_PATH_INVALID' >&2;exit 69;
      }
      r51_rust_linker="$bin/appforge-rust-api26-crt-linker-r51"
      if [ -e "$r51_rust_linker" ] || [ -L "$r51_rust_linker" ];then
        [ ! -L "$r51_rust_linker" ] &&
        grep -Fx '# APPFORGE_R51_RUST_API26_CRT_WRAPPER_V1' \
          "$r51_rust_linker" >/dev/null 2>&1 || {
            echo 'APPFORGE_R51_LINKER_COLLISION' >&2;exit 69;
          }
      fi
      cat > "$r51_rust_linker" <<EOF
#!/bin/sh
# APPFORGE_R51_RUST_API26_CRT_WRAPPER_V1
set -eu
exec "$r50_rust_linker" -B"$r51_api26_dir" -L"$r51_api26_dir" -L"$r51_common_dir" "\$@"
EOF
      chmod 0755 "$r51_rust_linker"
      "$r51_rust_linker" --version >/dev/null 2>&1 || {
        echo 'APPFORGE_R51_RUST_LINKER_VERSION=FAILED' >&2;exit 69;
      }
      echo 'APPFORGE_R51_CRT_LIBS=PASS'
      echo 'APPFORGE_R51_API26_LINKER_ROUTE=VERIFIED'
      # R52: only Rust JNI shared-library links receive absolute CRT files.
      # Keep R50/R51, guest C++, LLD, LLVM-AR and existing verified packages intact.
      r52_crt_begin="$r51_api26_dir/crtbegin_so.o"
      r52_crt_end="$r51_api26_dir/crtend_so.o"
      r52_linker="$bin/appforge-rust-api26-crt-absolute-r52"
      for r52_path in "$r52_crt_begin" "$r52_crt_end" "$r51_api26_dir/libc.so" "$r51_api26_dir/libdl.so";do
        [ -f "$r52_path" ] && [ ! -L "$r52_path" ] || {
          echo "APPFORGE_R52_CRT_PATH_REJECTED=$r52_path" >&2; exit 69;
        }
      done
      [ -f "$r51_rust_linker" ] && [ -x "$r51_rust_linker" ] && [ ! -L "$r51_rust_linker" ] || {
        echo 'APPFORGE_R52_PARENT_LINKER_REJECTED' >&2;exit 69;
      }
      if [ -e "$r52_linker" ] || [ -L "$r52_linker" ];then
        [ -f "$r52_linker" ] && [ ! -L "$r52_linker" ] &&
        grep -Fx '# APPFORGE_R52_API26_CRT_ABSOLUTE_V1' "$r52_linker" >/dev/null 2>&1 || {
          echo 'APPFORGE_R52_LINKER_COLLISION' >&2;exit 69;
        }
      fi
      cat > "$r52_linker" <<EOF
#!/bin/sh
# APPFORGE_R52_API26_CRT_ABSOLUTE_V1
set -eu
case " \$* " in
  *" -shared "*)
    exec "$r51_rust_linker" -nostartfiles -Wl,-L,"$r51_api26_dir" -Wl,-L,"$r51_common_dir" -Xlinker "$r52_crt_begin" "\$@" -Xlinker "$r52_crt_end"
    ;;
  *) exec "$r51_rust_linker" "\$@" ;;
esac
EOF
      chmod 0755 "$r52_linker"
      "$r52_linker" --version >/dev/null 2>&1 || {
        echo 'APPFORGE_R52_LINKER_VERSION=FAILED' >&2;exit 69;
      }
      echo 'APPFORGE_R52_CRT_ABSOLUTE_PATHS=VERIFIED'
      echo 'APPFORGE_R52_LINKER_WRAPPER=PASS'

      touch "$EXPO_ARM64_NDK_MARKER"

      echo "APPFORGE_EXPO_ARM64_NDK_HOST=PASS"
      echo "APPFORGE_EXPO_ARM64_NDK_VERSION=$EXPO_ARM64_NDK_VERSION"
      echo "APPFORGE_EXPO_ARM64_NDK_RESOURCE_DIR=$resource_dir"
      echo "APPFORGE_EXPO_ARM64_NDK_CLANG18=PASS"
      echo "APPFORGE_EXPO_ARM64_NDK_C_LINK=PASS"
      echo "APPFORGE_EXPO_ARM64_NDK_CPP_COMPILE=PASS"
      echo "APPFORGE_EXPO_ARM64_NDK_AR=PASS"
      ;;

    *)
      echo "APPFORGE_EXPO_ARM64_NDK_HOST=NOT_REQUIRED:$HOST_ARCH"
      ;;
  esac
}

ensure_android_commandline_tools() {
  sdkmanager="$SDK/cmdline-tools/latest/bin/sdkmanager"

  if [ -x "$sdkmanager" ]; then
    return 0
  fi

  archive="$ROOT/cache/commandlinetools-linux-${CMDLINE_TOOLS_VERSION}_latest.zip"

  repo_base="$(
    printf '%s%s' \
      'https:' \
      '//dl.google.com/android/repository'
  )"

  download_sha256 \
    "$repo_base/commandlinetools-linux-${CMDLINE_TOOLS_VERSION}_latest.zip" \
    "$CMDLINE_TOOLS_SHA256" \
    "$archive"

  rm -rf \
    "$ROOT/cmdline-tools-unpack" \
    "$SDK/cmdline-tools/latest"

  mkdir -p \
    "$ROOT/cmdline-tools-unpack" \
    "$SDK/cmdline-tools/latest"

  unzip -q \
    "$archive" \
    -d "$ROOT/cmdline-tools-unpack"

  source_dir="$ROOT/cmdline-tools-unpack/cmdline-tools"

  test -x \
    "$source_dir/bin/sdkmanager"

  cp -a \
    "$source_dir"/. \
    "$SDK/cmdline-tools/latest/"

  test -x \
    "$sdkmanager"

  echo "APPFORGE_ANDROID_CMDLINE_TOOLS_READY"
}

# Official x86_64 host payloads. ARM64 continues to use its verified Ubuntu host adapters.
ensure_expo_x64_host() {
  { [ "$ENGINE" = expo ] || [ "$ENGINE" = rust-native ]; } || return 0
  case "$HOST_ARCH" in x86_64|amd64) ;; *) return 0 ;; esac
  ndk_zip="$ROOT/cache/android-ndk-r27b-linux.zip"
  download_sha256 "https://dl.google.com/android/repository/android-ndk-r27b-linux.zip" "33e16af1a6bbabe12cad54b2117085c07eab7e4fa67cdd831805f0e94fd826c1" "$ndk_zip"
  mkdir -p "$ROOT/ndk-x64-stage" "$SDK/ndk"
  unzip -q -o "$ndk_zip" -d "$ROOT/ndk-x64-stage"
  test -f "$ROOT/ndk-x64-stage/android-ndk-r27b/source.properties"
  [ ! -e "$SDK/ndk/$EXPO_ARM64_NDK_VERSION" ] || mv "$SDK/ndk/$EXPO_ARM64_NDK_VERSION" "$ROOT/ndk-x64-preserved-$(date +%s)"
  mv "$ROOT/ndk-x64-stage/android-ndk-r27b" "$SDK/ndk/$EXPO_ARM64_NDK_VERSION"
  cmake_zip="$ROOT/cache/cmake-3.22.1-linux.zip"
  download_sha256 "https://dl.google.com/android/repository/cmake-3.22.1-linux.zip" "9196644852a978012caf7a4067ba1898debf6cc204c3341562771e31080d6869" "$cmake_zip"
  mkdir -p "$SDK/cmake/3.22.1"
  unzip -q -o "$cmake_zip" -d "$SDK/cmake/3.22.1"
  "$SDK/cmake/3.22.1/bin/cmake" --version
  "$SDK/ndk/$EXPO_ARM64_NDK_VERSION/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" --version
}

#
# APPFORGE_EXPO_SDK36_VIEW_V1
#
# AGP 8.11 / Android Lint used by Expo SDK 54 must not enumerate
# AppForge's API 37 minor platform packages. Keep the normal AppForge
# SDK untouched and expose a separate Expo-only SDK root containing
# stable android-36 plus the already verified toolchain components.
#
ensure_expo_sdk36_view() {
  { [ "$ENGINE" = "expo" ] || [ "$ENGINE" = rust-native ]; } || return 0

  EXPO_SDK="$ROOT/expo-sdk-36"
  EXPO_SDK_STAGE="$ROOT/expo-sdk-36-stage-$$"

  test -f \
    "$SDK/platforms/android-36/android.jar"

  test -d \
    "$SDK/build-tools/36.0.0"

  test -d \
    "$SDK/ndk/$EXPO_ARM64_NDK_VERSION"

  test -d \
    "$SDK/cmake/3.22.1"

  test -d \
    "$SDK/licenses"

  rm -rf \
    "$EXPO_SDK_STAGE"

  mkdir -p \
    "$EXPO_SDK_STAGE/platforms"

  ln -s \
    "$SDK/platforms/android-36" \
    "$EXPO_SDK_STAGE/platforms/android-36"

  ln -s \
    "$SDK/build-tools" \
    "$EXPO_SDK_STAGE/build-tools"

  ln -s \
    "$SDK/ndk" \
    "$EXPO_SDK_STAGE/ndk"

  ln -s \
    "$SDK/cmake" \
    "$EXPO_SDK_STAGE/cmake"

  ln -s \
    "$SDK/licenses" \
    "$EXPO_SDK_STAGE/licenses"

  if [ -d "$SDK/platform-tools" ]; then
    ln -s \
      "$SDK/platform-tools" \
      "$EXPO_SDK_STAGE/platform-tools"
  fi

  if [ -d "$SDK/cmdline-tools" ]; then
    ln -s \
      "$SDK/cmdline-tools" \
      "$EXPO_SDK_STAGE/cmdline-tools"
  fi

  test -f \
    "$EXPO_SDK_STAGE/platforms/android-36/android.jar"

  test ! -e \
    "$EXPO_SDK_STAGE/platforms/android-37.0"

  test ! -e \
    "$EXPO_SDK_STAGE/platforms/android-37.0-2"

  PLATFORM_COUNT="$(
    find "$EXPO_SDK_STAGE/platforms" \
      -mindepth 1 \
      -maxdepth 1 \
      -print |
    wc -l |
    tr -d ' '
  )"

  test "$PLATFORM_COUNT" = "1"

  printf '%s\n' \
    'APPFORGE_EXPO_SDK36_VIEW_V1' \
    > "$EXPO_SDK_STAGE/.appforge-expo-sdk36-view-v1"

  if [ -e "$EXPO_SDK" ] ||
     [ -L "$EXPO_SDK" ]; then
    EXPO_SDK_PRESERVED="$ROOT/expo-sdk-36-preserved-$(date +%Y%m%d-%H%M%S)"

    mv \
      "$EXPO_SDK" \
      "$EXPO_SDK_PRESERVED"

    echo "APPFORGE_EXPO_OLD_SDK_VIEW_PRESERVED=$EXPO_SDK_PRESERVED"
  fi

  mv \
    "$EXPO_SDK_STAGE" \
    "$EXPO_SDK"

  test -f \
    "$EXPO_SDK/.appforge-expo-sdk36-view-v1"

  test -f \
    "$EXPO_SDK/platforms/android-36/android.jar"

  test ! -e \
    "$EXPO_SDK/platforms/android-37.0"

  test ! -e \
    "$EXPO_SDK/platforms/android-37.0-2"

  echo "APPFORGE_EXPO_SDK_VIEW=$EXPO_SDK"
  echo "APPFORGE_EXPO_SDK_VIEW_PLATFORM=android-36"
  echo "APPFORGE_EXPO_SDK_VIEW_PLATFORM_COUNT=1"
  echo "APPFORGE_EXPO_SDK36_VIEW=PASS"
}

accept_android_sdk_license() {
  if [ -f "$SDK_LICENSE_MARKER" ]; then
    echo "APPFORGE_ANDROID_SDK_LICENSE_ALREADY_ACCEPTED"
    return 0
  fi

  if [ "$SDK_LICENSE_ACCEPTED" != "1" ]; then
    echo "APPFORGE_ANDROID_SDK_LICENSE_REQUIRED" >&2
    exit 43
  fi

  ensure_android_commandline_tools

  echo "APPFORGE_ANDROID_SDK_LICENSE_ACCEPT_START"

  SDK_JAVA_OPTIONS="${JAVA_TOOL_OPTIONS:-}"
  if [ -n "${APPFORGE_DOWNLOAD_TELEMETRY:-}" ] && [ -f /workspace/runtime/jvm-telemetry/network-byte-agent.jar ]; then
    SDK_JAVA_OPTIONS="$SDK_JAVA_OPTIONS -javaagent:/workspace/runtime/jvm-telemetry/network-byte-agent.jar"
  fi
  # The SDK Manager may report all licenses accepted after failing
  # to retrieve remote manifests. Require the actual license file.
  if ! yes |
    JAVA_TOOL_OPTIONS="$SDK_JAVA_OPTIONS" "$SDK/cmdline-tools/latest/bin/sdkmanager" \
      --sdk_root="$SDK" \
      --licenses --verbose; then
    echo "APPFORGE_ANDROID_SDK_LICENSE_PRIMARY_COMMAND_FAILED" >&2
  fi

  if [ ! -s "$SDK/licenses/android-sdk-license" ]; then
    echo "APPFORGE_ANDROID_SDK_LICENSE_PRIMARY_FILE_MISSING" >&2

    # Retry with the existing JDK certificate store, preserving TLS
    # verification and explicit application-level license consent.
    if [ -s "$JAVA_HOME/lib/security/cacerts" ]; then
      FALLBACK_JAVA_OPTIONS="-Djavax.net.ssl.trustStore=$JAVA_HOME/lib/security/cacerts -Djavax.net.ssl.trustStorePassword=changeit"

      if [ -n "${APPFORGE_DOWNLOAD_TELEMETRY:-}" ] &&
         [ -f /workspace/runtime/jvm-telemetry/network-byte-agent.jar ]; then
        FALLBACK_JAVA_OPTIONS="$FALLBACK_JAVA_OPTIONS -javaagent:/workspace/runtime/jvm-telemetry/network-byte-agent.jar"
      fi

      echo "APPFORGE_ANDROID_SDK_LICENSE_JDK_CACERTS_RETRY"

      if ! yes |
        JAVA_TOOL_OPTIONS="$FALLBACK_JAVA_OPTIONS" "$SDK/cmdline-tools/latest/bin/sdkmanager" \
          --sdk_root="$SDK" \
          --licenses --verbose; then
        echo "APPFORGE_ANDROID_SDK_LICENSE_FALLBACK_COMMAND_FAILED" >&2
      fi
    else
      echo "APPFORGE_ANDROID_SDK_JDK_CACERTS_MISSING" >&2
    fi
  fi

  if [ ! -s "$SDK/licenses/android-sdk-license" ]; then
    # sdkmanager --licenses can report success when Google's XML is unreachable.
    # Only the user's explicit in-app terms checkbox authorizes an offline record.
    [ "$SDK_LICENSE_ACCEPTED" = "1" ] || {
      echo "APPFORGE_ANDROID_SDK_LICENSE_EXPLICIT_CONSENT_REQUIRED" >&2
      exit 43
    }
    # The SDK command-line tools are an exact, pinned Google archive; reject a
    # substituted SDK or writable/symlinked license directory. No network bypass.
    cmd_archive="$ROOT/cache/commandlinetools-linux-${CMDLINE_TOOLS_VERSION}_latest.zip"
    [ -f "$cmd_archive" ] && [ ! -L "$cmd_archive" ] &&
      printf '%s  %s\n' "$CMDLINE_TOOLS_SHA256" "$cmd_archive" | sha256sum -c - >/dev/null || {
      echo "APPFORGE_ANDROID_SDK_PINNED_COMMANDLINE_TOOLS_UNVERIFIED" >&2
      exit 44
    }
    [ ! -L "$SDK/licenses" ] && [ ! -L "$SDK/licenses/android-sdk-license" ] || {
      echo "APPFORGE_ANDROID_SDK_LICENSE_PATH_UNTRUSTED" >&2
      exit 44
    }
    mkdir -p "$SDK/licenses"
    # Android's android-sdk-license known SHA-1 record; this is NOT a signature
    # or substitute for explicit acceptance of the Android SDK terms.
    known_license='24333f8a63b6825ea9c5514f83c2829b004d1fee'
    candidate="$SDK/licenses/.appforge-sdk-license.$$"
    [ ! -e "$candidate" ] && [ ! -L "$candidate" ] || exit 44
    printf '%s\n' "$known_license" > "$candidate"
    printf '%s\n' "$known_license" | cmp -s - "$candidate" || {
      rm -f -- "$candidate";exit 44
    }
    mv -T -- "$candidate" "$SDK/licenses/android-sdk-license"
    [ "$(cat "$SDK/licenses/android-sdk-license")" = "$known_license" ] || exit 44
    echo "APPFORGE_ANDROID_SDK_OFFLINE_LICENSE_PINNED=PASS"
  fi
  test -s \
    "$SDK/licenses/android-sdk-license" || {
      echo "APPFORGE_ANDROID_SDK_LICENSE_FILE_MISSING" >&2
      exit 44
    }

  touch \
    "$SDK_LICENSE_MARKER"

  echo "APPFORGE_ANDROID_SDK_LICENSE_ACCEPTED"
}

#
# APPFORGE_EXPO_STABLE_API36_PLATFORM_V1
#
# Expo SDK 54 / React Native 0.81 compiles against stable Android API 36.
#
# AppForge's AGP 9 toolchain also carries android-37.0 for newer native
# projects. Do not replace or delete it. Keep stable android-36 beside it
# so AGP 8.11 / Android Lint can resolve Expo's exact compile target
# without falling back to the minor-API "37.0" platform identifier.
#
if [ "$ENGINE" = "expo" ]; then
  EXPO_PLATFORM_36_ZIP="$ROOT/cache/platform-36_r02.zip"
  EXPO_PLATFORM_36_STAGE="$ROOT/platform-36-unpack"
  EXPO_PLATFORM_36="$SDK/platforms/android-36"

  download_sha1 \
    "https://dl.google.com/android/repository/platform-36_r02.zip" \
    "2c1a80dd4d9f7d0e6dd336ec603d9b5c55a6f576" \
    "$EXPO_PLATFORM_36_ZIP"

  rm -rf \
    "$EXPO_PLATFORM_36_STAGE"

  mkdir -p \
    "$EXPO_PLATFORM_36_STAGE" \
    "$EXPO_PLATFORM_36"

  unzip -q \
    "$EXPO_PLATFORM_36_ZIP" \
    -d "$EXPO_PLATFORM_36_STAGE"

  EXPO_PLATFORM_36_JAR="$(
    find "$EXPO_PLATFORM_36_STAGE" \
      -type f \
      -name android.jar \
      -print |
    head -n 1
  )"

  test -n "$EXPO_PLATFORM_36_JAR"
  test -f "$EXPO_PLATFORM_36_JAR"

  EXPO_PLATFORM_36_SOURCE="$(
    dirname "$EXPO_PLATFORM_36_JAR"
  )"

  cp -a \
    "$EXPO_PLATFORM_36_SOURCE"/. \
    "$EXPO_PLATFORM_36/"

  test -f \
    "$EXPO_PLATFORM_36/android.jar"

  if [ ! -f "$EXPO_PLATFORM_36/source.properties" ]; then
    cat > "$EXPO_PLATFORM_36/source.properties" <<'EOF'
Pkg.Desc=Android SDK Platform 36
Pkg.Revision=2
AndroidVersion.ApiLevel=36
EOF
  fi

  grep -q \
    '^AndroidVersion.ApiLevel=36$' \
    "$EXPO_PLATFORM_36/source.properties"

  echo "APPFORGE_EXPO_ANDROID_36_PLATFORM_PATH=$EXPO_PLATFORM_36"
  echo "APPFORGE_EXPO_ANDROID_36_PLATFORM=PASS"
fi

if [ "$REUSE_ANDROID_CORE" = 1 ]; then
  case "$ENGINE" in python-android|expo|rust-native) ;; *) echo 'Core reuse is only valid for child modules'; exit 55;;esac
  pinned_jdk_ready
  test -x "$ROOT/gradle-9.3.1/bin/gradle" && test -x "$ROOT/gradle-8.14.3/bin/gradle"
  test -s "$SDK/platforms/android-37.0/android.jar"
  test -x "$SDK/build-tools/36.0.0/aapt2"
  test -s "$SDK/platforms/android-37.0/package.xml"
  test -f "$SDK_LICENSE_MARKER"
  echo 'APPFORGE_ANDROID_CORE_REUSED_WITHOUT_REINSTALL'
else
PLATFORM_ZIP="$ROOT/cache/platform-37.0_r02.zip"
download_sha1 \
  "https://dl.google.com/android/repository/platform-37.0_r02.zip" \
  "ed8ebf7f8822a4de5686d427f237d2fa30ff7410" \
  "$PLATFORM_ZIP"

rm -rf "$ROOT/platform-unpack" "$SDK/platforms/android-37.0"
mkdir -p "$ROOT/platform-unpack" "$SDK/platforms/android-37.0"
unzip -q "$PLATFORM_ZIP" -d "$ROOT/platform-unpack"
PLATFORM_JAR="$(find "$ROOT/platform-unpack" -type f -name android.jar | head -n 1)"
test -n "$PLATFORM_JAR"
PLATFORM_DIR="$(dirname "$PLATFORM_JAR")"
cp -a "$PLATFORM_DIR"/. "$SDK/platforms/android-37.0/"
test -f "$SDK/platforms/android-37.0/android.jar"

# A missing or different source-properties file is corrupt input, not a reason to invent an API.
grep -qx 'AndroidVersion.ApiLevel=37.0' "$SDK/platforms/android-37.0/source.properties"
grep -qx 'Pkg.Revision=2' "$SDK/platforms/android-37.0/source.properties"


OFFICIAL_BT="$ROOT/cache/build-tools_r36_linux.zip"
download_sha1 \
  "https://dl.google.com/android/repository/build-tools_r36_linux.zip" \
  "b0b6376977657e8ad9b969bacf4093601da2c6fb" \
  "$OFFICIAL_BT"

rm -rf "$ROOT/buildtools-official" "$SDK/build-tools/36.0.0"
mkdir -p "$ROOT/buildtools-official" "$SDK/build-tools/36.0.0"
unzip -q "$OFFICIAL_BT" -d "$ROOT/buildtools-official"
D8_PATH="$(find "$ROOT/buildtools-official" -type f -name d8 | head -n 1)"
test -n "$D8_PATH"
OFFICIAL_DIR="$(dirname "$D8_PATH")"
cp -a "$OFFICIAL_DIR"/. "$SDK/build-tools/36.0.0/"


# Android SDK's official Linux native executables target x86_64.
#
# ARM64 Ubuntu/PRoot needs Linux-glibc ARM64 binaries, not
# Android-Bionic binaries. Pin each executable by SHA-256.
#
# Source:
# Commit451/android-arm-build-tools
# Release: platform-tools-36.0.0
#
# Never claim toolchain readiness merely because files exist.

case "$(uname -m)" in

  aarch64|arm64)

    ARM_BASE="https://github.com/Commit451/android-arm-build-tools/releases/download/platform-tools-36.0.0"

    install_arm64_tool() {
      tool="$1"
      expected="$2"

      archive="$ROOT/cache/linux-glibc-arm64-36.0.0-$tool"
      destination="$SDK/build-tools/36.0.0/$tool"

      download_sha256 \
        "$ARM_BASE/$tool" \
        "$expected" \
        "$archive"

      file "$archive" | grep -Eqi 'aarch64|ARM aarch64' || {
        echo "APPFORGE_AAPT2_ABI_MISMATCH:$tool" >&2
        exit 51
      }

      cp "$archive" "$destination"
      chmod 0755 "$destination"

      echo "$expected  $destination" | sha256sum -c -

      echo "APPFORGE_ARM64_TOOL_VERIFIED:$tool"
    }

    install_arm64_tool \
      aapt2 \
      7512ff7e381bea6fd310b6f6e347422c8fda21e07c6e3f0162742e95eb9d7f98

    install_arm64_tool \
      aidl \
      8c97356b8bba8f7aad44cfd408e3ee24c66a1258244b5d08af1c9249f50dd659

    install_arm64_tool \
      zipalign \
      e8856fb24b10095eb6e940c577ce96d89ddbfc45aa0f7eeaef1597ef68f11a12

    install_arm64_tool \
      split-select \
      fb7f0c3c87dbd4243d7e1277ba64ded2399389244058b6a4c969cc615360766c
    ;;

  x86_64|amd64)

    echo "APPFORGE_OFFICIAL_X86_64_BUILD_TOOLS"
    ;;

  *)

    echo "Unsupported Android SDK host architecture: $(uname -m)" >&2
    exit 52
    ;;

esac

cat > "$SDK/build-tools/36.0.0/source.properties" <<'EOF'
Pkg.Desc=Android SDK Build-Tools 36
Pkg.Revision=36.0.0
EOF

ensure_jdk

fi

if [ "$ENGINE" = "expo" ]; then
  ensure_node_runtime
fi
if [ "$ENGINE" = "expo" ] || [ "$ENGINE" = rust-native ];then
  ensure_expo_arm64_cmake_host
fi

export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"

# R540: file existence and a pinned release alone do not prove the JVM runs.
# Check procfs executable resolution and JDK runtime before license commands.
if [ "${APPFORGE_R540_TERMUX_CANDIDATE:-0}" = 1 ]; then
  echo "APPFORGE_R540_JDK_RUNTIME_PROBE_START"
  r540_proc_exe="$(/usr/bin/readlink /proc/self/exe)" || {
    echo "APPFORGE_R540_PROC_SELF_EXE=FAIL" >&2; exit 67;
  }
  if [ ! "$r540_proc_exe" -ef /usr/bin/readlink ]; then
    echo "APPFORGE_R540_PROC_SELF_EXE=MISMATCH" >&2; exit 67
  fi
  echo "APPFORGE_R540_PROC_SELF_EXE=PASS"
  for r540_lib in lib/libjli.so lib/server/libjvm.so; do
    if [ ! -s "$JAVA_HOME/$r540_lib" ]; then
      echo "APPFORGE_R540_JDK_LIBRARY_MISSING:$r540_lib" >&2; exit 67
    fi
    echo "APPFORGE_R540_JDK_LIBRARY_PRESENT:$r540_lib"
  done
  "$JAVA_HOME/bin/java" -version || {
    echo "APPFORGE_R540_JAVA_EXECUTION=FAIL" >&2; exit 67;
  }
  "$JAVA_HOME/bin/javac" -version || {
    echo "APPFORGE_R540_JAVAC_EXECUTION=FAIL" >&2; exit 67;
  }
  echo "APPFORGE_R540_JDK_RUNTIME_PROBE=PASS"
fi

accept_android_sdk_license

if [ "$ENGINE" = "expo" ] || [ "$ENGINE" = rust-native ];then
  ensure_expo_arm64_ndk_host
  ensure_expo_x64_host
fi
if [ "$ENGINE" = "expo" ];then
  ensure_expo_sdk36_view
fi

# SDK Manager may repair/create package metadata for API 37.0.
# Re-overlay the already SHA1-pinned r02 platform payload without
# deleting package.xml so the actual platform files remain pinned.
if [ -n "${PLATFORM_DIR:-}" ] &&
   [ -d "$PLATFORM_DIR" ]; then
  cp -a     "$PLATFORM_DIR"/.     "$SDK/platforms/android-37.0/"
fi

# The pinned archive has no package.xml, and legacy SDK scanning cannot parse API 37.0.
# Install reviewed declarative metadata matching that exact archive; this downloads no payload
# and does not create a license acceptance marker.
test -s "$SDK/licenses/android-sdk-license"
test -s /workspace/runtime/platform-37.0-package.xml
cp /workspace/runtime/platform-37.0-package.xml "$SDK/platforms/android-37.0/package.xml"

test -f   "$SDK/platforms/android-37.0/android.jar"

if [ "$REUSE_ANDROID_CORE" != 1 ]; then
  ensure_gradle "9.3.1"
  ensure_gradle "8.14.3"
fi


echo "APPFORGE_AAPT2_HOST_SMOKE_START"

"$SDK/build-tools/36.0.0/aapt2" version

echo "APPFORGE_AAPT2_PLATFORM_37_SMOKE_START"

"$SDK/build-tools/36.0.0/aapt2"   dump resources   "$SDK/platforms/android-37.0/android.jar"   >/dev/null

echo "APPFORGE_AAPT2_PLATFORM_37_SMOKE_PASS"

if [ "$ENGINE" = "expo" ]; then
  test -f \
    "$SDK/platforms/android-36/android.jar"

  grep -q \
    '^AndroidVersion.ApiLevel=36$' \
    "$SDK/platforms/android-36/source.properties"

  echo "APPFORGE_EXPO_ANDROID_36_AAPT2_SMOKE_START"

  "$SDK/build-tools/36.0.0/aapt2" \
    dump resources \
    "$SDK/platforms/android-36/android.jar" \
    >/dev/null

  echo "APPFORGE_EXPO_ANDROID_36_AAPT2_SMOKE=PASS"

  test -f     "$ROOT/expo-sdk-36/.appforge-expo-sdk36-view-v1"

  test -f     "$ROOT/expo-sdk-36/platforms/android-36/android.jar"

  test ! -e     "$ROOT/expo-sdk-36/platforms/android-37.0"

  test ! -e     "$ROOT/expo-sdk-36/platforms/android-37.0-2"

  echo "APPFORGE_EXPO_SDK36_ISOLATION_SMOKE=PASS"
fi

"$ROOT/gradle-9.3.1/bin/gradle" --version >/dev/null
java -version

case "$ENGINE" in
  node-web)
    node --version
    npm --version
    ;;
  expo)
    "$NODE_HOME/bin/node" --version
    "$NODE_HOME/bin/npm" --version
    echo "APPFORGE_EXPO_NODE_RUNTIME=26.14.0"

    case "$HOST_ARCH" in
      aarch64|arm64)
        "$SDK/cmake/3.22.1/bin/cmake" --version
        "$SDK/cmake/3.22.1/bin/ninja" --version

        # Verify the same actual ELF images used by the installed wrappers.
        # /usr/bin can be absent when signed host tools live in ndk-host-v7.
        smoke_cmake=/usr/bin/cmake
        smoke_ninja=/usr/bin/ninja
        if [ "$NDK_HOST_ISOLATED" = 1 ];then
          smoke_cmake="$ROOT/ndk-host-v7/sysroot/usr/bin/cmake"
          smoke_ninja="$ROOT/ndk-host-v7/sysroot/usr/bin/ninja"
        fi
        if ! file -L "$smoke_cmake" | grep -Eqi 'aarch64|ARM aarch64';then
          echo 'APPFORGE_R63_EXPO_CMAKE_SMOKE_ABI=FAIL' >&2
          file -L "$smoke_cmake" >&2 || true
          exit 61
        fi
        if ! file -L "$smoke_ninja" | grep -Eqi 'aarch64|ARM aarch64';then
          echo 'APPFORGE_R63_EXPO_NINJA_SMOKE_ABI=FAIL' >&2
          file -L "$smoke_ninja" >&2 || true
          exit 62
        fi
        echo 'APPFORGE_R63_EXPO_SIGNED_HOST_SMOKE=PASS'

        echo "APPFORGE_EXPO_ARM64_CMAKE_SMOKE=PASS"

        test -f "$EXPO_ARM64_NDK_MARKER"

        "$SDK/ndk/$EXPO_ARM64_NDK_VERSION/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"           --version

        echo "APPFORGE_EXPO_ARM64_NDK_HOST_V3_SMOKE=PASS"
        ;;
    esac
    ;;
  python-android)
    /usr/bin/python3.12 --version

    /usr/bin/python3.12 -c       'import sys; assert sys.version_info[:2] == (3, 12)'

    echo "APPFORGE_PYTHON_BUILD_RUNTIME_VERIFIED=3.12"
    ;;
esac

if [ "$ENGINE" = rust-native ];then
 /usr/bin/python3.12 -I -S /workspace/runtime/rust-android.py --probe-linker --sdk "$SDK"
fi
touch "$READY"
rm -rf "$ROOT/platform-unpack" "$ROOT/buildtools-official" "$ROOT/buildtools-arm64"
echo "APPFORGE_DEVICE_TOOLCHAIN_READY"
