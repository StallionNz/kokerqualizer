#!/usr/bin/env bash
#
# Kokerqualizer build script — no Gradle, no wrapper, no network.
#
# Pipeline: aapt2 compile -> aapt2 link -> javac -> d8 -> zip -> zipalign -> apksigner
#
# Usage:
#   ./build-apk.sh                 # installable APK: debug keystore, generated on first use
#   ./build-apk.sh --unsigned      # unsigned, aligned APK (inspection only — not installable)
#   ./build-apk.sh --release       # release APK: hard-fails unless KEYSTORE etc. are set,
#                                  # so a forgotten env var can never ship a debug-signed release
#   KEYSTORE=release.jks KEYSTORE_PASS=... KEY_ALIAS=... KEY_PASS=... ./build-apk.sh
#
# Every build first runs tools/secret-scan.sh over tracked files (audit
# batch 9, so CI blocks on a planted secret shape without a workflow
# edit). Set KOKER_SKIP_SECRET_SCAN=1 to skip it for a local build.
#
# The debug keystore lives at $DEBUG_KEYSTORE (default ~/.android/debug.keystore) and uses the
# standard android/androiddebugkey identity, so repeated local and CI builds share one signature
# and `adb install -r` can replace the previous build.
#
# Requires an Android SDK with build-tools and a platform, and a JDK (11+).
# See docs/BUILDING.md.

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"

UNSIGNED=0
RELEASE=0
for arg in "$@"; do
    case "$arg" in
        --unsigned) UNSIGNED=1 ;;
        --release) RELEASE=1 ;;
        -h|--help) sed -n '2,20p' "$0"; exit 0 ;;
        *) echo "Unknown argument: $arg" >&2; exit 2 ;;
    esac
done

if [ "${KOKER_SKIP_SECRET_SCAN:-0}" != "1" ] && [ -f tools/secret-scan.sh ]; then
    bash tools/secret-scan.sh
fi

PROPS="app.properties"
[ -f "$PROPS" ] || { echo "error: $PROPS not found" >&2; exit 1; }

prop() {
    # Last wins, so a trailing override in the file behaves as expected.
    sed -n "s/^[[:space:]]*$1[[:space:]]*=[[:space:]]*//p" "$PROPS" | tr -d '\r' | tail -n 1
}

VERSION_CODE="$(prop versionCode)"
VERSION_NAME="$(prop versionName)"
MIN_SDK="$(prop minSdk)"
TARGET_SDK="$(prop targetSdk)"
COMPILE_SDK="$(prop compileSdk)"

for v in VERSION_CODE VERSION_NAME MIN_SDK TARGET_SDK COMPILE_SDK; do
    if [ -z "${!v}" ]; then
        echo "error: $v missing from $PROPS (targetSdk/compileSdk are required — see docs/BUILDING.md)" >&2
        exit 1
    fi
done

case "$VERSION_NAME" in
    *[!A-Za-z0-9._-]*|*..*)
        echo "error: versionName '$VERSION_NAME' contains characters unsafe for a file name" >&2
        exit 1 ;;
esac
for v in VERSION_CODE MIN_SDK TARGET_SDK COMPILE_SDK; do
    case "${!v}" in
        *[!0-9]*)
            echo "error: $v '${!v}' is not a number" >&2
            exit 1 ;;
    esac
done
if [ "$MIN_SDK" -gt "$TARGET_SDK" ] || [ "$TARGET_SDK" -gt "$COMPILE_SDK" ]; then
    echo "error: SDK levels out of order (min=$MIN_SDK target=$TARGET_SDK compile=$COMPILE_SDK)" >&2
    exit 1
fi
if [ "$RELEASE" -eq 1 ] && [ -z "${KEYSTORE:-}" ]; then
    echo "error: --release requires KEYSTORE, KEYSTORE_PASS and KEY_ALIAS to be set" >&2
    echo "       refusing to fall back to the debug keystore for a release build" >&2
    exit 1
fi

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}"
[ -d "$SDK" ] || { echo "error: Android SDK not found at $SDK (set ANDROID_HOME)" >&2; exit 1; }

ANDROID_JAR="$SDK/platforms/android-$COMPILE_SDK/android.jar"
[ -f "$ANDROID_JAR" ] || { echo "error: missing $ANDROID_JAR — install platforms;android-$COMPILE_SDK" >&2; exit 1; }

BUILD_TOOLS="$(ls -d "$SDK"/build-tools/*/ 2>/dev/null | sort -V | tail -n 1 || true)"
[ -n "$BUILD_TOOLS" ] || { echo "error: no build-tools installed under $SDK/build-tools" >&2; exit 1; }
BUILD_TOOLS="${BUILD_TOOLS%/}"

AAPT2="$BUILD_TOOLS/aapt2"
D8="$BUILD_TOOLS/d8"
ZIPALIGN="$BUILD_TOOLS/zipalign"
APKSIGNER="$BUILD_TOOLS/apksigner"

for tool in "$AAPT2" "$D8" "$ZIPALIGN" "$APKSIGNER"; do
    [ -x "$tool" ] || { echo "error: $tool not executable — check build-tools in $BUILD_TOOLS" >&2; exit 1; }
done
command -v javac >/dev/null || { echo "error: javac not on PATH (install a JDK)" >&2; exit 1; }
command -v zip   >/dev/null || { echo "error: zip not on PATH" >&2; exit 1; }

OUT="$ROOT/build"
GEN="$OUT/gen"
CLASSES="$OUT/classes"
DEX="$OUT/dex"
DIST="$OUT/kokerqualizer-$VERSION_NAME.apk"

rm -rf "$OUT"
mkdir -p "$GEN" "$CLASSES" "$DEX"

echo "==> Kokerqualizer $VERSION_NAME ($VERSION_CODE)  minSdk=$MIN_SDK targetSdk=$TARGET_SDK compileSdk=$COMPILE_SDK"
echo "==> SDK $SDK"
echo "==> build-tools $BUILD_TOOLS"

echo "==> aapt2 compile"
"$AAPT2" compile --dir res -o "$OUT/res.zip"

echo "==> aapt2 link"
"$AAPT2" link \
    -o "$OUT/base.apk" \
    -I "$ANDROID_JAR" \
    --manifest AndroidManifest.xml \
    -R "$OUT/res.zip" \
    --java "$GEN" \
    --min-sdk-version "$MIN_SDK" \
    --target-sdk-version "$TARGET_SDK" \
    --version-code "$VERSION_CODE" \
    --version-name "$VERSION_NAME" \
    --auto-add-overlay

echo "==> javac"
# shellcheck disable=SC2046
javac --release 8 -Xlint:-options -encoding UTF-8 \
    -classpath "$ANDROID_JAR" \
    -d "$CLASSES" \
    $(find java "$GEN" -name '*.java' | sort)

echo "==> d8"
# shellcheck disable=SC2046
"$D8" --release --min-api "$MIN_SDK" --lib "$ANDROID_JAR" --output "$DEX" \
    $(find "$CLASSES" -name '*.class' | sort)

echo "==> package classes.dex"
zip -q -j "$OUT/base.apk" "$DEX"/classes*.dex

DEBUG_KEYSTORE="${DEBUG_KEYSTORE:-$HOME/.android/debug.keystore}"
DEBUG_KS_PASS="android"
DEBUG_KS_ALIAS="androiddebugkey"

if [ "$UNSIGNED" -eq 1 ]; then
    "$ZIPALIGN" -f -p 4 "$OUT/base.apk" "$DIST"
    echo "==> unsigned APK: installable only after you sign it yourself"
elif [ -n "${KEYSTORE:-}" ]; then
    echo "==> sign with $KEYSTORE"
    : "${KEYSTORE_PASS:?set KEYSTORE_PASS}"
    : "${KEY_ALIAS:?set KEY_ALIAS}"
    KEY_PASS="${KEY_PASS:-$KEYSTORE_PASS}"
    export KEYSTORE_PASS
    export KEY_PASS
    "$ZIPALIGN" -f -p 4 "$OUT/base.apk" "$OUT/aligned.apk"
    "$APKSIGNER" sign \
        --ks "$KEYSTORE" \
        --ks-pass "env:KEYSTORE_PASS" \
        --ks-key-alias "$KEY_ALIAS" \
        --key-pass "env:KEY_PASS" \
        --out "$DIST" \
        "$OUT/aligned.apk"
    "$APKSIGNER" verify --print-certs "$DIST"
else
    # No release key: sign with the shared debug identity so the APK can be sideloaded. Android
    # refuses to install an unsigned APK, so an unsigned default output was only good for
    # inspection while pretending to be a debug build.
    echo "==> no KEYSTORE set — signing with the debug keystore (not for release)"
    if [ ! -f "$DEBUG_KEYSTORE" ]; then
        command -v keytool >/dev/null 2>&1 || {
            echo "error: keytool not found; a JDK is required to create $DEBUG_KEYSTORE" >&2
            echo "       pass --unsigned for an inspection-only APK" >&2
            exit 1
        }
        mkdir -p "$(dirname "$DEBUG_KEYSTORE")"
        keytool -genkeypair -v \
            -keystore "$DEBUG_KEYSTORE" \
            -storepass "$DEBUG_KS_PASS" -keypass "$DEBUG_KS_PASS" \
            -alias "$DEBUG_KS_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
            -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1 \
            || { echo "error: could not create $DEBUG_KEYSTORE" >&2; exit 1; }
        echo "==> created $DEBUG_KEYSTORE"
    fi
    export KEYSTORE_PASS="$DEBUG_KS_PASS"
    export KEY_PASS="$DEBUG_KS_PASS"
    "$ZIPALIGN" -f -p 4 "$OUT/base.apk" "$OUT/aligned.apk"
    "$APKSIGNER" sign \
        --ks "$DEBUG_KEYSTORE" \
        --ks-pass "env:KEYSTORE_PASS" \
        --ks-key-alias "$DEBUG_KS_ALIAS" \
        --key-pass "env:KEY_PASS" \
        --out "$DIST" \
        "$OUT/aligned.apk"
    "$APKSIGNER" verify --print-certs "$DIST"
fi

rm -f "$OUT/base.apk" "$OUT/aligned.apk"

# sed reads the whole stream: `head` would close the pipe early, and under `pipefail` the
# resulting SIGPIPE made a successful build exit 141 before the checksum was written.
echo "==> verify manifest"
"$AAPT2" dump badging "$DIST" | sed -n '1,3p'

( cd "$OUT" && sha256sum "$(basename "$DIST")" > SHA256SUMS.txt )

echo
echo "APK:      $DIST"
echo "Checksum: $OUT/SHA256SUMS.txt"
