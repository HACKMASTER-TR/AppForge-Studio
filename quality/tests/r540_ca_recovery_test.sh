#!/bin/bash
set -eu
# Mock only the guest commands: no real package manager or host filesystem changes.
. android-app/app/src/main/assets/device-build/apt-snapshot-lock.sh
export APPFORGE_R540_CANDIDATE=1 APPFORGE_R2_RELEASE_AUTHORIZED=1
as_owner=ANDROID_CORE
as_arch=arm64
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
as_verify_indices() { return 0; }
as_r540_verify_repair_pin() { [ "${FAIL_PIN:-0}" = 0 ]; }
as_r540_probe_perl() { [ "${FAIL_PERL:-0}" = 0 ]; }
dpkg-query() {
 case "$*" in
  *'binary:Package'*)
   printf 'perl-base\tii \nca-certificates\tiF \n'
   if [ "${EXTRA_PENDING:-0}" = 1 ];then printf 'curl\tiU \n';fi
   ;;
  *ca-certificates*) printf '20260601~24.04.1:all:ii ' ;;
  *) return 1 ;;
 esac
}
dpkg() {
 case "$*" in
  '--configure ca-certificates') printf 'configured\n' >> "$tmp/calls" ;;
  '--audit') : ;;
  *) return 1 ;;
 esac
}
as_r540_recover_ca_certificates
[ "$(wc -l < "$tmp/calls" | tr -d ' ')" = 1 ]
if EXTRA_PENDING=1 as_r540_recover_ca_certificates;then exit 1;fi
if FAIL_PIN=1 as_r540_recover_ca_certificates;then exit 1;fi
rc=0
FAIL_PERL=1 as_r540_recover_ca_certificates || rc=$?
[ "$rc" = 75 ]
# On reentry a failed direct probe never requests another session or configures.
rc=0
FAIL_PERL=1 APPFORGE_R540_PERL_REENTRY=mock as_r540_recover_ca_certificates || rc=$?
[ "$rc" = 60 ]
if APPFORGE_R540_CANDIDATE=0 as_r540_recover_ca_certificates;then exit 1;fi
if APPFORGE_R2_RELEASE_AUTHORIZED=0 as_r540_recover_ca_certificates;then exit 1;fi
[ "$(wc -l < "$tmp/calls" | tr -d ' ')" = 1 ]
echo R540_CA_RECOVERY_MOCK=PASS
