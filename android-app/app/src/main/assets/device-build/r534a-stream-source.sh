#!/bin/sh
# Both TAR processes must succeed. Preserve the same exclusion and extraction rules.
set -eu
[ "$#" -ge 2 ] || exit 64
source=$1
 destination=$2
shift 2
[ -d "$source" ] && [ -d "$destination" ] || exit 64
[ -x /bin/bash ] || exit 69
exec /bin/bash -o pipefail -c '
  set -eu
  source=$1; destination=$2; shift 2
  cd "$source"
  tar "$@" -cf - . | tar -xf - -C "$destination"
' r534a-stream "$source" "$destination" "$@"
