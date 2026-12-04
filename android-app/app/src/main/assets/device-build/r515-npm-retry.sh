# Sourced by build-expo.sh; all paths belong to its disposable native stage.
r515_npm_install() {
  NPM_RC=0
  "$NODE_HOME/bin/node" "$NPM_CLI" "$NPM_ACTION" "$@" > "$NPM_INSTALL_LOG" 2>&1 || NPM_RC=$?
  # Retry only a transient missing-entry extraction warning, only offline.
  # Never retry bad archives, integrity failures, or an ordinary npm error.
  if [ "${APPFORGE_DEVICE_OFFLINE:-0}" = 1 ] &&
     grep -Eq 'TAR_ENTRY_ERROR.*ENOENT' "$NPM_INSTALL_LOG" &&
     ! grep -Eq 'TAR_BAD_ARCHIVE|TAR_ABORT|EINTEGRITY|ENOSPC|EACCES|ENOTCACHED' "$NPM_INSTALL_LOG"; then
    echo "R515_NPM_RETRY=START REASON=TAR_ENTRY_ENOENT"
    mv "$NPM_INSTALL_LOG" "$NPM_STAGE/npm-install-first.log"
    # Restore the exact pre-install snapshot (including generated offline lock).
    cd "$NPM_STAGE" || return 48
    rm -rf "$NPM_PROJECT" || return 48
    mkdir "$NPM_PROJECT" || return 48
    tar -xf "$NPM_STAGE/retry-source.tar" -C "$NPM_PROJECT" || return 48
    cd "$NPM_PROJECT" || return 48
    NPM_RC=0
    "$NODE_HOME/bin/node" "$NPM_CLI" "$NPM_ACTION" "$@" > "$NPM_INSTALL_LOG" 2>&1 || NPM_RC=$?
    if [ "$NPM_RC" -ne 0 ] || grep -Eq 'TAR_ENTRY_ERROR|TAR_BAD_ARCHIVE|TAR_ABORT' "$NPM_INSTALL_LOG"; then
      echo "R515_NPM_RETRY=FAIL"
      cat "$NPM_STAGE/npm-install-first.log"
    else
      echo "R515_NPM_RETRY=PASS"
    fi
  fi
  cat "$NPM_INSTALL_LOG"
  if [ "$NPM_RC" -ne 0 ]; then
    echo "R380_NPM_INSTALL=FAIL EXIT=$NPM_RC"
    return "$NPM_RC"
  fi
  if grep -Eq 'TAR_ENTRY_ERROR|TAR_BAD_ARCHIVE|TAR_ABORT' "$NPM_INSTALL_LOG"; then
    echo "R380_NPM_INSTALL=FAIL ARCHIVE_EXTRACTION_WARNING"
    return 48
  fi
  return 0
}
