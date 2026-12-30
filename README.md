# Kokerqualizer

A standalone Android equalizer and DSP deck with a floating 3D orb, Car Mode and in-app YouTube playlists (`com.buddyapps.kokerqualizer`).

No ads. No trackers. No third-party SDKs. Pure Java against the Android Framework, Android 9–16 (API 28 minimum, API 36 target).

**Latest release:** v2.0.20 — download `kokerqualizer-2.0.20.apk` from [GitHub Releases](https://github.com/StallionNz/kokerqualizer/releases) and verify it against `SHA256SUMS.txt`.

> **Upgrading:** v2.0.20 is signed with the `CN=Buddy apps` release key, same as v2.0.3, so v2.0.3 updates in place. v2.0.18 was signed with a CI debug key — if you are on v2.0.18 and Android reports an update-incompatible error, export your presets in-app first, uninstall v2.0.18, then install v2.0.20.

## Screenshots

| Car Mode | 15-band Pro — Car Bass | Parametric EQ + Mastering Rack |
|---|---|---|
| ![Car Mode preset dash](docs/screenshots/car-mode.jpg) | ![15-band Pro EQ, Car Bass preset](docs/screenshots/car-bass-15band.jpg) | ![Parametric EQ and Mastering Rack](docs/screenshots/parametric-eq.jpg) |

| Mastering knobs | Spectrum — LED Matrix |
|---|---|
| ![Bass boost, punch, preamp, limiter and 3D virtualizer knobs](docs/screenshots/mastering-knobs.jpg) | ![Spectrum LED Matrix visualizer](docs/screenshots/spectrum-led.jpg) |

## Why Kokerqualizer

- **Real DSP, not a toy:** 5/10/15-band EQ, 5-band parametric EQ, 3-band multiband compressor, limiter, bass boost, crossfeed, reverb and per-output auto-profiles.
- **Built for the car:** adaptive Car Mode dash, speed-sensitive EQ, Bluetooth auto-start, hand-wave and shake track skip.
- **Private by design:** no telemetry, no advertising IDs. Mic, location and notification access are optional and explained in [docs/PRIVACY.md](docs/PRIVACY.md).
- **Accessible:** TalkBack support and WCAG AA contrast across all 6 OLED themes.
- **Yours to keep:** preset backup/restore, share codes, offline local music player, zero storage permissions for local files.

## Project status

All findings from the 2026-12-04, 2026-12-05, and 2026-12-28 repository audits are closed and every
milestone in the [roadmap](docs/ROADMAP.md) is done. Recoverable failures in the engine, service,
store, sleep timer, overlays and Health Check report through `KokerLog`. `MainActivity` acts as the
deck composition root across dedicated controllers, and the drawer's `DrawerPanels.Host` callback
surface stays in the activity by design.

See [CHANGELOG.md](CHANGELOG.md) for current 2.0.20 release notes and [docs/RELEASE-2.0.3.md](docs/RELEASE-2.0.3.md)
for baseline upgrade notes.

## Features

- **Audio DSP Engine (`DynamicsProcessing`)**
  - Switchable **5-band / 10-band / 15-band Pro** EQ with **ISO** (`31 Hz – 16 kHz`), **Car Sub** (`25/45/80 Hz...`), and **15-band 2/3-octave studio** layouts
  - **5-Band Surgical Parametric EQ** (`20 Hz – 18 kHz`, `-15..+15 dB`, `Q 0.4–8.0`) driven by a dedicated 11-band dynamic **`PostEq`** stage so narrow bells and notches act accurately between fixed `PreEq` centers
  - **±18 dB** gain range with **Smart Auto-Gain**, **Volume-Aware Auto-Loudness**, **Anti-Clipping Limiter** (`-0.1` / `-1.0` / `-3.0 dB` ceilings), **Door-Rattle High-Pass Crossover** (`Off` / `30–120 Hz`), and **Sub-Bass Harmonic Exciter**
  - True **3-band Multiband Compressor (`Punch MBC`)** (Low / Mid / High) with automatic two-tier HAL fallback
  - **Bass Boost** with per-preset character (**Tight**, **Deep**, **Boomy**), **Preamp**, **3D Virtualizer**, **Crossfeed contour (EQ warmth)**, **Stereo width contour (EQ + virtualizer)**, **Vocal presence contour (EQ)**, **L/R Stereo Balance**, **Acoustic Space Reverb** (`Studio`, `Club`, `Hall`, `Cabin`), **Center Stereo Image** mode, **One-Tap Use-Case DSP Modes** (`Podcast`, `Movie`, `Gaming`, `Whisper`), and **A/B/C** compare (`Active A` / `Flat` / `Slot B`)
  - **Dual Audio Hook Mode** (observed active media sessions + global output mix fallback, with API 28–36 session-spoofing protection)
- **OLED Themes, Deck & Custom Canvas Controls**
  - **6 OLED App Themes** (**AMOLED Neon**, **Pure OLED**, **Night Red**, **Studio Amber**, **Cyber Cyan**, **Pure Mono**) with optional **Theme Accent Lock**, customizable deck card order, and WCAG AA (`>=4.5:1`) muted-text contrast across all themes
  - Switchable **Vertical Sliders** and **Draggable Smooth Spline Curve**, **Smooth Brush** swipe painting, **double-tap to zero**, **long-press 0.1 dB fine tuning**, **2D X/Y Sound Morph Pad**, **Preset Lock**, **Undo/Redo**, **Smart Sort / `#Tag` Filter / Preset Blender**, **Restore Factory Presets**, and smoothly animated preset transitions
  - **Guided 7-Step Speaker & Car Calibration Wizard** that plays stepped tones and auto-builds a compensated preset
  - **Mic Measurement Assistant** that plays six seconds of pink noise, listens with the microphone (preferring `UNPROCESSED` with 48 kHz fallback), integrates 1/3-octave fractional-bin band power, and suggests a conservative per-band correction as a new preset (cut-only by default; speaker, room and microphone are mixed in the result, so it is a starting point rather than a calibrated measurement)
  - **Measurement history** that keeps the last five applied measurements and lets you reload one or compare it A/B against the preset that was active before measuring, following the preset's current name and dropping rows whose preset was deleted
  - **14 Visualizer Styles + `∞ Infinite` Procedural Remix**, **9 Color Palettes**, glow & particle density controls, bass-reactive card glow, **Low-Power Visuals** screen-off pause, and a dedicated **Full-Screen Visualizer & Now-Playing Mode**
  - Symmetrical 2×3 **Retro Hi-Fi Rotary Knob Rack** with subtle haptic feedback and full TalkBack/Explore-by-Touch support
- **Floating 3D Orb Companion**
  - System-wide floating 3D crystal glass orb with **8 Glow Themes**, customizable **flick & long-press gestures**, edge snap, automatic screen-off sleep, predictive-back dismissal on Android 16, and a floating AMOLED control card over any app
- **Adaptive Car Mode, Gestures & Device Automation**
  - Adaptive portrait & landscape dash with giant pinned preset tiles, **🛣 Highway Boost**, **GPS Speed-Sensitive EQ** (`30–110 km/h`, requires Precise Location), toggleable live visualizer backdrop, keep-screen-on, **Hand-Wave** (proximity) and **Shake** (accelerometer) track-skip gestures, and native `MediaSession` Now Playing + song skip controls
  - **Per-Output Smart Auto-Profiles** for **Phone Speaker**, **Wired 3.5mm**, **USB-C DAC**, and **Bluetooth** (using active routed-device detection + one-tap **Bind Preset** deck bar), plus per-Bluetooth-device **Auto-Start**, connect volume, and Car Mode launch
  - Quick Settings Tile (showing live engine status), interactive persistent notification, and 4×2 + 1×1 Home Screen widgets
- **In-App YouTube Playlists, Offline Music & Calibration Tools**
  - Multi-playlist live YouTube sync (continuation pages, local `🔖 Save` merge, startup & 15-minute refresh), built-in player with renderer-crash recovery (`onRenderProcessGone`), top-frame `KokerYT` origin token, embed-restriction fallback, persistent Google sign-in cookies, and Car Mode sync
  - **Offline Local Music Folder Player** via Storage Access Framework (`ACTION_OPEN_DOCUMENT_TREE`, zero storage permissions) supporting MP3, FLAC, WAV, M4A, AAC, OGG, and OPUS (API 29+) with search, shuffle, repeat, and Sleep Timer track-end support
  - Built-in **Sound Test Suite** (20 Hz – 20 kHz sine tones, quick sub buttons, auto sub/full sweeps, Pink noise, and L/R speaker check) with transient audio-focus pause/resume
  - One-tap **Audio Health Check** for DSP hook/session, live capture, sync status, permissions, battery keepalive, `PLAY_AUDIO` app-op, and recoverable error log
  - **JSON Backup, Dry-Run Validate, Import Diff Preview, Restore & `KOKER1:`/`KOKER2:` Share Codes**

## Installation (Standalone APK)

1. Download `kokerqualizer-2.0.20.apk` (or the latest `kokerqualizer-<version>.apk`) from the [GitHub Releases](https://github.com/StallionNz/kokerqualizer/releases) page.
2. Open the APK on any Android 9+ device and allow installation from your browser or file manager if prompted.
3. Verify the APK integrity against `SHA256SUMS.txt` attached to the release.
4. *(Samsung tip)* Turn off Samsung's built-in **Dolby Atmos / Equalizer** in Android Sound settings if it competes with Kokerqualizer, and open **Audio Health Check** inside the app to enable optional permissions (Mic for live visualizer, Bluetooth for car auto-start, Appear on top for the 3D orb, Notification access for song skip).

<a id="permissions-explained"></a>
## Permissions Explained

| Permission | Purpose |
|---|---|
| `MODIFY_AUDIO_SETTINGS` | Applies real-time DSP equalizer, MBC, bass boost, and limiter |
| `RECORD_AUDIO` *(optional)* | Captures live audio mix FFT/waveform for Spectrum, Wave, VU & reactive glow, and records six seconds of pink noise for the Mic Measurement Assistant (analysed in memory only; never stored or uploaded) |
| `BLUETOOTH` *(legacy, maxSdk 30)* / `BLUETOOTH_CONNECT` *(optional)* | Lists paired car stereos/speakers for automatic profile & volume switching |
| `SYSTEM_ALERT_WINDOW` *(optional)* | Displays the floating 3D Orb companion over other apps |
| `POST_NOTIFICATIONS` *(optional)* | Persistent preset/bypass notification controls |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Keeps DSP processing active reliably in the background |
| `INTERNET` | Syncs and plays user-added YouTube playlists inside the app |
| `RECEIVE_BOOT_COMPLETED` / `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Optional start-on-boot and background keepalive |
| `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` *(optional)* | Car Mode GPS speed pill, Highway Boost (`>= 70 km/h`), and Speed-Sensitive EQ (`30–110 km/h`, requires Precise Location); never stored or sent |

Each permission is optional unless marked otherwise, and decline paths are documented in
[docs/PRIVACY.md](docs/PRIVACY.md#everything-else-the-app-can-see-and-why). The list above is exactly
what `AndroidManifest.xml` declares — `ACCESS_NETWORK_STATE` was removed in the audit response
(P1-5).

<a id="support-matrix"></a>
## Support matrix

Generated from [`app.properties`](app.properties) by `tools/readme-versions.sh`. CI fails when this
block and the build configuration disagree, so the published levels are the ones the APK is actually
built against (audit P4-5). The app is tested by hand on Android 9
through 16.

<!-- versions:start -->
| | |
|---|---|
| Version | 2.0.20 (`versionCode` 74) |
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

Start at the **[documentation index](docs/README.md)**. Every page is cross-linked and technical
notes align with the current codebase.

| Document | Contents |
|---|---|
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Module map, state ownership, intent contract, threading model, where to change what |
| [docs/BUILDING.md](docs/BUILDING.md) | Toolchain, manual compile/dex/sign pipeline, release steps, troubleshooting |
| [docs/RELEASE-2.0.3.md](docs/RELEASE-2.0.3.md) | Historical 2.0.3 baseline release notes and upgrade guidance |
| [docs/TESTING.md](docs/TESTING.md) | What the harness covers, how to run it, what is untested, manual test matrix |
| [docs/PRIVACY.md](docs/PRIVACY.md) | Exactly what is stored, captured and sent — and what can be turned off |
| [docs/ROADMAP.md](docs/ROADMAP.md) | Milestones derived from the internal audits — all complete |

## Contributing & Security

- Contributions are welcome — please read [CONTRIBUTING.md](CONTRIBUTING.md) and [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md), and use the [PR checklist](.github/PULL_REQUEST_TEMPLATE.md).
- See [CHANGELOG.md](CHANGELOG.md) for release notes and [SECURITY.md](SECURITY.md) for security reporting.
- Before changing audio or state code, skim [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md#deliberate-constraints) — several constraints there are intentional.

## License

Licensed under the [Apache License, Version 2.0](LICENSE). See [NOTICE](NOTICE) for attribution; the
provenance of the built-in Auto-EQ profile curves is tracked in `NOTICE` (audit finding P4-6).
