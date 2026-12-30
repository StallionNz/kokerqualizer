# Changelog

All notable changes to **Kokerqualizer** are documented in this file.

## [Unreleased]

### Audit batch 10 (2026-12-31)
- F-Droid/fastlane metadata (`fastlane/metadata/android/en-US/`): title, short/full description and per-version changelog for versionCode 74, within F-Droid length limits, so the app can be listed/submitted without inventing store copy later. No code, version or signing change; screenshots still come from `docs/screenshots/`.

### Audit batch 9 (2026-12-31)
- Android Lint: `MissingPermission` is now blocking alongside `NewApi` in `tools/lint.sh`; the synthetic self-test carries one violation of each check and fails unless both are reported, so neither guard can silently analyse nothing.
- MissingPermission triage: explicit call-site permission checks (location, microphone re-check in the measurement thread, notifications, Bluetooth connect) so revocation between an earlier check and the call is handled, not just caught.
- `tools/secret-scan.sh` now runs at the start of every `build-apk.sh` build (so CI blocks on a secret shape; `KOKER_SKIP_SECRET_SCAN=1` opts out locally), and its self-test uses a private temp file instead of a fixed `/tmp` name.

## [2.0.20] — 2026-12-30 (versionCode 74)

Audit batches 5–8. Signed with CN=Buddy apps key same as v2.0.3/v2.0.19, updates in place from those. v2.0.18 debug-signed users: export presets, uninstall, install.

### Audit batch 8 (2026-12-30)
- AutoEq paste-import UI wired: import button at the top of the AutoEq panel, dialog with optional preset name, clipboard prefill for ParametricEQ/GraphicEQ text, applies and activates the imported preset; failure keeps the current preset.
- Daylight literal sweep (safe parts): preset neon accents are darkened to WCAG AA on the light shell (`EqStore.readableAccent`, dark shells unchanged), UiStyle tracks the current theme, hardcoded muted-grey pill accents replaced with the theme token. Canvas/visualizer panels still keep dark colours by design; on-device screenshot pass still recommended.

### Audit batch 7 — features (2026-12-30)
- Daylight light theme (theme 7): light shell palette with WCAG AA text/accent on white cards; visualizer/knob canvases keep dark panels. Existing themes and saved settings unchanged.
- AutoEq import parser (`AutoEqCatalog.parseAutoEqProfile`): pasted ParametricEQ.txt filters (sampled with the true RBJ bell response at the 10 ISO centres), GraphicEQ and plain CSV points (log-frequency interpolated), preamp support, gain clamping and input caps. UI paste flow to follow.
- i18n: theme card title/active-theme and AutoEq import strings in English + Afrikaans.

### Audit batch 6 — DSP (2026-12-30)
- Parametric EQ bells now use the true RBJ peaking-biquad magnitude response with standard Q (`EqMath.peakingBellGainDb`, 48 kHz reference) instead of a Lorentzian approximation; PostEq span bracketing uses the RBJ half-gain bandwidth. Audible: bells are exact at the centre, a little wider near it, and cleaner in distant bands.
- MBC makeup gain is trimmed to half the gain reduction expected at a -12 dBFS reference (never above the previous linear makeup; full punch unchanged), and the gain budget now accounts for the actual trimmed makeup. Audible: low punch settings lift quiet passages less and load the limiter less.
- SoundTest runs at the device's native output sample rate (`PROPERTY_OUTPUT_SAMPLE_RATE`, 48 kHz fallback) instead of forcing 44.1 kHz through the platform resampler.

### Audit batch 5 (2026-12-30)
- `tools/secret-scan.sh`: tracked-file secret-pattern scan (private keys, common token shapes) with synthetic self-test proving the guard catches a planted shape; fixed grep pattern starting with `-` being parsed as an option.
- Widget action token compared in constant time (`MessageDigest.isEqual`) instead of `String.equals`.

## [2.0.19] — 2026-12-29 (versionCode 73)

Full-repository audit batches 1–4 (2026-12-29). Signed with the `CN=Buddy apps` release key (certificate SHA-256 `4c0742fb43f23cbada9f137f311eb84f29ba31a26362b4d0eb660f8088f68486`), the same key as v2.0.3, so v2.0.3 updates in place. v2.0.18 was signed with a CI debug key, so v2.0.18 users must export presets, uninstall, then install v2.0.19.

### Audit batch 1 (2026-12-29)
- WebView navigation restricted to http/https/intent allowlist (tel/sms/market schemes no longer launched); YouTube URLs logged host-only via `KokerLog`.
- `build-apk.sh --release` hard-fails without a release keystore (no silent debug-signed release) and validates version/SDK values; README/SECURITY/TESTING/BUILDING corrections; widget text sizes in sp; unused imports and archives cleaned up.

### Audit batch 4 (2026-12-29)
- EqStore split (safe part): pure DSP curve math (clamp, peak, gain budget, auto-gain trim, log-frequency interpolation/resampling) extracted to `EqMath`; EqStore delegates keep the public API. Direct EqMath unit tests added.
- RTL: `supportsRtl=true`; asymmetric paddings converted to start/end-relative (rest were already symmetric or relative).
- i18n: spatial contour labels moved to string resources with plurals; Afrikaans (`values-af`) translations for permission, dialog and spatial strings. Untranslated strings fall back to English.
- Honest naming: crossfeed / stereo width / vocal sliders renamed to EQ contours (width: EQ + virtualizer) — the global effect session cannot do true L/R crossfeed or mid/side. Preference keys unchanged, so saved presets load as before. Mono was already labelled "Center".
- Emulator smoke test script (`tools/emulator-smoke.sh`) + CI wiring doc; light-theme decision prep doc (not implemented, awaiting pick).

### Audit batch 3 (2026-12-29)
- Gain budget caps peak+preamp+MBC makeup stack at +12 dB; limiter post-gain removed (audible: extreme presets quieter, ceiling honest).
- Fallback Equalizer folds preamp/trim/budget into bands, disables BassBoost/Virtualizer/Reverb (no limiter), status shows limited.
- Multi-session stack (most recent open wins, close falls back), hasControl rebuild.
- Pills 48dp touch targets. Android Lint config + release workflow (tag/version, cert verify, attestation).

### Audit batch 2 (2026-12-29)
- Backup import caps (500 presets / 200 Bluetooth rules / 500 per-app rules), import preview discloses automation a backup would enable (boot, overlay, Bluetooth volume/car), full-export warning that Bluetooth MAC addresses are included, YouTube playlist sync capped at 500 tracks.
- Accessibility: content descriptions on previously unlabelled SeekBars; power glyph (tofu on some fonts) replaced with text.
- SoundTest: partial AudioTrack writes are completed instead of dropped; hard clamp replaced with a soft-knee limiter. Rotary knob gradient cache key includes dial geometry.

## [2.0.18] — 2026-12-28 (versionCode 72)

### Full-Repository Hardening & 110-Finding Audit Sweep
- **DSP, Measurement & Engine Accuracy:** `EqEngine` now allocates an 11-band dynamic `PostEq` stage in `DynamicsProcessing` so narrow high-Q Parametric EQ bells/notches act accurately between fixed `PreEq` centers; `EqStore.computeEffectiveGains` runs Sub-Sonic Filter, Door-Rattle High-Pass Crossover, and Per-Band Solo *after* additive Bass/Loudness/Highway/Speed boosts; `MeasurementAnalyzer` integrates fractional-bin 1/3-octave band power (eliminating a ~21.3 dB pink-noise tilt) and masks untrusted bands before 3-tap smoothing; Crossfeed no longer activates a dry `Virtualizer`; `PresetReverb` logs failures and falls back to output-mix session `0`; `MicMeasurementSession` restores EQ state on audio-focus loss (`ERROR_FOCUS`), guards callbacks by run generation, stops `AudioTrack` before joining/releasing, and supports `AudioSource.UNPROCESSED` + 48 kHz fallback.
- **Android 15/16 (`targetSdk=36`), Routing & Concurrency:** handles Android 15+ `BOOT_COMPLETED` `mediaPlayback` FGS restrictions cleanly without leaving false-ON widget/tile state; closes API 28–30 forged `ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION` detach via 2-arg `AudioSessionGate.onClose`; queries active routed media devices (`getAudioDevicesForAttributes` / active playback configs) for USB-C, Wired, Bluetooth, and Speaker auto-profiles; cancels `outputRouteHandler` on service teardown; hardens `SleepTimerManager` (`commit()` before shutdown, Doze `AlarmManager` wakeup, player stop before `releaseDsp()`, fallback gain fade) and `SoundTestEngine` (transient focus pause/resume, continuous-phase clickless fade); releases `LocalMusicPlayer` session lock on pause so in-app YouTube stays equalized in `HOOK_DUAL`.
- **YouTube, Offline Music, Backup & Preset Integrity:** YouTube playlist sync reads cookies on the main thread, follows continuation pages, preserves locally `🔖 Save`d tracks, re-anchors `currentIndex` by `videoId`, and never clobbers large playlists with 15-item RSS feeds; `YouTubePlayerView` recovers from `onRenderProcessGone` without process death, enforces a per-instance top-frame `KokerYT` token, and restores visibility on `stopAndReset`; full backup restore updates edited built-in presets (`car_bass`, etc.) in place, `KOKER1:`/`KOKER2:` share codes round-trip all v2.0.18 fields, `EqStore.saveNow`/`exportAllJson` encode snapshots outside the store monitor with `flushSync()` on `onStop`, and `DrawerPanels` exports Downloads backups off the UI thread with `IS_PENDING` staging.
- **UI, Accessibility, Custom Views, Build & CI:** fixes `RotaryKnobView` `<=34dp` `RadialGradient` crash and `FullscreenVizActivity` `RemoteBridge` TOCTOU NPE; prevents `UiStyle.applyEdgeToEdgeInsets` from compounding rotation padding; adds Android 16 predictive-back `OnBackInvokedCallback` to `BubblePopupController`; fixes TalkBack traps/Explore-by-Touch across `FullscreenVizActivity`, `BubbleOrbView`, `EqDeckView`, and `SoundMorphPadView`; fits 48 dp buttons in `widget_koker` (`minHeight="128dp"`) and scales adaptive launcher icon rings inside the `66dp` safe zone; achieves zero-allocation `onDraw` caching in `VisualizerView` and `BubbleOrbView` (and stops 1 Hz screen-off polling); meets WCAG AA `>=4.5:1` muted-text contrast across all 6 OLED themes; removes intermediate unsigned APKs from `build/` and upgrades CI to Node 24 pinned actions with `-Werror` and 50 unit-test cases.
### Parametric EQ, Per-Output Auto-Profiles, Use-Case DSP Modes, 3D Spatial Crossfeed & Preset Power Tools
- **5-Band Parametric EQ (`ParametricEqController` + `EqStore`):** collapsible Deck card with 5 surgical movable bell bands (`20 Hz–18 kHz` log frequency, `-15..+15 dB` gain, `0.4–8.0` Q width) persisted per preset and evaluated directly in `EqStore.computeEffectiveGains(...)`. Toggleable via **Show 5-Band Parametric EQ card on Deck** (`showParametricEq`).
- **Per-Output Smart Auto-Profiles (`EqService` + `EqEngine` + `DeckQuickBarsController`):** distinct auto-switching profiles for **Phone Speaker**, **Wired 3.5mm**, **USB-C DAC** (`usbPresetId`), and **Bluetooth**, debounced against flapping, with a one-tap **`📌 Bind Preset`** bar right on the Deck (`showOutputBindBar`) and a USB-C DAC preset selector in Device Automation & Preset "Set Default…".
- **One-Tap Use-Case DSP Modes (`DeckQuickBarsController` + `EqEngine`):** instant toggleable DSP layers stacked cleanly over any preset — **🎙 Podcast**, **🎬 Movie**, **🎮 Gaming**, and **🌙 Whisper** — combining EQ voicing, MBC dynamics, and Virtualizer stage boosts. Toggleable via **Show One-Tap Use-Case DSP Mode bar on Deck** (`showUseCaseBar`).
- **Adjustable Headphone Crossfeed & 3D Stereo Stage (`MainKnobRackController` + `EqEngine`):** continuous **Headphone Crossfeed (`0–100%`)**, **3D Stereo Stage Width (`0–100%`)**, and **Vocal Center Focus (`-50..+50%`)** sliders with backwards-compatible migration from the legacy `crossfeed` boolean. Toggleable via **Show Headphone Crossfeed & 3D Stereo Stage sliders** (`showSpatialControls`).
- **Preset Library Power Tools, Preset Blender & Backup Import Diff Preview (`PresetPanels` + `MainBackupController`):** smart sort chips (`Default`, `★ Favs`, `🔥 Most Used`, `🕒 Recent`, `A–Z`), auto-collected `#Tag` filter chips, usage counters (`useCount`/`lastUsedAt`), **`🧬 Blend`** hybrid preset creator (`EqStore.blendPresets`), and a read-only **Import Backup Preview** diff dialog (`EqStore.computeImportDiff`) showing exact added vs updated presets before applying. Toggleable via **Show Preset Power Tools (Sort, Tags & Blend)** (`showPresetPowerTools`).

### Full-Screen Visualizer, Door Crossover & Sub Exciter, Custom Visualizer Palettes & Offline Local Music Player
- **Full-Screen Visualizer & Now-Playing Mode (`FullscreenVizActivity`):** one-tap `⛶ Full` pill on the Deck visualizer (and drawer/Settings shortcut) launches an edge-to-edge AMOLED showcase for all 14 visualizer styles + `∞ Infinite` remix, with translucent now-playing readout, Prev/Play-Pause/Next controls, Preset `◀/▶`, `🎲 Remix`, palette pill, auto-hiding HUD on tap, and a Settings switch for **Keep screen awake in Full-Screen Visualizer** (`vizFullscreenKeepScreenOn`).
- **Door-Rattle High-Pass Crossover & Sub-Bass Exciter (DSP):** new per-preset `crossoverHz` (`Off` or `30–120 Hz`, 12 dB/oct high-pass roll-off to eliminate car-door/small-speaker rattle) and `subExciter` (psychoacoustic upper-bass harmonic punch around 75–280 Hz + 2.5–5 kHz presence) computed directly in `EqStore.computeEffectiveGains(...)`, exposed in the Knob Rack (`MainKnobRackController`), and toggleable in Settings (**Show Door Crossover & Sub Exciter in Knob Rack**, `showCrossoverControls`).
- **Custom Visualizer Color Palettes, Glow & Density:** 9 selectable color palettes (`Accent`, `Neon`, `Cyber`, `Aurora`, `Solar`, `Ocean`, `Ember`, `Prism`, `Mono`) across all 14 visualizers in `VisualizerView` (including Car Mode and Full-Screen), plus **Glow Intensity** (`Subtle` / `Normal` / `Hyper`) and **Particle Density** (`Light` / `Normal` / `Dense`, up to 64 pre-allocated particles), all persisted in `Settings` and configurable in Settings & App.
- **Offline Local Music Folder Player (`LocalMusicPlayer` + `LocalMusicPanel`):** pick any local music folder via Android Storage Access Framework (`ACTION_OPEN_DOCUMENT_TREE`, zero storage permissions) to browse, search, shuffle, repeat, and play MP3, FLAC, WAV, M4A, AAC, OGG, and OPUS files directly through Kokerqualizer's DSP audio session, with audio focus handling, Sleep Timer track-end support, Car Mode / Floating Orb / Full-Screen Visualizer transport integration, a dedicated **📂 Offline Music** drawer panel, and an optional Deck card (**Show Local Offline Music Player on Deck**, `localPlayerEnabled`).

### YouTube Save-to-playlist fix & native 🔖 Save button
- **Fixes mobile YouTube's `#bottom-sheet` Save menu getting stuck:** `YouTubePlayerView` now uses the device's real Chromium WebView user-agent (with `; wv` stripped instead of a stale hardcoded Chrome 131 string), stops re-injecting watch hooks on `#bottom-sheet` hash transitions in `doUpdateVisitedHistory`, stops hiding `ytm-playlist-panel-renderer`/`ytm-engagement-panel` in Video mode, and logs WebView JS errors.
- **Intercepts YouTube's in-page "Save" menu item cleanly:** tapping `Save` inside YouTube's mobile `#bottom-sheet` dismisses the stuck menu immediately and opens Kokerqualizer's Save-to-playlist dialog (save to any Kokerqualizer playlist, create a new one, or open in the YouTube app to save to your YouTube account).
- **New native `🔖 Save` button on the YouTube player card:** queries the live playing track directly from the WebView and lets you save it in one tap to any existing Kokerqualizer playlist, create a new local Kokerqualizer playlist, or open the exact track directly in the official YouTube app to save to your YouTube account.

### Custom OLED Themes & Deck Card Layout (toggleable in Settings & App)
- **6 OLED App Themes** (`appTheme`): **AMOLED Neon**, **Pure OLED** (`#000000` pitch-black canvas), **Night Red** (low-glare driving crimson), **Studio Amber** (warm vintage gold), **Cyber Cyan**, and **Pure Mono** (high-contrast graphite/white), applied live across the main deck, drawers, sub-panels, and Car Mode without interrupting YouTube playback.
- **Theme Accent Lock & Deck Card Customization:** dedicated Settings & App switches for **Lock theme accent color (override preset colors)** (`themeOverrideAccent`), **Put EQ Deck above YouTube Player** (`deckEqOnTop`, reorders cards without detaching the WebView), **Show YouTube Player card on Deck** (`deckShowYouTube`), **Show Quick Preset strip on Deck** (`deckShowPresetStrip`), and **Show Bass & DSP Knob Rack on Deck** (`deckShowKnobRack`), all persisted in `Settings.copy()`/JSON/backup validation.

### Custom 3D Orb gestures & glow themes (toggleable in Settings & App)
- **8 3D Orb Glow Themes** (`orbTheme`): **Emerald**, **Preset** (follows your active EQ preset accent), **Cyber**, **Plasma**, **Solar**, **Violet**, **Crimson**, and **Aurora** (living iridescent hue cycle) in `BubbleOrbView` with dynamic 3D crystal shading.
- **Orb Flick Gestures** (`orbFlickEnabled`, default off): quick flick (< 260ms) left/right/up/down on the floating orb snaps it right back to its edge and runs your chosen action — horizontal (`Next/Prev Track`, `Preset ±`, `Vol ±`) and vertical (`Play/EQ`, `Bass/Highway`, `Car/App`) — while slower drags still reposition or dismiss the orb normally.
- **Orb Long-Press Shortcut** (`orbLongPressEnabled`, default off): hold the orb steady for 0.6s to trigger `Play/Pause`, `Toggle EQ`, `Next Preset`, `Car Mode`, or `Bass Boost`.
- **Settings & App:** added dedicated on/off switches, theme pills, and action pickers inside the Floating Orb section, persisted across `Settings.copy()`/JSON/backup validation.

### Unlimited Visuals (14 visualizer modes + procedural ∞ Infinite engine)
- **10 new audio-reactive visualizer modes** in `VisualizerView` alongside Bars/Wave/VU/Mirror: **Analog VU** (dual vintage lit needle dials), **Bass Ring** (radial 360° bass spectrum), **LED Matrix** (24×8 segmented arcade analyzer), **Ribbon** (3-layer silk waves), **Starburst** (rotating lasers + bass shockwaves), **Particles** (36 beat-reactive floating energy orbs), **Radar** (audio sonar sweep), **Plasma** (cyberpunk horizon grid + waves), **DNA** (intertwined neon helix), and **∞ Infinite** (seed-driven procedural generative engine combining 8 geometries × 8 neon palettes × symmetry × harmonics × overlays for unlimited unique visuals).
- **Deck & Car Mode controls:** horizontal scrollable style picker on the deck, **🎲 Remix** button to generate fresh `∞ Infinite` visuals, **⤢** tall-canvas toggle, tap-canvas-to-switch/remix, and Car Mode live backdrop now uses your selected style, seed, and auto-cycle.
- **Settings & App toggles:** dedicated on/off switches for **Auto-cycle visuals every 20s** (`vizAutoCycle`), **Tap visualizer to switch / remix** (`vizTapToSwitch`), and **Expanded tall visualizer on Deck** (`vizTallCanvas`), plus a Visualizer Style picker and **🎲 Generate New ∞ Infinite Visual** button.

### Speed-sensitive Car EQ & enhanced gestures (all toggleable in Settings & App)
- **Speed-sensitive EQ & volume boost in Car Mode (GPS)** (`carSpeedSensitiveEq`, default off): uses existing Car Mode GPS speed to smoothly scale road-noise compensation (bass, vocal presence, and up to +2.5 dB preamp gain) from 30–110 km/h without altering saved presets, and resets cleanly when leaving Car Mode or switching the setting off. Shows live `+dB` readout beside `km/h` in Car Mode.
- **Hand-wave cover & hold (1s) to Play / Pause** (`waveHoldPlayPause`, default off): extends `WaveGestureController` so covering the top proximity sensor for ~1 second toggles play/pause (without triggering a skip when lifting your hand) in both the main deck and Car Mode.
- **Shake phone to skip to next track** (`shakeSkipEnabled`, default off): new `ShakeGestureController` uses the accelerometer (no extra permission) with a 2-peak road-bump filter and 1.6s cooldown while Kokerqualizer or Car Mode is open.
- **Settings & App:** added dedicated on/off switches for all three features, persisted across `Settings.copy()`/JSON/backup validation.

### YouTube end-of-track auto-advance fix
- **Fixes songs stopping at the end without advancing to the next track** across watch-page mode (`Video`, `Full YT`, and embed-fallback), SPA navigations, iframe mode, and Car Mode/background playback.
- **`YouTubePlayerView`:** detects already-playing videos on late `onPageFinished` (via `hook()`, `timeupdate`, and end-watch poll), intercepts end-of-video `pause` before it can abandon audio focus, listens to `movie_player` `onStateChange(0)`, verifies `loadVideoById` actually started playing the target track (falling back to reloading the watch page with autoplay recovery if paused/cued/wrong track), re-acquires audio focus + arms a transition pause guard and Android `mainHandler` watchdog on auto-advance (immune to Chromium background JS timer throttling), and hardens iframe `CUED`/end-poll auto-advance.
- **`MainYouTubeController`:** unifies `onTrackEnded()` and `autoAdvanceTrackId()` behind the same debounced, Sleep-Timer-safe lock so track ends never double-skip or bypass End-of-Track shutdown.
- **Fixes user pause being overridden:** `pause()` now clears `wantAutoplay`/`pendingAutoplay`, pauses `movie_player.pauseVideo()`, every `<video>` element, and `kokerPause()` unconditionally, and syncs window visibility. Stale `onState(1)` events after `pause()` re-enforce pause instead of resuming, in-page WebView taps mark `userPaused` so transition guards never unpause a user tap, and `transitionGuardUntilMs` clears immediately once playback starts.
- **Harness:** adds source-contract assertions for the watch-page, SPA, iframe, watchdog, pause-enforcement, and controller auto-advance paths.

### Hand-wave track skip (proximity gesture)
- **New "Hand-wave track skip (1 wave = next, 2 waves = previous)" setting** (default off) in **Settings & App**. It uses the phone's proximity sensor (no new permission) while Kokerqualizer is on screen. One wave (near to far) steps to the next track; two waves within the window step to the previous track. It controls the in-app YouTube player when one is active, otherwise the active media player. Also works in **Car Mode**.
- **Fix:** `waveGestureEnabled` is now copied/persisted correctly (it was missing from `Settings.copy()`/`toJson()`), so the toggle stays on.
- **Harness:** adds a source-contract case for the gesture controller, the `waveGestureEnabled` persistence fields and the settings toggle.

### Routing & preset convenience
- **Default Bluetooth preset:** new "Auto-Apply Preset on Any Bluetooth Connect" option in Bluetooth/Wired routing, with a selectable default preset for devices that have no per-device rule.
- **Preset "Set Default…" action:** preset cards can now set a preset as the phone/disconnect default, wired/USB-C preset, or default Bluetooth preset.

### Deck-to-Car Mode playback continuity (restores the 2.0.15 background-play guard)
- **Background play guard restored.** `YouTubePlayerView` keeps the WebView window visibility awake while Kokerqualizer still holds active playback focus and the host activity is paused but alive, for example deck to Car Mode. It injects the Page Visibility + `_lact` background-play guard into YouTube pages and the iframe shell, and resumes spurious background pause events within a 4.5 second transition window.
- **`MainActivity` / `MainYouTubeController`** wire the restored `onHostBackgrounded()` / `onHostForegrounded()` callbacks.

### Low-power visuals mode (PR3)
- **New "Low power: reduce visuals while screen is off/hidden" setting** (default off) in **Settings & App**. When enabled, Kokerqualizer stops live Visualizer/orb beat-reactive audio capture when the screen turns off and resumes it when the screen comes back on, reducing background capture/animation work on older devices. Audio DSP/effects are not changed.
- **Screen-state handling:** `EqService` listens for `ACTION_SCREEN_OFF/ON/USER_PRESENT` and asks `EqEngine.refreshVisualizerCaptureState()` to stop or restart capture as needed; orb UI refresh is also triggered. `EqEngine` never starts capture while the screen is off, and in low-power mode stops an already-running capture on screen off.
- **Health Check:** the Live Audio Capture row reports when capture is paused by Low-power mode while the screen is off/hidden.
- **Harness:** adds a source-contract case covering the new setting, JSON persistence, engine/screen-receiver wiring, and settings toggle.

### Backup dry-run validation (PR2)
- **Dry-run "✓ Validate Backup" check.** The Presets panel and `MainBackupController` add a read-only SAF backup validator (`REQ_VALIDATE_JSON`) backed by pure `EqStore.validateBackupJson(String)` / `EqStore.BackupValidationResult`. It reports format/version (v1–v4 or legacy unversioned), preset/Bluetooth-rule/per-app-rule counts, settings presence, and non-fatal warnings (duplicate preset IDs, missing `activePresetId`, unrecognised fields ignored) or the exact failure reason without mutating presets or settings. `EqStore.importJson` also runs the same pre-mutation check first so malformed inner rule/settings arrays fail before touching state.
- **Harness:** 39 cases, 244 assertions; adds a pure-JVM `tests/org/json` test shim (never packaged in the APK) and exercises valid full/Downloads/single/legacy envelopes, bad `formatVersion`, malformed/oversized/empty JSON, wrong-type arrays/objects, warning counts, and non-mutating controller contracts.

### Diagnostics + regression checklist (PR1)
- **Audio Health Check reports live state.** Four new read-only rows show the DSP hook mode and audio session id, the real Visualizer/orb capture state (capturing / wanted-but-paused / idle), the last YouTube playlist sync result (never attempted, in progress, success with track count, no tracks, or a bounded failure detail), and the mic measurement capture/audio-focus state. The existing "Recoverable Engine Errors" row already surfaces the last swallowed failure. None of the rows changes routing, DSP, permissions or focus.
- **`docs/TESTING.md` gains an Audio/Focus regression matrix** — 12 manual checks covering route changes, hook switching, capture across screen lock, YouTube sync states, measurement focus loss, sound-test focus hand-off, blocked `PLAY_AUDIO`, and recoverable errors.
- **Harness:** 35 cases, 207 assertions; new source-contract checks keep the diagnostic rows read-only and bound, and confirm the regression matrix exists.

### Installable build
- **2.0.17 (versionCode 48)** adds YouTube ad-request interception (doubleclick/googlesyndication/etc. hosts plus a `killAds` JS interval that clicks skip buttons and hides ad slots) and dispatches `CookieManager.flush()` off the UI thread via `flushCookiesAsync()`. The Video/🎧 Mini pill now toggles both ways without restarting playback, and an in-place CSS/layout update keeps the song at its current time. Orb beat-reactive capture stays wired through `EqEngine.setOrbBeatCaptureWanted()` so the 3D Floating Orb keeps its aura while minimized. `MicMeasurementSession` requests `AUDIOFOCUS_GAIN_TRANSIENT` before pink-noise calibration and abandons it on finish. Permanent `AUDIOFOCUS_LOSS` abandons playback focus so other apps can resume. `YouTubePlayerView` gains a `PlayerWebView` subclass plus `destroyed`/`stoppedOrReset`/`userPaused` state tracking, and resets stale bass/VU energy on stop.
- **2.0.16 (versionCode 47)** removes the YouTube page-visibility / `_lact` JavaScript guard and the `PlayerWebView` window-visibility override that kept the WebView artificially `VISIBLE` while backgrounded; playback now respects the Android window lifecycle. `CookieManager.flush()` is dispatched to the main thread instead of a background worker. Permanent `AUDIOFOCUS_LOSS` now abandons playback focus so other apps can resume. Removed the speculative background-pause auto-resume heuristic. The `onHostBackgrounded()` / `onHostForegrounded()` lifecycle callbacks are dropped from `MainActivity`, `MainYouTubeController`, and `YouTubePlayerView`.
- **2.0.15 (versionCode 46)** fixes YouTube stopping/pausing when pressing Back (`moveTaskToBack`) or switching to another app/Car Mode by keeping `PlayerWebView`'s window visibility awake strictly while Kokerqualizer holds active playback focus (and immediately restoring real `GONE` visibility on pause/stop/destroy), injecting a Page Visibility + `_lact` background-play guard so `m.youtube.com` never auto-pauses on backgrounding, guarding transient background/auto-advance surface-detach pauses, and moving cookie flushes off the UI thread; also fixes the one-way `🎬 Video` / `🎧 Mini` toggle (without restarting playback), keeps 3D Floating Orb beat-reactive aura capture working while minimized (and clears stale bass energy when stopped), and requests `AUDIOFOCUS_GAIN_TRANSIENT` in `MicMeasurementSession` so external music pauses cleanly during 6-second pink-noise calibration.
- **2.0.14 (versionCode 45)** watches `android:play_audio` live while Kokerqualizer is open so an Android mute flip surfaces an immediate status banner and refreshes Audio Health Check automatically; stops/ducks Sound Test & Calibration tones on audio-focus loss while throttling route checks even without a frequency listener and routing errors through `KokerStatus`; makes YouTube track stepping/selection atomic under `YouTubeStore`'s lock; clears stale sleep-timer fade on expired restore; hardens widget `LAST_STATE` maps (`ConcurrentHashMap`), mini-widget Bluetooth refresh parity, Car Mode `RemoteBridge` single-read + backdrop unpause, and floating orb hide/touch ordering; and syncs the README version matrix for CI.
- **2.0.13 (versionCode 44)** caps the clip warning at 9 events, adds a "Re-check audio status" button so the health rows cannot go stale while open, shows indeterminate app-op modes as amber rather than green, abandons focus on permanent loss even after a transient pause, and drops a measurement result or error if the user cancelled before delivery.
- **2.0.12 (versionCode 43)** clears the red "CLIPS (Tap Trim)" warning after 10s of clean audio instead of leaving it up forever; a transient audio-focus loss now keeps the focus request and resumes playback on AUDIOFOCUS_GAIN instead of staying paused.
- **2.0.11 (versionCode 42)** reads the installed version from the package manager in the navigation drawer instead of showing a stale hard-coded "v2.0.3" label.
- **2.0.10 (versionCode 41)** rejects a microphone measurement when its pink-noise output write fails or stops early, instead of analyzing ambient audio and presenting a misleading correction curve.
- **2.0.9 (versionCode 40)** adds read-only Audio Health Check rows for Android's `PLAY_AUDIO` app-op and `STREAM_MUSIC` volume, so it can report system-level audio blocking or zero media volume without changing settings.
- **2.0.8 (versionCode 39)** starts the measurement assistant's `AudioTrack` before writing pink-noise samples; previously it could record while only queueing inaudible data.
- **2.0.7 (versionCode 38)** requests media audio focus for Sound Test and embedded YouTube playback, reports focus denial, and abandons focus when playback stops.
- **2.0.6 (versionCode 37)** shows the Sound Test Suite's actual `AudioTrack` routed device, so its route readout identifies the output Android selected for the tone.
- **2.0.5 (versionCode 36)** reports AudioTrack initialization and write failures in the Sound Test Suite instead of silently leaving its UI in a playing state.
- **2.0.4 (versionCode 35)** packages the audit fixes below for install. It is signed with the debug keystore when no release keystore is set. Correction (2026-12-28): that is **not** the same key as 2.0.3, which was signed `CN=Buddy apps` (certificate SHA-256 `4c0742fb43f23cbada9f137f311eb84f29ba31a26362b4d0eb660f8088f68486`), so a debug-signed build cannot update 2.0.3 in place; export presets, uninstall, then install.

### Orb toggle crash fix (2026-12-05)
- **Tapping the 🫧 pill no longer kills the app.** `KokerStatus` used `View.generateViewId()` values as keyed-tag keys. `View.setTag(int, …)` / `getTag(int)` require an application-specific resource id, so the status banner raised `IllegalArgumentException`, Android force-finished `MainActivity`, and the user saw the app minimize with no orb on screen. Two `type="id"` resources in `res/values/ids.xml` now supply valid keys; no other keyed-tag uses exist in the tree. The banner also cancels an in-flight fade before showing a new message and keeps its hide end action from hiding a newer one.
- **"Enable Live Viz" no longer overflows the stack.** The visualizer host override called itself (`requestAudioPermission()`) instead of `MainActivity.this.requestAudioPermission()`, so the mic-rationale path recursed until `StackOverflowError`. A scan of all sources found no other self-recursive overrides.
- **Harness:** 23 cases, 157 assertions; new source-contract cases reject a return to `View.generateViewId()` for the banner keys and catch one-line `@Override` methods that call themselves.

### Audit fixes (2026-12-05)
- **Forged audio-session broadcasts are ignored.** `EqService` still exports the open/close receiver, because music apps in other processes send those broadcasts, but a session id is applied only when `AudioPlaybackConfiguration` shows that playback (the getters are called by reflection; this SDK stub does not declare them). An open that is not visible yet is checked once more after 350 ms. A close that arrives while the session still looks like it is playing is checked again after 500 ms and dropped if the music is still there. Below API 31, where session ids cannot be read, an open is accepted only with a package name and some active playback. The manifest comment and `SECURITY.md` no longer claim other apps cannot reach this receiver.
- **YouTube intent launches are stripped, and the host allowlist is narrower.** Main-frame `intent:` URLs clear the component, selector and package, add `CATEGORY_BROWSABLE`, and drop URI grant flags before `startActivity`. Subframes never call `startActivity`. Navigation stays inside the WebView only for YouTube, youtu.be, googlevideo, ytimg, ggpht, gstatic, the player `googleapis` hosts, and `accounts.google.com` / `myaccount.google.com`. `sites.google.com`, `script.google.com` and `storage.googleapis.com` are not trusted. The `KokerYT` bridge does nothing unless the committed document host is a YouTube page.
- **Preset lock covers the orb, Car Mode, the ISO pill and auto-trim.** Locking snapshots the active preset. `addOrUpdatePreset` refuses a later write to that preset, puts the snapshot back and does not save it. A new measured preset still saves, because it has its own id. The Car Mode bass knob uses the real lock flag.
- **Microphone measurement keeps short reads.** Samples accumulate until they fill one 2048-sample FFT frame. The first ten full frames are still skipped, and the capture still stops at 120 frames. Clipping is counted on every sample.
- **GitHub Actions are pinned to commit SHAs** for checkout v4, setup-java v4, setup-android v3, cache v4 and upload-artifact v4. The majors are unchanged. Those v4 actions run on Node 20, which GitHub removed from hosted runners in September 2026, so a later CI run may need a newer major even though the pin itself is stable.
- **Backup import shows the failure reason** (`Import failed: …`), including the 2 MB cap. The cap stays.
- **`saveNow` encodes copies** of the presets and settings taken at the start of the write, and repairing a missing active-preset id now persists that repair.
- **Harness:** 21 cases, 154 assertions. New checks cover the YouTube host allowlist, short-read frame assembly, the session-broadcast decision, and restoring a locked preset from its snapshot.

### Added (post-audit feature)
- **Mic Measurement Assistant**: a new drawer panel plays six seconds of pink noise through the current output, records it with the microphone, and suggests a per-band correction curve. `MeasurementAnalyzer` is pure Java (Hann window, radix-2 FFT, one-third-octave band averaging, normalisation to the 80 Hz–8 kHz average, 1 dB deadband, 3-tap smoothing, 50 Hz–14 kHz trust window, ±6 dB per-band cap, cut-only default, 6 dB total boost budget, 0.5 dB rounding); `MicMeasurementSession` owns the real-time playback and capture threads and reports progress on the main thread. The result is saved as a new `Measured HH:mm` preset instead of overwriting the current one, the EQ state is restored on result/error/cancel/`onPause`, and three new harness cases cover the FFT, the curve and the limits. The UI states plainly that speaker, room and microphone are summed in the result.
- **Measurement documentation**: [Architecture](docs/ARCHITECTURE.md#measurement-assistant) describes the split and the limits, [Privacy](docs/PRIVACY.md#microphone--audio-capture) the raw-audio handling, [Testing](docs/TESTING.md) the new cases and manual check, and the permission copy now mentions the measurement use.

### Status presenter, strings and measurement history
- **One status presenter (P5-6)**: new `KokerStatus` renders a single banner inside the current activity's content view instead of a system Toast — one banner per activity (found by tag, so no static activity reference), polite accessibility live region, tap to dismiss, auto-hide, and a new message replaces the current one. All 47 `Toast.makeText(...).show()` call sites across nine files were converted; the Toast path remains only as the fallback when no Activity context exists (receivers, application context).
- **Dialog and Car Mode strings (P3-4)**: every `AlertDialog` — fine-tune, A/B slot, sleep timer, calibration, preset import/save/rename/colour, tags and notes, restore factory, orb monogram, YouTube playlist — plus all Car Mode labels, buttons, now-playing states and status messages now resolve through `strings.xml`, including content descriptions for the icon-only dim/GPS/visualiser/stop buttons. The measurement history UI is string-backed as well.
- **Measurement history with before/after A/B**: the measurement panel now lists the last five applied measurements (`kokerqualizer_measure_prefs` → `history_json`) with the time, cut/boost summary and cut-only state. **Load** re-activates the measured preset; **A/B** activates it and puts the preset that was active before measuring into the stored comparison slot, so the existing A/B/C control compares before and after. Rows follow the preset library: a rename updates the name shown, a deleted preset drops its row, and a "before" reference to a deleted preset clears so A/B falls back to flat. Deleting a row is confirmed and never deletes the preset. Only preset metadata is stored, never microphone audio.

### Installable default build
- **`./build-apk.sh` now produces an APK you can install**: with no `KEYSTORE` set it signs with `~/.android/debug.keystore` (created on first use, `androiddebugkey` / `android`, the same identity Gradle uses), instead of silently emitting an unsigned APK that Android refuses to install. The usage header said "debug-signed" but the code chose unsigned whenever `KEYSTORE` was empty, and the CI artifact inherited that, so `adb install` always failed with `INSTALL_PARSE_FAILED_NO_CERTIFICATES`. `--unsigned` still exists for inspection, and CI now caches the debug keystore so consecutive artifacts share one signature and `adb install -r` can replace the previous build. `docs/BUILDING.md` documents both paths and the uninstall caveat for a signature mismatch.

### Build and harness repairs (from the first real compile)
- **`build-apk.sh` no longer fails after a successful build**: the final `aapt2 dump badging | head -n 3` closed the pipe early, and with `pipefail` set the resulting SIGPIPE made a signed, verified build exit 141 before the checksum and summary were written. It now uses `sed -n '1,3p'`, which consumes the stream.
- **Harness and CI steps compile again (P4-2)**: the documented class list included `YouTubePlayerView`, which needs the generated `R`, and `YouTubePlaylistSync`, which needs `KokerWork`. URL building moved to the Android-free `YouTubeUrls` (the view's public `watchUrl` delegates, behaviour unchanged), `KokerWork` was added to the list in `TESTING.md`, `ci.yml` and the harness header, and the share-code case now declares `throws Exception`. The suite runs again: 19 cases, 123 assertions.
- **Two compile errors in the extracted controllers**: `MainEqDeckController` and `MainVisualizerController` were missing their `GradientDrawable` import, and `EqDeckView` used `AccessibilityEvent.TYPE_VIEW_CONTENT_CHANGED`, which does not exist; band changes now send `TYPE_WINDOW_CONTENT_CHANGED`.
- **The orb no longer fails silently (P2-1)**: `BubbleOverlayManager` hid every reason the floating orb could be missing behind `catch (Throwable ignored)` — `WindowManager.addView` rejecting the overlay and the "Appear on top" grant being absent both left the user with a 🫧 pill that did nothing. Both cases, and the popup card's own `addView`, now record through `KokerLog` under the `BubbleOverlay` tag, so the Audio Health Check's *Recoverable Engine Errors* row names the cause instead of showing "None this session".

### Settings, capture and release hygiene (P2-3, P2-5, P5-3, P1-1, P4-5)
- **Copy-on-write settings (P2-3)**: `EqStore` no longer hands out its live `Settings` object. `getSettings()`/`getSettingsSnapshot()` return snapshots, and writes go through `updateSettings(SettingsChange)`, which copies, mutates, swaps the volatile reference under the store lock and then persists. All 35 write sites across receivers, tile, widgets, orb, service, Car Mode, deck, panels and controllers were converted (45 call sites today; the extra ones arrived with the controllers extracted afterwards), so a UI toggle can no longer land mid-apply or be lost to a rebuild.
- **Snapshot writes repaired in the settings drawer and the orb (P2-3 follow-up)**: because `getSettings()` hands out a copy, every place that did `Settings s = store.getSettings(); s.field = x; store.save();` was writing to a throwaway object. That silently disabled 29 controls — hook mode, auto-gain, auto-loudness, mono, gain ramp, visualiser overlay/gradient/decay, reactive glow, bottom-bar pulse, haptics, boot start, the Car Mode switches, the wired/phone preset spinners, wired and per-app auto-switch, and the whole orb card (enable, auto-show on Bluetooth, beat-reactive aura, auto-fade, landscape tuck, size, double-tap shortcut, monogram) — and both branches of `MainActivity.toggleFloatingBubble()`, which is why the floating orb could not be switched on at all. All 31 sites now write through `store.updateSettings(st -> …)`, and the orb toggle's banner reports the value the store actually committed.
- **Visualiser capture only when visible (P2-5)**: `EqEngine.setVisualizerPaused()` releases the platform `Visualizer` when the spectrum is hidden and restarts it only if a listener is still attached. The deck pauses capture in Zen mode and while a sub-panel covers it, and `startVisualizerIfPermitted()` refuses to start when `PowerManager.isInteractive()` is false.
- **Rotation handling (P5-3)**: `MainActivity.onConfigurationChanged` now re-applies edge-to-edge insets, rebuilds an open sub-panel for the new width and redraws, and the manifest documents why `configChanges` is declared. `uiMode`, `fontScale` and `smallestScreenSize` remain undeclared, so those still recreate the activities.
- **Bluetooth/boot rate limiting (P1-1)**: `BluetoothAndBootReceiver` drops a repeated (action, address) inside a 4 s window, so the ACL + A2DP callbacks for one connection start the service once instead of twice.
- **Generated support matrix (P4-5)**: `tools/readme-versions.sh` renders the README version/SDK table from `app.properties`, and CI runs it with `--check`, so a bump that skips the README fails the build.

### Panel hints and status messages (P3-4, final slice)
- **Search hints in resources**: the preset-library, Auto-EQ and YouTube track search fields now use `R.string` hints, so the three `setHint` literals are gone.
- **Every status message in resources**: the 35 remaining literal `KokerStatus` messages moved to `strings.xml` with positional arguments — backup export/import results and paths, factory restore count, auto-trim, the two bubble overlay prompts and on/off confirmations, preset locked, YouTube sync-first/synced/track-unavailable/queued-next/playlist-id errors, preset copied/imported/invalid-code/share-target and Auto-EQ results, applied rule, and the overlay, media-control, notification-access and sound-settings hints. `strings.xml` is now 218 strings; only numeric pill labels, switch and field labels, data values and format fragments stay inline.
- **Panel body copy and sync messages**: the remaining status and empty-state sentences rendered directly in panels moved to `strings.xml` — the active-output banner, the Bluetooth permission and "no paired devices" copy, the notification-access warning, the hook-mode explanation, the calibration guide and question, both YouTube empty states and the recently-played header. `YouTubePlaylistSync` no longer composes user copy: its callback is `onError(boolean noTracks, String detail)` and the controller formats "No tracks found…", "Sync failed: …" or the network fallback, so the sync helper stays Context-free. The embed-blocked fallback message is a resource too.

### `MainActivity` controller extraction (P5-7, fixed)
- **Controllers out of the activity**: `MainBottomBarController` owns the sticky Power/A-B/Presets/Car thumbs and the bass-energy pulse strip, `MainUndoController` the undo/redo stacks and the per-gesture drag snapshot, `MainPermissionController` the just-in-time prompts and rationale dialogs, `MainBackupController` preset export/import and its SAF result plumbing, `MainPresetBarController` the active-preset banner and chip strip, and `MainTiltController` the quick Bass/Treble tilt card; header, visualiser, EQ deck and morph pad follow in the bullets below. `MainActivity` falls from 1,635 to 626 lines and is now a composition root: it builds the controller set, owns the layout and the service/receiver glue, and redraws. Only the drawer's `DrawerPanels.Host` callback surface stays in the activity, deliberately — a separate delegate would forward twenty calls back into it for no behavioural gain.
- **Moved, not rewritten**: the 30-entry undo cap, redo clearing on a new edit, the drag snapshot being dropped when the preset changes, the 4 s locked-preset message throttle, the permission preferences key and the request codes all behave as before.
- **Morph pad (P5-7, continued)**: `MainMorphPadController` owns the 2D pad card, the snapshot-based drag math (bass/mid/treble sub, vocal and tilt deltas applied to a copy of the preset, never accumulated), the preset-change reset, and the card's visibility and styling. A frame still updates the deck, the spectrum overlay, the rack knobs and the telemetry through the activity's host, so the draw path is unchanged.
- **EQ deck (P5-7, continued)**: `MainEqDeckController` owns the card, its thirteen toolbar pills (band mode, car sub/ISO, curve view, brush, smooth, tilt, morph, Zen, highway, preset lock, undo, redo, flat), the deck and its listener. Band edits, one undo entry per gesture, the locked-preset guards, the long-press 0.1 dB fine tune and its drag-snapshot restore all moved unchanged; the card's reactive-glow border is now driven through `tintGlow`/`resetGlow`, so the activity holds neither drawable.
- **Visualiser and glow (P5-7, continued)**: `MainVisualizerController` owns the spectrum card, its four mode pills, the mic hint, the telemetry strip and the frame listener that feeds them; `attach()`/`detach()` replace the listener block that used to live inline in `onResume`/`onPause`. Reactive glow is computed in one place and reaches the EQ card border and bottom-bar pulse through host callbacks, so the activity no longer holds the visualiser, its drawable or the glow throttle.
- **Header (P5-7, continued)**: `MainHeaderController` owns the drawer button, wordmark, orb pill, DSP status pill and shutdown pill; the status pill's text, active colour and tinted background are set through `setStatus(text, isActive, accent)` from every state broadcast, and the wordmark still follows the active preset's accent.
- **Banner and tilt (P5-7, continued)**: `MainPresetBarController` owns the colour dot, the swipe-to-cycle preset name, the favourite toggle, **Save As** and the chip strip with follow-scroll; switching a preset still clears undo, resets the morph pad base, stops A/B compare, ramps smoothly, refreshes the service and redraws. `MainTiltController` owns both tilt bars, keeps one undo entry per drag, restores the slider and shows the locked message when Preset Lock is on, and updates the telemetry strip live.

### Accessibility, permissions and measurement polish
- **Per-band TalkBack nodes (P3-1)**: `EqDeckView` now exposes every band as a virtual `SeekBar`-style node — frequency label, current gain, −18..+18 dB range and 0.5 dB scroll steps. The change runs through the same listener as a drag, so undo, dirty-preset handling and DSP apply stay identical. The deck's summary description remains for switch access.
- **Car Mode location rationale (P5-5)**: the GPS/highway button now explains why location is read, offers **Not now** with what stays disabled, remembers that it asked, and routes to the app's permission page after a permanent denial instead of firing the raw system dialog.
- **Measurement transparency**: result rows now show `measured → suggested` per band, with a header explaining the two columns, so the curve is inspectable rather than a black box.

### Fixed (repository audit response)
- **Target SDK (P0-1/P4-5)**: `app.properties` now declares `targetSdk=36` and `compileSdk=36`, and `build-apk.sh` passes both to `aapt2 link`, so the shipped manifest carries a real `targetSdkVersion` instead of inheriting `minSdk=28`.
- **Knob-drag jank (P0-4)**: `MainKnobRackController` coalesces `onValueChanging` to roughly one DSP apply per 32 ms, always applying the released value on `onValueFinished`, instead of re-entering the whole effect chain per touch event.
- **Store writes (P0-5)**: `EqStore.save()` now encodes and commits on a single background writer thread and collapses repeated calls into one flush; the UI thread no longer serialises the preset database.
- **Sleep timer (P0-3)**: the deadline and End-of-Track mode are persisted to `kokerqualizer_sleep_prefs`, restored by `EqService` after a process restart, and the fade only re-applies the chain when the attenuation moved by ≥1 dB.
- **Mono naming (P0-2)**: the control is now labelled **Center** (kill the stereo balance and widening) instead of claiming a downmix it never performed; the preference key is unchanged.
- **Exported receiver surface (P1-1)**: `BluetoothAndBootReceiver` retains only platform-protected boot/Bluetooth actions; the audio-effect session actions are handled exclusively by `EqService`'s runtime receiver.
- **No audio-focus griefing (P1-2)**: `pauseAllMedia` pauses media sessions and falls back to a media pause key; it no longer requests and abandons `AUDIOFOCUS_GAIN` to force other apps to stop.
- **WebView hardening (P1-3/P1-4/P1-6)**: scripted popups stay disabled, the host allowlist is re-asserted in `doUpdateVisitedHistory`, cookies are flushed on host lifecycle instead of on every `onPageFinished`, playlist sync sends only the cookies for the requested host, and the view no longer forces itself `VISIBLE` over the framework's window state.
- **Permission list (P1-5)**: removed the never-used `ACCESS_NETWORK_STATE` declaration.
- **Import integrity (P2-2)**: `importJson` validates the envelope and `formatVersion` before touching state, merges settings key-by-key instead of replacing them, and never overwrites a factory preset id.
- **App-watch polling (P2-6)**: the 3-second tick drops to a 15-second probe when notification access is missing instead of waking the CPU for work it cannot do.
- **Widgets (P3-2/P3-3/P3-6/P5-1/P5-8)**: 48 dp touch targets, mirrored padding, higher-contrast text, a 12 sp state label, per-widget state diffing so unchanged widgets are not re-inflated, and string resources for all widget copy.
- **Adaptive icon (P3-5/P5-8)**: added `mipmap-anydpi-v26` adaptive icons with background, foreground and monochrome layers plus `android:roundIcon`.
- **Cold-start flash (P5-2)**: `KokerTheme` sets the AMOLED window/status/navigation background instead of the platform's light one.
- **Strings (P3-4, first slice)**: added `res/values/strings.xml` for the app shell, notification channel and widget copy.
- **Build & CI (P4-1/P4-2/P4-7)**: committed `build-apk.sh` (aapt2 → javac → d8 → zipalign → apksigner with checksums) and a GitHub Actions workflow that compiles with `-Xlint:all`, runs the harness, and uploads a checksummed APK; `.gitignore` now covers keystores, IDE files and build output.
- **Observable failures (P2-1)**: new `KokerLog` funnels the recoverable failures the engine deliberately swallows into a 40-entry ring buffer, and the Audio Health Check gained a **Recoverable Engine Errors** row with the count and the last message. Effect binding, DSP apply, corrupt store blobs and sleep-timer persistence failures are now diagnosable instead of indistinguishable from success.
- **Testable gain math (P2-8)**: the curve arithmetic moved out of `EqEngine.applyCurrent()` into pure `EqStore.computeEffectiveGains()`, `peakGainDb()` and `autoGainCompDb()`. `applyCurrent()` is now effect plumbing; auto-gain, tilt, loudness, solo, bass character, highway boost, smoothing and clipping all run under the harness.
- **HAL fallback interpolation (P2-7)**: when the platform `Equalizer` exposes a band layout the preset was not authored for, `EqStore.resampleGains()` now interpolates the curve on a log2 frequency axis using the HAL's real centre frequencies, instead of snapping each device band to the nearest authored band.
- **Accessibility (P3-1)**: the EQ deck, rotary knobs, morph pad and floating orb publish state-aware content descriptions (“Bass, +6.0 dB”, “Equalizer deck, 10 bands, 1k boosted 6.0 decibels”), and the spectrum visualiser is marked decorative so TalkBack skips it. Per-band virtual nodes remain open.
- **Tests (P4-3)**: `tests/KokerUnitTests.java` was split into 16 named cases; the measurement entry above adds three more (19 total) run through a per-case runner that reports `ok`/`FAIL` and the elapsed time, so one throwing case cannot hide the rest. New cases cover the extracted gain curve, the ±18 dB clamp, non-finite bands, solo/loudness/tilt, auto-gain trim, log-axis interpolation and its edge cases.
- **Profile provenance (P4-6)**: `NOTICE` states that every catalog curve is hand-authored, that no measurement corpus is bundled, and that device names are trademarks used descriptively.
- **Consistent engine state (P2-3, read side)**: `Settings.copy()` and `EqStore.getSettingsSnapshot()` give `EqEngine` one immutable settings object per apply pass, so a toggle landing mid-apply can no longer produce a curve assembled from two different states. The UI still mutates the shared instance; making it fully immutable is the remaining step.
- **One dispatcher (P5-4)**: new `KokerWork` owns the single `koker-io` thread for playlist sync, SAF import/export and car-rule saves, replacing four ad-hoc executors/threads created at call sites. `EqService.onDestroy()` shuts it down and the next submit restarts it lazily, so an activity that outlives the service still works.
- **Permission rationale (P5-5)**: microphone, Bluetooth and notification requests now open a short explanation first, offer **Not now** (which states what stays disabled instead of blocking the app), and route to the app's permission page once Android will no longer show a prompt. The copy lives in `strings.xml`.
- **Adjustable knobs for TalkBack (P3-1)**: `RotaryKnobView` now reports itself as a `SeekBar` with a float range and handles `ACTION_SCROLL_FORWARD`/`BACKWARD` in 5 % steps, announcing the new value, so every rack knob can be changed with a screen reader instead of only heard.

### Documentation
- **Release notes**: [docs/RELEASE-2.0.3.md](docs/RELEASE-2.0.3.md) summarizes what this batch changes, the install/upgrade path, what maintainers should know about the remaining controller split, and the checks that must pass before release — linked from the README and the docs index.
- **Repository documentation set**: Added `docs/ARCHITECTURE.md` (module map, state ownership, intent contract, threading), `docs/BUILDING.md` (manual `aapt2` → `javac` → `d8` → `apksigner` pipeline and release steps), `docs/TESTING.md` (harness coverage and gaps), `docs/PRIVACY.md` (full data inventory), `docs/ROADMAP.md` (milestones derived from the audit), `docs/README.md` (index), and `.github/PULL_REQUEST_TEMPLATE.md`. All pages cross-reference each other.
- **Repository audit completed**: records 40 findings (5 P0, 6 P1, 8 P2, 6 P3, 7 P4, 8 P5) with stable IDs and suggested fixes (kept locally, excluded from GitHub). No code changed.
- **Security policy corrected**: `SECURITY.md` supported versions updated from `1.5.x` to the current `2.0.x` line, and known-but-documented behaviours (notification access, audio focus, exported receivers) are now stated explicitly. See audit finding P4-4.
- **README**: links into the documentation set, documents the location permissions, and now matches the permission list the manifest actually declares.

## [2.0.3] - 2026-11-23
### Refactored (Modular Architecture Split)
- **MainActivity Split (2,656 → 1,459 lines)**: Extracted `MainYouTubeController.java` (player card, playlist sync, RemoteBridge), `MainKnobRackController.java` (Mastering Rack knobs & DSP toggles), `MainNavigationController.java` (slide-out drawer & sub-panel overlay), and `MainDialogsHelper.java` (0.1 dB fine-tuner, A/B/C Slot B, Sleep Timer dialogs).
- **DrawerPanels Split (2,115 → 226 lines)**: Turned `DrawerPanels.java` into a slim facade & shared helper kit delegating to `PresetPanels.java`, `RoutingAndSettingsPanels.java`, `AudioToolsPanels.java`, and `YouTubeDrawerPanel.java`.
- **BubbleOverlayManager Split (1,230 → 450 lines)**: Extracted `BubbleOrbView.java` (3D crystal glass orb custom view) and `BubblePopupController.java` (floating mini-mixer popup card & media transport).

## [2.0.2] - 2026-11-23
### Fixed (Universal Audit Pass #1–#12 + #14)
- **WebView & URL Hardening**: Validated `loadDirectUrl()` against HTTPS + trusted YouTube/Google hosts, and sanitized `currentPlaylistId` in `setFullWebMode()`.
- **Backup & State Integrity**: Included Per-App `appRules` in JSON export/import (`formatVersion=4`), batched `btRules`/`appRules` import writes, excluded raw Bluetooth MACs from Downloads backups for privacy, and cleared `comparePresetId` when deleting the Slot B preset.
- **Concurrency, Performance & Battery**: Synchronized Bluetooth debounce state in `EqService`, disabled background `appWatchTick` completely when `perAppAutoSwitch` is off, added generation-counter cancellation to `YouTubePlaylistSync`, capped `playNextQueue` at 50 tracks, cached `AutoEqCatalog` profiles as an immutable static list, fixed shared `LayoutParams` in `DrawerPanels`, and restored window brightness cleanly in `CarModeActivity.onPause()`.
- **Automated Unit Tests**: Added `tests/KokerUnitTests.java` covering 10↔15-band resampling, curve smoothing, `NaN`/`Infinity` clamping, UTF-16 emoji monogram safety, `KOKER1:` share-code round-trips, Auto-EQ catalog caching, and YouTube playlist URL parsing.

## [2.0.1] - 2026-11-22
### Security & Audit Hardening
- **WebView Sandbox Hardening**: Restricted in-app `WebView` navigation to HTTPS YouTube/Google Auth hosts (routing external links safely to the system browser and blocking `file://`/`http://`/mixed content), disabled `allowFileAccess` & `allowContentAccess`, and sanitized `videoId`/`playlistId` on mobile URL construction.
- **Privacy & Thread Safety**: Set `android:allowBackup="false"` in `AndroidManifest.xml`, marked `YouTubePlayerView.activeRemoteBridge` and `SleepTimerManager.listener` `volatile`, and added `NETWORK_PROVIDER` fallback in `CarExtrasHelper` when only Approximate Location is granted.

## [2.0.0] - 2026-11-22
### Added — All 40 Pro Upgrades
- **DSP & Audio (#1–#10)**: Sub-Sonic Rumble Filter (`SubCut`), Analog Warmth exciter (`Warmth`), 1-Tap `∿ Smooth` curve, built-in searchable **Auto-EQ Headphone & Speaker Library** (15 models), Headphone Crossfeed (`XFeed`), Late-Night Whisper Boost (`🌙 Night`), Smooth 250ms Gain Ramp, Selectable Limiter Ceiling (`-0.1 Loud / -1.0 Safe / -3.0 Studio`), Quick Bass & Treble Tilt macro sliders (`⚖ Tilt`), and Live Peak dBFS + Clipping Counter with 1-tap `-2 dB` Auto-Trim.
- **Visuals & Deck UX (#11–#20)**: FabFilter-style live EQ Curve Overlay on Spectrum, 4th **Mirror** spectrum visualizer mode, Custom Peak-Decay Speed (`Slow/Med/Fast`), Multi-Color Neon Gradient bars, Compact `🧘 Zen` Deck mode, A/B/C Preset Comparison (`Slot B` via long-press), Preset Search/Tags/Notes, Swipe-to-Switch preset banner, Per-Band Solo Audition inside the `0.1 dB` fine tuner, and Bass-Reactive Bottom Bar Pulse.
- **Floating 3D Crystal Orb (#21–#26)**: Beat-Reactive Neon Green aura & stardust, Adjustable Orb Size (`Small/Med/Large`), Idle Auto-Fade (45% opacity), Double-Tap Shortcut (`Popup/Next/Toggle EQ/Car`), Custom Stardust Monogram Letter/Symbol, Auto-Tuck Edge Tab in landscape, and Mini Media Volume Slider inside the orb popup.
- **Car Mode Dash (#27–#31)**: Full-Screen Swipe Gestures (Left/Right skip, Up/Down volume), Voice-Announced Preset Changes (TTS), Live Clock + Battery % + GPS Speed pill, Night-Dim Low-Glare toggle, and GPS Speed-Linked Highway Boost (`>= 70 km/h`).
- **In-App YouTube Player (#32–#36)**: Sleep Timer (`15m/30m/60m/End of Track`) with smooth 5s fade-out + `⏻` shutdown, Track Repeat (`🔁`), Playback Speed (`0.75x–1.5x`), Auto-Skip unavailable tracks + Play History, and Long-Press Play Next Queue.
- **Automation, Sharing & Widgets (#37–#40)**: Per-App Auto-Preset Switching (Spotify, YT Music, YouTube, Audible, SoundCloud), 1-Tap Backup to `Downloads/Kokerqualizer/`, Compact 1-Line Copy/Paste Preset Share Codes (`KOKER1:...`), and 1x1 Compact Orb Home Widget.

## [1.6.7] - 2026-11-21
### Fixed
- **Universal Audio-Focus Stop on `⏻` Shutdown**: Briefly claims and releases exclusive `AudioFocusRequest` on shutdown so every playing audio app pauses immediately even without Notification Access, plus refreshes widget & Quick Settings tile.
- **Top Header Layout Polish**: Stopped sharing a single `LayoutParams` instance between `bubblePill` and `statusPill`, and added single-line ellipsizing so `KOKERQUALIZER` + pills + `⏻` stay crisply aligned on all screen widths.
- **YouTube Unmute Timer Deduplication**: Cleared prior `window.__kokerUnmuteInt` interval on rapid Next skips and cleared `initialIframeVideoId` cleanly on reset/mode switch.

## [1.6.6] - 2026-11-21
### Added
- **One-Tap Stop All Music & Shut Down Button (`⏻`)**: Added a quick red power-off button to the Main Deck top bar, Slide-out Drawer (`⏻ Stop All Music & Exit App`), Floating 3D Orb Popup, and Car Mode Dash (`⏻ STOP`). One tap pauses all active music (in-app YouTube + external Spotify/YT Music apps), preserves YouTube sign-in cookies, releases DSP, hides the floating bubble, clears the service notification, and exits the app cleanly.

## [1.6.5] - 2026-11-21
### Fixed
- **Fixed Songs Muting on Next/Skip**: Cleared YouTube mobile web's persisted muted `localStorage`/`sessionStorage` state, enforced unmute (`video.muted=false`, `volume=1.0`, `movie_player.unMute()`, and clicking YouTube's unmute overlay) on track transitions, `volumechange`, and `yt-navigate-finish`, and added `player.unMute()` + `setVolume(100)` across YouTube IFrame API playback hooks.

## [1.6.4] - 2026-11-21
### Fixed
- **YouTube Player Queue & Autoplay Respect**: Fixed queued track switching during IFrame boot (`pendingVideoId` vs `initialIframeVideoId`) without unnecessary HTML reloads, and respected `autoPlayOnStartup=false` in Full YouTube Web Mode.
- **Zero-Jitter Long-Press & No-Op Tap Guards**: Ignored sub-slop finger micro-jitter during 480ms EQ band long-press, skipped redundant saves on single knob taps without dragging, and prevented double `onMorphFinished` callbacks on Morph Pad double-tap reset.
- **State & Memory Guards**: Reset drag locks cleanly on Bubble collapse and Car Mode pause/rotation, sanitized blank imported preset IDs/names, and capped JSON import (2 MB) and HTTP sync reads (6 MB) against OOM.

## [1.6.3] - 2026-11-21
### Fixed
- **No More Sub-Panel Teardown Mid-Interaction**: Prevented background `ACTION_STATE_BROADCAST` updates (such as volume changes or test-tone sessions) from destroying active SeekBars, Sound Test Suite, Calibration Wizard, or YouTube search input.
- **Exact Long-Press Restore & No-Op Tap Guard**: Restored exact 10/15-band snapshots on long-press fine-tune cancel and skipped redundant saves when tapping a slider thumb without dragging.
- **Crash & Thread-Safety Hardening**: Eliminated TOCTOU null race on `SoundTestEngine.freqCallback`, guarded all `startActivity` chooser/overlay launches with `try/catch`, reused static `Handler` in `KokerMediaListenerService`, and restricted `CarModeActivity` to `android:exported="false"`.

## [1.6.2] - 2026-11-21
### Fixed
- **True Flat A/B Compare**: Disabled `DynamicsProcessing.Limiter` during A/B bypass and synced A/B, Loudness, Mono & Auto-Gain toggles across `EqService`, the floating 3D orb, notification, and widget.
- **Zero-Overhead Reverb**: Lazily instantiate `PresetReverb` only when acoustic space reverb is enabled and release it cleanly when turned `Off`.
- **2D Morph Pad & 15-Band Precision**: Fixed 2nd-drag Undo capture, sculpted 15-band curves directly without resampling blur, and auto-recentered morph base when sliders/knobs/presets change.
- **0.1 dB Fine Tuner & Sliders**: Prevented accidental audio jumps when long-pressing a slider thumb, synced manually typed text before nudge buttons, and fixed `-0` / `+0` display for small sub-1 dB offsets.
- **Lifecycle & Crash Hardening**: Cleared `EqEngine.statusListener` in `MainActivity.onPause()`, cleared `YouTubePlayerView` handler/listener on destroy, stopped `SoundTestEngine` when switching drawer panels, hid floating bubble dismiss zone on screen rotation, guarded async YouTube sync callbacks against destroyed Activities, and eliminated remote-bridge null races in Car Mode & Bubble popup.

## [1.6.1] - 2026-11-21
### Fixed
- Locked the floating 3D crystal orb and header bubble indicator to vivid **Neon Shocking Green (`#39FF14`)** (and dimmed emerald green when EQ is bypassed instead of turning grey), replacing the dark slate-blue sphere body with deep emerald-obsidian 3D glass shading and a stronger volumetric neon-green aura.

## [1.6.0] - 2026-11-21
### Added
- **Switchable 5 / 10 / 15-Band Pro EQ** (classic 2/3-octave studio ISO layout: `25 Hz – 16 kHz`) with **Long-Press `0.1 dB` Precision Fine Tuner** dialog.
- **Volume-Aware Auto-Loudness** (Fletcher-Munson contour that dynamically enriches bass & sparkle at low media volumes and tapers smoothly at high volume).
- **2D X/Y Sound Morph Pad** (collapsible zero-allocation glowing vector pad to drag-sculpt Deep Sub / Crystal Vocal / Warm / Punchy live).
- **Guided Speaker & Car Calibration Wizard** (7 stepped reference tones with safe level slider that auto-generates a compensated custom preset).
- **Acoustic Space Reverb** (`Off`, `Studio`, `Club`, `Hall`, `Cabin`) + **Mono Speaker** optimization toggle.
- **Restore Factory Presets** button inside Preset Library.

## [1.5.5] - 2026-11-21
### Fixed
- Prevented tapping the floating 3D orb to close its popup from immediately bouncing back open (`ACTION_OUTSIDE` + orb tap debounce).
- Added clean `YouTubePlayerView.stopAndReset()` when deleting the last saved playlist.
- Added defensive null-preset guards in `EqEngine`.

## [1.5.4] - 2026-11-21
### Performance & Fixes
- Eliminated per-frame `RadialGradient` / `LinearGradient` allocations inside `onDraw()` across the 3D orb, Visualizer, EQ Curve, and Rotary Knobs.
- Added screen-off battery saver to pause the 3D orb's 30fps loop when the screen is non-interactive.
- Cancelled snap/morph/knob `ValueAnimator`s cleanly on user touch and view detach.
- Added `NaN` / `Infinity` protection to `EqStore.clamp()`.
- Fixed YouTube mobile SPA `<video>` hook re-binding, auto-pausing YouTube during Sound Test tones, and live `FLAG_KEEP_SCREEN_ON` syncing in Car Mode.

## [1.5.3] - 2026-11-21
### Changed
- Updated main signature theme across the app, launcher icon, Home Screen widget, 3D orb, and default presets to electric **Neon Shocking Green (`#39FF14`)**.

## [1.5.2] - 2026-11-21
### Added
- Upgraded floating companion bubble into a 3D depth-of-field crystal glass orb with volumetric shading, subsurface rim bounce light, curved glass reflection, and orbiting bokeh stardust forming a pulsating glowing **K**.

## [1.5.1] - 2026-11-21
### Fixed
- Added Back key handling to collapse the floating bubble popup card.
- Fixed landscape/portrait orb edge snapping and made the floating popup scrollable and height-capped.
- Guarded all `WindowManager` overlay operations on the main thread.

## [1.5.0] - 2026-11-21
### Added
- Floating **Bubble Popup Companion** (`SYSTEM_ALERT_WINDOW`) with edge-snapping drag, drop-to-hide zone, quick preset switcher, Power/A-B/Highway Boost toggles, live Bass/MBC/Preamp sliders, and Now Playing media controls.

## [1.4.0 - 1.4.3] - 2026-11-20 / 2026-11-21
### Added & Fixed
- Multi-playlist **In-App YouTube Player** with automatic startup sync, 15-minute live refresh, YouTube `lockupViewModel` + RSS parsing, label-blocked embed fallback, Car Mode background playback continuity, persistent sign-in cookie flushing, and `moveTaskToBack` preservation on Back.

## [1.3.0 - 1.3.2] - 2026-11-20
### Added & Fixed
- Native `MediaSession` transport controls (`KokerMediaListenerService`) with live **Now Playing** display in Car Mode.
- Android 16 Predictive Back (`OnBackInvokedCallback`), landscape-to-portrait inset drift fix, two-tier MBC HAL fallback, zero-allocation reactive card glow, and scroll-through Preset Lock without toast spam.

## [1.2.0] - 2026-11-20
### Added
- True 3-band **Multiband Compressor (`Punch MBC`)**, **Wired/USB-C headphone auto-switching**, Car Mode **Highway Boost (+3 dB)** & live visualizer backdrop, animated preset morphing, bass-reactive neon glow, live Headroom/Auto-Gain telemetry, and **Audio Health Check**.

## [1.0.0 - 1.1.0] - 2026-11-20
### Added
- Initial release of Kokerqualizer: switchable 5/10-band ISO & Car-Sub EQ (±18 dB), vertical sliders/curve + Brush + Undo/Redo + Lock, live Bars/Wave/VU visualizer, retro rotary knobs, adaptive Car Mode, Bluetooth per-device automation, Sound Test suite, Quick Settings tile, interactive notification, Home Screen widget, and JSON backup/share.
