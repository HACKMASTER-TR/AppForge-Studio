#!/bin/sh
# Materialize only the authenticated ICU SONAME closure in an owned Expo guest.
# The caller supplies its own scratch and destination; no package installation,
# network, loader replacement, or system-wide environment changes.
set -eu
test "$#" -eq 4
archive="$1"; dest="$2"; mode="$3"; scratch="$4"
case "$mode" in warm|offline) ;; *) exit 64;; esac
fail(){ echo "APPFORGE_R547_HERMES_ICU_FAIL:$*" >&2; exit 66; }
sha=48f93acf50dcf237a8d58ce366730a28438ce52d3f06d7a2a88b51261dd791f7
[ -f "$archive" ] && [ ! -L "$archive" ] && [ "$(wc -c < "$archive" | tr -d ' ')" = 10806898 ] || fail ARCHIVE_SIZE_OR_TYPE
printf '%s  %s\n' "$sha" "$archive" | sha256sum -c - >/dev/null || fail ARCHIVE_SHA256
[ "$(dpkg-deb -f "$archive" Package)" = libicu74 ] &&
[ "$(dpkg-deb -f "$archive" Version)" = 74.2-1ubuntu3.1 ] &&
[ "$(dpkg-deb -f "$archive" Architecture)" = arm64 ] || fail PACKAGE_IDENTITY
[ -d "$dest" ] && [ ! -L "$dest" ] && [ -d "$scratch" ] && [ ! -L "$scratch" ] || fail OWNED_DIRECTORY
tmp=$(mktemp -d "$scratch/.r547-icu.XXXXXXXX")
trap 'rm -rf -- "$tmp"' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
dpkg-deb -x "$archive" "$tmp"
src="$tmp/usr/lib/aarch64-linux-gnu"
[ -d "$src" ] && [ ! -L "$src" ] || fail SIGNED_LAYOUT
# Validate every source and every pre-existing alias before the first write.
for name in libicui18n libicuuc libicudata; do
  real="$src/$name.so.74.2"; alias="$src/$name.so.74"; target="$dest/$name.so.74"
  [ -f "$real" ] && [ ! -L "$real" ] && [ -L "$alias" ] &&
  [ "$(readlink "$alias")" = "$name.so.74.2" ] || fail "SIGNED_SONAME:$name"
  file -L "$real" | grep -Eqi 'aarch64|ARM aarch64' || fail "SIGNED_ELF:$name"
  if [ -e "$target" ] || [ -L "$target" ]; then
    [ -f "$target" ] && cmp -s "$real" "$target" || fail "COLLISION:$name"
    if [ -L "$target" ]; then
      [ "$(readlink "$target")" = "$name.so.74.2" ] &&
      [ -f "$dest/$name.so.74.2" ] && [ ! -L "$dest/$name.so.74.2" ] || fail "UNSAFE_ALIAS:$name"
    fi
  elif [ "$mode" = offline ]; then
    fail "OFFLINE_MISSING:$name"
  fi
  if [ "$mode" = offline ] && [ -L "$target" ]; then fail "OFFLINE_ALIAS:$name"; fi
done
for name in libicui18n libicuuc libicudata; do
  real="$src/$name.so.74.2"; target="$dest/$name.so.74"
  if [ "$mode" = warm ] && { [ ! -e "$target" ] || [ -L "$target" ]; }; then
    # A regular byte-identical SONAME avoids the known PRoot symlink lookup
    # failure. Replace only a local, already byte-verified alias, never a
    # foreign or different file. No writes occur in offline mode.
    part=$(mktemp "$dest/.r547-icu.XXXXXXXX")
    cp -p "$real" "$part"
    cmp -s "$real" "$part" || { rm -f "$part"; fail "COPY:$name"; }
    if [ -L "$target" ]; then
      [ "$(readlink "$target")" = "$name.so.74.2" ] && cmp -s "$real" "$target" || { rm -f "$part"; fail "CHANGED_ALIAS:$name"; }
      mv -T "$part" "$target"
    else
      [ ! -e "$target" ] && [ ! -L "$target" ] || { rm -f "$part"; fail "CHANGED_TARGET:$name"; }
      mv -T -n "$part" "$target"
      [ ! -e "$part" ] || { rm -f "$part"; fail "COPY_RACE:$name"; }
    fi
  fi
  [ -f "$target" ] && [ ! -L "$target" ] && cmp -s "$real" "$target" || fail "FINAL_BYTES:$name"
  echo "APPFORGE_R547_HERMES_ICU_SONAME=PASS:$name.so.74"
done
echo "APPFORGE_R547_HERMES_ICU_CLOSURE=PASS MODE=$mode"
