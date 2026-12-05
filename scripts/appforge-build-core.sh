#!/data/data/com.termux/files/usr/bin/bash
# Permanent manifest-driven ARM64 build core; installation is managed separately.
set -uo pipefail
umask 077
command -v python3 >/dev/null || { echo "Termux python3 gerekli." >&2; exit 127; }
[[ "$#" == 9 ]] || exit 2
MODE=$1; COMMIT=$2; PROFILE=$3; VERSION=$4; NAME=$5
SOURCE_NAME=$6; STUDIO_COUNT=$7; HTML_COUNT=$8; REQUIRED_DEX=$9
[[ "$MODE" == build || "$MODE" == preflight ]] || exit 2
[[ "$COMMIT" =~ ^[0-9a-f]{40}$ && "$PROFILE" =~ ^appforgeR[0-9]+[A-Za-z0-9]+Candidate$ && "$VERSION" =~ ^[1-9][0-9]*$ && "$NAME" =~ ^[A-Za-z0-9._-]+$ && "$SOURCE_NAME" =~ ^[A-Za-z0-9._-]+$ && "$STUDIO_COUNT" =~ ^[1-9][0-9]*$ && "$HTML_COUNT" =~ ^[1-9][0-9]*$ && "$REQUIRED_DEX" =~ ^[-A-Za-z0-9_/$]+$ ]] || exit 2
REPO=https://github.com/HACKMASTER-TR/AppForge-Studio.git
NATIVE_BASE=f54c83905859eee941d3df628dd2c5b6f09eb206
SNAP=android-app/app/src/main/assets/second_brain_snapshot.json
LOG=$(mktemp "$HOME/AppForge-$NAME-$MODE.XXXXXXXX.log") || exit 1
OUT=$(mktemp -d "$HOME/appforge-$NAME-stage.XXXXXXXX") || exit 1
WORK="$OUT/source"
trap 'python3 -c "import shutil,sys; shutil.rmtree(sys.argv[1])" "$OUT"' EXIT
(
set -euo pipefail
# mkdir lease prevents concurrent local builds/checkouts; never automatically remove another run's lock.
LOCK="$HOME/.appforge-local-build.lock"
mkdir "$LOCK" || { echo "LOCAL_BUILD_LOCKED=$LOCK"; exit 1; }
SECRET=""
trap 'if [ -n "$SECRET" ]; then rm -f -- "$SECRET"; fi; rmdir "$LOCK"' EXIT
echo "SOURCE_REQUEST=$COMMIT"
for tool in python3 git proot-distro; do
  command -v "$tool" >/dev/null || { echo "MISSING_TOOL=$tool"; exit 1; }
done
test -w /sdcard/Download || { echo "DOWNLOAD_NOT_WRITABLE=/sdcard/Download"; exit 1; }
installed_base() {
  local paths
  # Android's pm wrapper resolves cmd through PATH. Use the platform binary
  # directly, without Termux library overrides or the explicit user argument.
  if ! paths=$(env -u LD_PRELOAD -u LD_LIBRARY_PATH /system/bin/cmd package path com.appforge.studio); then
    echo "INSTALLED_PACKAGE_QUERY_FAILED=com.appforge.studio" >&2
    return 1
  fi
  printf '%s\n' "$paths" | sed -n 's#^package:\(/data/app/[^[:space:]]*/base\.apk\)$#\1#p'
}
echo "BUILD_STAGE=installed_package"
INSTALLED=""
if path=$(installed_base) && [[ "$path" == /data/app/*/base.apk && "$path" != *$'\n'* && -r "$path" ]]; then
  INSTALLED=$path
  cp -- "$INSTALLED" "$OUT/installed.apk"
  cmp -- "$INSTALLED" "$OUT/installed.apk"
else
  echo "INSTALLED_APK_CHECK=DEFERRED_TO_ANDROID_INSTALLER"
fi
echo "BUILD_STAGE=source_checkout"
git init -q "$WORK"
cd "$WORK"
git fetch --depth=1 "$REPO" "$COMMIT"
git checkout --detach FETCH_HEAD
test "$(git rev-parse HEAD)" = "$COMMIT"
git diff --quiet HEAD --
echo "SOURCE_COMMIT=PASS"
if ! git cat-file -e "$NATIVE_BASE^{commit}" 2>/dev/null; then
  git fetch --depth=1 "$REPO" "$NATIVE_BASE"
fi
for DIR in android-app/app/src/main/cpp android-app/termux-terminal-emulator/src/main/jni; do
  test "$(git rev-parse "$COMMIT:$DIR")" = "$(git rev-parse "$NATIVE_BASE:$DIR")" || { echo "NATIVE_CHANGED=$DIR; rebuild native libraries before continuing"; exit 1; }
done
for P in android-app/app android-app/termux-terminal-emulator; do
  git show "$NATIVE_BASE:$P/build.gradle.kts" > "$OUT/$(basename "$P").native-base.gradle"
done
python3 - "$OUT" "$PROFILE" "$VERSION" "$SOURCE_NAME" <<'PY'
from pathlib import Path
import re,sys
out=Path(sys.argv[1])
def blocks(s,name):
    pattern=r"(?m)^[ \t]*"+re.escape(name)+r"\s*\{"
    result=[]
    for m in re.finditer(pattern,s):
        pos=m.end();depth=1
        while depth and pos<len(s):
            if s[pos]=="{":depth+=1
            elif s[pos]=="}":depth-=1
            pos+=1
        assert depth==0
        result.append(s[m.start():pos].strip())
    return result
for module in ("app","termux-terminal-emulator"):
    a=(Path("android-app")/module/"build.gradle.kts").read_text()
    b=(out/(module+".native-base.gradle")).read_text()
    for k in ("externalNativeBuild","ndk"):
        assert blocks(a,k)==blocks(b,k), "NATIVE_CONFIG_CHANGED:"+module+":"+k
    assert re.findall(r'(?m)^\s*ndkVersion\s*=.*$',a)==re.findall(r'(?m)^\s*ndkVersion\s*=.*$',b)
app=Path("android-app/app/build.gradle.kts").read_text()
assert re.search(r'if\s*\('+re.escape(sys.argv[2])+r'\)\s*\{\s*output.versionCode.set\('+sys.argv[3]+r'\)\s*output.versionName.set\("'+re.escape(sys.argv[4])+r'"\)',app), "PROFILE_VERSION_MISMATCH"
print("NATIVE_SOURCE_AND_CONFIG=PASS")
print("PROFILE_VERSION=PASS")
PY
python3 tests/test_termux_build_contract.py
python3 tests/test_ci_quota_policy.py
python3 tests/test_r58_r62_integrated_candidate.py
python3 scripts/generate-second-brain-snapshot.py
python3 scripts/generate-second-brain-snapshot.py --check
if [ "$MODE" = build ]; then
  SECRET=$(mktemp "$HOME/.appforge-sign.XXXXXXXX")
  printf 'Orijinal imza anahtari sifresi: ' > /dev/tty
  IFS= read -rs PASSWORD < /dev/tty
  printf '\n' > /dev/tty
  printf '%s' "$PASSWORD" > "$SECRET"
  unset PASSWORD
fi
proot-distro login ubuntu --bind "$HOME:/mnt/afhome" -- /bin/bash -s -- "$MODE" "$(basename "$OUT")" "$(basename "$SECRET")" "$PROFILE" "$VERSION" "$NAME" "$SOURCE_NAME" "$STUDIO_COUNT" "$HTML_COUNT" "$REQUIRED_DEX" <<'UBUNTU'
set -euo pipefail
umask 077
unset LD_PRELOAD LD_LIBRARY_PATH
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-arm64
export PATH="$JAVA_HOME/bin:/usr/bin:/bin"
export LC_ALL=C
export ANDROID_HOME=/mnt/afhome/appforge-v9-android-sdk
export ANDROID_SDK_ROOT="$ANDROID_HOME"
OUT="/mnt/afhome/$2"
WORK="$OUT/source"
GRADLE=/mnt/afhome/.local/gradle/gradle-9.3.1/bin/gradle
AAPT2="$ANDROID_HOME/build-tools/36.0.0/aapt2"
SIGNER="$ANDROID_HOME/build-tools/36.0.0/lib/apksigner.jar"
CERT=f04693e62080489f41554ff357bab0789bf87b864aa8c5a9927279667de9d91b
export BASEAPK=/mnt/afhome/appforge-r70-verified.8r4VBvlL/AppForgeStudio-v586.apk
cd "$WORK"
/usr/bin/curl --version >/dev/null
java -version
test -x "$GRADLE"
"$AAPT2" version
test -s "$SIGNER"
echo "ff2801f9b11eb09d50058656a4e3801ff42ad6ed14ed35431fdacae599416ff4  $BASEAPK" | sha256sum -c -
java -jar "$SIGNER" verify --print-certs "$BASEAPK" | grep -Fi "certificate SHA-256 digest: $CERT"
test -s /mnt/afhome/AppForge-Studio/appforge-debug.p12
certificate_digests() {
  awk 'tolower($0) ~ /^signer #[0-9]+ certificate sha-256 digest:/ {print tolower($NF)}' "$1"
}
if [ -f "$OUT/installed.apk" ]; then
java -jar "$SIGNER" verify --print-certs "$OUT/installed.apk" > "$OUT/installed-signature.txt"
test "$(certificate_digests "$OUT/installed-signature.txt")" = "$CERT" || {
  echo "INSTALLED_SIGNER_MISMATCH"; exit 1;
}
echo "INSTALLED_SIGNER=PASS"
"$AAPT2" dump badging "$OUT/installed.apk" > "$OUT/installed-badging.txt"
python3 - "$OUT/installed-badging.txt" "$5" <<'PY'
import re,sys
from pathlib import Path
line=next(line for line in Path(sys.argv[1]).read_text().splitlines() if line.startswith("package: "))
match=re.search(r"^package: name='com[.]appforge[.]studio' versionCode='([0-9]+)' versionName='([^']*)'",line)
if not match or int(match[1]) >= int(sys.argv[2]):
    sys.exit("Kurulu paket kimliği veya sürümü v158/684 yerinde güncellemesine uygun değil.")
print(f"INSTALLED_VERSION={match[2]} ({match[1]})")
PY
fi
echo "TARGET_VERSION=$6 ($5)"
echo "LOCAL_ENVIRONMENT=PASS"
if [ "$1" = preflight ]; then
  touch "$OUT/PREFLIGHT_PASS"
  exit 0
fi
export APPFORGE_R31_KEYSTORE_PATH=/mnt/afhome/AppForge-Studio/appforge-debug.p12
export APPFORGE_R31_STORE_PASSWORD="$(cat "/mnt/afhome/$3")"
rm -f "/mnt/afhome/$3"
CERTFILE="$OUT/certificate.der"
keytool -exportcert -storetype PKCS12 -alias appforge-debug -keystore "$APPFORGE_R31_KEYSTORE_PATH" -storepass:env APPFORGE_R31_STORE_PASSWORD -file "$CERTFILE"
test "$(sha256sum "$CERTFILE" | cut -d ' ' -f1)" = "$CERT"
echo "ORIGINAL_KEYSTORE=PASS"
APP="$WORK/android-app/app/build.gradle.kts"
TERMINAL="$WORK/android-app/termux-terminal-emulator/build.gradle.kts"
cp "$APP" "$OUT/app.gradle.original"
cp "$TERMINAL" "$OUT/terminal.gradle.original"
# Absolute paths: never depend on final working directory. Restore before success sentinel.
restore() {
  cp "$OUT/app.gradle.original" "$APP" &&
  cp "$OUT/terminal.gradle.original" "$TERMINAL"
}
trap 'restore' EXIT
python3 - "$6" "$7" <<'PY'
from pathlib import Path
import re,os,zipfile,hashlib,sys
def remove_blocks(s,name):
    pattern=r"(?m)^[ \t]*"+re.escape(name)+r"\s*\{"
    while True:
        m=re.search(pattern,s)
        if not m:return s
        pos=m.end();depth=1
        while depth and pos<len(s):
            if s[pos]=="{":depth+=1
            elif s[pos]=="}":depth-=1
            pos+=1
        assert depth==0
        s=s[:m.start()]+s[pos:]
with zipfile.ZipFile(os.environ["BASEAPK"]) as z:
    for module,lib,expected in (
        ("app","libappforge_pty.so","380b63ce73483dff3777d2e73699da8eed903a382d0ff214cfe62b7a205977bb"),
        ("termux-terminal-emulator","libtermux.so","946799ddae931604ec94937f5f920591e6d3d559d895049a88a453a2f5c387a0")):
        root=Path("android-app")/module
        p=root/"build.gradle.kts"
        s=remove_blocks(remove_blocks(p.read_text(),"externalNativeBuild"),"ndk")
        s=re.sub(r'(?m)^\s*ndkVersion\s*=\s*"[^"]*"\s*$',"",s)
        if module=="app":
            if sys.argv[1] != sys.argv[2]:
                marker='output.versionName.set("'+sys.argv[2]+'")'
                assert s.count(marker)==1, "PROFILE_NAME_DRIFT"
                s=s.replace(marker,'output.versionName.set("'+sys.argv[1]+'")',1)
            marker='keepDebugSymbols += "**/libproroot*.so"'
            assert s.count(marker)==1
            s=s.replace(marker,'keepDebugSymbols += "**/*.so"')
        else:
            s=s.replace("android {",'android {\n    packaging {\n        jniLibs {\n            keepDebugSymbols += "**/*.so"\n        }\n    }\n',1)
        data=z.read("lib/arm64-v8a/"+lib)
        assert hashlib.sha256(data).hexdigest()==expected
        dest=root/"src/main/jniLibs/arm64-v8a"/lib
        dest.parent.mkdir(parents=True,exist_ok=True)
        assert not dest.is_symlink()
        if dest.exists():assert dest.read_bytes()==data
        else:dest.write_bytes(data)
        p.write_text(s)
        print(lib+"=PASS")
PY
"$GRADLE" -p android-app :app:testDebugUnitTest :html-apk-template:testDebugUnitTest :app:assembleDebug --offline "-P$4=true" "-Pandroid.aapt2FromMavenOverride=$AAPT2" --no-daemon --no-watch-fs --max-workers=2 --no-configuration-cache --console=plain
APK="$WORK/android-app/app/build/outputs/apk/debug/app-debug.apk"
test -s "$APK"
python3 - "$APK" "$8" "$9" "${10}" <<'PY'
from pathlib import Path
import xml.etree.ElementTree as ET
import sys,os,zipfile
for module, expected in (("app", int(sys.argv[2])), ("html-apk-template", int(sys.argv[3]))):
    reports=list((Path("android-app")/module/"build/test-results/testDebugUnitTest").glob("TEST-*.xml"))
    assert reports, module
    roots=[ET.parse(f).getroot() for f in reports]
    totals={k:sum(int(r.get(k,0)) for r in roots) for k in ("tests","failures","errors","skipped")}
    print(f"UNIT_TEST_TOTALS {module}={totals}")
    assert totals["tests"]==expected and not any(totals[k] for k in ("failures","errors","skipped")), module
with zipfile.ZipFile(sys.argv[1]) as new:
    assert new.testzip() is None
    if sys.argv[4] != "-":
        marker=("L"+sys.argv[4]+";").encode()
        assert any(marker in new.read(name) for name in new.namelist() if name.startswith("classes") and name.endswith(".dex"))
    with zipfile.ZipFile(os.environ["BASEAPK"]) as old:
        for lib in ("libappforge_pty.so","libtermux.so"):
            p="lib/arm64-v8a/"+lib
            assert new.read(p)==old.read(p)
print("APK_AND_TESTS=PASS")
PY
"$AAPT2" dump badging "$APK" > "$OUT/badging.txt"
grep -F "package: name='com.appforge.studio' versionCode='$5' versionName='$6'" "$OUT/badging.txt"
java -jar "$SIGNER" verify --verbose --print-certs "$APK" > "$OUT/signature.txt"
test "$(certificate_digests "$OUT/signature.txt")" = "$CERT" || {
  echo "CANDIDATE_SIGNER_MISMATCH"; exit 1;
}
echo "CANDIDATE_SIGNER=PASS"
grep -F "Verified using v2 scheme (APK Signature Scheme v2): true" "$OUT/signature.txt"
cp "$APK" "$OUT/AppForgeStudio-v$5.apk"
(cd "$OUT"; sha256sum "AppForgeStudio-v$5.apk" > SHA256SUMS.txt; sha256sum -c SHA256SUMS.txt)
restore
trap - EXIT
touch "$OUT/VERIFIED_PASS"
UBUNTU
if [[ "$MODE" == preflight ]]; then
  test -f "$OUT/PREFLIGHT_PASS"
  echo "PREFLIGHT=PASS"
  exit 0
fi
test -f "$OUT/VERIFIED_PASS"
git diff --quiet HEAD -- . ":(exclude)$SNAP"
if [ -n "$INSTALLED" ]; then
  CURRENT_INSTALLED=$(installed_base)
  test "$CURRENT_INSTALLED" = "$INSTALLED" || { echo "INSTALLED_PACKAGE_CHANGED"; exit 1; }
  cmp -- "$INSTALLED" "$OUT/installed.apk"
fi
(cd "$OUT"; sha256sum -c SHA256SUMS.txt)
DEST="/sdcard/Download/AppForgeStudio-$NAME-${COMMIT:0:12}.apk"
PART=$(mktemp "/sdcard/Download/.AppForgeStudio-$NAME.XXXXXXXX")
trap 'if [ -n "$SECRET" ]; then rm -f -- "$SECRET"; fi; if [ -n "$PART" ]; then rm -f -- "$PART"; fi; rmdir "$LOCK"' EXIT
cp -- "$OUT/AppForgeStudio-v$VERSION.apk" "$PART"
cmp -- "$OUT/AppForgeStudio-v$VERSION.apk" "$PART"
mv -n -- "$PART" "$DEST"
cmp -- "$OUT/AppForgeStudio-v$VERSION.apk" "$DEST"
sha256sum "$DEST"
# Publish receipt only after all original signer, native, unit test and APK gates.
STATE="$HOME/.appforge-build-manager"
mkdir -p "$STATE"
python3 - "$STATE" "$COMMIT" "$VERSION" "$NAME" "$DEST" "$STUDIO_COUNT" "$HTML_COUNT" <<'PY'
import hashlib,json,os,sys,tempfile
from pathlib import Path
state,commit,version,name,apk,studio,html=sys.argv[1:]
with open(apk,"rb") as f: digest=hashlib.file_digest(f,"sha256").hexdigest()
receipt=dict(source=commit,versionCode=int(version),versionName=name,apk=apk,sha256=digest,studioTests=int(studio),htmlTests=int(html))
fd,tmp=tempfile.mkstemp(prefix=".receipt-",dir=state)
with os.fdopen(fd,"w") as f:
    json.dump(receipt,f); f.write("\n"); f.flush(); os.fsync(f.fileno())
os.replace(tmp,Path(state)/"latest.json")
PY
echo "APK_READY=$DEST"
echo "BUILD=PASS"
echo "UNINSTALL_OR_CLEAR=NOT_REQUESTED"
echo "LOCAL_BUILD=PASS"
) 2>&1 | tee "$LOG"
RESULT=$?
echo "EXIT_CODE=$RESULT" | tee -a "$LOG"
{
  grep -E '^SOURCE_REQUEST=|^INSTALLED_APK_CHECK=|^INSTALLED_VERSION=|^TARGET_VERSION=|^UNIT_TEST_TOTALS |^APK_READY=|^BUILD=|^INSTALLER_REQUESTED=' "$LOG" || true
  echo "=== ERROR DIAGNOSTICS ==="
  grep -A 15 -E 'What went wrong|FAILED|^e: |^FAILURE:' "$LOG" | head -n 80 || true
  echo "=== FINAL RESULT ==="
  tail -n 65 "$LOG"
  echo "FULL_LOG=$LOG"
} | termux-clipboard-set && echo "CLIPBOARD=PASS"
echo "FULL_LOG=$LOG"
exit "$RESULT"
