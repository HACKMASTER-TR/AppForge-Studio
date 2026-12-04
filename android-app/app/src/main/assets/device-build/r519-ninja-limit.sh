#!/bin/sh
# Preserve Ninja maintenance/tool invocations and version/help probes.
set -eu
real=/opt/appforge-device/expo-sdk-36/cmake/3.22.1/bin/ninja.r519-original
for arg do
    case "$arg" in
        -t|-t*|--version|-h|--help) exec "$real" "$@";;
        -j|-j*) echo 'R519_NINJA_EXPLICIT_JOBS_UNSUPPORTED' >&2; exit 69;;
    esac
done
exec "$real" -j2 "$@"
