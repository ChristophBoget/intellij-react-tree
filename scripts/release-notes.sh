#!/usr/bin/env bash
# Prints the CHANGELOG.md section for one version, e.g. `scripts/release-notes.sh 0.1.2`.
# Fails if the section is missing or empty, so a release cannot go out without notes.
set -euo pipefail
version="${1:?Usage: $0 <version>}"
root="$(cd "$(dirname "$0")/.." && pwd)"
notes="$(awk -v heading="## $version" '
  $0 == heading { found = 1; next }
  found && /^## / { exit }
  found { print }
' "$root/CHANGELOG.md" | sed -e '/./,$!d')"
if [[ -z "${notes//[[:space:]]/}" ]]; then
  echo "CHANGELOG.md has no notes under '## $version'." >&2
  exit 1
fi
printf '%s\n' "$notes"
