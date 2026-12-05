# Architecture

How Kokerqualizer is put together: what the pieces are, who owns state, who talks to whom, and
where the seams are. Read this before changing anything that touches audio.

| | |
|---|---|
| Package | `com.buddyapps.kokerqualizer` |
| Language | Java 8, Android Framework only — no AndroidX, no third-party SDKs, no Gradle |
| Process | Single process, single task |
| Source size | 52 files, 17,462 lines in `java/` |
| Status | Living document; last verified against the 2.0.3 working tree (2026-12-04) |

Related: [Building](BUILDING.md) · [Testing](TESTING.md) · [Audit](AUDIT-2026-12-04.md) · [Roadmap](ROADMAP.md)

## The one-paragraph version

A `MainActivity` deck edits a `Settings` model held by `EqStore`. Changes are pushed into `EqEngine`,
which configures a `DynamicsProcessing` audio effect on the active audio session (falling back to
platform `Equalizer`/`BassBoost`/`Virtualizer` when `DynamicsProcessing` is unavailable). `EqService`
runs in the foreground to keep that effect alive, and rebroadcasts a coalesced state intent that the
home-screen widgets, Quick Settings tile and notification listen to. Everything optional — the
floating orb, Car Mode, YouTube playback, Bluetooth automation — hangs off that same spine.

## Layers

```
  Entry points          MainActivity · CarModeActivity · EqTileService · Widgets
                        KokerMediaListenerService · BluetoothAndBootReceiver
                              │
  UI controllers        Main{Navigation,YouTube,KnobRack,BottomBar}Controller
                        MainUndo/Backup/PermissionController · MainDialogsHelper
                        DrawerPanels facade → Preset / RoutingAndSettings / AudioTools / YouTube
                              │
  State                 EqStore (presets, settings, rules) · YouTubeStore · WidgetActionAuth
                              │
  Audio                 EqEngine (DynamicsProcessing + fallbacks, Visualizer capture)
                              │
  Runtime               EqService (foreground mediaPlayback, state broadcast, timers)
```

The dependency rule is one-way: **entry points → controllers → state → engine**. Nothing below
`EqService` knows about a `View`; nothing in `EqEngine` knows about `SharedPreferences`.

## Component reference

### Entry points

| File | Lines | Responsibility |
|---|---|---|
| `MainActivity.java` | 626 | Launcher activity, deck view wiring and controller composition root, orb/service glue |
| `CarModeActivity.java` | 855 | Full-screen car dash: preset tiles, Now Playing, GPS speed, night dim |
| `EqService.java` | 553 | Foreground service; owns DSP lifecycle, state broadcast, BT/app automation |
| `KokerMediaListenerService.java` | 243 | Notification listener; discovers and controls media sessions |
| `BluetoothAndBootReceiver.java` | 89 | Exported receiver for protected boot + BT ACL/A2DP broadcasts only |
| `KokerWidgetProvider.java` | 119 | 4×2 home widget |
| `KokerMiniWidgetProvider.java` | 84 | 1×1 orb widget |
| `EqTileService.java` | 46 | Quick Settings tile |

### UI controllers

| File | Lines | Responsibility |
|---|---|---|
| `MainYouTubeController.java` | 693 | Player card, sync scheduler, Car/Orb `RemoteBridge` |
| `MainKnobRackController.java` | 440 | Six rotary knobs, DSP toggles, limiter/bass/reverb selectors |
| `MainNavigationController.java` | 283 | Drawer and sub-panel overlay |
| `MainBottomBarController.java` | 161 | Sticky thumb bar (Power, A/B, Presets, Car) and the bass pulse strip |
| `MainHeaderController.java` | 143 | Drawer button, wordmark, orb pill, DSP status pill, shutdown pill |
| `MainVisualizerController.java` | 230 | Spectrum card, mode pills, mic hint, telemetry strip, reactive glow |
| `MainMorphPadController.java` | 146 | 2D morph pad, snapshot-based drag math, preset-change reset |
| `MainEqDeckController.java` | 345 | EQ deck toolbar (band mode, car sub, view, brush, smooth, tilt/morph/zen/highway/lock, undo/redo, flat), deck listener and per-gesture undo |
| `MainPresetBarController.java` | 181 | Active-preset banner (colour, name swipe-to-cycle, favourite, Save As) and the chip strip |
| `MainTiltController.java` | 150 | Bass/Treble quick-tilt card, per-drag undo entry and Preset Lock guard |
| `MainUndoController.java` | 89 | Undo/redo stacks and the per-gesture drag snapshot |
| `MainPermissionController.java` | 106 | Just-in-time permission prompts, rationale dialogs, settings deep link |
| `MainBackupController.java` | 135 | Preset backup export/import and the SAF result plumbing |
| `DrawerPanels.java` | 250 | Facade and shared helper kit for the panels below |
| `RoutingAndSettingsPanels.java` | 745 | BT / wired / per-app automation, Audio Health, settings |
| `PresetPanels.java` | 494 | Preset library, Auto-EQ directory, preset dialogs |
| `AudioToolsPanels.java` | 867 | Sound test suite, 7-step calibration wizard, mic measurement panel |
| `YouTubeDrawerPanel.java` | 329 | Playlist manager, track browser, queue, history |
| `MainDialogsHelper.java` | 155 | Fine tune, A/B slot picker, sleep timer dialogs |

### Custom views

`EqDeckView` (701) draws the sliders/spline deck, `VisualizerView` (396) the spectrum/wave/VU,
`RotaryKnobView` (345) the knobs, `SoundMorphPadView` (209) the X/Y pad, `BubbleOrbView` (372) the
orb, and `UiStyle` (155) holds shared paints/colours. The rendering rule is **no allocation inside
`onDraw`** — cache `Paint`, `Path`, `Shader` and rebuild only on size or colour change.

`EqDeckView` is also an accessibility host: `BandNodeProvider` exposes every band as a virtual
`SeekBar`-style node with its frequency, current gain, the −18..+18 dB range and 0.5 dB scroll steps
([audit P3-1](AUDIT-2026-12-04.md#p3-1)). Accessibility changes call the same listener as a drag, so
undo, dirty-preset handling and the DSP path do not fork.

### Floating orb

`BubbleOverlayManager` (450) owns the `WindowManager` overlay: drag, edge snap, dismiss, landscape
tuck, idle fade. `BubblePopupController` (501) builds the mini-mixer card the orb expands into. The
overlay is an independent window, so it must be removed explicitly on shutdown — nothing else will
do it.

### YouTube subsystem

| File | Lines | Responsibility |
|---|---|---|
| `YouTubePlayerView.java` | 706 | `WebView` player, HTTPS host allowlist, `KokerYT` JS bridge, embed fallback |
| `YouTubePlaylistSync.java` | 359 | Fetches playlist pages over HTTPS and parses track lists |
| `YouTubeStore.java` | 363 | Playlists, playback state, history, play-next queue (capped at 50) |

Playback is a `WebView`, not `MediaPlayer`, which is why the player is a view and not a service:
"background playback" here means "the activity is still alive". Do not add a media playback service
on top of it without redesigning this.

<a id="core"></a>
### Core

| File | Lines | Responsibility |
|---|---|---|
| `EqStore.java` | 1,427 | Model (`EqPreset`, `Settings`), JSON persistence, import/export, pure DSP + helpers |
| `EqEngine.java` | 803 | Effect chain, band mapping, effect apply, `Visualizer` capture |
| `KokerWork.java` | 60 | One process-wide background dispatcher, stopped with `EqService` |
| `KokerLog.java` | 118 | Failure funnel: 40-entry ring buffer of swallowed errors for the Health Check |
| `KokerStatus.java` | 184 | One in-app status banner per activity; Toast only when no activity exists |
| `MeasurementAnalyzer.java` | 441 | Pure measurement DSP: Hann window, radix-2 FFT, band response, safe correction, limits |
| `MicMeasurementSession.java` | 273 | Plays pink noise and records the microphone for the measurement assistant |
| `MeasurementHistory.java` | 128 | Last five applied measurements and their before-preset, for Load and A/B |
| `AutoEqCatalog.java` | 210 | Built-in device profiles, `KOKER1:` share-code codec |
| `SleepTimerManager.java` | 223 | 15/30/60 min and end-of-track, 5 s fade, persisted deadline |
| `SoundTestEngine.java` | 162 | Tone and noise generation for tests and calibration |
| `CarExtrasHelper.java` | 143 | TTS announcements and GPS speed → highway boost |
| `WidgetActionAuth.java` | 43 | Private persistent token authenticating widget broadcasts |

`EqStore` also exports the pure functions the test harness exercises: `clamp`, `firstCodePoint`,
`resample10To15`, `resample15To10`, `to5Bands`, `apply5BandChange`, `smoothBands`,
`limiterCeilingLabel`, `bassStyleName`, `reverbName`, and — since [audit P2-8](AUDIT-2026-12-04.md#p2-8)
— the whole gain curve: `computeEffectiveGains`, `peakGainDb`, `autoGainCompDb`,
`interpolateGainAt`, `resampleGains`. **These are the model for how to make DSP logic testable** — no
Android objects, static, total (handles `null`, `NaN` and empty arrays) — see
[Testing](TESTING.md).

<a id="measurement-assistant"></a>
### Measurement assistant

The Mic Measurement Assistant is the one subsystem that captures raw audio rather than a
derived visualiser stream. It is split along the same testability line:

- **`MeasurementAnalyzer`** has no `android.*` imports. It windows each 2048-sample frame, runs an
  in-place radix-2 FFT, averages the power spectrum into one-third-octave bands, normalises the
  response to the 80 Hz–8 kHz average, and turns it into a correction curve through a **1 dB
deadband → 3-tap smoothing → trust window (50 Hz–14 kHz) → ±6 dB cap → cut-only option → 6 dB total
  boost budget → 0.5 dB rounding** chain. The defaults are conservative on purpose: a phone
  microphone's own response is part of the measurement, so inverting it at full strength would
  correct the mic as much as the speaker.
- **`MicMeasurementSession`** owns the audio. Playback gets its own writer thread because a blocking
  `AudioTrack.write()` would otherwise stall the recording loop and overrun the mic buffer; capture
  runs on `koker-measure` at audio priority, skips the first 10 frames while AGC settles, and
  analyses up to 120 frames over six seconds. It reports progress on the main thread, never
  delivers a result after a cancel, and releases both objects in `finally`.
- **`AudioToolsPanels.buildMeasurementPanel`** is presentation only. It starts the session through
  `DrawerPanels.Host`, renders the suggested per-band gains, and creates a **new** `Measured HH:mm`
  preset instead of overwriting the current one. The panel's "bypass the EQ while measuring" switch
  is honoured by `MainActivity`, which turns `eqEnabled` off for the run (releasing the effect) and
  restores it on result, error, cancel, `onPause` and `onDestroy` — a bypassed EQ is never left
  behind.

`AudioToolsPanels` also renders the saved history: the last five applied measurements, newest first,
with **Load** and **A/B** actions. Recording happens only when the user creates the measured preset;
the entry stores the preset id, its name, the id of the preset that was active before measuring, the
cut/boost summary and a timestamp — never audio. **A/B** activates the measured preset and puts the
previous one in the stored comparison slot, so the deck's existing A/B/C control is the comparison;
if that earlier preset has since been deleted, the entry falls back to comparing against flat.
`MeasurementHistory.sync()` reconciles the stored rows with the live library whenever the panel is
built: a renamed preset's row takes its current name, a row whose measured preset is gone is dropped
entirely, and a dangling "before" id is cleared — so the history never points at something the
library no longer has.

The result is explicitly a **coarse** correction: speaker, room and microphone are summed in one
recording, the absolute level is unknown, mono capture hides stereo placement, and OEM microphone
processing (automatic gain or noise suppression) can alter the capture. The session asks for the
plain `MIC` source and the UI plus [Privacy](PRIVACY.md#microphone--audio-capture) state the limits
rather than presenting the result as calibrated.

## State and storage

Six private preference files, all `MODE_PRIVATE`, all excluded from backup
(`android:allowBackup="false"`):

| File | Keys | Owner |
|---|---|---|
| `kokerqualizer_prefs` | `presets_json`, `bt_rules_json`, `app_rules_json`, `settings_json`, `neon_green_v1` | `EqStore` |
| `kokerqualizer_yt_prefs` | `playlists_json`, `yt_state_json`, `yt_history_json`, `yt_queue_json` | `YouTubeStore` |
| `koker_widget_auth_prefs` | `token` | `WidgetActionAuth` |
| `kokerqualizer_sleep_prefs` | sleep deadline and end-of-track mode | `SleepTimerManager` |
| `kokerqualizer_permission_prefs` | flags recording that a permission rationale was already shown | `MainPermissionController`, `CarModeActivity` |
| `kokerqualizer_measure_prefs` | `history_json` (last five applied measurements) | `MeasurementHistory` |

Values are JSON blobs, not individual preference keys — one blob per concept, so a preset and its
metadata are written atomically together. The trade-off is that every save re-serialises the whole
collection; see [audit P0-5](AUDIT-2026-12-04.md#p0-5).

**`Settings` is copy-on-write** ([audit P2-3](AUDIT-2026-12-04.md#p2-3)). The store never exposes its
live instance: readers get a snapshot, and writes go through
`updateSettings(SettingsChange)`, which copies, mutates and swaps the volatile reference under the
store lock before persisting. A new field just needs a line in `copy()`, `toJson()` and `fromJson()`;
it is then safe by construction, and the engine still applies exactly one state per pass.

## Intents and the state contract

`EqService` defines its whole external API as string actions:

| Action | Sent by |
|---|---|
| `…START`, `…REFRESH` | Activity, tile, widgets |
| `…TOGGLE_POWER`, `…PREV_PRESET`, `…NEXT_PRESET` | Tile, widgets, notification |
| `…BT_CONNECTED`, `…BT_DISCONNECTED` | `BluetoothAndBootReceiver` (extras `bt_address`, `bt_name`) |
| `OPEN/CLOSE_AUDIO_EFFECT_CONTROL_SESSION` | Received by `EqService`'s runtime receiver, not the manifest |
| `…STATE_CHANGED` | `EqService`, broadcast to widgets/tile/activity |
| `…APP_SHUTDOWN` | Shutdown path, orb, Car Mode |

`STATE_CHANGED` is **coalesced over 180 ms** so a drag does not flood the widgets. Any new consumer of
app state should listen to that broadcast rather than polling `EqStore`, and any new *producer* of
state should go through the same coalescer.

## Threading model

| Work | Thread | Notes |
|---|---|---|
| UI, view wiring, engine configuration | Main | `applyCurrent()` runs here, from one settings snapshot |
| Pointer-drag DSP updates | Main, coalesced to ~32 ms | [audit P0-4](AUDIT-2026-12-04.md#p0-4) |
| `EqStore.save()` | `koker-store-writer` (single background thread) | dirty/queued handshake, [audit P0-5](AUDIT-2026-12-04.md#p0-5) |
| Playlist sync, SAF import/export, car-rule saves | `koker-io` via `KokerWork` | one dispatcher, stopped by `EqService.onDestroy()`, [P5-4](AUDIT-2026-12-04.md#p5-4) |
| Sleep timer ticks | Main `Handler` | deadline persisted and restored after process death, [P0-3](AUDIT-2026-12-04.md#p0-3) |
| Tone/noise generation | `KokerSoundTest` | real-time loop, deliberately not queued in `KokerWork` |
| Measurement playback and capture | `koker-measure-out`, `koker-measure` | real-time audio; stopped on `onPause`, terminal state restored before the result is shown |

Concurrency correctness rests on four mechanisms: a per-pass `Settings` snapshot for every engine
read ([P2-3](AUDIT-2026-12-04.md#p2-3), read side), `volatile` fields for
`YouTubePlayerView.activeRemoteBridge` and `SleepTimerManager.listener`, generation counters for
playlist-sync cancellation, and a lock around the Bluetooth debounce state in `EqService`. The write
side of `Settings` is still a shared mutable instance mutated in place — the remaining half of P2-3.

## Lifecycle

```
App start → MainActivity → startForegroundService(START) → EqService.ensureForeground()
        → EqEngine.attach(session) → applyCurrent() → STATE_CHANGED
BT/boot → BluetoothAndBootReceiver → START + extras → EqService
Shutdown (⏻) → APP_SHUTDOWN → release effect, hide orb, drop notification, exit
```

`ensureForeground()` is called on **every** start path before any audio work — keep it that way,
because starting work first is an ANR on API 26+ and a crash when targeting 34+.
`onStartCommand` returns `START_STICKY` guarded by a `fgOk` flag so a sticky restart that cannot
become foreground does not spin.

<a id="deliberate-constraints"></a>
## Deliberate constraints

Do not "fix" these without understanding the cost:

1. **No Gradle, no AndroidX, no third-party libraries.** The build is `aapt2` + `javac` + `d8` +
   `apksigner`, and the only imports outside `java.*` / `android.*` are `org.json` and
   `org.xmlpull.v1` — both bundled in `android.jar` by the platform, not dependencies. See
   [Building](BUILDING.md). This is why the APK is small and why CI must be hand-written.
2. **Manual configuration handling.** Both activities declare
   `configChanges="orientation|screenSize|keyboardHidden"` and re-layout themselves
   ([audit P5-3](AUDIT-2026-12-04.md#p5-3)). Cheap for canvas work, expensive for testing.
3. **Everything is one process.** Widgets, tile, orb, car mode and the service share memory, so
   mutable statics are visible everywhere — which is also why [audit P2-3](AUDIT-2026-12-04.md#p2-3)
   matters.
4. **Copy lives in resources.** `res/values/strings.xml` (218 entries) covers the app shell, the
   widgets, the notification channel, every dialog, Car Mode, the measurement panel, the drawer
   search hints, the panel body copy (empty states, permission prompts, calibration guide) and every
   status message ([audit P3-4](AUDIT-2026-12-04.md#p3-4)). Only numeric pill labels, switch and
   field labels, data values and format fragments stay inline, so reviewing copy means reading one
   file.
5. **Graceful degradation by swallowing.** The catch-and-ignore blocks are why the app survives
   hostile OEM audio stacks. The engine, store and sleep-timer paths now report through
   [`KokerLog`](ARCHITECTURE.md#core) — a 40-entry ring buffer the Audio Health Check can show
   ([audit P2-1](AUDIT-2026-12-04.md#p2-1)). Add new sites to it; never delete the catches.

## Where to make a change

| You want to… | Start in | Rules |
|---|---|---|
| Add a DSP control | `EqStore.computeEffectiveGains()` → `EqEngine.applyCurrent()` → `MainKnobRackController` | Do the arithmetic in the pure function and add a harness case; `applyCurrent()` is only effect plumbing |
| Add a preset field | `EqStore.EqPreset`, its JSON, `copy()`, import/export | Bump `formatVersion`; default missing keys on read |
| Add a widget button | Provider + `widget_koker.xml` | Must pass `WidgetActionAuth`; ≥48 dp target |
| Add automation | `EqService` + `BluetoothAndBootReceiver` | Guard every extra; no new exported receiver without a permission |
| Touch the player | `YouTubePlayerView` / `MainYouTubeController` | Keep the HTTPS host allowlist and file/content access off |
| Change measurement analysis | `MeasurementAnalyzer` (pure) → harness case → `MicMeasurementSession` | No `android.*` in the analyzer; keep the trust window, deadband and boost budget |

## See also

- [Audit](AUDIT-2026-12-04.md) — the known weaknesses of the design above, with IDs
- [Building](BUILDING.md) · [Testing](TESTING.md) · [Roadmap](ROADMAP.md)
- [Privacy](PRIVACY.md) — what each subsystem touches at runtime
- [Contributing](../CONTRIBUTING.md) — coding rules that apply inside these files
