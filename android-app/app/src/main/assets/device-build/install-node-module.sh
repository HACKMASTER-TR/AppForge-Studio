#!/bin/sh
set -eu
export APPFORGE_MODULE_ID="${APPFORGE_MODULE_ID:-NODE_WEB}"
if [ -f /workspace/runtime/module-download-telemetry.sh ]; then
  . /workspace/runtime/module-download-telemetry.sh
fi
ROOT=/opt/appforge-device
VERSION=26.14.0
DEST="$ROOT/node-$VERSION"
CACHE="$ROOT/cache"
. /workspace/runtime/r539-node-npm.sh
ensure_links() {
 mkdir -p /usr/local/bin
 for NAME in node npm npx; do
  LINK="/usr/local/bin/$NAME"
  if [ -e "$LINK" ] || [ -L "$LINK" ]; then
   if [ -L "$LINK" ] && [ "$(readlink "$LINK")" = "$ROOT/node-22.23.3/bin/$NAME" ]; then
    # This installer runs in the staged generation. The ownership store
    # rejects activation if the prior alias was not owned.
    ln -sfn "$DEST/bin/$NAME" "$LINK"
   else
    [ "$(readlink -f "$LINK")" = "$(readlink -f "$DEST/bin/$NAME")" ] || { echo 'Conflicting Node executable preserved'; exit 59; }
   fi
  else ln -s "$DEST/bin/$NAME" "$LINK"; fi
 done
}
[ "${APPFORGE_DEVICE_OFFLINE:-0}" != 1 ] || { echo 'APPFORGE_NODE_OFFLINE_MISSING'; exit 42; }
case "$(uname -m)" in
 aarch64|arm64) ARCH=arm64; SHA=99064162db575e6a4cf77a6c34ea278b41d535808078766ec6ebd833915e872b ;;
 x86_64|amd64) ARCH=x64; SHA=9d71dc178e15eb59247e7acfc863b1ad501d0c8feffbec81ff775d43cfb0e8f1 ;;
 *) echo 'Unsupported Node module architecture'; exit 54 ;;
esac
# No SDK, JDK, Gradle, Python, Expo or Windows installation here.
node_gcc_runtime_ready() {
 for NODE_RUNTIME_PACKAGE in libatomic1 gcc-14-base libgcc-s1 libstdc++6; do
  dpkg-query -W -f='${Status} ${Version}\n' "$NODE_RUNTIME_PACKAGE:arm64" 2>/dev/null | grep -Fxq 'install ok installed 14.2.0-4ubuntu2~24.04.1' || return 1
 done
 test -s /usr/lib/aarch64-linux-gnu/libatomic.so.1 &&
 test -s /usr/lib/aarch64-linux-gnu/libgcc_s.so.1 &&
 test -s /usr/lib/aarch64-linux-gnu/libstdc++.so.6
}
NODE_ATOMIC_REQUIRED=0
if [ "${APPFORGE_R540_TERMUX_CANDIDATE:-0}" = 1 ] && [ "$ARCH" = arm64 ]; then
 NODE_ATOMIC_REQUIRED=1
fi
if ! command -v curl >/dev/null || ! command -v xz >/dev/null ||
   { [ "$NODE_ATOMIC_REQUIRED" = 1 ] && ! node_gcc_runtime_ready; }; then
 # Fail closed: never fall back to live ports.ubuntu.com / implicit APT.
 # The app's owned, signed-snapshot APT shim verifies Ubuntu signatures,
 # exact package hashes/versions and uses --no-download for installation.
 APPFORGE_PINNED_APT=/opt/appforge-device/telemetry-bin/apt-get
 if [ ! -x "$APPFORGE_PINNED_APT" ] ||
    [ ! -r /workspace/runtime/apt-download-telemetry.sh ] ||
    [ ! -r /workspace/runtime/apt-snapshot-lock.sh ]; then
  echo 'APPFORGE_NODE_PINNED_APT_REQUIRED: live Ubuntu APT prohibited' >&2
  exit 63
 fi
 "$APPFORGE_PINNED_APT" update
 set -- ca-certificates curl tar xz-utils
 if [ "$NODE_ATOMIC_REQUIRED" = 1 ]; then
  set -- "$@" libatomic1=14.2.0-4ubuntu2~24.04.1 gcc-14-base=14.2.0-4ubuntu2~24.04.1 libgcc-s1=14.2.0-4ubuntu2~24.04.1 libstdc++6=14.2.0-4ubuntu2~24.04.1
 fi
 "$APPFORGE_PINNED_APT" install -y --no-install-recommends --no-upgrade "$@"
fi
if [ "$NODE_ATOMIC_REQUIRED" = 1 ]; then
 node_gcc_runtime_ready || { echo 'APPFORGE_R540_NODE_GCC_RUNTIME=FAIL' >&2; exit 67; }
 echo 'APPFORGE_R540_NODE_GCC_RUNTIME=PASS'
 echo 'APPFORGE_R540_NODE_LIBATOMIC=PASS'
fi
command -v curl >/dev/null
command -v tar >/dev/null
command -v xz >/dev/null
mkdir -p "$CACHE"
ARCHIVE="$CACHE/node-v$VERSION-linux-$ARCH.tar.xz"
STAGE="$ROOT/node-$VERSION-stage-$$"
trap 'rm -rf "$STAGE"; rm -f "$ARCHIVE.part"' 0
if ! printf '%s  %s\n' "$SHA" "$ARCHIVE" | sha256sum -c - >/dev/null 2>&1; then
 curl -fL --retry 4 --connect-timeout 20 "https://nodejs.org/dist/v$VERSION/node-v$VERSION-linux-$ARCH.tar.xz" -o "$ARCHIVE.part"
 printf '%s  %s\n' "$SHA" "$ARCHIVE.part" | sha256sum -c -
 mv "$ARCHIVE.part" "$ARCHIVE"
fi
mkdir -p "$STAGE"
# Digest is pinned; reject absolute or parent path components before extraction.
if tar -tJf "$ARCHIVE" | grep -E '(^/|(^|/)\.\.(/|$))' >/dev/null; then
 echo 'Unsafe Node archive path'; exit 57
fi
tar -xJf "$ARCHIVE" --no-same-owner --no-same-permissions -C "$STAGE" --strip-components=1
[ "$("$STAGE/bin/node" --version)" = "v$VERSION" ]
appforge_install_npm "$STAGE" "$CACHE"
PATH="$STAGE/bin:$PATH" "$STAGE/bin/node" "$STAGE/lib/node_modules/npm/bin/npm-cli.js" --version
# Never overwrite a working installation. An invalid old directory remains for diagnosis.
if [ -e "$DEST" ]; then
 if [ "${APPFORGE_MODULE_REFRESH:-0}" = 1 ]; then
  rm -rf "$DEST"
  mv "$STAGE" "$DEST"
  ensure_links;echo 'APPFORGE_NODE_MODULE_READY';exit 0
 fi
 if cmp -s "$STAGE/bin/node" "$DEST/bin/node" && [ "$("$DEST/bin/node" "$DEST/lib/node_modules/npm/bin/npm-cli.js" --version)" = "$APPFORGE_NPM_VERSION" ]; then
  ensure_links; echo 'APPFORGE_NODE_MODULE_READY'; exit 0
 fi
 echo 'Existing invalid Node module preserved; repair requires review'; exit 58
fi
mv "$STAGE" "$DEST"
ensure_links
echo 'APPFORGE_NODE_MODULE_READY'
