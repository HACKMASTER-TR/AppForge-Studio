#!/data/data/com.termux/files/usr/bin/bash
# Permanent AppForge candidate builder; never treats opening installer as installation.
set -euo pipefail
umask 077
STATE="$HOME/.appforge-build-manager"
REPO=https://github.com/HACKMASTER-TR/AppForge-Studio.git
RAW=https://raw.githubusercontent.com/HACKMASTER-TR/AppForge-Studio
BRANCH=candidate/r539-unified-stable-engines
CERT=f04693e62080489f41554ff357bab0789bf87b864aa8c5a9927279667de9d91b
DIR="$(cd -- "$(dirname -- "$0")" && pwd)"
MODE="${1:-build}"
mkdir -p -- "$STATE"
report() {
  printf '%s\n' "$1"
  if command -v termux-clipboard-set >/dev/null 2>&1; then
    printf '%s\n' "$1" | termux-clipboard-set || true
  fi
}
installed_path() {
  env -u LD_PRELOAD -u LD_LIBRARY_PATH /system/bin/cmd package path com.appforge.studio 2>/dev/null |
    sed -n 's#^package:\(/data/app/[^[:space:]]*/base\.apk\)$#\1#p'
}
read_receipt() {
  python3 - "$STATE/latest.json" <<'PY'
import hashlib,json,re,sys
from pathlib import Path
r=json.loads(Path(sys.argv[1]).read_text())
assert re.fullmatch(r"[a-f0-9]{40}",r["source"])
assert type(r["versionCode"]) is int and r["versionCode"]>0
assert re.fullmatch(r"[A-Za-z0-9._-]+",r["versionName"])
assert re.fullmatch(r"[a-f0-9]{64}",r["sha256"])
p=Path(r["apk"])
assert p == Path("/sdcard/Download") / ("AppForgeStudio-"+r["versionName"]+"-"+r["source"][:12]+".apk")
assert p.is_file()
with p.open("rb") as f: assert hashlib.file_digest(f,"sha256").hexdigest()==r["sha256"], "APK_HASH_MISMATCH"
print(r["source"],r["versionCode"],r["versionName"],r["sha256"],p,sep="\t")
PY
}
load_receipt() {
  local line state
  if [[ ! -e "$STATE/latest.json" && ! -L "$STATE/latest.json" ]]; then
    state=NO_RECEIPT
  elif ! line=$(read_receipt 2>/dev/null); then
    state=INVALID_RECEIPT_OR_APK
  else
    IFS=$'\t' read -r SOURCE VERSION NAME HASH APK <<<"$line"
    return 0
  fi
  if [[ "${1:-required}" == probe ]]; then
    printf 'APK_CACHE=MISS REASON=%s\n' "$state"
  else
    report "$(printf 'VERIFIED_APK=NOT_AVAILABLE_OR_CHANGED\nREASON=%s\nOnce build modunu calistir.' "$state")"
  fi
  return 1
}
verify_installed() {
  local path digest
  load_receipt || return 1
  if ! path=$(installed_path) || [[ "$path" != /data/app/*/base.apk || "$path" == *$'\n'* || ! -r "$path" ]]; then
    report "$(printf 'INSTALL_STATUS=UNVERIFIED_PACKAGE_ACCESS\nAPK=%s\nTARGET=%s/%s\nAndroid Ayarlar > Uygulamalar > AppForge Studio ekranından sürümü kontrol et.' "$APK" "$NAME" "$VERSION")"
    return 2
  fi
  if ! digest=$(sha256sum -- "$path"); then report "INSTALL_STATUS=UNVERIFIED_READ_ERROR"; return 2; fi
  if [[ "${digest%% *}" == "$HASH" ]]; then
    report "$(printf 'INSTALL_STATUS=VERIFIED_EXACT_APK\nVERSION=%s/%s\nSOURCE=%s\nSHA256=%s' "$NAME" "$VERSION" "$SOURCE" "$HASH")"
    return 0
  fi
  report "$(printf 'INSTALL_STATUS=TARGET_APK_NOT_VERIFIED\nEXPECTED_SHA256=%s\nINSTALLED_SHA256=%s\nAPK=%s' "$HASH" "${digest%% *}" "$APK")"
  return 3
}
request_install() {
  load_receipt || return 1
  local path digest
  if path=$(installed_path) && [[ "$path" == /data/app/*/base.apk && "$path" != *$'\n'* && -r "$path" ]]; then
    if digest=$(sha256sum -- "$path") && [[ "${digest%% *}" == "$HASH" ]]; then
      verify_installed; return
    fi
  fi
  local message
  message=$(printf 'APK=%s\nTARGET=%s/%s\nSHA256=%s\n' "$APK" "$NAME" "$VERSION" "$HASH")
  if command -v termux-open >/dev/null 2>&1 && termux-open --view --content-type application/vnd.android.package-archive "$APK"; then
    report "$(printf '%s\nINSTALLER_REQUESTED=YES\nINSTALL_STATUS=PENDING_USER_OR_UNVERIFIED\nKurulum tamamlanınca verify çalıştır. Açılmazsa Samsung Dosyalarım > İndirilenler üzerinden aynı APK dosyasını aç.' "$message")"
  else
    report "$(printf '%s\nINSTALLER_REQUESTED=FAILED\nINSTALL_STATUS=NOT_VERIFIED\nSamsung Dosyalarım > İndirilenler üzerinden aynı APK dosyasını aç. Yeniden derleme gerekmez.' "$message")"
    return 4
  fi
}
case "$MODE" in
  build|preflight)
    # Resolve a reviewed candidate manifest at an exact Git commit, never main.
    ref=$(git ls-remote --exit-code "$REPO" "refs/heads/$BRANCH")
    IFS=$'\t' read -r MANIFEST_COMMIT REF <<<"$ref"
    [[ "$MANIFEST_COMMIT" =~ ^[a-f0-9]{40}$ && "$REF" == "refs/heads/$BRANCH" ]]
    temp=$(mktemp "$STATE/.manifest.XXXXXXXX")
    trap 'rm -f -- "$temp"' EXIT
    curl -fsSL "$RAW/$MANIFEST_COMMIT/quality/acceptance/appforge-build-candidate.json" -o "$temp"
    line=$(python3 - "$temp" <<'PY'
import json,re,sys
r=json.load(open(sys.argv[1]))
assert r["schema"]==1
assert re.fullmatch(r"[0-9a-f]{40}",r["source"])
assert re.fullmatch(r"appforgeR[0-9]+[A-Za-z0-9]+Candidate",r["profile"])
for k in ("versionName","sourceVersionName"):
    assert re.fullmatch(r"[A-Za-z0-9._-]+",r[k])
for k in ("versionCode","studioTests","htmlTests"):
    assert type(r[k]) is int and r[k]>0
assert re.fullmatch(r"[-A-Za-z0-9_/$]+",r["requiredDex"])
print(*(r[k] for k in ("source","profile","versionCode","versionName","sourceVersionName","studioTests","htmlTests","requiredDex")),sep="\t")
PY
)
    IFS=$'\t' read -r CANDIDATE PROFILE CODE NAME SOURCE_NAME STUDIO HTML DEX <<<"$line"
    printf 'MANIFEST_COMMIT=%s\nSOURCE_COMMIT=%s\n' "$MANIFEST_COMMIT" "$CANDIDATE"
    if [[ "$MODE" == build ]] && load_receipt probe && [[ "$SOURCE" == "$CANDIDATE" && "$VERSION" == "$CODE" && "$NAME" == "$(printf '%s' "$line" | cut -f4)" ]]; then
      echo "BUILD_REUSED=VERIFIED_APK"
      request_install
    else
      IFS=$'\t' read -r CANDIDATE PROFILE CODE NAME SOURCE_NAME STUDIO HTML DEX <<<"$line"
      printf 'BUILD_ACTION=%s TARGET=%s/%s\n' "$MODE" "$NAME" "$CODE"
      bash "$DIR/appforge-build-core.sh" "$MODE" "$CANDIDATE" "$PROFILE" "$CODE" "$NAME" "$SOURCE_NAME" "$STUDIO" "$HTML" "$DEX"
      if [[ "$MODE" == build ]]; then request_install; fi
    fi
    ;;
  install|retry-install) request_install ;;
  verify) verify_installed ;;
  status)
    load_receipt
    report "$(printf 'APK_VERIFIED=PASS\nSOURCE=%s\nVERSION=%s/%s\nAPK=%s\nSHA256=%s\nINSTALL_STATUS=NOT_CHECKED' "$SOURCE" "$NAME" "$VERSION" "$APK" "$HASH")"
    ;;
  diagnose)
    printf 'ANDROID_SDK='; getprop ro.build.version.sdk || true
    df -h /sdcard/Download || true
    printf 'TERMUX_INSTALL_PERMISSION_QUERY:\n'
    env -u LD_PRELOAD -u LD_LIBRARY_PATH /system/bin/cmd appops get com.termux REQUEST_INSTALL_PACKAGES 2>&1 || true
    printf 'Bu sorgu erişim yoksa izin durumunu kanıtlamaz.\n'
    verify_installed
    ;;
  cleanup)
    # Only manager-owned transient manifest files; no APK, cache or user data deletion.
    if [[ -d "$HOME/.appforge-local-build.lock" ]]; then echo "BUILD_LOCK_PRESENT; CLEANUP_REFUSED"; exit 2; fi
    echo "CLEANUP=NO_AUTOMATIC_DELETION; temporary build directories are cleaned by their owning process."
    ;;
  *) echo "Usage: appforge-build-manager.sh [build|preflight|install|retry-install|verify|status|diagnose|cleanup]" >&2; exit 2 ;;
esac
