#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$root"
gradle_args=()
if [[ -n "${PLATFORM_PATH:-}" ]]; then gradle_args+=("-PplatformPath=$PLATFORM_PATH"); fi
./gradlew ${gradle_args[@]+"${gradle_args[@]}"} :frontend:verifyLocalArchive
version="$(sed -n 's/^pluginVersion=//p' gradle.properties)"
archive="frontend/build/distributions/frontend-$version.zip"
test -s "$archive" || { echo "Missing or empty archive: $archive" >&2; exit 1; }
entries="$(unzip -Z1 "$archive")"
grep -Eq '/lib/.*\.jar$' <<<"$entries"
if grep -E '/(test|build)/' <<<"$entries" >/dev/null; then
  echo 'Archive contains development assets' >&2; exit 1
fi
sha256sum "$archive"
