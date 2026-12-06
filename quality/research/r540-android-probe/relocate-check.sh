#!/bin/sh
set -eu
export LC_ALL=C
d=/tmp/r540-relocate
case "${1:-}" in
  seed)
    mkdir "$d"
    printf original > "$d/a"
    ln "$d/a" "$d/b"
    echo R540_RELOCATE_SEED=PASS
    ;;
  mutate)
    test "$(cat "$d/a")" = original
    printf changed > "$d/b"
    test "$(cat "$d/a")" = changed
    echo R540_RELOCATE_MUTATE=PASS
    ;;
  verify)
    test "${2:-}" = original || test "${2:-}" = changed
    test "$(cat "$d/a")" = "$2"
    test "$(cat "$d/b")" = "$2"
    test "$(stat -c %i "$d/a")" = "$(stat -c %i "$d/b")"
    test "$(stat -c %h "$d/a")" = 2
    test -z "$(dpkg --audit)"
    count=0
    while IFS="$(printf '\t')" read -r pkg version arch digest; do
        test "$(dpkg-query -W -f='${Version}:${Architecture}:${db:Status-Abbrev}' "$pkg")" = "$version:$arch:ii "
        count=$((count+1))
    done </tmp/r540-debs/plan.tsv
    test "$count" = 48
    sha256sum -c <<'SUMS'
32b632e848ac6d106042c9628ea5ba3c558791e8bbad3c0b89bd5483e9abcb77  /usr/bin/perl
3f1771fbbfae12cd25acb38f91451791df6625a3eb9d20fc45bf34ae2a2fb7b3  /usr/lib/aarch64-linux-gnu/perl-base/Fcntl.pm
f5a3eccb80264bb18c3a9bc739d32eb64af7e059707aaf1a78c9353fde6174ca  /usr/lib/aarch64-linux-gnu/perl-base/auto/Fcntl/Fcntl.so
b5ca35ba9ee9afbda0b39805906ad2c03abf2cb0535c7c3e66034524afb328a3  /usr/lib/aarch64-linux-gnu/perl-base/auto/POSIX/POSIX.so
SUMS
    /usr/bin/perl -MFcntl -MPOSIX -MIO::File -MDebconf::Template -MDebconf::Db -e 'print qq(R540_RELOCATE_PERL=PASS\n)'
    test -s /etc/ssl/certs/ca-certificates.crt
    git --version
    curl --version
    echo R540_RELOCATE_VERIFY=PASS
    ;;
  *) exit 2;;
esac
