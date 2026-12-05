#!/usr/bin/env bash
#
# Regenerate or verify the README support matrix from app.properties (audit P4-5).
#
#   tools/readme-versions.sh          # rewrite the marked block in README.md
#   tools/readme-versions.sh --check  # exit 1 when README.md disagrees with app.properties (CI)
#
# app.properties is the single source of truth for the version and SDK levels; the build already
# reads it, and this keeps the published matrix honest instead of hand-edited.

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

PROPS="app.properties"
README="README.md"
START="<!-- versions:start -->"
END="<!-- versions:end -->"

[ -f "$PROPS" ] || { echo "error: $PROPS not found" >&2; exit 1; }
[ -f "$README" ] || { echo "error: $README not found" >&2; exit 1; }

prop() {
    # Last wins, matching build-apk.sh.
    sed -n "s/^[[:space:]]*$1[[:space:]]*=[[:space:]]*//p" "$PROPS" | tr -d '\r' | tail -n 1
}

for v in versionCode versionName minSdk targetSdk compileSdk; do
    if [ -z "$(prop "$v")" ]; then
        echo "error: $v missing from $PROPS" >&2
        exit 1
    fi
done

if ! grep -qF "$START" "$README" || ! grep -qF "$END" "$README"; then
    echo "error: $README is missing the $START / $END markers" >&2
    exit 1
fi

render() {
    printf '%s\n' "$START"
    printf '| | |\n|---|---|\n'
    printf '| Version | %s (`versionCode` %s) |\n' "$(prop versionName)" "$(prop versionCode)"
    printf '| Min SDK | %s |\n' "$(prop minSdk)"
    printf '| Target SDK | %s |\n' "$(prop targetSdk)"
    printf '| Compile SDK | %s |\n' "$(prop compileSdk)"
    printf '%s\n' "$END"
}

current() {
    awk -v s="$START" -v e="$END" '
        index($0, s) { on = 1 }
        on { print }
        index($0, e) { on = 0 }
    ' "$README"
}

if [ "${1:-}" = "--check" ]; then
    if [ "$(current)" != "$(render)" ]; then
        echo "error: README support matrix is out of date; run tools/readme-versions.sh" >&2
        diff <(current) <(render) >&2 || true
        exit 1
    fi
    echo "README support matrix matches $PROPS"
    exit 0
fi

TMP="README.md.versions.tmp"
awk -v s="$START" -v e="$END" -v block="$(render)" '
    index($0, s) { print block; skip = 1; next }
    index($0, e) { skip = 0; next }
    !skip { print }
' "$README" > "$TMP"
mv "$TMP" "$README"
echo "README support matrix updated from $PROPS"
