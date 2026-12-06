#!/bin/sh
# Isolated research only: exercise actual unmodified AppForge APT script.
# The host must verify the real signed V9 candidate and all cached bytes.
# This is still candidate-only, never production authorization.
set -eu
export APPFORGE_APT_MANAGED_INSTALL=1
[ "${APPFORGE_R2_RELEASE_AUTHORIZED:-0}" = 1 ] || exit 60
export APPFORGE_MODULE_ID=ANDROID_CORE
export APPFORGE_DEVICE_OFFLINE=1
export APPFORGE_APT_REQUIRE_CONSENT=0
unset APPFORGE_NATIVE_DOWNLOAD_BROKER APPFORGE_R540_CANDIDATE APPFORGE_R540_PERL_REENTRY
. /workspace/runtime/apt-snapshot-lock.sh
echo R540_R2_GUEST_AUTHORIZATION=SIGNED_CANDIDATE
appforge_snapshot_apt_get update
echo R540_SIGNED_METADATA_GUEST=PASS
appforge_snapshot_apt_get install -y --no-install-recommends ca-certificates curl unzip zip xz-utils tar git file libstdc++6 zlib1g libpng16-16 fontconfig libfreetype6
echo R540_SIGNED_APT_TRANSACTION=PASS
appforge_snapshot_apt_get install -y --no-install-recommends ca-certificates curl unzip zip xz-utils tar git file libstdc++6 zlib1g libpng16-16 fontconfig libfreetype6
echo R540_SIGNED_APT_REUSE=PASS
test -z "$(dpkg --audit)"
/usr/bin/perl -MFcntl -MPOSIX -MIO::File -MDebconf::Template -MDebconf::Db -e 'print qq(R540_TXN_PERL=PASS\n)'
echo R540_SIGNED_APT_GUEST=PASS
