# Kokerqualizer 2.0.3 — release notes

| | |
|---|---|
| **Version** | `2.0.3` (versionCode 34) |
| **minSdk / targetSdk / compileSdk** | 28 / 36 / 36 |
| **Dependencies** | none — no Gradle, no AndroidX, no third-party libraries, no analytics, no backend |
| **Source of truth** | [CHANGELOG.md](../CHANGELOG.md) (per-change detail), [AUDIT-2026-12-04.md](AUDIT-2026-12-04.md) (findings and status) |

This build is the response to the repository audit: 40 findings, all closed and every roadmap
milestone done — one finding deliberately partial (P2-1 logs recoverable failures in the engine,
store, sleep timer and Health Check, while a few UI-layer catches stay silent). Most of it is
invisible in normal use: the effect chain itself is unchanged, though the HAL fallback band mapping
now interpolates instead of snapping. A few things are worth knowing before you install.

The changes are listed under **Unreleased** in the changelog and ship as the same `2.0.3` /
`versionCode` 34 build, since the version line is not bumped for this batch.

## Highlights

- **`./build-apk.sh` now emits an installable APK** (with the toolchain from BUILDING.md in place).
  It used to emit an *unsigned* APK whenever no release key was configured, while its header claimed
  "debug-signed", so `adb install` always failed. It now signs with the standard debug identity, and CI caches that keystore so
  consecutive builds share one signature and update in place.
- **The spectrum stops capturing when you cannot see it.** Zen mode and an open drawer panel pause
  capture directly, and locking the screen stops it because the activity's pause drops the listener;
  the platform `Visualizer` is released instead of running an FFT pipeline behind a hidden view. That
  is battery and thermal headroom, not a feature you notice.
- **A toggle can no longer land mid-apply.** Settings are copy-on-write: `getSettings()` returns a
  snapshot, and every write goes through `updateSettings(...)`, which copies, mutates, swaps the
  reference under the store lock and then persists. One DSP pass can no longer assemble a curve from
  two different states, and a UI change can no longer be lost to a concurrent rebuild.
- **Rotation keeps the deck.** `onConfigurationChanged` re-applies the edge-to-edge insets, rebuilds
  an open sub-panel for the new width and redraws, so a landscape flip no longer throws the UI back
  to its initial state.
- **Status messages are banners, not Toasts.** All 47 `Toast.makeText(...).show()` call sites now
  render through `KokerStatus` inside the current activity (a single `makeText` survives inside
  `KokerStatus` as the no-Activity fallback) — one banner at a time, tap to dismiss, announced
  politely to TalkBack, and readable in screenshots.

## Reliability and battery

- `EqStore.save()` encodes and commits on one background writer thread and collapses repeat calls
  into a single flush; the UI thread no longer serialises the preset database.
- The sleep timer's deadline and End-of-Track mode survive a process restart, and the fade only
  re-applies the effect chain when attenuation actually moved by ≥1 dB.
- Bluetooth and boot broadcasts are de-duplicated by `(action, address)` in a 4 s window, so the ACL
  and A2DP callbacks for one connection start the service once, not twice.
- The 3-second app watch drops to a 15-second probe while notification access is missing, instead of
  polling for work it cannot do.
- Recoverable engine failures are no longer silent: `KokerLog` keeps a 40-entry ring buffer, surfaced
  as **Recoverable Engine Errors** in the Audio Health Check.
- Import validates the envelope and `formatVersion` before touching state, merges settings key by key,
  and never overwrites a factory preset.
- Preset gain maths (auto-gain, tilt, loudness, solo, bass character, highway boost, smoothing,
  clipping) is pure Java under the harness, and HAL band layouts the preset was not authored for are
  interpolated on a log2 frequency axis using the device's real centre frequencies.

## Install and upgrade

```bash
./build-apk.sh                              # installable: debug-signed unless KEYSTORE is set
adb install -r build/kokerqualizer-2.0.3.apk
```

Unreleased CI artifacts and local builds share the `androiddebugkey` identity, so `-r` updates in
place. If the copy on the phone came from a differently signed build, `adb install -r` fails with
`INSTALL_FAILED_UPDATE_INCOMPATIBLE`: export presets from **Backup**, uninstall, then install — an
uninstall deletes app data. Release signing and verification steps are in
[BUILDING.md](BUILDING.md#sign).

## Interface and accessibility

- Every EQ band is a virtual `SeekBar` node in TalkBack — frequency, current gain, −18..+18 dB range,
  0.5 dB scroll steps — and the rack knobs handle scroll in 5 % steps.
- Permission prompts explain themselves first, keep a **Not now** path that states what stays
  disabled, and route to the app's settings page once Android will no longer show the prompt. Car
  Mode's location button now explains the highway use before asking.
- Dialogs, Car Mode, widgets, panel copy and status messages all resolve through `strings.xml`
  (218 strings); inline strings left are numeric pill labels, field labels and data values.
- Widgets gained 48 dp touch targets, mirrored padding, higher-contrast text, string-backed copy and
  per-widget state diffing; the launcher icon is adaptive with a monochrome layer.
- The microphone measurement assistant suggests a per-band curve without overwriting your preset, and
  its history keeps the last five results with a before/after A/B against the preset that was active
  when you measured. Speaker, room and microphone are summed in that result, and the UI says so.

## For maintainers

- `MainActivity` is down from 1,635 to 626 lines across the audit and this batch: bottom bar, undo,
  permissions, backup, preset bar, tilt card, header, visualiser/glow, EQ deck and morph pad are all
  controllers, and the activity is a composition root. Only the drawer's `DrawerPanels.Host` callback
  surface stays inside it ([audit P5-7](AUDIT-2026-12-04.md#p5-7) closed).
- The README version/SDK table is generated from `app.properties` by `tools/readme-versions.sh`, and
  CI fails when it drifts.
- `KokerWork` owns the single `koker-io` thread; the ad-hoc executors it replaced are gone.
- The [roadmap](ROADMAP.md) is complete: all 31 milestone items across M1–M5 are ticked, and the
audit's implementation-status table is the per-finding record.
- The unit harness runs 19 named cases through a per-case runner, and CI compiles with `-Xlint:all`.

## Known limitations

- **Built and signed, not installed.** The APK now compiles and signs on a phone (Termux with
  OpenJDK 21 and the API 36 `android.jar`): `build-apk.sh` exits 0, `apksigner verify` passes and
  the harness passes 123 assertions. Installing over an existing release-signed copy still fails
  with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, so it needs your release key or an uninstall first.
- **None of the UI was viewed.** Layout changes (header, preset banner, tilt card, spectrum card) and
  the extracted EQ deck and morph pad code paths are reasoned from the code, not from a screen.
- Preset Lock, A/B and the morph pad keep their existing behaviour; this batch does not redesign
  them.
- The controller split now compiles, but its gesture behaviour is unverified: the EQ deck and morph
  pad were moved without a running screen, so drag → undo → commit is the first thing to exercise on
  a device.

## Verification checklist

1. ✅ `bash build-apk.sh` exits 0, signs with the shared debug keystore and prints `apksigner verify`
   output (2026-12-05).
2. ✅ `bash tools/readme-versions.sh --check` reports the matrix matches `app.properties`.
3. CI is green: `-Xlint:all` compile, 19 harness cases, APK artifact and checksums.
4. On device: rotate on every main screen; toggle Zen mode and confirm the spectrum resumes; enable
   reactive glow and confirm the deck border and bottom-bar pulse still track bass; tap the telemetry
   strip after forcing clipping and confirm the auto-trim banner.
