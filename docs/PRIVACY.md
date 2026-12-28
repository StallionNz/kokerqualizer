# Privacy

Kokerqualizer is a local audio tool. It has no backend, no account, no analytics and no advertising
identifier. This page states exactly what is touched, so the claim is checkable against the source
rather than taken on trust.

Related: [Security policy](../SECURITY.md) · [Architecture](ARCHITECTURE.md) · [README permissions](../README.md#permissions-explained)

## Summary

| | |
|---|---|
| Server operated by the project | **None** |
| Telemetry, analytics, crash reporting | **None** — no SDKs of any kind are linked |
| Data sold or shared | **Nothing** |
| Data leaving the device | Only requests to YouTube/Google made by the in-app player and playlist sync, when you use them |
| Data stored | Presets, settings, automation rules, playlists — in private app storage, excluded from backup |
| Account required | No |
| Ads | No |

## What is stored, and where

All of it is `MODE_PRIVATE` `SharedPreferences` JSON, readable only by the app (and by root or a
debug build). `android:allowBackup="false"` means it is **not** included in cloud or adb backups.

| Stored | File | Why |
|---|---|---|
| Equalizer presets, their colours/tags/notes | `kokerqualizer_prefs` → `presets_json` | Your tuning |
| Global DSP settings | `kokerqualizer_prefs` → `settings_json` | Last-used configuration |
| Bluetooth device rules | `kokerqualizer_prefs` → `bt_rules_json` | Auto-start per car/stereo |
| Per-app preset rules | `kokerqualizer_prefs` → `app_rules_json` | Switch presets per music app |
| YouTube playlists, playback state, history, queue | `kokerqualizer_yt_prefs` → `*_json` | Resume and recent tracks |
| Offline music folder URI, playback preferences | `kokerqualizer_local_prefs` → `folder_uri`, `last_track_uri`, `shuffle`, `repeat_one` | Remember the folder you picked via Android's Storage Access Framework (read-only, zero storage permissions) |
| Widget authentication token | `koker_widget_auth_prefs` → `token` | Proves widget broadcasts came from this app ([WidgetActionAuth](../java/com/buddyapps/kokerqualizer/WidgetActionAuth.java)) |
| Measurement history | `kokerqualizer_measure_prefs` → `history_json` | Last five applied measurements: preset id/name, the preset active before measuring, cut/boost summary and time. No audio. Rows are reconciled with the preset library when shown, so a rename is picked up and a deleted preset's row is removed ([MeasurementHistory](../java/com/buddyapps/kokerqualizer/MeasurementHistory.java)) |

Bluetooth **MAC addresses** are stored in the rules so the app can recognise your car. Downloads
backups deliberately omit raw MACs (2.0.2 changelog). Deleting app data or uninstalling removes
everything listed above.

Diagnostics never touch the disk or the network. [`KokerLog`](../java/com/buddyapps/kokerqualizer/KokerLog.java)
(audit P2-1) keeps at most 40 recent recoverable errors — a tag, a short
message and an exception class — in RAM for the life of the process, so the Audio Health Check can
show why an effect failed. It is cleared when the process dies, is not exported, and is never sent
anywhere. `Logcat` output is emitted only when the system log level or the debug flag allows it.

<a id="microphone--audio-capture"></a>
## Microphone / audio capture

`RECORD_AUDIO` has exactly two uses, both on-device:

1. **Visualiser** — Android's `Visualizer` API delivers a derived waveform/FFT of the current output
   mix. The app does not receive raw samples from it and does not buffer or transmit what it gets.
2. **Mic Measurement Assistant** — when you start a measurement, the app plays six seconds of pink
   noise through the current output and records the microphone through `AudioRecord` to compute a
   correction curve. The PCM samples live in memory for the duration of the run (a few hundred
   kilobytes of FFT frames), are reduced to ten band levels, and are released when the run ends.
   Nothing is written to a file, to preferences, to another app or to the network. The result is
   shown on screen; saving it stores only the resulting preset gains, never the audio. Creating the
   preset also adds one small history entry (preset id and name, the preset that was active before
   measuring, the cut/boost summary and a timestamp) so the result can be reloaded and compared A/B;
   that entry contains no audio and can be deleted from the panel.

Implementation: [`MeasurementAnalyzer`](../java/com/buddyapps/kokerqualizer/MeasurementAnalyzer.java)
and [`MicMeasurementSession`](../java/com/buddyapps/kokerqualizer/MicMeasurementSession.java),
described in [Architecture](ARCHITECTURE.md#measurement-assistant). The measurement is stopped on
`onPause`, on leaving the panel and on `onDestroy`, and the previous EQ on/off state is restored.

The permission is optional: decline it and the app works, the visualisers stay flat and the
measurement panel explains what it needs. Capture is paused while the spectrum is hidden and
never started while the screen is off; a default-off **Low power: reduce visuals while screen is
off/hidden** setting also stops a running capture when the screen turns off and resumes it when
the screen returns.

## Network

The app makes network requests in exactly two situations, both user-initiated or user-configured:

1. **In-app YouTube player** — a `WebView` loads YouTube/Google pages over HTTPS. Those pages are
   third parties; Google's own privacy policy applies to them.
2. **Playlist sync** — the app fetches the public playlist pages you added, over HTTPS, to read track
   lists. These requests carry **only the WebView cookies for the exact host being fetched**
   (audit P1-4 closed), so a sync never forwards another site's session.

There is no other endpoint. The app does not call a server owned by the project, does not phone home on
start, and does not sync presets anywhere.

`INTERNET` is the only network permission declared. `ACCESS_NETWORK_STATE` was removed after
audit P1-5, because nothing in the app ever read connectivity state.

## Cookies

YouTube sign-in state lives in Android's standard `WebView` `CookieManager`, on-device only. Signing
out of YouTube inside the player, or clearing app data, removes it. Nothing copies those cookies off
the device.

Cookies are written to disk on lifecycle boundaries only (activity pause/stop, app shutdown), not on
every page load, after audit P1-4.

<a id="everything-else-the-app-can-see-and-why"></a>
## Everything else the app can see, and why

| Capability | Why it exists | Can you turn it off |
|---|---|---|
| Notification access | Read the current media session for Now Playing / skip controls | Yes — permission never granted |
| Bluetooth | List paired car stereos for automation | Yes |
| Location (coarse + fine) | GPS speed pill and speed-linked highway boost in Car Mode | Yes; Car Mode works without it |
| Display over other apps | Floating 3D orb | Yes |
| Ignore battery optimizations | Keep DSP alive in the background | Yes |
| Boot completed | Restore the effect after reboot | Yes — no automation set, no action |
| Proximity sensor | Hand-wave track skip & cover-and-hold play/pause | Yes — off by default, no permission needed |
| Accelerometer | Shake phone to skip to next track | Yes — off by default, no permission needed |

Location is the one worth calling out: it is used for speed only (GPS Highway Boost at `>= 70 km/h` and Speed-sensitive EQ across `30–110 km/h`), requires Precise Location (`ACCESS_FINE_LOCATION`) on Android 12+, is never stored or sent anywhere,
and only runs while Car Mode is open ([`CarExtrasHelper`](../java/com/buddyapps/kokerqualizer/CarExtrasHelper.java)).

The hand-wave and shake gestures read only local proximity/accelerometer events while Kokerqualizer
or Car Mode is on screen; no sensor data is stored or sent.

## Exports and sharing

- **JSON backup / share** writes presets to a file you pick (typically `Downloads/Kokerqualizer/`) or
  hands them to another app via the share sheet. That file leaves the app's sandbox and is no longer
  protected by `MODE_PRIVATE` — treat it as public once exported.
- **Share codes** (`KOKER1:…` / `KOKER2:…`) encode a preset (including 15-band and parametric EQ settings) into a string. Anyone you send it to gets the preset; nothing else travels with it.

## Children and sensitive data

The app collects no personal data, has no accounts, no messaging and no user-generated content, so no
special category data is processed. Nothing here is directed at children.

## Changes to this policy

Material changes will be stated in [CHANGELOG.md](../CHANGELOG.md) under the release that makes them,
and this page is versioned with the source. If the app ever adds telemetry, a backend or an ad SDK,
this document and the "zero trackers" claim in [README.md](../README.md) change in the same commit.

## Contact

Security issues: [SECURITY.md](../SECURITY.md) (private advisory, not a public issue).
General privacy questions: open an issue using the repository's issue templates.
