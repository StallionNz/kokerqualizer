# Kokerqualizer

A standalone, zero-bloat Android graphic equalizer, mastering DSP deck, floating 3D orb companion, Car Mode dash, and live-synced YouTube playlist player (`com.buddyapps.kokerqualizer`). Built in pure Java against the Android Framework (API 28 minimum, API 36 target / Android 9–16) with zero third-party SDKs, zero ads, and zero trackers.

## Project status

All findings from the [2026-12-04](docs/AUDIT-2026-12-04.md), [2026-12-05](docs/AUDIT-2026-12-05.md),
and [2026-12-28](docs/AUDIT-2026-12-28.md) repository audits are closed and every milestone in
the [roadmap](docs/ROADMAP.md) is done. Recoverable failures in the engine, service, store, sleep
timer, overlays and Health Check report through `KokerLog`. `MainActivity` acts as the deck
composition root across dedicated controllers, and the drawer's `DrawerPanels.Host` callback surface
stays in the activity by design.

See [CHANGELOG.md](CHANGELOG.md) for current 2.0.18 release notes and [docs/RELEASE-2.0.3.md](docs/RELEASE-2.0.3.md)
for baseline upgrade notes.

## Features

- **Audio DSP Engine (`DynamicsProcessing`)**
  - Switchable **5-band / 10-band / 15-band Pro** EQ with **ISO** (`31 Hz – 16 kHz`), **Car Sub** (`25/45/80 Hz...`), and **15-band 2/3-octave studio** layouts
  - **±18 dB** gain range with **Smart Auto-Gain**, **Volume-Aware Auto-Loudness**, and **Anti-Clipping Limiter**
  - True **3-band Multiband Compressor (`Punch MBC`)** (Low / Mid / High) with automatic two-tier HAL fallback
  - **Bass Boost** with per-preset character (**Tight**, **Deep**, **Boomy**), **Preamp**, **3D Virtualizer**, **L/R Stereo Balance**, **Acoustic Space Reverb** (`Studio`, `Club`, `Hall`, `Cabin`), **Center Stereo Image** mode (single speaker / earbud), and instant **A/B Flat** compare
  - **Dual Audio Hook Mode** (active media sessions + global output mix fallback)
- **AMOLED Neon Green Deck & Custom Canvas Controls**
  - Electric **Neon Shocking Green (`#39FF14`)** default theme with customizable per-preset neon glow colors
  - Switchable **Vertical Sliders** and **Draggable Smooth Spline Curve**, **Smooth Brush** swipe painting, **double-tap to zero**, **long-press 0.1 dB fine tuning**, **2D X/Y Sound Morph Pad**, **Preset Lock**, **Undo/Redo**, **Restore Factory Presets**, and smoothly animated preset transitions
  - **Guided 7-Step Speaker & Car Calibration Wizard** that plays stepped tones and auto-builds a compensated preset
  - **Mic Measurement Assistant** that plays six seconds of pink noise, listens with the microphone, and suggests a conservative per-band correction as a new preset (cut-only by default; speaker, room and microphone are mixed in the result, so it is a starting point rather than a calibrated measurement)
  - **Measurement history** that keeps the last five applied measurements and lets you reload one or compare it A/B against the preset that was active before measuring, following the preset's current name and dropping rows whose preset was deleted
  - Live **Spectrum Bars**, **Oscilloscope Wave**, and **Stereo L/R VU Meter + Clip LED** visualizer with **bass-reactive card glow**
  - Symmetrical 2×3 **Retro Hi-Fi Rotary Knob Rack** with subtle haptic feedback
- **Floating 3D Orb Companion**
  - System-wide floating 3D crystal glass orb with depth-of-field bokeh stardust that forms a pulsating glowing **K**, snaps to screen edges, sleeps when the screen is off, and pops open a floating AMOLED control card over any app
- **Adaptive Car Mode & Device Automation**
  - Adaptive portrait & landscape dash with giant pinned preset tiles, **🛣 Highway Boost (+3 dB)**, toggleable live visualizer backdrop, keep-screen-on, and native `MediaSession` Now Playing + song skip controls
  - Per-Bluetooth-device **Auto-Start**, assigned preset, optional **connect media volume**, and auto-launch Car Mode
  - **Wired & USB-C headphone/DAC** auto-switching + automatic return to your **Phone Speaker** preset on disconnect
  - Quick Settings Tile, interactive persistent notification, and Home Screen widget
- **In-App YouTube Playlists & Calibration Tools**
  - Multi-playlist live YouTube sync on startup & every 15 minutes, built-in player with auto-fallback for embed-restricted tracks, persistent Google sign-in cookies, and Car Mode sync
  - Built-in **Sound Test Suite** (20 Hz – 20 kHz sine tones, quick sub buttons, auto sub/full sweeps, Pink noise, and L/R speaker check)
  - One-tap **Audio Health Check** for DSP, permissions, battery keepalive, and Samsung Dolby/SoundAlive settings
  - **JSON Preset Backup, Restore & Android Share**

## Installation (Standalone APK)

1. Download `kokerqualizer-2.0.18.apk` (or the latest `kokerqualizer-<version>.apk`) from the [GitHub Releases](https://github.com/StallionNz/kokerqualizer/releases) page.
2. Open the APK on any Android 9+ device and allow installation from your browser or file manager if prompted.
3. Verify the APK integrity against `SHA256SUMS.txt` attached to the release.
4. *(Samsung tip)* Turn off Samsung's built-in **Dolby Atmos / Equalizer** in Android Sound settings if it competes with Kokerqualizer, and open **Audio Health Check** inside the app to enable optional permissions (Mic for live visualizer, Bluetooth for car auto-start, Appear on top for the 3D orb, Notification access for song skip).

<a id="permissions-explained"></a>
## Permissions Explained

| Permission | Purpose |
|---|---|
| `MODIFY_AUDIO_SETTINGS` | Applies real-time DSP equalizer, MBC, bass boost, and limiter |
| `RECORD_AUDIO` *(optional)* | Captures live audio mix FFT/waveform for Spectrum, Wave, VU & reactive glow, and records six seconds of pink noise for the Mic Measurement Assistant (analysed in memory only; never stored or uploaded) |
| `BLUETOOTH_CONNECT` *(optional)* | Lists paired car stereos/speakers for automatic profile & volume switching |
| `SYSTEM_ALERT_WINDOW` *(optional)* | Displays the floating 3D Orb companion over other apps |
| `POST_NOTIFICATIONS` *(optional)* | Persistent preset/bypass notification controls |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Keeps DSP processing active reliably in the background |
| `INTERNET` | Syncs and plays user-added YouTube playlists inside the app |
| `RECEIVE_BOOT_COMPLETED` / `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Optional start-on-boot and background keepalive |
| `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` *(optional)* | Car Mode GPS speed pill and speed-linked highway boost only; never stored or sent |

Each permission is optional unless marked otherwise, and decline paths are documented in
[docs/PRIVACY.md](docs/PRIVACY.md#everything-else-the-app-can-see-and-why). The list above is exactly
what `AndroidManifest.xml` declares — `ACCESS_NETWORK_STATE` was removed in the audit response
([P1-5](docs/AUDIT-2026-12-04.md#p1-5)).

<a id="support-matrix"></a>
## Support matrix

Generated from [`app.properties`](app.properties) by `tools/readme-versions.sh`. CI fails when this
block and the build configuration disagree, so the published levels are the ones the APK is actually
built against ([audit P4-5](docs/AUDIT-2026-12-04.md#p4-5)). The app is tested by hand on Android 9
through 16.

<!-- versions:start -->
| | |
|---|---|
| Version | 2.0.18 (`versionCode` 72) |
| Min SDK | 28 |
| Target SDK | 36 |
| Compile SDK | 36 |
<!-- versions:end -->

## Building From Source

Kokerqualizer uses plain Java 8 and the standard Android 36 SDK (`android.jar`, `aapt2`, `d8`, `apksigner`) with no Gradle dependency. The full pipeline — compile, dex, align, sign, verify, checksum — is documented step by step in **[docs/BUILDING.md](docs/BUILDING.md)**.

```bash
# Requires OpenJDK 17+, Android build-tools (aapt2, d8, zipalign, apksigner), and the
# platform android.jar named by compileSdk in app.properties.
export ANDROID_HOME=$HOME/android-sdk
./build-apk.sh                     # installable (debug key on first run); KEYSTORE=… signs a release

# Project layout:
#   AndroidManifest.xml
#   app.properties                                  ← versionCode / versionName / minSdk / targetSdk / compileSdk
#   java/com/buddyapps/kokerqualizer/*.java         ← 60 files, no third-party dependencies
#   res/...                                         ← layouts, drawables, values (strings/colors/theme)
#   tests/KokerUnitTests.java                       ← plain-Java harness, not shipped
```

`app.properties` is the single source of truth for the SDK levels: the script passes `minSdk` and
`targetSdk` to `aapt2 link`, so the APK manifest always matches the repository.

## Documentation

Start at the **[documentation index](docs/README.md)**. Every page is cross-linked and every technical
claim traces back to the [2026-12-04 repository audit](docs/AUDIT-2026-12-04.md).

| Document | Contents |
|---|---|
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Module map, state ownership, intent contract, threading model, where to change what |
| [docs/BUILDING.md](docs/BUILDING.md) | Toolchain, manual compile/dex/sign pipeline, release steps, troubleshooting |
| [docs/RELEASE-2.0.3.md](docs/RELEASE-2.0.3.md) | What this build changes, install/upgrade steps, known limitations |
| [docs/TESTING.md](docs/TESTING.md) | What the harness covers, how to run it, what is untested, manual test matrix |
| [docs/PRIVACY.md](docs/PRIVACY.md) | Exactly what is stored, captured and sent — and what can be turned off |
| [docs/ROADMAP.md](docs/ROADMAP.md) | Milestones derived from the audit — all complete |
| [docs/AUDIT-2026-12-04.md](docs/AUDIT-2026-12-04.md) | 40 prioritised findings (P0–P5), all closed, with evidence and what changed |
| [docs/AUDIT-2026-12-05.md](docs/AUDIT-2026-12-05.md) | Follow-up security, preset-lock, backup and measurement audit — all closed |
| [docs/AUDIT-2026-12-28.md](docs/AUDIT-2026-12-28.md) | Full-repository v2.0.18 audit (110 findings across DSP, targetSdk 36, UI/a11y, sync, store, CI & docs) — all closed |

## Contributing & Security

- Contributions are welcome — please read [CONTRIBUTING.md](CONTRIBUTING.md) and [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md), and use the [PR checklist](.github/PULL_REQUEST_TEMPLATE.md).
- See [CHANGELOG.md](CHANGELOG.md) for release notes and [SECURITY.md](SECURITY.md) for security reporting.
- Before changing audio or state code, skim [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md#deliberate-constraints) — several constraints there are intentional.

## License

Licensed under the [Apache License, Version 2.0](LICENSE). See [NOTICE](NOTICE) for attribution; the
provenance of the built-in Auto-EQ profile curves is tracked in
[audit finding P4-6](docs/AUDIT-2026-12-04.md#p4-6).
