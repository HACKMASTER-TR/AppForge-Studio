#!/bin/bash
# Disposable Linux host research only; never run on a phone or production host.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted && "${GITHUB_REPOSITORY:-}" == HACKMASTER-TR/AppForge-Studio ]]
repo="$(pwd)"
out="$repo/node-evidence"
mkdir "$out"
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
case "$(uname -m)" in
 aarch64) arch=arm64; sha=99064162db575e6a4cf77a6c34ea278b41d535808078766ec6ebd833915e872b ;;
 x86_64) arch=x64; sha=9d71dc178e15eb59247e7acfc863b1ad501d0c8feffbec81ff775d43cfb0e8f1 ;;
 *) exit 54 ;;
esac
version=26.14.0
npmVersion=12.2.3
npmSha=fa0711dd513fa1386bbad3962a292cb813461cb57dedf07d6eb7efe76dffe897
curl --fail --silent --show-error --retry 3 --proto '=https' --max-time 180 "https://nodejs.org/dist/v$version/node-v$version-linux-$arch.tar.xz" -o "$work/node.tar.xz"
curl --fail --silent --show-error --retry 3 --proto '=https' --max-time 180 "https://registry.npmjs.org/npm/-/npm-$npmVersion.tgz" -o "$work/npm.tgz"
printf '%s  %s\n' "$sha" "$work/node.tar.xz" "$npmSha" "$work/npm.tgz" | sha256sum -c -
mkdir "$work/node" "$work/npm"
tar -xJf "$work/node.tar.xz" --no-same-owner --no-same-permissions --strip-components=1 -C "$work/node"
tar -xzf "$work/npm.tgz" --no-same-owner --no-same-permissions --strip-components=1 -C "$work/npm"
rm -rf "$work/node/lib/node_modules/npm"
mv "$work/npm" "$work/node/lib/node_modules/npm"
export PATH="$work/node/bin:$PATH"
[[ "$(node --version)" == "v$version" && "$(npm --version)" == "$npmVersion" ]]
# Refuse to touch pre-existing paths on the runner.
sudo test ! -e /workspace
sudo test ! -e /opt/appforge-device
sudo mkdir /workspace /opt/appforge-device
sudo chown "$(id -u):$(id -g)" /workspace /opt/appforge-device
mkdir /workspace/source
cd /workspace/source
mkdir fixture
printf '%s\n' '{"name":"appforge-r543-local-marker","version":"1.0.0","type":"module","exports":"./index.mjs"}' > fixture/package.json
printf '%s\n' 'export const marker = "APPFORGE_NODE_42";' > fixture/index.mjs
npm pack ./fixture --ignore-scripts --no-audit --no-fund > "$out/pack.log"
printf '%s\n' '{"name":"appforge-r543-node-study","version":"1.0.0","private":true,"type":"module","scripts":{"build":"node build.mjs"},"dependencies":{"appforge-r543-local-marker":"file:appforge-r543-local-marker-1.0.0.tgz"}}' > package.json
cat > build.mjs <<'EOF'
import {mkdir,readFile,writeFile} from 'node:fs/promises';
import {marker} from 'appforge-r543-local-marker';
const label = (await readFile('source.txt','utf8')).trim();
await mkdir('dist',{recursive:true});
await writeFile('dist/index.html','<!doctype html><html><body>'+marker+' '+label+'</body></html>\n');
EOF
printf 'original\n' > source.txt
export NPM_CONFIG_CACHE=/opt/appforge-device/npm-cache-v1
npm install --package-lock-only --ignore-scripts --no-audit --no-fund
lockProof="$out/lock.sha256"
sha256sum package-lock.json > "$lockProof"
# Network namespace has no external interfaces/routes. Run the real Android
# Node build recipe as the original unprivileged CI user, not root.
build="$repo/android-app/app/src/main/assets/device-build/build-node.sh"
run_case() {
 local name="$1" expected="$2"
 rm -rf node_modules dist
 rm -f /workspace/.appforge-web-output
 local start end
 start="$(python3 -c 'import time; print(time.monotonic_ns())')"
 printf 'NODE_CASE_BEGIN=%s\n' "$name"
 local status=0
 sudo unshare --net -- runuser -u "$(id -un)" -- env "PATH=$PATH" "HOME=$HOME" APPFORGE_DEVICE_OFFLINE=1 "APPFORGE_R544_NPM_CACHE=${APPFORGE_R544_NPM_CACHE:-0}" "APPFORGE_R545_NODE_PHASE=${APPFORGE_R545_NODE_PHASE:-all}" bash -euc '
   echo NETWORK_PREFLIGHT_BEGIN
   python3 -c "import socket; names=sorted(name for _,name in socket.if_nameindex()); print(names,flush=True); assert names == [\"lo\"], names"
   ipv4="$(ip -4 route show table all)"
   ipv6="$(ip -6 route show table all)"
   printf "IPV4_ROUTES=%s\nIPV6_ROUTES=%s\n" "$ipv4" "$ipv6"
   test -z "$ipv4"
   test -z "$ipv6"
   python3 -c "from pathlib import Path; rows=Path(\"/proc/net/route\").read_text().splitlines(); print(rows,flush=True); assert not rows or (len(rows)==1 and rows[0].split()[0]==\"Iface\"), rows"
   echo NETWORK_PREFLIGHT_PASS
   cd /workspace/source
   node --version
   npm --version
   echo NODE_RECIPE_BEGIN
   sh "$1"
   echo NODE_RECIPE_PASS
 ' bash "$build" > "$out/$name.log" 2>&1 || status=$?
 cat "$out/$name.log"
 printf 'NODE_CASE_EXIT=%s %s\n' "$name" "$status"
 test "$status" -eq 0
 end="$(python3 -c 'import time; print(time.monotonic_ns())')"
 grep -Fx 'dist' /workspace/.appforge-web-output
 grep -F "APPFORGE_NODE_42 $expected" dist/index.html
 sha256sum -c "$lockProof"
 sha256sum dist/index.html | cut -d' ' -f1 > "$out/$name.sha256"
 printf '%s\n' "$(( (end-start)/1000000 ))" > "$out/$name.ms"
}
run_case cold original
run_case repeat original
cmp "$out/cold.sha256" "$out/repeat.sha256"
printf 'changed\n' > source.txt
run_case changed changed
! cmp -s "$out/cold.sha256" "$out/changed.sha256"
# Second independent project uses registry packages and their real native optional
# binaries. Warm only the disposable npm cache before isolating every build.
mv /workspace/source /workspace/local-source
mkdir /workspace/source
cd /workspace/source
printf '%s\n' '{"name":"appforge-r543-native-study","version":"1.0.0","private":true,"type":"module","scripts":{"build":"node build.mjs"},"dependencies":{"esbuild":"0.28.2","rollup":"4.70.1"}}' > package.json
export NPM_CONFIG_REGISTRY=https://registry.npmjs.org/
npm install --package-lock-only --ignore-scripts --strict-peer-deps --engine-strict --no-audit --no-fund
python3 - "$repo/scripts/r543-stable-audit.py" "$arch" <<'PY'
import importlib.util,json,sys
from pathlib import Path
spec=importlib.util.spec_from_file_location("audit",sys.argv[1])
audit=importlib.util.module_from_spec(spec);spec.loader.exec_module(audit)
lock=json.loads(Path("package-lock.json").read_text())
rows=audit.npm_entries(lock)
assert rows and all(r["kind"]=="STABLE_SEMVER" and r["sourcePinValid"] for r in rows), "unreviewed source or prerelease"
pins={r["path"]:r for r in rows}
for name,version in (("esbuild","0.28.2"),("rollup","4.70.1"),("@esbuild/linux-"+sys.argv[2],"0.28.2"),("@rollup/rollup-linux-"+sys.argv[2]+"-gnu","4.70.1")):
    assert pins["node_modules/"+name]["version"]==version, name
print("NATIVE_LOCK_PINS=PASS")
PY
lockProof="$out/native-lock.sha256"
sha256sum package-lock.json > "$lockProof"
cp package-lock.json "$out/native-package-lock.json"
npm ci --include=dev --include=optional --ignore-scripts --strict-peer-deps --engine-strict --no-audit --no-fund > "$out/native-cache-warm.log" 2>&1
sha256sum -c "$lockProof"
cat > build.mjs <<'EOF'
import {mkdir,readFile,writeFile} from 'node:fs/promises';
import {transformSync} from 'esbuild';
import {rollup} from 'rollup';
import {pathToFileURL} from 'node:url';
import {resolve} from 'node:path';
const label=(await readFile('source.txt','utf8')).trim();
const input='export const marker: string = '+JSON.stringify('APPFORGE_NODE_42 '+label)+';';
await mkdir('dist',{recursive:true});
await writeFile('native-input.mjs',transformSync(input,{loader:'ts',format:'esm'}).code);
const bundle=await rollup({input:'native-input.mjs'});
try { await bundle.write({file:'dist/bundle.mjs',format:'es'}); } finally { await bundle.close(); }
const {marker}=await import(pathToFileURL(resolve('dist/bundle.mjs')).href);
await writeFile('dist/index.html','<!doctype html><html><body>'+marker+'</body></html>\n');
EOF
printf 'original\n' > source.txt
run_case native-cold original
# Snapshot only npm cache bytes, not executable node_modules or web output.
scope="$(printf '%s\n' "$arch" "$version" "$npmVersion" "$(cut -d' ' -f1 "$lockProof")" | sha256sum | cut -d' ' -f1)"
python3 "$repo/scripts/r544-scoped-cache.py" publish "$NPM_CONFIG_CACHE/_cacache" "$work/npm-cache-slot" "$scope" | tee "$out/npm-cache-publish.json"
mv "$NPM_CONFIG_CACHE/_cacache" "$work/npm-cache-original"
mkdir /workspace/r544-npm-cache
python3 "$repo/scripts/r544-scoped-cache.py" restore "$work/npm-cache-slot" /workspace/r544-npm-cache/_cacache "$scope" | tee "$out/npm-cache-restore.json"
export APPFORGE_R544_NPM_CACHE=1
run_case native-repeat original
cmp "$out/native-cold.sha256" "$out/native-repeat.sha256"
printf 'changed\n' > source.txt
run_case native-changed changed
unset APPFORGE_R544_NPM_CACHE
! cmp -s "$out/native-cold.sha256" "$out/native-changed.sha256"
for case in native-cold native-repeat native-changed; do
 grep -Fx APPFORGE_ESBUILD_BINARY=PASS "$out/$case.log"
 grep -Fx APPFORGE_ROLLUP_BINARY=PASS "$out/$case.log"
done
# Direct tree replay in a private host fixture: npm ci with no scripts,
# preserve relative npm bin links in a tar made from trusted fresh bytes.
rm -rf node_modules dist
export APPFORGE_R544_NPM_CACHE=1
export NPM_CONFIG_CACHE=/workspace/r544-npm-cache
sudo unshare --net -- runuser -u "$(id -un)" -- env "PATH=$PATH" "HOME=$HOME" APPFORGE_DEVICE_OFFLINE=1 APPFORGE_R544_NPM_CACHE=1 APPFORGE_R545_NODE_PHASE=prepare sh "$build" > "$out/tree-prepare.log" 2>&1
grep -Fx APPFORGE_R545_NODE_PREPARED=PASS "$out/tree-prepare.log"
tar -cf "$work/node-tree.tar" node_modules
mv node_modules "$work/node-tree-original"
tar -xf "$work/node-tree.tar" --no-same-owner
sudo unshare --net -- runuser -u "$(id -un)" -- env "PATH=$PATH" "HOME=$HOME" APPFORGE_DEVICE_OFFLINE=1 APPFORGE_R544_NPM_CACHE=1 APPFORGE_R545_NODE_PHASE=build sh "$build" > "$out/tree-reuse.log" 2>&1
grep -Fx APPFORGE_R545_NODE_TREE=VERIFIED "$out/tree-reuse.log"
grep -F "APPFORGE_NODE_42 changed" dist/index.html
sha256sum -c "$lockProof"
printf 'HOST=%s\nNODE=%s\nNPM=%s\nNETWORK_NAMESPACE=ISOLATED\nFIXTURES=LOCAL_TARBALL,NATIVE_REGISTRY_CACHE,DIRECT_TREE\nR543_NODE_HOST=PASS\nPHYSICAL_ACCEPTANCE=NOT_RUN\nACTIVATION=NO\n' "$(uname -m)" "$(node --version)" "$(npm --version)" | tee "$out/report.txt"
