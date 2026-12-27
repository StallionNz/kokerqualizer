# Building Kokerqualizer

Kokerqualizer builds with **no Gradle and no AndroidX**: `aapt2`, `javac`, `d8`, `zipalign`,
`apksigner`. This document is the canonical pipeline.

> **Status:** `build-apk.sh` at the repository root implements the pipeline below
> ([audit P4-1](AUDIT-2026-12-04.md#p4-1) closed). The commands are still shown step by step so a
> failure can be reproduced and understood. The script itself has not been executed in the
> documentation environment (no JDK/SDK there); the first CI run is what proves it.

Related: [Architecture](ARCHITECTURE.md) · [Testing](TESTING.md) · [Releasing](#release-build) · [Audit](AUDIT-2026-12-04.md)

## Prerequisites

| Tool | Version | Why |
|---|---|---|
| OpenJDK | 17 or newer | `javac --release 8`, `keytool`, `apksigner` |
| Android SDK platform | `android-36` → `android.jar` | compile classpath (`$ANDROID_HOME/platforms/android-36/android.jar`) |
| Android build-tools | recent (30+) | `aapt2`, `d8`, `zipalign`, `apksigner` |
| `bash` | any | the pipeline |

Nothing else. No Gradle wrapper, no Maven, no network access is required once the SDK is present.

Set two variables once:

```bash
export ANDROID_HOME="$HOME/android-sdk"          # adjust
export BT="$ANDROID_HOME/build-tools/35.0.0"     # adjust to your installed version
export PLATFORM="$ANDROID_HOME/platforms/android-36/android.jar"
```

Verify the toolchain before building:

```bash
"$BT/aapt2" version
javac -version
java -version
ls -l "$PLATFORM"
```

## Source layout

```
AndroidManifest.xml          manifest (package com.buddyapps.kokerqualizer)
app.properties               versionCode / versionName / minSdk / targetSdk / compileSdk
java/com/buddyapps/kokerqualizer/*.java     60 sources
res/drawable, res/layout, res/mipmap-anydpi-v26, res/values, res/xml
tests/                       plain-Java harness (not shipped in the APK)
```

`app.properties` is read by the build, not by Android. Defaults to use when generating anything:

```properties
versionCode=72
versionName=2.0.18
minSdk=28
targetSdk=36
compileSdk=36
```

`compileSdk` selects `platforms/android-<compileSdk>/android.jar` and must match the platform the
code is compiled against. `minSdk` and `targetSdk` are passed to `aapt2 link
--min-sdk-version/--target-sdk-version`, and `minSdk` also becomes `d8 --min-api`, so the manifest
and the dex never disagree with `app.properties` ([audit P0-1](AUDIT-2026-12-04.md#p0-1),
[P4-5](AUDIT-2026-12-04.md#p4-5) closed).

## One command

```bash
./build-apk.sh                          # installable: release key if set, else the debug keystore
./build-apk.sh --unsigned               # aligned, unsigned APK in build/ (inspection only)
```

The script writes `build/kokerqualizer-<versionName>.apk` and `build/SHA256SUMS.txt`. It exits
non-zero on the first failing step, so it is safe to gate a release on it.

The default output is **installable**. With no `KEYSTORE` set it signs with
`$DEBUG_KEYSTORE` (default `~/.android/debug.keystore`), creating it on first use with the standard
`androiddebugkey` / `android` identity Gradle also uses — so `adb install -r` works and repeated
local or CI builds replace each other instead of colliding on the signature. `--unsigned` output
cannot be installed at all (`INSTALL_PARSE_FAILED_NO_CERTIFICATES`); it exists for inspection.

## Compile

### 1. Resources and `R.java`

```bash
rm -rf build && mkdir -p build/res build/gen build/classes build/dex

"$BT/aapt2" compile --dir res -o build/res/
"$BT/aapt2" link \
    -o build/base.apk \
    -I "$PLATFORM" \
    --manifest AndroidManifest.xml \
    --java build/gen \
    --min-sdk-version 28 \
    --target-sdk-version 36 \
    build/res/*.flat
```

`build/base.apk` at this point contains resources and the manifest but no code.

### 2. Java

```bash
find java build/gen -name '*.java' > build/sources.txt

javac --release 8 \
    -Xlint:all -Xlint:-options -Xlint:-deprecation \
    -classpath "$PLATFORM" \
    -d build/classes \
    @build/sources.txt
```

`-Xlint:all` is a project rule, not a suggestion — [CONTRIBUTING.md](../CONTRIBUTING.md) requires a
warning-free compile. If `javac` reports warnings, fix them rather than suppressing them.

### 3. Dex

```bash
"$BT/d8" --release --min-api 28 \
    --lib "$PLATFORM" \
    --output build/dex \
    $(find build/classes -name '*.class')
```

### 4. Package

```bash
cd build
cp base.apk unsigned.apk
zip -uj unsigned.apk dex/classes.dex
"$BT/zipalign" -f -p 4 unsigned.apk aligned.apk
```

Resources must stay uncompressed-and-aligned only where the platform requires it; `-p 4` handles
page alignment for `targetSdk` 30+.

## Sign

Debug builds only need a throwaway key; releases need the project key.

```bash
# one-time, if you have no key yet — NEVER commit this file
keytool -genkeypair -v -keystore koker-release.jks -alias koker \
        -keyalg RSA -keysize 2048 -validity 10000

"$BT/apksigner" sign \
    --ks koker-release.jks --ks-key-alias koker \
    --out kokerqualizer-2.0.18.apk aligned.apk

"$BT/apksigner" verify --print-certs kokerqualizer-2.0.18.apk
```

`*.jks` and `*.keystore` are in `.gitignore` ([audit P4-7](AUDIT-2026-12-04.md#p4-7)), so a
release key cannot be committed by accident — but that also means it is not backed up by the repo.
Keep a copy somewhere safe: losing it means you can no longer update an installed release build.

## Install on a device

```bash
adb install -r build/kokerqualizer-<versionName>.apk
```

If the build already on the phone was signed with a different key, `adb install -r` fails with
`INSTALL_FAILED_UPDATE_INCOMPATIBLE`. Export presets from **Backup** first, then
`adb uninstall com.buddyapps.kokerqualizer` and install fresh — uninstalling deletes app data.

## Verify the artifact

```bash
"$BT/aapt2" dump badging build/kokerqualizer-2.0.18.apk | sed -n '1,20p'
"$BT/aapt2" dump permissions build/kokerqualizer-2.0.18.apk
( cd build && sha256sum kokerqualizer-2.0.18.apk > SHA256SUMS.txt )
```

Check, every release:

- `versionCode` / `versionName` match `app.properties`
- `targetSdkVersion` is present and current — [P0-1](AUDIT-2026-12-04.md#p0-1)
- the permission list matches [README.md](../README.md#permissions-explained) and
  [PRIVACY.md](PRIVACY.md) — no stragglers like `ACCESS_NETWORK_STATE`
  ([P1-5](AUDIT-2026-12-04.md#p1-5))
- `apksigner verify` passes

<a id="run-the-tests"></a>
## Run the tests

Compiling is not the same as testing. The harness is described in [Testing](TESTING.md); in short:

```bash
mkdir -p build/test
javac --release 8 -classpath "$PLATFORM" -d build/test \
    java/com/buddyapps/kokerqualizer/EqStore.java \
    java/com/buddyapps/kokerqualizer/KokerLog.java \
    java/com/buddyapps/kokerqualizer/AutoEqCatalog.java \
    java/com/buddyapps/kokerqualizer/MeasurementAnalyzer.java \
    java/com/buddyapps/kokerqualizer/YouTubeStore.java \
    java/com/buddyapps/kokerqualizer/YouTubePlaylistSync.java \
    java/com/buddyapps/kokerqualizer/YouTubeUrls.java \
    java/com/buddyapps/kokerqualizer/AudioSessionGate.java \
    java/com/buddyapps/kokerqualizer/KokerWork.java \
    java/com/buddyapps/kokerqualizer/ShakeGestureController.java \
    tests/android/util/Base64.java \
    tests/org/json/JSONException.java \
    tests/org/json/JSONObject.java \
    tests/org/json/JSONArray.java \
    tests/KokerUnitTests.java
java -cp "build/test:$PLATFORM" com.buddyapps.kokerqualizer.KokerUnitTests
```

Exit status 1 means at least one check failed. Wire this into the build script so a release cannot be
produced from a red tree ([P4-2](AUDIT-2026-12-04.md#p4-2)).

<a id="release-build"></a>
## Release build

The release contract, in order:

1. **Bump** `versionCode` and `versionName` in `app.properties`.
2. **Update** [CHANGELOG.md](../CHANGELOG.md) with a dated section — the changelog is user-facing, so
   describe behaviour, not files.
3. **Build and sign** as above, then `apksigner verify`.
4. **Test** — harness green, plus a hand test of the paths in the PR checklist
   ([CONTRIBUTING.md](../CONTRIBUTING.md#pull-request-checklist)).
5. **Checksum** — `SHA256SUMS.txt` for the APK; the README tells users to verify against it, so it is
   part of the product, not an afterthought.
6. **Tag** `vX.Y.Z`, attach the APK and `SHA256SUMS.txt` to the GitHub release.
7. **Confirm** the published artifact's `versionCode` matches what you built — never publish an APK
   you did not just produce.

## Troubleshooting

| Symptom | Cause |
|---|---|
| `aapt2 link` cannot find `@drawable/ic_launcher` | `--dir res` compile step did not run, or `build/res/*.flat` is stale |
| `R.java` symbols missing at `javac` | `--java build/gen` output not on the source list |
| `d8` complains about missing types | `--lib "$PLATFORM"` omitted |
| `INSTALL_PARSE_FAILED_NO_CERTIFICATES` | `zipalign` ran *after* signing; order is align → sign |
| App installs but DSP does nothing | expected on a device without the effect HAL; see the fallback chain in [Architecture](ARCHITECTURE.md#core) |
| `javac` warnings fail the build rule | real warnings; fix them, do not pass `-nowarn` |

## See also

- [Testing](TESTING.md) — what the harness covers and how to extend it
- [Architecture](ARCHITECTURE.md) — what you are compiling
- [Roadmap](ROADMAP.md) — build-script and CI work items
- [Audit](AUDIT-2026-12-04.md#p4-1) — why this page exists
