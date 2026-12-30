#!/usr/bin/env bash
# Secret-pattern scan over tracked text files (audit batch 5).
# Fails on private-key blocks and common token shapes. Test fixtures
# with obvious sequential placeholders are excluded by path below.
set -euo pipefail
cd "$(dirname "$0")/.."

PATTERNS='-----BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY-----|AKIA[0-9A-Z]{16}|ghp_[A-Za-z0-9]{36}|github_pat_[A-Za-z0-9_]{40,}|xox[baprs]-[A-Za-z0-9-]{10,}|sk_live_[A-Za-z0-9]{16,}'

if git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  FILES=$(git ls-files)
else
  FILES=$(find . -type f -not -path './build/*' -not -path './.git/*')
fi

# Self-test: synthetic token shape must be caught, else scan is analysing nothing.
SELFTEST="$(mktemp)"
trap 'rm -f "$SELFTEST"' EXIT
printf 'ghp_%s\n' "$(printf 'A%.0s' $(seq 36))" > "$SELFTEST"
if ! grep -I -E -q -e "$PATTERNS" -- "$SELFTEST"; then
  echo "secret-scan self-test FAILED" >&2; exit 1
fi
rm -f "$SELFTEST"; trap - EXIT
echo "secret-scan self-test OK"
HITS=0
for f in $FILES; do
  case "$f" in
    tools/secret-scan.sh|*.png|*.jpg|*.jpeg|*.gif|*.webp|*.apk|*.keystore|*.jks) continue ;;
  esac
  [ -f "$f" ] || continue
  if grep -I -E -q -e "$PATTERNS" -- "$f"; then
    echo "secret pattern found: $f" >&2
    grep -I -E -n -e "$PATTERNS" -- "$f" | cut -c1-80 >&2
    HITS=1
  fi
done
[ "$HITS" -eq 0 ] || { echo "secret-scan FAILED" >&2; exit 1; }
echo "secret-scan OK: no secret patterns in tracked text files"
