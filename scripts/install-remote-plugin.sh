#!/usr/bin/env bash
# Installs this plugin ZIP on a Linux JetBrains Remote Development backend.
# It is deliberately interactive because idea.plugins.path can be customized.
set -euo pipefail

usage() {
  echo "Usage: $0 [--target PLUGINS_DIR] /path/to/frontend-<version>.zip" >&2
  exit 2
}

target=""
if [[ "${1:-}" == "--target" ]]; then
  [[ $# -eq 3 ]] || usage
  target="$2"
  shift 2
fi
[[ $# -eq 1 ]] || usage
archive="$1"
[[ -f "$archive" ]] || { echo "Archive not found: $archive" >&2; exit 1; }
command -v unzip >/dev/null || { echo "unzip is required." >&2; exit 1; }
entries="$(unzip -Z1 "$archive")" || { echo "Cannot read archive: $archive" >&2; exit 1; }
grep -Eq '^frontend/lib/frontend-[^/]+\.jar$' <<<"$entries" || {
  echo "Not a React Component Graph plugin archive (frontend/lib/frontend-<version>.jar is missing)." >&2
  exit 1
}

if [[ -z "$target" ]]; then
  candidates=()
  while IFS= read -r directory; do candidates+=("$directory"); done < <(
    find "$HOME/.local/shared/JetBrains" "$HOME/.local/share/JetBrains" \
      -mindepth 1 -maxdepth 1 -type d \( -name 'WebStorm*' -o -name 'IntelliJIdea*' \) 2>/dev/null | sort -u
  )
  echo "This script cannot safely determine a custom idea.plugins.path."
  echo "Find the backend's exact Plugins path in Help | Diagnostic Tools | Special Files and Folders."
  if ((${#candidates[@]})); then
    echo "Possible JetBrains backend plugins directories (on Linux this folder is the plugins directory; verify before selecting):"
    select candidate in "${candidates[@]}" "Enter the exact plugins directory manually"; do
      if [[ "$REPLY" =~ ^[0-9]+$ ]] && (( REPLY >= 1 && REPLY <= ${#candidates[@]} )); then
        target="$candidate"
        break
      elif (( REPLY == ${#candidates[@]} + 1 )); then
        read -r -p 'Exact backend plugins directory: ' target
        break
      else
        echo "Choose a listed number."
      fi
    done
  else
    read -r -p 'Exact backend plugins directory: ' target
  fi
fi

[[ -n "$target" ]] || { echo "No target selected." >&2; exit 1; }
echo "Archive: $archive"
echo "Target:  $target"
echo "Will replace only: $target/frontend"
read -r -p 'Continue? Type yes: ' confirmation
[[ "$confirmation" == yes ]] || { echo "Cancelled."; exit 0; }

mkdir -p "$target"
staging="$(mktemp -d "${TMPDIR:-/tmp}/react-component-graph.XXXXXX")"
trap 'rm -rf "$staging"' EXIT
unzip -q "$archive" -d "$staging"
[[ -n "$(find "$staging/frontend/lib" -maxdepth 1 -type f -name 'frontend-*.jar' -print -quit)" ]] || {
  echo "Archive layout changed unexpectedly." >&2; exit 1;
}
rm -rf "$target/frontend"
mv "$staging/frontend" "$target/frontend"
echo "Installed to $target/frontend. Restart the remote backend and reconnect."
