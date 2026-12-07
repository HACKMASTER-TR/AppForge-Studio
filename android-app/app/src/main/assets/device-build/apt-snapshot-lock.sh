#!/bin/sh
# Ubuntu noble snapshot, exact signed artifacts and replayable baseline transitions.
# Must be sourced by the existing APT telemetry adapter. Never changes /etc/apt.
as_phase() {
 [ -d /workspace ] && [ ! -L /workspace/apt-phase.json ] && [ ! -L /workspace/apt-phase.json.tmp ] || return 60
 printf '{"schema":1,"module":"%s","phase":"%s","detail":"%s"}\n' "$as_owner" "$1" "$2" > /workspace/apt-phase.json.tmp
 mv /workspace/apt-phase.json.tmp /workspace/apt-phase.json
}
# A rejected plan exits before any acquisition/dpkg transaction; never terminate dpkg to pause.
as_wait_for_consent() {
 as_wait_dir="$1";as_wait_hash="$2"
 while :;do
  for as_wait_file in apt-consent.approved apt-consent.declined;do
   [ ! -L "$as_wait_dir/$as_wait_file" ] || return 60
  done
  if [ -f "$as_wait_dir/apt-consent.declined" ] && [ "$(cat "$as_wait_dir/apt-consent.declined")" = "$as_wait_hash" ];then return 130;fi
  if [ -f "$as_wait_dir/apt-consent.approved" ] && [ "$(cat "$as_wait_dir/apt-consent.approved")" = "$as_wait_hash" ];then return 0;fi
  sleep 1
 done
}
as_fail() { echo "APPFORGE_APT_LOCK_ERROR: $*" >&2; return 60; }
as_safe_dir() {
 as_path="$1"
 case "$as_path" in /opt/appforge-device/*) ;; *) as_fail 'unsafe managed path';return 60;;esac
 as_parent=/opt
 for as_bit in $(printf '%s' "$as_path" | tr / ' ' | cut -d ' ' -f 3-);do
  as_parent="$as_parent/$as_bit"
  [ ! -L "$as_parent" ] || { as_fail "symlink: $as_parent";return 60; }
 done
 mkdir -p "$as_path"
}
as_inventory() {
 dpkg-query -W -f='${Package}\t${Version}\t${Architecture}\t${db:Status-Abbrev}\n' | LC_ALL=C awk -F '\t' '$4 ~ /^ii/ {print $1 "\t" $2 "\t" $3}' | LC_ALL=C sort
}
# R2 is transport only. Ubuntu's pinned signatures authorize metadata; a local
# checksum manifest alone never authorizes a missing or replacement Packages list.
as_signed_index_record() {
 awk -v p="$1" '
 $0=="SHA256:" {if(seen++)exit 1;s=1;next}
 /^[^ ]/ {s=0}
 s && $3==p {if(NF!=3 || length($1)!=64 || $1~/[^a-f0-9]/ || $2!~/^[0-9]+$/)exit 1;print $1 "\t" $2;n++}
 END {if(n!=1)exit 1}' "$as_signed_release"
}
as_verify_release() {
 as_release="$as_store/lists/snapshot.ubuntu.com_ubuntu_${as_stamp}_dists_${as_suite}_InRelease"
 [ -f "$as_release" ] && [ ! -L "$as_release" ] || { as_fail "missing pinned InRelease: $as_suite";return 60; }
 printf '%s  %s\n' "$as_hash" "$as_release" | sha256sum -c - >/dev/null || return 60
 as_signed_release="$as_store/authenticated-release.tmp"
 as_status="$as_store/signature.status.tmp"
 [ ! -L "$as_signed_release" ] && [ ! -L "$as_status" ] || return 60
 rm -f "$as_signed_release" "$as_status"
 gpgv --status-fd=1 --keyring /usr/share/keyrings/ubuntu-archive-keyring.gpg --output "$as_signed_release" "$as_release" > "$as_status" 2>/dev/null || return 60
 [ "$(grep -c '^\[GNUPG:\] VALIDSIG ' "$as_status")" = 1 ] || return 60
 grep -q '^\[GNUPG:\] VALIDSIG F6ECB3762474EDA9D21B7022871920D1991BC93C ' "$as_status" || return 60
 # Parse authenticated plaintext, never clearsigned framing or unauthenticated status text.
 awk -v suite="$as_suite" -v arch="$as_arch" '
 /^(Origin|Codename|Suite|Date|Valid-Until|Architectures|Components):/ {key=$1;if(seen[key]++)exit 1}
 /^Origin:/ {if($0!="Origin: Ubuntu")exit 1;o=1}
 /^Codename:/ {if($0!="Codename: noble")exit 1;c=1}
 /^Suite:/ {if($0!="Suite: " suite)exit 1;s=1}
 /^Date:/ {d=1}
 /^Architectures:/ {for(i=2;i<=NF;i++)if($i==arch)a=1}
 /^Components:/ {for(i=2;i<=NF;i++)comp[$i]=1}
 END {if(!o||!c||!s||!d||!a||!comp["main"]||!comp["restricted"]||!comp["universe"]||!comp["multiverse"])exit 1}' "$as_signed_release" || return 60
 as_now=$(date -u +%s) || return 60
 # Do not allow a reset device clock to turn an older snapshot into fresh metadata.
 [ "$as_now" -ge "$(date -ud '2026-10-18 00:00:00 UTC' +%s)" ] || return 60
 as_date=$(sed -n 's/^Date: //p' "$as_signed_release")
 as_date_seconds=$(date -ud "$as_date" +%s) || return 60
 [ "$as_date_seconds" -gt 0 ] && [ "$as_date_seconds" -le "$((as_now+600))" ] || return 60
 # Ubuntu does not publish Valid-Until in these four pinned releases. If present,
 # it is mandatory, unique, parseable and enforced on every offline reuse too.
 if grep -q '^Valid-Until:' "$as_signed_release";then
  as_until=$(sed -n 's/^Valid-Until: //p' "$as_signed_release")
  [ -n "$as_until" ] || return 60
  as_until_seconds=$(date -ud "$as_until" +%s) || return 60
  [ "$as_until_seconds" -ge "$as_date_seconds" ] && [ "$as_now" -le "$as_until_seconds" ] || { as_fail 'expired signed metadata';return 60; }
 fi
}
as_verify_indices() {
 [ -f "$as_store/indexes.sha256" ] && [ ! -L "$as_store/indexes.sha256" ] || return 60
 [ -z "$(find "$as_store/lists" -type l -print -quit)" ] || return 60
 # Only the exact 4 InRelease + 16 native-architecture Packages files are used.
 [ "$(wc -l < "$as_store/indexes.sha256" | tr -d ' ')" = 20 ] || return 60
 (cd "$as_store/lists" && sha256sum -c ../indexes.sha256 >/dev/null) || return 60
 while IFS="$(printf '\t')" read -r as_suite as_hash;do
  as_verify_release || return 60
  for as_component in main restricted universe multiverse;do
   as_index="${as_release%InRelease}${as_component}_binary-${as_arch}_Packages"
   if [ -f "$as_index.lz4" ];then as_index="$as_index.lz4";fi
   [ -f "$as_index" ] && [ ! -L "$as_index" ] || { as_fail "missing signed Packages: $as_suite/$as_component/$as_arch";return 60; }
   as_record=$(as_signed_index_record "$as_component/binary-$as_arch/Packages") || return 60
   as_expected_index=$(printf '%s' "$as_record" | cut -f1)
   as_expected_size=$(printf '%s' "$as_record" | cut -f2)
   [ "$as_expected_size" -le 134217728 ] || return 60
   # Pipe failures cannot bless partial decompression: hash AND length must match.
   as_actual_index=$(/usr/lib/apt/apt-helper cat-file "$as_index" | sha256sum | cut -d ' ' -f1)
   as_actual_size=$(/usr/lib/apt/apt-helper cat-file "$as_index" | wc -c | tr -d ' ')
   [ "$as_actual_index" = "$as_expected_index" ] && [ "$as_actual_size" = "$as_expected_size" ] || { as_fail 'signed Packages index mismatch';return 60; }
   /usr/lib/apt/apt-helper cat-file "$as_index" | awk -v arch="$as_arch" '/^Architecture:/ {if(NF!=2 || ($2!=arch && $2!="all"))bad=1} END{exit bad}' || return 60
  done
 done < /workspace/runtime/apt-snapshot-profile.tsv
 rm -f "$as_store/signature.status.tmp" "$as_store/authenticated-release.tmp"
}
as_r2_object() {
 as_object_sha="$1";as_object_size="$2";as_object_target="$3"
 case "$as_object_sha" in ''|*[!a-f0-9]*) return 60;;esac
 [ "${#as_object_sha}" = 64 ] || return 60
 case "$as_object_size" in ''|*[!0-9]*) return 60;;esac
 [ "$as_object_size" -le 134217728 ] || return 60
 [ ! -L "$as_object_target" ] && [ ! -L "$as_object_target.part" ] || return 60
 if [ -f "$as_object_target" ];then
  [ "$(wc -c < "$as_object_target" | tr -d ' ')" = "$as_object_size" ] && printf '%s  %s\n' "$as_object_sha" "$as_object_target" | sha256sum -c - >/dev/null || { as_fail 'corrupt R2 cache; existing bytes preserved';return 60; }
  return 0
 fi
 # Signed empty indexes are real authenticated objects, not invented metadata.
 if [ "$as_object_size" = 0 ];then
  [ "$as_object_sha" = e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855 ] || return 60
  : > "$as_object_target.part"
 else
  [ -n "${APPFORGE_NATIVE_DOWNLOAD_BROKER:-}" ] || { as_fail 'R2 verified downloader unavailable; snapshot fallback prohibited';return 60; }
  . /workspace/runtime/native-download-broker.sh
  as_prefix=$(printf '%s' "$as_object_sha" | cut -c1-2)
  as_url="https://packages.appforgecloud.com/v9/objects/sha256/$as_prefix/$as_object_sha"
  appforge_native_download "$as_url" "$as_object_sha" "$as_object_target.part" "$as_object_size" || { as_fail 'R2 object unavailable; signed metadata or package must be published by the owner';return 60; }
 fi
 [ "$(wc -c < "$as_object_target.part" | tr -d ' ')" = "$as_object_size" ] && printf '%s  %s\n' "$as_object_sha" "$as_object_target.part" | sha256sum -c - >/dev/null || return 60
 mv "$as_object_target.part" "$as_object_target"
}
as_prepare_r2_indices() {
 as_phase DOWNLOADING "R2 imzalı Ubuntu indeksleri hazırlanıyor; Snapshot ağı kullanılmaz." || return 60
 while IFS="$(printf '\t')" read -r as_suite as_hash;do
  as_release="$as_store/lists/snapshot.ubuntu.com_ubuntu_${as_stamp}_dists_${as_suite}_InRelease"
  # InRelease lengths are packaged from the exact reviewed signed release bytes.
  case "$as_suite" in
   noble) as_release_size=255850;;
   noble-updates) as_release_size=126125;;
   noble-security) as_release_size=126127;;
   noble-backports) as_release_size=126173;;
   *) return 60;;
  esac
  as_r2_object "$as_hash" "$as_release_size" "$as_release" || return 60
  as_verify_release || return 60
  for as_component in main restricted universe multiverse;do
   as_record=$(as_signed_index_record "$as_component/binary-$as_arch/Packages") || return 60
   as_index="${as_release%InRelease}${as_component}_binary-${as_arch}_Packages"
   # Prefer an already verified APT LZ4 list without downloading another representation.
   [ ! -f "$as_index.lz4" ] || continue
   as_r2_object "$(printf '%s' "$as_record" | cut -f1)" "$(printf '%s' "$as_record" | cut -f2)" "$as_index" || return 60
  done
 done < /workspace/runtime/apt-snapshot-profile.tsv
 as_phase VERIFYING "Ubuntu GPG, mimari ve 16 Packages SHA-256/boyut kontrolü." || return 60
 (cd "$as_store/lists" && find . -maxdepth 1 -type f ! -name lock -printf '%P\n' | LC_ALL=C sort | while IFS= read -r as_file;do sha256sum "$as_file";done) > "$as_store/indexes.sha256.part"
 mv "$as_store/indexes.sha256.part" "$as_store/indexes.sha256"
 as_verify_indices || { rm -f "$as_store/indexes.sha256";return 60; }
}
as_configure() {
 [ "${APPFORGE_APT_MANAGED_INSTALL:-0}" = 1 ] || { as_fail 'APT changes require the approved modular installer; existing tools remain unchanged';return 60; }
 [ "${APPFORGE_R2_RELEASE_AUTHORIZED:-0}" = 1 ] || { as_fail 'Ed25519 R2 release authorization required; snapshot fallback prohibited';return 60; }
 # No project-controlled distribution, source URL, architecture or timestamp override.
 [ "$(. /etc/os-release; printf '%s:%s' "$ID" "$VERSION_CODENAME")" = ubuntu:noble ] || { as_fail 'Ubuntu noble required';return 60; }
 [ -z "$(dpkg --print-foreign-architectures)" ] || { as_fail 'foreign APT architectures unsupported';return 60; }
 [ "$(readlink -f /var/lib/dpkg/status)" = /var/lib/dpkg/status ] || return 60
 [ "$(readlink -f /var/cache/apt/archives)" = /var/cache/apt/archives ] && [ ! -L /var/cache/apt/archives/partial ] || { as_fail 'APT archive cache symlink';return 60; }
 mkdir -p /var/cache/apt/archives/partial || return 60
 [ -z "$(find /var/cache/apt/archives -type l -print -quit)" ] || return 60
 as_arch=$(dpkg --print-architecture)
 case "$as_arch" in amd64|arm64) ;; *) as_fail 'snapshot architecture unsupported';return 60;;esac
 as_stamp=20261018T000000Z
 as_repo="https://snapshot.ubuntu.com/ubuntu/$as_stamp/"
 as_store="/opt/appforge-device/apt-snapshot-v1/$as_arch-$as_stamp"
 as_safe_dir "$as_store/lists/partial" && as_safe_dir "$as_store/archives" || return 60
 [ ! -L "$as_store/managed-origin" ] || return 60
 if [ ! -f "$as_store/managed-origin" ];then
  for as_receipt in /opt/appforge-device/modules-v3/*.json;do
   [ ! -f "$as_receipt" ] || { as_fail 'legacy shared APT migration is blocked; previous generation retained';return 60; }
  done
  printf 'fresh-managed-snapshot-v1\n' > "$as_store/managed-origin"
 fi
 [ "$(cat "$as_store/managed-origin")" = fresh-managed-snapshot-v1 ] || return 60
 [ ! -L "$as_store/sources.list" ] || return 60
 : > "$as_store/sources.list.tmp"
 while IFS="$(printf '\t')" read -r as_suite as_hash;do
  printf 'deb [arch=%s signed-by=/usr/share/keyrings/ubuntu-archive-keyring.gpg] %s %s main restricted universe multiverse\n' "$as_arch" "$as_repo" "$as_suite" >> "$as_store/sources.list.tmp"
 done < /workspace/runtime/apt-snapshot-profile.tsv
 if [ -f "$as_store/sources.list" ];then cmp "$as_store/sources.list" "$as_store/sources.list.tmp" || return 60;rm "$as_store/sources.list.tmp"
 else mv "$as_store/sources.list.tmp" "$as_store/sources.list";fi
 [ -z "$(find "$as_store" -type l -print -quit)" ] || { as_fail "managed snapshot contains symlink";return 60; }
 as_owner=${APPFORGE_MODULE_ID:-}
 case "$as_owner" in ANDROID_CORE|NODE_WEB|PYTHON_ANDROID|EXPO_REACT_NATIVE|RUST_ANDROID_NDK|WINDOWS_NATIVE|LINUX_RUNTIME) ;; *) as_fail 'module identity required';return 60;;esac
 as_safe_dir "/opt/appforge-device/apt-locks-v5/$as_owner/snapshot-v1" || return 60
 as_safe_dir "/opt/appforge-device/apt-locks-v5/$as_owner/archives" || return 60
 [ -z "$(find "/opt/appforge-device/apt-locks-v5/$as_owner" -type l -print -quit)" ] || return 60
 as_locks="/opt/appforge-device/apt-locks-v5/$as_owner/snapshot-v1"
}
as_options() {
 # Emit arguments as lines, consumed only as quoted positional parameters.
 printf '%s\n' '-o' "Dir::Etc::sourcelist=$as_store/sources.list" '-o' 'Dir::Etc::sourceparts=-' '-o' "Dir::State::lists=$as_store/lists" '-o' 'Dir::Cache::archives=/var/cache/apt/archives' '-o' 'Dir::State::status=/var/lib/dpkg/status' '-o' 'Dir::Etc::preferences=/dev/null' '-o' 'Dir::Etc::preferencesparts=-' '-o' "APT::Architecture=$as_arch" '-o' 'APT::Update::Error-Mode=any' '-o' 'Acquire::Check-Valid-Until=true' '-o' 'Acquire::https::Verify-Peer=true' '-o' 'Acquire::https::Verify-Host=true' '-o' 'Acquire::AllowInsecureRepositories=false' '-o' 'APT::Get::AllowUnauthenticated=false' '-o' 'Acquire::AllowDowngradeToInsecureRepositories=false'
}
as_current_matches() {
 # The complete installed baseline is pinned; extra modules may add packages but
 # cannot silently change any version required by this verified transition.
 as_inventory > "$as_store/current.tsv.tmp"
 awk -F '\t' 'NR==FNR{v[$1]=$2 FS $3;next} !($1 in v)||v[$1]!=$2 FS $3 {bad=1} END{exit bad}' "$as_store/current.tsv.tmp" "$1"
}
as_verify_lock() {
 [ -d "$1" ] && [ ! -L "$1" ] || return 60
 (cd "$1" && sha256sum -c manifest.sha256 >/dev/null) || return 60
 as_request_name=${1##*/};as_request_name=${as_request_name%.part}
 [ "$(sha256sum "$1/requests.txt" | cut -d ' ' -f1)" = "$as_request_name" ] || return 60
 [ "$(cat "$1/identity")" = "schema=1 module=$as_owner ubuntu=noble arch=$as_arch snapshot=$as_stamp" ] || return 60
 [ "$(cat "$1/catalog.sha256")" = "$(sha256sum /workspace/runtime/apt-module-packages-v1.tsv | cut -d ' ' -f1)" ] || return 60
 [ "$(cat "$1/profile.sha256")" = "$(sha256sum /workspace/runtime/apt-snapshot-profile.tsv | cut -d ' ' -f1)" ] || return 60
 [ "$(cat "$1/metadata.sha256")" = "$(sha256sum "$as_store/indexes.sha256" | cut -d ' ' -f1)" ] || return 60
 while IFS="$(printf '\t')" read -r as_pkg as_ver as_cpu as_sha as_size as_url;do
  case "$as_cpu" in "$as_arch"|all) ;; *) return 60;;esac
  case "$as_url" in "$as_repo"pool/*) ;; *) return 60;;esac
  as_deb="$as_store/archives/$as_sha.deb"
  [ -f "$as_deb" ] && [ ! -L "$as_deb" ] && [ "$(wc -c < "$as_deb" | tr -d ' ')" = "$as_size" ] || return 60
  printf '%s  %s\n' "$as_sha" "$as_deb" | sha256sum -c - >/dev/null || return 60
  [ "$(dpkg-deb -f "$as_deb" Package)" = "$as_pkg" ] && [ "$(dpkg-deb -f "$as_deb" Version)" = "$as_ver" ] && [ "$(dpkg-deb -f "$as_deb" Architecture)" = "$as_cpu" ] || return 60
 done < "$1/packages.tsv"
}
as_catalog_allows() {
 # Rust's standalone NDK is a narrow consumer of the unchanged reviewed NDK catalog.
 as_catalog_owner=$as_owner
 [ "$as_owner" != RUST_ANDROID_NDK ] || as_catalog_owner=EXPO_REACT_NATIVE
 as_node_supplement=0
 if [ "${APPFORGE_R540_TERMUX_CANDIDATE:-0}" = 1 ] && [ "$as_owner" = NODE_WEB ] && [ "$as_arch" = arm64 ];then
  as_node_supplement=1
 fi
 awk -F '\t' -v m="$as_catalog_owner" -v a="$as_arch" -v h="$1" -v s="$2" -v u="$3" -v extra="$as_node_supplement" '
 $2==a && $6==h && $7==s && $8==u &&
 ($1==m || (extra==1 && $1=="EXPO_REACT_NATIVE" && $4=="14.2.0-4ubuntu2~24.04.1" && $5=="arm64" &&
 (($3=="libatomic1" && $6=="fdeab74e7ad8572cf69c7024e8040c7ac851f6e667d35f0d429e7a0352840f73" && $7==11604) ||
  ($3=="gcc-14-base" && $6=="bddbe21061fdc73a23e7de79ece91693bf61aa22d634d1c69c5048385c114968" && $7==50984) ||
  ($3=="libgcc-s1" && $6=="5b191f79ad985a9a653dbba45214619f729f9178a9bdf92f7c68db06c50d070b" && $7==61884) ||
  ($3=="libstdc++6" && $6=="f84a05ac45a6884109b6527e911081a38263b89e042fc94a338cf975f61a330c" && $7==750976)))){ok=1}
 END{exit !ok}' /workspace/runtime/apt-module-packages-v1.tsv
}
as_cache_archive() {
 # Shared content-addressed objects are never removed by a module operation.
 case "$2" in *[!a-f0-9]*) return 60;;esac
 [ "${#2}" = 64 ] || return 60
 as_cache_file="$as_store/archives/$2.deb"
 [ ! -L "$as_cache_file.part" ] || return 60
 [ ! -L "$as_cache_file" ] || return 60
 if [ -f "$as_cache_file" ];then printf '%s  %s\n' "$2" "$as_cache_file" | sha256sum -c - >/dev/null || return 60
 else cp "$1" "$as_cache_file.part" || return 60;printf '%s  %s\n' "$2" "$as_cache_file.part" | sha256sum -c - >/dev/null || return 60;mv "$as_cache_file.part" "$as_cache_file";fi
}
# Recover only reviewed executable hardlinks converted into dangling dpkg
# staging links. Authenticate the archive and check its link and target bytes.
as_repair_dpkg_hardlink() (
 case "$1" in
  perl-base) as_alias=perl5.38.2; as_target=perl ;;
  perl) as_alias=perlthanks; as_target=perlbug ;;
  unzip) as_alias=zipinfo; as_target=unzip ;;
  *) return 0 ;;
 esac
 as_alias_path="/usr/bin/$as_alias"
 as_target_path="/usr/bin/$as_target"
 [ -L "$as_alias_path" ] && [ ! -e "$as_alias_path" ] &&
 [ "$(readlink "$as_alias_path")" = "../../usr/bin/$as_target.dpkg-new" ] || return 0
 as_link_archive="$as_store/archives/$2.deb"
 printf '%s  %s\n' "$2" "$as_link_archive" | sha256sum -c - >/dev/null || return 60
 [ -f "$as_target_path" ] && [ ! -L "$as_target_path" ] && [ -x "$as_target_path" ] || return 60
 as_link_listing=$(dpkg-deb --contents "$as_link_archive") || return 60
 printf '%s\n' "$as_link_listing" | awk -v alias=".$as_alias_path" -v target=".$as_target_path" '
  substr($1,1,1)=="h" && $(NF-3)==alias && $(NF-2)=="link" && $(NF-1)=="to" && $NF==target {found++}
  END {exit found!=1}
 ' || return 60
 as_link_temp=$(mktemp /usr/bin/.appforge-hardlink.XXXXXXXX) || return 60
 trap 'rm -f "$as_link_temp"' 0
 dpkg-deb --fsys-tarfile "$as_link_archive" | tar -xOf - ".$as_target_path" > "$as_link_temp" || return 60
 cmp -s "$as_link_temp" "$as_target_path" || return 60
 chmod 0755 "$as_link_temp" && mv -fT "$as_link_temp" "$as_alias_path" || return 60
 printf 'APPFORGE_APT_DPKG_HARDLINK_REPAIRED:%s:%s\n' "$1" "$as_alias_path"
)

# Recognize only absent documentation excluded by the Ubuntu Base profile.
# Package archive, installed version, and all other dpkg checks still apply.
as_expected_doc_exclusions() (
 as_doc_excludes=/etc/dpkg/dpkg.cfg.d/excludes
 [ -f "$as_doc_excludes" ] && [ ! -L "$as_doc_excludes" ] || return 1
 # The last read variable receives the entire path, including spaces.
 while read -r as_kind as_path;do
  [ "$as_kind" = missing ] &&
  [ ! -e "$as_path" ] && [ ! -L "$as_path" ] || return 1
  case "$as_path/" in */../*|*/./*|*//*|*" ("*) return 1;; esac
  case "$as_path" in
   /usr/share/doc/*/copyright|/usr/share/doc/*/changelog.*) return 1 ;;
   /usr/share/doc/*)
    grep -Fxq 'path-exclude=/usr/share/doc/*' "$as_doc_excludes" || return 1 ;;
   /usr/share/man/*)
    grep -Fxq 'path-exclude=/usr/share/man/*' "$as_doc_excludes" || return 1 ;;
   *) return 1 ;;
  esac
 done <<VERIFY
$1
VERIFY
)

# R540: recover only the observed ARM64 Perl/Debconf certificate postinst failure
# inside the original, signed, disposable Android Core transaction.
as_r540_verify_repair_pin() (
 as_r540_row=$(awk -F '\t' -v p="$1" -v v="$2" -v a="$3" '$1==p && $2==v && $3==a {print; n++} END{if(n!=1)exit 1}' "$as_transaction/packages.tsv") || return 60
 IFS="$(printf '\t')" read -r as_pkg as_ver as_cpu as_sha as_size as_url <<ROW
$as_r540_row
ROW
 as_catalog_allows "$as_sha" "$as_size" "$as_url" || return 60
 as_r540_deb="$as_store/archives/$as_sha.deb"
 [ -f "$as_r540_deb" ] && [ ! -L "$as_r540_deb" ] &&
 [ "$(wc -c < "$as_r540_deb" | tr -d ' ')" = "$as_size" ] || return 60
 printf '%s  %s\n' "$as_sha" "$as_r540_deb" | sha256sum -c - >/dev/null || return 60
 [ "$(dpkg-deb -f "$as_r540_deb" Package)" = "$1" ] &&
 [ "$(dpkg-deb -f "$as_r540_deb" Version)" = "$2" ] &&
 [ "$(dpkg-deb -f "$as_r540_deb" Architecture)" = "$3" ] || return 60
 [ "$(dpkg-query -W -f='${Version}:${Architecture}:${db:Status-Abbrev}' "$1")" = "$2:$3:$4" ] || return 60
 if [ "$4" = "ii " ];then
  as_repair_dpkg_hardlink "$1" "$as_sha" || return 60
  as_r540_verify=$(dpkg --verify "$1") || return 60
  if [ -n "$as_r540_verify" ] && ! as_expected_doc_exclusions "$as_r540_verify";then
   printf '%s\n' "$as_r540_verify" | tail -12 >&2
   return 60
  fi
 fi
)

as_r540_probe_perl() {
 env -u PERL5LIB -u PERL5OPT LC_ALL=C /usr/bin/perl -MIO::Seekable -MIO::File -MFileHandle -MPOSIX -MDebconf::Template -MDebconf::Db -e 'print "APPFORGE_R540_PERL_PROBE=PASS\n"'
}

as_r540_recover_ca_certificates() (
 [ "${APPFORGE_R540_CANDIDATE:-0}" = 1 ] &&
 [ "${APPFORGE_R2_RELEASE_AUTHORIZED:-0}" = 1 ] &&
 [ "$as_owner" = ANDROID_CORE ] && [ "$as_arch" = arm64 ] || return 60
 # Do not use configure -a: exactly one known half-configured package is allowed.
 as_r540_states=$(dpkg-query -W -f='${binary:Package}\t${db:Status-Abbrev}\n') || return 60
 printf '%s\n' "$as_r540_states" | awk -F '\t' '
  $2=="iF " && $1=="ca-certificates" {n++;next}
  substr($2,1,1)=="i" && $2!="ii " {bad=1}
  substr($2,3,1)!=" " {bad=1}
  END{exit !(n==1 && !bad)}
 ' || { as_fail 'R540 unexpected incomplete dpkg state; no repair';return 60; }
 as_verify_indices || return 60
 as_r540_ver=5.38.2-3.2ubuntu0.6
 for as_r540_p in perl-base perl libperl5.38t64 perl-modules-5.38;do
  as_r540_cpu=arm64
  [ "$as_r540_p" != perl-modules-5.38 ] || as_r540_cpu=all
  as_r540_verify_repair_pin "$as_r540_p" "$as_r540_ver" "$as_r540_cpu" "ii " ||
   { as_fail "R540 Perl package verification failed: $as_r540_p";return 60; }
 done
 as_r540_verify_repair_pin ca-certificates '20260601~24.04.1' all "iF " ||
  { as_fail 'R540 certificate package verification failed';return 60; }
 if ! as_r540_probe_perl;then
  # A new process may resolve PRoot's stale file mappings after dpkg rename.
  # Do not configure any package until the direct Perl probe really passes.
  if [ -z "${APPFORGE_R540_PERL_REENTRY:-}" ];then
   echo 'APPFORGE_R540_PERL_PROBE_FAILED_FIRST_SESSION' >&2
   return 75
  fi
  echo 'APPFORGE_R540_PERL_PROBE_FAILED_FRESH_SESSION' >&2
  # Fixed paths only. A readable file and matching archive do not prove dlopen.
  for as_r540_file in /usr/bin/perl /usr/lib/aarch64-linux-gnu/perl-base/Fcntl.pm /usr/lib/aarch64-linux-gnu/perl-base/auto/Fcntl/Fcntl.so /usr/lib/aarch64-linux-gnu/perl-base/auto/POSIX/POSIX.so;do
   if [ -f "$as_r540_file" ] && [ ! -L "$as_r540_file" ];then
    printf 'APPFORGE_R540_PERL_FILE:%s:bytes=%s:sha256=%s\n' "$as_r540_file" "$(wc -c < "$as_r540_file" | tr -d ' ')" "$(sha256sum "$as_r540_file" | cut -d ' ' -f1)" >&2
   else printf 'APPFORGE_R540_PERL_FILE:%s:missing-or-link\n' "$as_r540_file" >&2;fi
  done
  # Explicit loader is diagnostic only; it never substitutes for direct exec.
  if [ -x /lib/ld-linux-aarch64.so.1 ];then
   if env -u PERL5LIB -u PERL5OPT LC_ALL=C PROROOT_GUEST_EXE=/usr/bin/perl /lib/ld-linux-aarch64.so.1 --library-path /lib/aarch64-linux-gnu:/usr/lib/aarch64-linux-gnu /usr/bin/perl -MFcntl -MPOSIX -e 'print "APPFORGE_R540_EXPLICIT_LOADER_PROBE=PASS\n"';then :
   else echo 'APPFORGE_R540_EXPLICIT_LOADER_PROBE=FAIL' >&2;fi
  fi
  as_fail 'R540 Perl/Debconf still fails in fresh session; no configure';return 60
 fi
 echo 'APPFORGE_R540_CA_CERTIFICATES_CONFIGURE_BEGIN'
 dpkg --configure ca-certificates || { as_fail 'R540 certificate postinst retry failed';return 60; }
 [ "$(dpkg-query -W -f='${Version}:${Architecture}:${db:Status-Abbrev}' ca-certificates)" = '20260601~24.04.1:all:ii ' ] || return 60
 as_r540_audit=$(dpkg --audit) || return 60
 [ -z "$as_r540_audit" ] || return 60
 as_r540_probe_perl || return 60
 as_verify_indices || return 60
 echo 'APPFORGE_R540_CA_CERTIFICATES_RECOVERED_PENDING_FULL_LOCK_VERIFICATION'
)

# Manifest binds only fixed filenames in the same transient working clone.
# The Android caller passes the digest from the original process, not from disk.
as_r540_transaction_manifest() (
 cd "$as_transaction" || return 60
 sha256sum identity profile.sha256 catalog.sha256 requests.txt baseline.tsv plan.tsv packages.tsv dependencies.tsv
)
as_r540_seal_reentry() (
 [ "${APPFORGE_R540_CANDIDATE:-0}" = 1 ] &&
 [ "${APPFORGE_R2_RELEASE_AUTHORIZED:-0}" = 1 ] &&
 [ "$as_owner" = ANDROID_CORE ] && [ "$as_arch" = arm64 ] &&
 [ -z "${APPFORGE_R540_PERL_REENTRY:-}" ] || return 60
 [ ! -e "$as_transaction/r540-reentry.sha256" ] && [ ! -L "$as_transaction/r540-reentry.sha256" ] || return 60
 as_r540_transaction_manifest > "$as_transaction/r540-reentry.sha256" || return 60
 as_r540_digest=$(sha256sum "$as_transaction/r540-reentry.sha256" | cut -d ' ' -f1) || return 60
 printf 'APPFORGE_R540_PERL_REENTRY_REQUIRED:%s\n' "$as_r540_digest"
)
as_r540_reopen_reentry() (
 [ "${APPFORGE_R540_CANDIDATE:-0}" = 1 ] &&
 [ "${APPFORGE_R2_RELEASE_AUTHORIZED:-0}" = 1 ] &&
 [ "$as_owner" = ANDROID_CORE ] && [ "$as_arch" = arm64 ] || return 60
 case "${APPFORGE_R540_PERL_REENTRY:-}" in ''|*[!a-f0-9]*) return 60;;esac
 [ "${#APPFORGE_R540_PERL_REENTRY}" = 64 ] || return 60
 [ -d "$as_transaction" ] && [ ! -L "$as_transaction" ] &&
 [ -f "$as_transaction/r540-reentry.sha256" ] && [ ! -L "$as_transaction/r540-reentry.sha256" ] || return 60
 [ "$(sha256sum "$as_transaction/r540-reentry.sha256" | cut -d ' ' -f1)" = "$APPFORGE_R540_PERL_REENTRY" ] || return 60
 as_r540_current=$(as_r540_transaction_manifest) || return 60
 [ "$as_r540_current" = "$(cat "$as_transaction/r540-reentry.sha256")" ] || return 60
 [ "$(cat "$as_transaction/identity")" = "schema=1 module=$as_owner ubuntu=noble arch=$as_arch snapshot=$as_stamp" ] &&
 [ "$(cat "$as_transaction/requests.txt")" = "$as_original_request" ] &&
 [ "$(cat "$as_transaction/catalog.sha256")" = "$(sha256sum /workspace/runtime/apt-module-packages-v1.tsv | cut -d ' ' -f1)" ] &&
 [ "$(cat "$as_transaction/profile.sha256")" = "$(sha256sum /workspace/runtime/apt-snapshot-profile.tsv | cut -d ' ' -f1)" ] || return 60
 as_verify_indices || return 60
 [ -s "$as_transaction/packages.tsv" ] || return 60
 while IFS="$(printf '\t')" read -r as_pkg as_ver as_cpu as_sha as_size as_url;do
  as_r540_state="ii "
  [ "$as_pkg" != ca-certificates ] || as_r540_state="iF "
  as_r540_verify_repair_pin "$as_pkg" "$as_ver" "$as_cpu" "$as_r540_state" || return 60
 done < "$as_transaction/packages.tsv"
 echo 'APPFORGE_R540_PERL_REENTRY_AUTHENTICATED'
 echo 'APPFORGE_R540_ALTERNATE_LOADER_REQUESTED'
)
as_install_files() {
 # Install exact package versions with APT networking disabled, using verified CAS.
 set -- install -y --no-install-recommends --no-download --no-remove
 while IFS="$(printf '\t')" read -r as_pkg as_ver as_cpu as_sha as_size as_url;do
  case "$as_pkg:$as_ver" in *[!A-Za-z0-9.+:~_-]*) return 60;;esac
    # dpkg/APT cache naming escapes epoch colons. --no-download also accepts the
  # original authenticated URI basename retained in the request's plan.
  as_name=$(awk -F '\t' -v h="$as_sha" '$3==h{print $1}' "$as_transaction/plan.tsv")
  case "$as_name" in ''|*[!A-Za-z0-9_+:.%~-]*) return 60;;esac
  [ ! -L "/var/cache/apt/archives/$as_name" ] || return 60
  cp "$as_store/archives/$as_sha.deb" "/var/cache/apt/archives/$as_name"
  set -- "$@" "$as_pkg:$as_cpu=$as_ver"
 done < "$as_transaction/packages.tsv"
 # Empty transition: nothing to install, but still validate the baseline.
 if [ ! -s "$as_transaction/packages.tsv" ];then return 0;fi
 while IFS= read -r as_option;do set -- "$@" "$as_option";done <<OPTS
$(as_options)
OPTS
 # No guest PTY allocation is needed for this noninteractive transaction.
 if [ "${APPFORGE_R540_TERMUX_CANDIDATE:-0}" = 1 ];then
  set -- "$@" -o Dpkg::Use-Pty=0
 fi
 command /usr/bin/apt-get "$@" -o Acquire::Retries=0 -o Acquire::http::Proxy=http://127.0.0.1:9 -o Acquire::https::Proxy=http://127.0.0.1:9
}
appforge_snapshot_apt_get() {
 as_configure || return 60
 APPFORGE_DOWNLOAD_TELEMETRY=${APPFORGE_DOWNLOAD_TELEMETRY:-$as_store/transfer.json};export APPFORGE_DOWNLOAD_TELEMETRY
 as_phase RESOLVING "Sabit Ubuntu snapshot ve bağımlılık kilidi çözümleniyor." || return 60
 as_original_request=$(printf '%s\n' "$@")
 as_mode=;as_requests=
 for as_arg in "$@";do
  case "$as_arg" in update|install) [ -z "$as_mode" ] || return 60;as_mode="$as_arg";;
   -y|--no-install-recommends|--no-upgrade|--reinstall) ;;
   -*|*[!A-Za-z0-9.+:~_=-]*) as_fail "unsupported APT mutation option";return 60;;
   *) as_requests="${as_requests}${as_arg}
";;
  esac
 done
 case "$as_mode" in update|install) ;; *) as_fail 'only controlled update/install supported';return 60;;esac
 while IFS= read -r as_option;do set -- "$@" "$as_option";done <<OPTS
$(as_options)
OPTS
 if [ "$as_mode" = update ];then
  if [ -f "$as_store/indexes.sha256" ];then as_verify_indices || { as_fail 'cached signed metadata corrupted';return 60; };rm -f /workspace/apt-phase.json;return 0;fi
  as_prepare_r2_indices || return 60
  rm -f /workspace/apt-phase.json
  return 0
 fi
 as_verify_indices || { as_fail 'signed snapshot must be prepared first';return 60; }
 [ -n "$as_requests" ] || { as_fail 'implicit repair is not a reproducible request';return 60; }
 as_id=$(printf '%s\n' "$as_original_request" | sha256sum | cut -d ' ' -f1)
 as_transaction="$as_locks/$as_id"
 if [ -d "$as_transaction" ];then
  as_verify_lock "$as_transaction" || { as_fail 'lock/cache integrity';return 60; }
  if as_current_matches "$as_transaction/installed.tsv";then
   sha256sum -c "$as_transaction/installed-files.sha256" >/dev/null || return 60
   echo "APPFORGE_APT_LOCK_REUSED:$as_owner:$as_id";rm -f /workspace/apt-phase.json;return 0
  fi
  as_inventory > "$as_store/current.tsv.tmp"
  cmp "$as_store/current.tsv.tmp" "$as_transaction/baseline.tsv" || { as_fail 'baseline or shared package version conflict; old lock retained';return 60; }
  as_phase INSTALLING "Kilitli APT sürümleri indirmesiz yeniden kuruluyor." || return 60
  as_install_files || return $?
  while IFS="$(printf '\t')" read -r as_pkg as_ver as_cpu as_sha as_size as_url;do
   as_repair_dpkg_hardlink "$as_pkg" "$as_sha" || return 60
  done < "$as_transaction/packages.tsv"
  as_phase OFFLINE_TEST "İndirmesiz kurulum dosyaları doğrulanıyor." || return 60
  as_current_matches "$as_transaction/installed.tsv" || return 60
  sha256sum -c "$as_transaction/installed-files.sha256" >/dev/null || return 60
  echo "APPFORGE_APT_NO_DOWNLOAD_REPLAY_VERIFIED:$as_owner:$as_id";rm -f /workspace/apt-phase.json;return 0
 fi
 as_transaction="$as_locks/$as_id.part"
 if [ -n "${APPFORGE_R540_PERL_REENTRY:-}" ];then
  as_r540_reopen_reentry || { as_fail 'R540 reentry transaction authentication failed';return 60; }
  as_phase INSTALLING "Yeni PRoot oturumunda doğrulanmış Perl ve sertifika onarımı." || return 60
  as_r540_recover_ca_certificates || return 60
 else
 [ ! -e "$as_transaction" ] && [ ! -L "$as_transaction" ] || { as_fail 'interrupted lock stage retained; fresh generation required';return 60; }
 as_safe_dir "$as_transaction" || return 60
 printf '%s\n' "schema=1 module=$as_owner ubuntu=noble arch=$as_arch snapshot=$as_stamp" > "$as_transaction/identity"
 sha256sum /workspace/runtime/apt-snapshot-profile.tsv | cut -d ' ' -f1 > "$as_transaction/profile.sha256"
 sha256sum /workspace/runtime/apt-module-packages-v1.tsv | cut -d ' ' -f1 > "$as_transaction/catalog.sha256"
 printf '%s\n' "$as_original_request" > "$as_transaction/requests.txt"
 as_inventory > "$as_transaction/baseline.tsv"
 as_plan_cache=$(mktemp -d /tmp/appforge-apt-plan.XXXXXXXX) || return 60
 mkdir "$as_plan_cache/partial"
 command /usr/bin/apt-get -o Acquire::ForceHash=sha256 -o Acquire::http::Proxy=http://127.0.0.1:9 -o Acquire::https::Proxy=http://127.0.0.1:9 --print-uris --download-only "$@" -o "Dir::Cache::archives=$as_plan_cache" > "$as_transaction/plan.raw" || return 60
 awk '$3~/^[0-9]+$/ && $2~/\.deb$/ && $4~/^SHA256:/ {u=substr($1,2,length($1)-2);print $2 "\t" $3 "\t" substr($4,8) "\t" u}' "$as_transaction/plan.raw" > "$as_transaction/plan.tsv"
 as_expected=$(awk '$2~/\.deb$/ && $3~/^[0-9]+$/{n++}END{print n+0}' "$as_transaction/plan.raw")
 [ "$as_expected" = "$(wc -l < "$as_transaction/plan.tsv" | tr -d ' ')" ] || return 60
 while IFS="$(printf '\t')" read -r as_name as_size as_sha as_url;do
  case "$as_name" in ''|*[!A-Za-z0-9_+:.%~-]*) return 60;;esac
  case "$as_size" in ''|*[!0-9]*) return 60;;esac
  case "$as_sha" in *[!a-f0-9]*) return 60;;esac
  [ "${#as_sha}" = 64 ] || return 60
  case "$as_url" in "$as_repo"pool/*) ;; *) return 60;;esac
  case "$as_url" in *..*) return 60;;esac
  as_catalog_allows "$as_sha" "$as_size" "$as_url" || {
   printf 'APPFORGE_APT_CATALOG_REJECT:module=%s:arch=%s:file=%s:bytes=%s:sha256=%s\n' "$as_owner" "$as_arch" "$as_name" "$as_size" "$as_sha" >&2
   as_fail 'package outside reviewed module version catalog';return 60;
  }
  # Warm APT's own cache only from a hash-verified shared object. This applies
  # equally to UI and headless proofs; a cache hit never requests a re-download.
  if [ -e "$as_store/archives/$as_sha.deb" ] || [ -L "$as_store/archives/$as_sha.deb" ];then
   [ ! -L "$as_store/archives/$as_sha.deb" ] && printf '%s  %s\n' "$as_sha" "$as_store/archives/$as_sha.deb" | sha256sum -c - >/dev/null || return 60
   [ ! -L "/var/cache/apt/archives/$as_name" ] || return 60
   cp "$as_store/archives/$as_sha.deb" "/var/cache/apt/archives/$as_name" || return 60
  fi
 done < "$as_transaction/plan.tsv"
 as_download_bytes=$(awk -F '\t' '{s+=$2}END{printf "%.0f",s+0}' "$as_transaction/plan.tsv")
 as_free_bytes=$(df -Pk "$as_store" | awk 'END{printf "%.0f",$4*1024}')
 [ "$as_free_bytes" -gt "$(( as_download_bytes * 2 + 268435456 ))" ] || { as_fail 'download/cache disk space insufficient';return 60; }
 echo "APPFORGE_APT_PLAN:$as_owner:$(wc -l < "$as_transaction/plan.tsv" | tr -d ' '):$(awk -F '\t' '{s+=$2}END{printf "%.0f",s+0}' "$as_transaction/plan.tsv"):$as_stamp"
 if [ "${APPFORGE_APT_REQUIRE_CONSENT:-0}" = 1 ];then
  for as_control in apt-consent.plan.tsv apt-consent.request.json apt-consent.request.json.tmp apt-consent.approved apt-consent.declined;do [ ! -L "/workspace/$as_control" ] || return 60;done
  rm -f /workspace/apt-consent.declined
  : > /workspace/apt-consent.plan.tsv
  while IFS="$(printf '\t')" read -r as_name as_size as_sha as_url;do
   if [ -f "$as_store/archives/$as_sha.deb" ] && printf '%s  %s\n' "$as_sha" "$as_store/archives/$as_sha.deb" | sha256sum -c - >/dev/null 2>&1;then
    cp "$as_store/archives/$as_sha.deb" "/var/cache/apt/archives/$as_name"
   else printf '%s\t%s\t%s\t%s\n' "$as_name" "$as_size" "$as_sha" "$as_url" >> /workspace/apt-consent.plan.tsv;fi
  done < "$as_transaction/plan.tsv"
  if [ -s /workspace/apt-consent.plan.tsv ];then
   as_consent_hash=$(sha256sum /workspace/apt-consent.plan.tsv | cut -d ' ' -f1)
   printf '{"schema":1,"module":"%s","sha256":"%s"}\n' "$as_owner" "$as_consent_hash" > /workspace/apt-consent.request.json.tmp
   mv /workspace/apt-consent.request.json.tmp /workspace/apt-consent.request.json
   as_wait_for_consent /workspace "$as_consent_hash" || return $?
   rm -f /workspace/apt-consent.request.json /workspace/apt-consent.approved
  fi
 fi
 as_phase DOWNLOADING "Kilitli APT paketleri indiriliyor; kurulum henüz tamamlanmadı." || return 60
 while IFS="$(printf '\t')" read -r as_name as_size as_sha as_url;do
  as_r2_object "$as_sha" "$as_size" "$as_store/archives/$as_sha.deb" || return 60
  [ ! -L "/var/cache/apt/archives/$as_name" ] || return 60
  cp "$as_store/archives/$as_sha.deb" "/var/cache/apt/archives/$as_name" || return 60
 done < "$as_transaction/plan.tsv"
 as_phase VERIFYING "Paket kimliği, SHA-256 ve ortak sürümler doğrulanıyor." || return 60
 : > "$as_transaction/packages.tsv";: > "$as_transaction/dependencies.tsv"
 while IFS="$(printf '\t')" read -r as_name as_size as_sha as_url;do
  case "$as_name" in ''|*[!A-Za-z0-9_+:.%~-]*) return 60;;esac
  case "$as_url" in "$as_repo"pool/*) ;; *) as_fail 'unapproved package source';return 60;;esac
  [ "${#as_sha}" = 64 ] || return 60
  as_archive="/var/cache/apt/archives/$as_name"
  [ -f "$as_archive" ] && [ ! -L "$as_archive" ] && [ "$(wc -c < "$as_archive" | tr -d ' ')" = "$as_size" ] || return 60
  as_cache_archive "$as_archive" "$as_sha" || return 60
  as_pkg=$(dpkg-deb -f "$as_archive" Package);as_ver=$(dpkg-deb -f "$as_archive" Version);as_cpu=$(dpkg-deb -f "$as_archive" Architecture)
  case "$as_cpu" in "$as_arch"|all) ;; *) return 60;;esac
  printf '%s\t%s\t%s\t%s\t%s\t%s\n' "$as_pkg" "$as_ver" "$as_cpu" "$as_sha" "$as_size" "$as_url" >> "$as_transaction/packages.tsv"
  printf '%s\t%s\t%s\n' "$as_pkg" "$(dpkg-deb -f "$as_archive" Depends | tr '\n' ' ')" "$(dpkg-deb -f "$as_archive" Pre-Depends | tr '\n' ' ')" >> "$as_transaction/dependencies.tsv"
  # Existing module locks freeze their entire required baseline. No silent shared upgrade.
  for as_other in /opt/appforge-device/apt-locks-v5/*/snapshot-v1/*/installed.tsv;do
   [ -f "$as_other" ] || continue
   as_old=$(awk -F '\t' -v p="$as_pkg" '$1==p{print $2}' "$as_other")
   [ -z "$as_old" ] || [ "$as_old" = "$as_ver" ] || { as_fail "dependency version conflict: $as_pkg $as_old / $as_ver";return 60; }
  done
 done < "$as_transaction/plan.tsv"
 as_install_kb=0
 while IFS="$(printf '\t')" read -r as_pkg as_ver as_cpu as_sha as_size as_url;do
  as_kb=$(dpkg-deb -f "$as_store/archives/$as_sha.deb" Installed-Size)
  case "$as_kb" in ''|*[!0-9]*) return 60;;esac
  as_install_kb=$((as_install_kb+as_kb))
 done < "$as_transaction/packages.tsv"
 as_free_bytes=$(df -Pk "$as_store" | awk 'END{printf "%.0f",$4*1024}')
 [ "$as_free_bytes" -gt "$((as_install_kb*1024+268435456))" ] || { as_fail 'installation disk space insufficient';return 60; }
 # No metadata or installed package may change between solving and installation.
 as_verify_indices || return 60
 as_inventory > "$as_store/current.tsv.tmp";cmp "$as_store/current.tsv.tmp" "$as_transaction/baseline.tsv" || return 60
 as_phase INSTALLING "APT ağı kapalı: kesin sürümler yerel önbellekten kuruluyor." || return 60
 if as_install_files;then
  :
 else
  as_install_rc=$?
  printf 'APPFORGE_APT_INSTALL_EXIT:%s:%s\n' "$as_owner" "$as_install_rc" >&2
  if [ "$as_install_rc" = 100 ] && [ "$as_owner" = ANDROID_CORE ] &&
     [ "${APPFORGE_R540_CANDIDATE:-0}" = 1 ];then
   if as_r540_recover_ca_certificates;then :
   else
    as_r540_rc=$?
    if [ "$as_r540_rc" = 75 ];then
     as_r540_seal_reentry || return "$as_install_rc"
     return 75
    fi
    return "$as_install_rc"
   fi
  else
  # R63: repair ONLY the reviewed Windows MinGW dpkg failure INSIDE its
  # original authenticated transaction. Never retry apt, resume a foreign
  # .part lock, or generate a lock from unverified package state.
  [ "$as_install_rc" = 100 ] && [ "$as_owner" = WINDOWS_NATIVE ] &&
  [ "${APPFORGE_R2_RELEASE_AUTHORIZED:-0}" = 1 ] || return "$as_install_rc"
  awk -F '\t' '
   $1=="gcc-mingw-w64-x86-64-posix" && $2=="13.2.0-6ubuntu1+26.1" && $3=="arm64" && $4=="de7ed842e1a166be9726952538cfe520d6e55ff07e4fae009cddbee74ca5de64" {gcc++}
   $1=="g++-mingw-w64-x86-64-posix" && $2=="13.2.0-6ubuntu1+26.1" && $3=="arm64" && $4=="8314d76080dc9979f8ebcfb2d70852804a6b765e38028990d8ff67ced712c99d" {gxx++}
   END {exit !(gcc==1 && gxx==1)}
  ' "$as_transaction/packages.tsv" || return 60
  [ -n "$(dpkg --audit)" ] || return 60
  APPFORGE_R63_WINDOWS_APT_REPAIR_ONLY=1 /bin/sh /workspace/runtime/install-windows-native-toolchain.sh || return 60
  as_verify_indices || return 60
  echo 'APPFORGE_R63_WINDOWS_APT_REPAIRED_PENDING_FULL_LOCK_VERIFICATION'
  fi
 fi
 fi # original APT install or one authenticated fresh-session recovery
 as_phase OFFLINE_TEST "Kurulu sürümler ve dosya SHA-256 envanteri doğrulanıyor." || { as_fail 'post-install phase publication failed';return 60; }
 as_audit=$(dpkg --audit) || { as_fail 'dpkg audit command failed';return 60; }
 if [ -n "$as_audit" ];then
  printf '%s\n' "$as_audit" | tail -20 >&2
  as_fail 'dpkg audit reports incomplete packages';return 60
 fi
 as_inventory > "$as_transaction/installed.tsv"
 : > "$as_transaction/installed-files.sha256"
 while IFS="$(printf '\t')" read -r as_pkg as_ver as_cpu as_sha as_size as_url;do
  as_actual=$(dpkg-query -W -f='${Version}:${Architecture}:${db:Status-Abbrev}' "$as_pkg") || { as_fail "installed package query failed: $as_pkg";return 60; }
  [ "$as_actual" = "$as_ver:$as_cpu:ii " ] || { as_fail "installed package state mismatch: $as_pkg expected=$as_ver:$as_cpu:ii actual=$as_actual";return 60; }
  as_repair_dpkg_hardlink "$as_pkg" "$as_sha" || { as_fail "verified package hardlink repair failed: $as_pkg";return 60; }
  as_verify_output=$(dpkg --verify "$as_pkg") || { as_fail "installed package verification failed: $as_pkg";return 60; }
  if [ -n "$as_verify_output" ] && ! as_expected_doc_exclusions "$as_verify_output";then
   printf '%s\n' "$as_verify_output" | tail -12 >&2
   as_fail "installed package files differ from authenticated package: $as_pkg";return 60
  fi
  dpkg-query -L "$as_pkg" | while IFS= read -r as_installed_file;do
   [ ! -f "$as_installed_file" ] || [ -L "$as_installed_file" ] || sha256sum "$as_installed_file"
  done >> "$as_transaction/installed-files.sha256"
 done < "$as_transaction/packages.tsv"
 LC_ALL=C sort -u "$as_transaction/installed-files.sha256" > "$as_transaction/installed-files.sha256.part";mv "$as_transaction/installed-files.sha256.part" "$as_transaction/installed-files.sha256"
 sha256sum "$as_store/indexes.sha256" | cut -d ' ' -f1 > "$as_transaction/metadata.sha256"
 printf 'APT_NO_DOWNLOAD_INSTALLED\n' > "$as_transaction/verification"
 (cd "$as_transaction" && sha256sum identity profile.sha256 catalog.sha256 requests.txt baseline.tsv plan.tsv packages.tsv dependencies.tsv installed.tsv installed-files.sha256 verification metadata.sha256) > "$as_transaction/manifest.sha256"
 as_verify_lock "$as_transaction" || { as_fail 'new transaction lock verification failed';return 60; }
 if [ -f "$as_transaction/r540-reentry.sha256" ];then
  [ "${APPFORGE_R540_PERL_REENTRY:-}" != "" ] || return 60
  rm -f "$as_transaction/r540-reentry.sha256" || return 60
 fi
 mv -T "$as_transaction" "$as_locks/$as_id" || { as_fail "verified lock could not be published";return 60; }
 echo "APPFORGE_APT_NO_DOWNLOAD_VERIFIED:$as_owner:$as_id"
 rm -f /workspace/apt-phase.json
}
