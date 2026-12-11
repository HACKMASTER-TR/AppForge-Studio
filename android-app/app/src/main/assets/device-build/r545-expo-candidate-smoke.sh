#!/bin/sh
# Explicitly approved candidate installation only. All scratch and npm cache
# writes are inside the unselected root, not the source project or SDK54.
set -eu
test "${APPFORGE_R540_TERMUX_CANDIDATE:-0}" = 1
case "${APPFORGE_R545_MATRIX_EXPORT:-0}" in
  0) ;;
  1) test "$1" = offline; test "${APPFORGE_DEVICE_OFFLINE:-0}" = 1 ;;
  *) exit 64 ;;
esac
ROOT=/opt/appforge-device
PREFIX="$ROOT/r545-expo-candidate"
export PATH="$ROOT/node-26.14.0/bin:$PATH"
test "$(node -p process.arch)" = arm64
test "$(node -p process.versions.node)" = 26.14.0
# Prove archive verifier launch and zipalign availability before any expensive work.
test -x "$ROOT/jdk-17/bin/java"
test -x "$ROOT/android-sdk/build-tools/36.0.0/zipalign"
"$ROOT/jdk-17/bin/java" -Xmx256m --source 17 /workspace/runtime/R547ExpoArchiveCheck.java --preflight
export CI=1 EXPO_NO_TELEMETRY=1 NPM_CONFIG_UPDATE_NOTIFIER=false
export NPM_CONFIG_CACHE="$PREFIX/npm-cache"
workers="${APPFORGE_R546_WORKERS:-2}"
case "$workers" in 1|2|3|4) ;; *) exit 64 ;; esac
echo "R546_EXPO_METRO_WORKERS=$workers PRESSURE=${APPFORGE_R546_PRESSURE:-UNKNOWN}"
work="$(mktemp -d "$ROOT/.r545-expo-smoke.XXXXXXXX")"
trap 'rm -rf -- "$work"' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
case "$1" in
  warm) test "${APPFORGE_DEVICE_OFFLINE:-1}" = 0 ;;
  offline) test "${APPFORGE_DEVICE_OFFLINE:-0}" = 1 ;;
  *) exit 64 ;;
esac
# The signed R2 Expo catalog and archive are already admitted by the isolated
# installer. Repair only this candidate root; offline acceptance verifies only.
icu_deb="$ROOT/apt-snapshot-v1/arm64-20261018T000000Z/archives/48f93acf50dcf237a8d58ce366730a28438ce52d3f06d7a2a88b51261dd791f7.deb"
/bin/sh /workspace/runtime/r547-hermes-icu.sh "$icu_deb" /usr/lib/aarch64-linux-gnu "$1" "$work"
# Prove the actual guest loader and HBC output BEFORE npm/Gradle can spend minutes.
/bin/sh /workspace/runtime/r545-hermes-guest-smoke.sh "$PREFIX/hermes"
cp "$PREFIX/expo/package.json" "$work/package.json"
node /workspace/runtime/r545-expo-admit.cjs prepare "$PREFIX/expo" "$work"
cd "$work"
node -e 'const fs=require("fs");const p=JSON.parse(fs.readFileSync("package.json"));p.main="index.js";fs.writeFileSync("package.json",JSON.stringify(p));'
printf '%s\n' '{"expo":{"name":"R545 candidate smoke","slug":"r545-candidate-smoke","jsEngine":"hermes","android":{"package":"com.appforge.research.r545"}}}' > app.json
printf '%s\n' 'import React from "react"; import {Text} from "react-native"; import {registerRootComponent} from "expo"; function App(){return <Text>APPFORGE_R545_DEVICE_EXPORT</Text>} registerRootComponent(App);' > index.js
if [ "${APPFORGE_R545_MATRIX_EXPORT:-0}" = 1 ]; then
    printf '%s\n' '{"expo":{"name":"R88 Offline","slug":"r88-offline","version":"1.0.0","jsEngine":"hermes","android":{"package":"com.appforge.r88offline"}}}' > app.json
    cp /workspace/runtime/r545-expo-matrix-index.js index.js
fi
case "$1" in
  warm)
    test "${APPFORGE_DEVICE_OFFLINE:-1}" = 0
    npm ci --ignore-scripts --strict-peer-deps --engine-strict --no-audit --no-fund --registry=https://registry.npmjs.org/
    node /workspace/runtime/r545-hermes-arm64-admit.cjs install "$PREFIX/hermes" "$work"
    echo R545_EXPO58_CANDIDATE_NPM_WARM=PASS
    ;;
  offline)
    test "${APPFORGE_DEVICE_OFFLINE:-0}" = 1
    export EXPO_OFFLINE=1
    npm ci --offline --ignore-scripts --strict-peer-deps --engine-strict --no-audit --no-fund --registry=https://registry.npmjs.org/
    node /workspace/runtime/r545-hermes-arm64-admit.cjs install "$PREFIX/hermes" "$work"
    node node_modules/expo/bin/cli export --platform android --output-dir "$work/export" --source-maps external --max-workers "$workers"
    node -e '
      const fs=require("fs"),path=require("path"),assert=require("assert/strict");
      let h=0,m=0;
      function walk(d){for(const e of fs.readdirSync(d,{withFileTypes:true})){const p=path.join(d,e.name);if(e.isDirectory())walk(p);else if(e.isFile()&&p.endsWith(".hbc")){const b=fs.readFileSync(p);assert.equal(b.subarray(0,8).toString("hex"),"c61fbc03c103191f");assert.equal(b.readUInt32LE(8),99);h++;}else if(e.isFile()&&p.endsWith(".map")){assert.equal(JSON.parse(fs.readFileSync(p)).version,3);m++;}}}
      walk("export");assert.equal(h,1);assert.ok(m>=1);
    '
    echo R545_EXPO58_LOCAL_METRO_HERMES=PASS NATIVE_BUILD=NOT_RUN ACTIVATION=NO
    ;;
  *) exit 64;;
esac

/bin/sh /workspace/runtime/r545-expo-native-candidate.sh "$1"
