# Called during module provisioning, with an unactivated Node stage.
APPFORGE_NPM_VERSION=12.2.3
APPFORGE_NPM_SHA256=fa0711dd513fa1386bbad3962a292cb813461cb57dedf07d6eb7efe76dffe897

appforge_install_npm() (
  npm_root=$1
  npm_archive="$2/npm-$APPFORGE_NPM_VERSION.tgz"
  printf '%s  %s\n' "$APPFORGE_NPM_SHA256" "$npm_archive" | sha256sum -c -
  npm_stage=$(mktemp -d "$npm_root/lib/node_modules/.npm.XXXXXXXX")
  trap 'rm -rf "$npm_stage"' EXIT
  tar -xzf "$npm_archive" --no-same-owner --no-same-permissions --strip-components=1 -C "$npm_stage"
  [ "$("$npm_root/bin/node" "$npm_stage/bin/npm-cli.js" --version)" = "$APPFORGE_NPM_VERSION" ]
  rm -rf "$npm_root/lib/node_modules/npm"
  mv "$npm_stage" "$npm_root/lib/node_modules/npm"
)
