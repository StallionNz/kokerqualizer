# Security Policy

This is the security policy for Kokerqualizer. The complete data inventory — what is stored, what is
captured, what leaves the device — lives in **[docs/PRIVACY.md](docs/PRIVACY.md)**. Internal audit
records are kept locally and excluded from GitHub.

## Reporting a Vulnerability

If you discover a security issue, please report it privately to the repository maintainer via GitHub
Security Advisories rather than opening a public issue. Include clear reproduction steps and affected
Android version.

Please include the Kokerqualizer version from **Settings → About** (or the APK filename), since the
supported-version table below determines whether a fix will be backported.

## Supported Versions

| Version | Supported |
|---|---|
| 2.0.x | Yes |
| 1.x | No — please update to the latest release |

## Scope Notes for Reporters

The following are *known and documented* behaviours, not vulnerabilities. Report them only if you
believe the description is inaccurate:

- **Notification access** is used to read the active media session for Now Playing / skip controls,
  and on shutdown the app pauses those sessions explicitly. It does **not** steal audio focus; the
  old focus trick was removed in the audit response (P1-2).
- **`RECORD_AUDIO`** feeds Android's `Visualizer` for on-screen meters and the Mic Measurement
  Assistant, which records pink-noise response in memory only; audio is never written to
  disk or transmitted.
- **Widget receivers are exported** (the launcher requires it) and are authenticated with a private
  random token — see `WidgetActionAuth.java`.
- **`BluetoothAndBootReceiver` is exported** so the platform can deliver `BOOT_COMPLETED` and the
  Bluetooth ACL/A2DP broadcasts. It declares *only* those protected actions. On Android 15+
  (`targetSdk=36`), `BOOT_COMPLETED` skips starting a `mediaPlayback` foreground service and refreshes
  widget/tile state cleanly instead. Audio-effect session open/close is registered at runtime by
  `EqService`, and that receiver has to stay exported so music apps can reach it. Open and close
  broadcasts are gated by `AudioSessionGate` (including API 28–30 legacy close verification);
  `VOLUME_CHANGED_ACTION` is registered on a separate `RECEIVER_NOT_EXPORTED` receiver.
- **In-app YouTube `KokerYT` JS bridge** requires both a top-level YouTube document origin and a
  per-instance random token injected only into the main frame. External `intent:` navigations strip
  explicit components, selectors, packages, grant flags, and arbitrary extras (allowing safe
  `http`/`https` `ACTION_VIEW` targets only).
- **Offline Local Music** uses Android's Storage Access Framework (`ACTION_OPEN_DOCUMENT_TREE`) with
  zero broad storage permissions.

## Privacy & Local-Only Design

- **No telemetry or tracking**: Kokerqualizer collects zero analytics, crash telemetry, or advertising identifiers.
- **Audio capture (`RECORD_AUDIO`)**: Used solely in real time via Android's `Visualizer` API to render on-screen Spectrum, Wave, and VU meters. Audio is never recorded, stored, or transmitted.
- **YouTube WebView cookies**: Stored locally inside Android's standard `WebView` `CookieManager` on your device only.
- **Settings & Presets**: Stored locally in private `SharedPreferences`, excluded from Android backup, and exported only when you explicitly tap Export or Share.
- **Location**: Used only while Car Mode is open, for speed display and speed-linked boost; never stored and never transmitted.

Full per-permission detail, including what happens when you decline each one, is in
[docs/PRIVACY.md](docs/PRIVACY.md).

## Dependency Surface

There are no third-party dependencies: no SDKs, no analytics, no ad libraries, no Gradle plugins.
The only code that runs in the app is this repository's own Java plus the Android Framework. That is
intentional and is worth defending in review — see the constraints section of
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md#deliberate-constraints).


## Certificate fingerprint

Verify downloads with `apksigner verify --print-certs`. Release certificate (`CN=Buddy apps`, same key as v2.0.3 and v2.0.19) SHA-256 fingerprint: `4c0742fb43f23cbada9f137f311eb84f29ba31a26362b4d0eb660f8088f68486`. Note v2.0.18 was signed with a different CI debug key.
