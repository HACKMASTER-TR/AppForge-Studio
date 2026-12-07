#!/bin/bash
set -euo pipefail
asset=android-app/app/src/main/assets/device-build
# Test actual guest admission function, substituting only the host fixture path.
# Never modify the guest catalog or host /workspace.
fn=$(sed -n '/^as_catalog_allows() {$/,/^}$/p' "$asset/apt-snapshot-lock.sh" | sed "s|/workspace/runtime/apt-module-packages-v1.tsv|$asset/apt-module-packages-v1.tsv|")
eval "$fn"
as_owner=NODE_WEB
as_arch=arm64
export APPFORGE_R540_TERMUX_CANDIDATE=1
for package in libatomic1 gcc-14-base libgcc-s1 libstdc++6; do
 IFS=$'\t' read -r hash size url < <(awk -F '\t' -v p="$package" '$1=="EXPO_REACT_NATIVE" && $2=="arm64" && $3==p {print $6 "\t" $7 "\t" $8}' "$asset/apt-module-packages-v1.tsv")
 as_catalog_allows "$hash" "$size" "$url"
 if as_catalog_allows "$hash" "$((size+1))" "$url";then exit 1;fi
 if as_catalog_allows "$hash" "$size" "${url}wrong";then exit 1;fi
 if APPFORGE_R540_TERMUX_CANDIDATE=0 as_catalog_allows "$hash" "$size" "$url";then exit 1;fi
 python3 - "$hash" "$size" <<'PY'
import json,sys
j=json.load(open('android-app/app/src/debug/assets/v9-r2/release-v1.json'))
assert any(x['sha256']==sys.argv[1] and x['size']==int(sys.argv[2]) and x['kind']=='deb' for x in j['objects'])
PY
done
IFS=$'\t' read -r hash size url < <(awk -F '\t' '$1=="EXPO_REACT_NATIVE" && $2=="arm64" && $3=="libasan8" {print $6 "\t" $7 "\t" $8}' "$asset/apt-module-packages-v1.tsv")
if as_catalog_allows "$hash" "$size" "$url";then exit 1;fi
sh -n "$asset/install-node-module.sh"
sh -n "$asset/apt-snapshot-lock.sh"
echo R540_NODE_GCC_CATALOG_GATE=PASS
