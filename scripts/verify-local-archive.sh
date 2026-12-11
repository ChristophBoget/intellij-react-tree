#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$root"
gradle_args=()
if [[ -n "${PLATFORM_PATH:-}" ]]; then gradle_args+=("-PplatformPath=$PLATFORM_PATH"); fi
./gradlew "${gradle_args[@]}" :frontend:verifyLocalArchive
archive="$(find frontend/build/distributions -maxdepth 1 -type f -name '*.zip' -print -quit)"
test -n "$archive"
test -s "$archive"
entries="$(unzip -Z1 "$archive")"
grep -Eq '/lib/.*\.jar$' <<<"$entries"
if grep -E '/(test|build)/' <<<"$entries" >/dev/null; then
  echo 'Archive contains development assets' >&2; exit 1
fi
sha256sum "$archive"
