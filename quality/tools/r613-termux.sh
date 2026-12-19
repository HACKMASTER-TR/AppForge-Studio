#!/usr/bin/env bash
set -u
umask 077
repo=HACKMASTER-TR/AppForge-Studio
commit=${1:?commit required}
run=${2:?run required}
report="$HOME/appforge-r613-report.txt"
dest=/sdcard/Download/AppForgeStudio-R613-SIGNED.apk
(
set -euo pipefail
echo "=== APPFORGE R613 ==="
trap 'echo "FAILED_LINE=$LINENO"' ERR
test "$(gh api "repos/$repo/actions/runs/$run" --jq '[.head_sha,.conclusion]|join(" ")')" = "$commit success"
echo CI=PASS
work="$(mktemp -d "$HOME/appforge-r613-XXXXXXXX")"
cd "$work"
gh run download "$run" --repo "$repo" --name r613-research-v205-unsigned --dir "$work"
grep -Fx "SOURCE=$commit" ACCEPTANCE.txt
grep -Fx 'PACKAGE=com.appforge.studio' ACCEPTANCE.txt
grep -Fx 'VERSION_CODE=732' ACCEPTANCE.txt
grep -Fx 'VERSION_NAME=v205' ACCEPTANCE.txt
apk=AppForgeStudio-v205-R613-UNSIGNED.apk
test "$(wc -l < SHA256SUMS)" -eq 1
grep -Eq '^[0-9a-f]{64}  AppForgeStudio-v205-R613-UNSIGNED\.apk$' SHA256SUMS
sha256sum -c SHA256SUMS
unset JAVA_TOOL_OPTIONS JDK_JAVA_OPTIONS _JAVA_OPTIONS LD_LIBRARY_PATH
java="$PREFIX/lib/jvm/java-25-openjdk/bin/java"
jar="$HOME/appforge-v9-android-sdk/build-tools/36.0.0/lib/apksigner.jar"
ks="$HOME/AppForge-Studio/appforge-debug.p12"
test -f "$ks"
test -w /sdcard/Download
"$java" -jar "$jar" version
"$java" -jar "$jar" sign --ks "$ks" --ks-key-alias appforge-debug --v2-signing-enabled true --v3-signing-enabled true --out signed.apk "$apk" </dev/tty >/dev/tty 2>/dev/tty
"$java" -jar "$jar" verify --verbose --print-certs signed.apk > verify.txt
grep -Fx 'Number of signers: 1' verify.txt
grep -Fx 'Signer #1 certificate SHA-256 digest: f04693e62080489f41554ff357bab0789bf87b864aa8c5a9927279667de9d91b' verify.txt
grep -Fx 'Verified using v2 scheme (APK Signature Scheme v2): true' verify.txt
grep -Fx 'Verified using v3 scheme (APK Signature Scheme v3): true' verify.txt
echo ORIGINAL_SIGNATURE=PASS
part="$(mktemp /sdcard/Download/R613-XXXXXXXX)"
cp signed.apk "$part"
cmp signed.apk "$part"
mv -f "$part" "$dest"
cmp signed.apk "$dest"
sha256sum "$dest"
echo "DOWNLOAD_COPY=PASS APK=$dest"
echo R613_SIGNED_APK=PASS
) 2>&1 | tee "$report"
rc=${PIPESTATUS[0]}
echo "EXIT_CODE=$rc" | tee -a "$report"
if ! timeout 10s termux-clipboard-set < "$report"; then echo "Rapor: $report"; fi
if [ "$rc" -eq 0 ]; then termux-open --view --content-type application/vnd.android.package-archive "$dest" || echo "APK=$dest"; fi
exit "$rc"
