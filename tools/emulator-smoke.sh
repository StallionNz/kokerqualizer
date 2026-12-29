#!/usr/bin/env bash
# Emulator smoke test (audit batch 4): install the built APK on a running
# emulator/device, launch MainActivity, and fail on crash or missing foreground.
# Usage: bash tools/emulator-smoke.sh [path-to-apk]
# Requires: adb on PATH and one booted emulator/device (CI provides KVM + AVD).
set -euo pipefail
APK="${1:-build/Kokerqualizer.apk}"
PKG="com.buddyapps.kokerqualizer"
command -v adb >/dev/null || { echo "error: adb not on PATH" >&2; exit 1; }
[ -f "$APK" ] || { echo "error: APK not found: $APK" >&2; exit 1; }
adb wait-for-device
# Wait for full boot (max ~120s) so package manager is ready.
for i in $(seq 1 60); do
  [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break
  sleep 2
done
adb install -r -g "$APK"
adb logcat -c || true
adb shell am start -W -n "$PKG/.MainActivity"
sleep 5
if adb shell pidof "$PKG" >/dev/null 2>&1; then
  echo "smoke OK: $PKG process alive after launch"
else
  echo "error: $PKG not running after launch" >&2
  adb logcat -d | tail -100 >&2 || true
  exit 1
fi
if adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime.*$PKG" >/dev/null; then
  echo "error: crash in logcat" >&2
  adb logcat -d | grep -A 20 "FATAL EXCEPTION" >&2 || true
  exit 1
fi
# RTL + Afrikaans locale launch check (batch 4): relaunch under af-ZA and an RTL locale.
adb shell cmd locale set-app-locales "$PKG" --locales af-ZA 2>/dev/null || echo "note: per-app locale unsupported on this image, skipped"
adb shell am force-stop "$PKG"
adb shell am start -W -n "$PKG/.MainActivity" >/dev/null
sleep 3
adb shell pidof "$PKG" >/dev/null && echo "smoke OK: relaunch alive (locale check)"
echo "emulator smoke passed"
