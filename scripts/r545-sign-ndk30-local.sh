#!/data/data/com.termux/files/usr/bin/bash
# Run on the owner's Termux only. The private key stays encrypted and local.
set -euo pipefail
umask 077
KEY="$HOME/.config/appforge-v9-offline-release/release-ed25519-encrypted.pem"
test -f "$KEY" && test ! -L "$KEY" || { echo ORIGINAL_SIGNER_NOT_FOUND; exit 1; }
ROOT="$(git rev-parse --show-toplevel)"
cd "$ROOT"
test "$(git branch --show-current)" = candidate/r539-unified-stable-engines
test -z "$(git status --porcelain)"
case "$(git remote get-url origin)" in
 https://github.com/HACKMASTER-TR/AppForge-Studio.git|https://github.com/HACKMASTER-TR/AppForge-Studio|git@github.com:HACKMASTER-TR/AppForge-Studio.git) ;;
 *) echo WRONG_ORIGIN; exit 1 ;;
esac
WORK="$(mktemp -d)"
trap 'rm -rf -- "$WORK"' EXIT
gh run download 48546064634 --repo HACKMASTER-TR/AppForge-Studio --name r543-ndk30-unsigned-signing-request --dir "$WORK/request"
python - "$WORK/request" <<'PY'
import pathlib,runpy,sys
p=pathlib.Path(sys.argv[1])
m=runpy.run_path("scripts/r545-verify-ndk30-extension.py")
base,wanted=m["expected"]()
assert (p/"extension-unsigned.json").read_bytes()==wanted
assert (p/"signing-input.bin").read_bytes()==base["DOMAIN"]+wanted
print("R545_EXACT_SIGNING_REQUEST=PASS")
PY
# OpenSSL asks for the passphrase locally. Never pass it in an argument or env.
openssl pkey -in "$KEY" -pubout -outform DER -out "$WORK/public.der"
test "$(sha256sum "$WORK/public.der" | cut -d' ' -f1)" = c612b3a0cbfc6d5478a23eba046ba1d62b32bd9b59fb5e54a7eaa66b86e3018e
echo ORIGINAL_ED25519_PIN=PASS
openssl pkeyutl -sign -rawin -inkey "$KEY" -in "$WORK/request/signing-input.bin" -out "$WORK/extension-v1.sig"
python scripts/r545-verify-ndk30-extension.py "$WORK/request/extension-unsigned.json" "$WORK/extension-v1.sig"
ASSETS=android-app/app/src/debug/assets/r543-ndk30
test ! -e "$ASSETS"
mkdir -p "$ASSETS"
cp "$WORK/request/extension-unsigned.json" "$ASSETS/extension-v1.json"
cp "$WORK/extension-v1.sig" "$ASSETS/extension-v1.sig"
git add -- "$ASSETS/extension-v1.json" "$ASSETS/extension-v1.sig"
git commit -m "R545: authorize exact NDK30 extension with original offline Ed25519 signer"
git push origin HEAD:refs/heads/candidate/r539-unified-stable-engines
echo R545_REAL_SIGNER=PASS PRIVATE_KEY_UPLOADED=NO ACTIVATION=NO
