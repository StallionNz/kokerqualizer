#!/usr/bin/env bash
# Android Lint for this non-Gradle project.
#
# Why this script exists: `lint --project .` does NOT work here. The
# standalone lint CLI's --project flag takes an XML project descriptor
# (project.xml), not a directory; pointing it at "." fails with a
# descriptor parse error and analyzes nothing. So we generate the
# descriptor (root/sdk/module/manifest/src/resource/classpath/classes),
# plus a manifest copy carrying <uses-sdk> (the source manifest omits it;
# aapt2 injects min/target from app.properties at link time, and lint
# needs minSdkVersion to know what counts as a NewApi violation).
#
# Blocking scope: NewApi and MissingPermission (audit batch 9; both are
# severity=error in lint.xml). Warnings from other checks do not fail
# this step; errors in the two blocking checks do (--exitcode, no
# || true anywhere).
#
# Self-test: after the real run, lint is run against a synthetic source
# file carrying one known violation of each blocking check -- an
# unguarded API-31 reference (minSdk is 28) and a location call with no
# permission check. If lint does not report BOTH NewApi and
# MissingPermission there, this script fails -- that proves each check
# actually ran instead of silently analyzing nothing.
set -euo pipefail
cd "$(dirname "$0")/.."

SDK_ROOT="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}"
LINT="$SDK_ROOT/cmdline-tools/latest/bin/lint"
if [ ! -x "$LINT" ]; then
  echo "error: lint binary not found at $LINT" >&2
  exit 1
fi

prop() { sed -n "s/^$1=//p" app.properties | tail -n 1; }
MIN_SDK="$(prop minSdk)"
TARGET_SDK="$(prop targetSdk)"
COMPILE_SDK="$(prop compileSdk)"
for v in "$MIN_SDK" "$TARGET_SDK" "$COMPILE_SDK"; do
  [ -n "$v" ] || { echo "error: minSdk/targetSdk/compileSdk missing from app.properties" >&2; exit 1; }
done
ANDROID_JAR="$SDK_ROOT/platforms/android-$COMPILE_SDK/android.jar"
[ -f "$ANDROID_JAR" ] || { echo "error: $ANDROID_JAR not found (install platforms;android-$COMPILE_SDK)" >&2; exit 1; }

OUT="build/lint"
mkdir -p "$OUT" build/lint-cache

# Manifest copy with <uses-sdk> injected right after the <manifest ...> tag.
python3 - "$MIN_SDK" "$TARGET_SDK" <<'PY'
import re, sys
min_sdk, target_sdk = sys.argv[1], sys.argv[2]
src = open("AndroidManifest.xml", encoding="utf-8").read()
if "uses-sdk" not in src:
    uses = ('\n    <uses-sdk android:minSdkVersion="%s"'
            ' android:targetSdkVersion="%s" />' % (min_sdk, target_sdk))
    src, n = re.subn(r"(<manifest\b[^>]*>)", r"\1" + uses, src, count=1)
    assert n == 1, "could not inject uses-sdk into manifest copy"
open("build/lint/AndroidManifest.xml", "w", encoding="utf-8").write(src)
PY

# Generate a lint project descriptor. All paths absolute: relative paths
# in a descriptor resolve against the descriptor's own directory, which
# is build/lint/, not the repo root.
gen_descriptor() {
  # $1 = output file, $2 = manifest, $3.. = src dirs
  local out="$1" manifest="$2"; shift 2
  python3 - "$out" "$manifest" "$SDK_ROOT" "$COMPILE_SDK" "$ANDROID_JAR" "$@" <<'PY'
import os, sys
import xml.etree.ElementTree as ET
out, manifest, sdk_root, compile_sdk, android_jar = sys.argv[1:6]
src_dirs = sys.argv[6:]
root_dir = os.getcwd()
project = ET.Element("project", {"android": "true"})
ET.SubElement(project, "root", {"dir": root_dir})
ET.SubElement(project, "sdk", {"dir": os.path.abspath(sdk_root)})
# No cache element: a shared cache can let the self-test reuse the main run's clean result.
module = ET.SubElement(project, "module", {
    "name": "main", "android": "true", "library": "false",
    "compile-sdk-version": compile_sdk,
    "compile_sdk_version": compile_sdk, "min-sdk-version": "28", "min_sdk_version": "28", "target-sdk-version": "35", "target_sdk_version": "35",
})
ET.SubElement(module, "manifest", {"file": os.path.abspath(manifest)})
for d in src_dirs:
        # Lint analyzes only files listed in <src>; directories are silently ignored.
        for dirpath, _dirs, files in os.walk(os.path.abspath(d)):
            for name in sorted(files):
                if name.endswith((".java", ".kt")):
                    ET.SubElement(module, "src", {"file": os.path.join(dirpath, name)})
ET.SubElement(module, "resource", {"file": os.path.join(root_dir, "res")})
ET.SubElement(module, "classpath", {"file": os.path.abspath(android_jar)})
classes = ""  # no classes element: an empty classes dir can suppress source analysis
if os.path.isdir(classes):
    ET.SubElement(module, "classes", {"file": classes})
ET.ElementTree(project).write(out, encoding="utf-8", xml_declaration=True)
PY
}

SRC_DIRS=(java)
[ -d build/gen ] && SRC_DIRS+=(build/gen)
gen_descriptor "$OUT/project.xml" "$OUT/AndroidManifest.xml" "${SRC_DIRS[@]}"

echo "==> Android Lint (NewApi + MissingPermission, minSdk $MIN_SDK, blocking)"
"$LINT" --exitcode --nolines --config lint.xml --check NewApi,MissingPermission \
  --project "$OUT/project.xml"

echo "==> Lint self-test (synthetic NewApi + MissingPermission violations must be caught)"
SELF="build/lint-selftest"
mkdir -p "$SELF/src/com/kokerqualizer/lintselftest"
cat > "$SELF/src/com/kokerqualizer/lintselftest/SelfTest.java" <<'JAVA'
package com.kokerqualizer.lintselftest;

import android.content.Context;
import android.location.Location;
import android.location.LocationManager;
import android.os.VibratorManager; // API 31, minSdk is 28: unguarded = NewApi

public final class SelfTest {
    public Object vibrator(Context context) {
        return context.getSystemService(VibratorManager.class);
    }

    // No permission check anywhere: MissingPermission must fire.
    public Location lastKnown(Context context) {
        LocationManager lm = (LocationManager)
                context.getSystemService(Context.LOCATION_SERVICE);
        return lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
    }
}
JAVA
gen_descriptor "$SELF/project.xml" "$OUT/AndroidManifest.xml" "$SELF/src"
if "$LINT" --exitcode --nolines --config lint.xml --check NewApi,MissingPermission \
     --project "$SELF/project.xml" > "$SELF/out.txt" 2>&1; then
  echo "error: lint self-test passed lint -- analysis is not actually running" >&2
  cat "$SELF/out.txt" >&2
  exit 1
fi
for check in NewApi MissingPermission; do
  if ! grep -q "$check" "$SELF/out.txt"; then
    echo "error: lint self-test failed without a $check finding:" >&2
    cat "$SELF/out.txt" >&2
    exit 1
  fi
done
echo "lint self-test OK: synthetic NewApi + MissingPermission violations caught"
