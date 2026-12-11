#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$root"
gradle_args=()
if [[ -n "${PLATFORM_PATH:-}" ]]; then gradle_args+=("-PplatformPath=$PLATFORM_PATH"); fi
./gradlew ${gradle_args[@]+"${gradle_args[@]}"} :frontend:buildPlugin
find frontend/build/distributions -maxdepth 1 -type f -name '*.zip' -print
