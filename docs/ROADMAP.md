# Roadmap

Where the project is going, derived directly from the [repository audit](AUDIT-2026-12-04.md). Every
item below is a link to the finding that justifies it — nothing here is invented scope.

| | |
|---|---|
| Current release | 2.0.18 (`versionCode` 72) |
| Basis | 40 audit findings (2026-12-04), 7 follow-up findings (2026-12-05), and 110 v2.0.18 findings (2026-12-28) |
| Dates | Deliberately none. Milestones are ordered, not scheduled |

Related: [Audit](AUDIT-2026-12-04.md) · [Architecture](ARCHITECTURE.md) · [Building](BUILDING.md) · [Testing](TESTING.md) · [CHANGELOG](../CHANGELOG.md)

## Status — 2026-12-04

The audit response pass closed most of M1, M2 and M3. Closed findings and what changed:

| Finding | Change |
|---|---|
| P0-1 / P4-5 | `app.properties` declares `targetSdk=36`/`compileSdk=36`; `build-apk.sh` passes them to `aapt2 link` and `d8` |
| P0-2 | The control is labelled **Center** and documented as centring, not downmixing |
| P0-3 | Deadline + End-of-Track persisted in `kokerqualizer_sleep_prefs`, restored by `EqService`, fade gated to 1 dB steps |
| P0-4 | Knob drags coalesced to ~32 ms with a trailing apply |
| P0-5 | `EqStore` writes on one background writer, coalesced |
| P1-1, P1-2, P1-3, P1-4, P1-6 | Receiver surface narrowed; no focus griefing; popups off + allowlist re-asserted; cookies scoped per host and flushed on lifecycle; visibility override removed |
| P1-5 | `ACCESS_NETWORK_STATE` removed |
| P2-1 | `KokerLog` ring buffer + a Health Check row for recovered engine/store failures |
| P2-3 (read side) | `Settings.copy()` + `getSettingsSnapshot()`; every engine pass reads one snapshot |
| P2-2, P2-6 | Import envelope/merge validation; poll drops to 15 s without notification access |
| P2-7, P2-8 | Pure `computeEffectiveGains`/`autoGainCompDb`/`resampleGains` in `EqStore`, covered by the harness; HAL fallback interpolates on a log axis |
| P3-2, P3-3, P3-5, P3-6, P5-2, P5-8 | 48 dp widget targets, contrast, 12 sp state text, adaptive + monochrome + round icon, dark window background |
| P3-1 | State-aware content descriptions on the deck, knobs, morph pad and orb; knobs expose SeekBar scroll actions; every deck band is its own adjustable virtual node; visualiser marked decorative |
| P4-1, P4-2, P4-3, P4-7 | `build-apk.sh`, CI workflow, named per-case test runner, expanded `.gitignore` |
| P4-6 | `NOTICE` records profile provenance and third-party device-name usage |
| P5-1 | Widgets diff their visible state before pushing |
| P5-4 | `KokerWork` is the one background dispatcher, stopped in `EqService.onDestroy()` |
| P5-5 | Rationale + "not now" + settings deep link for mic, Bluetooth, notification and Car Mode location requests |
| P3-4 | Deck dialogs, all Car Mode copy, the panel search hints and every status message moved into `strings.xml`; the status presenter removed the last inline Toast messages |
| P5-6 | All 47 Toast call sites replaced by one `KokerStatus` banner per activity; Toast only as the no-Activity fallback |
| P2-3 (write side) | `Settings` is copy-on-write: `getSettings()` returns copies and `updateSettings()` swaps a copy under the store lock; all 35 write sites converted |
| P2-5 | `setVisualizerPaused()` plus a screen-interactive guard; the deck pauses capture in Zen mode and while a sub-panel covers the spectrum |
| P5-3 | `configChanges` kept and documented; `MainActivity.onConfigurationChanged` re-applies insets and rebuilds an open panel |
| P4-5 | `tools/readme-versions.sh` renders the README support matrix from `app.properties`, and CI verifies it with `--check` |
| P1-1 (rate limit) | Bluetooth/boot forwarding deduped per (action, address) in a 4 s window |
| P5-7 | Fixed — every named deck region extracted (`MainBottomBarController`, `MainUndoController`, `MainPermissionController`, `MainBackupController`, `MainPresetBarController`, `MainTiltController`, `MainHeaderController`, `MainVisualizerController`, `MainEqDeckController`, `MainMorphPadController`); `MainActivity` 1,635 → 626 lines and is a composition root |

A ✅ in the milestone tables below marks work that shipped in that pass.

Still open: nothing on the audit. P2-1 stays **Partly fixed** by design (the UI-layer catches in
onboarding and dialogs remain silent), and the drawer's `DrawerPanels.Host` surface stays in the
activity on purpose.
[AUDIT-2026-12-04.md#implementation-status](AUDIT-2026-12-04.md#implementation-status) is the
per-finding record.

## How to use this page

- Pick the top unfinished item in the earliest open milestone. The ordering is dependency-driven, not
  preference-driven: later items are cheaper once earlier ones land.
- Every item names its audit anchor, so the rationale, evidence and suggested fix are one click away.
- When an item ships, add a [CHANGELOG](../CHANGELOG.md) entry and strike it here in the same PR.
- Anything not traceable to an audit ID needs a new finding first, so the reasoning is recorded.

## M1 — Ship-ability (blocking)

The app cannot be honestly released to a current Play target until these are done.

| # | Item | Finding |
|---|---|---|
| ✅ 1 | Declare `targetSdk=36` and `compileSdk=36`; make the build consume them; re-test foreground service, notifications, insets, back | [P0-1](AUDIT-2026-12-04.md#p0-1) |
| ✅ 2 | Throttle knob-drag DSP updates to the frame clock; reuse band arrays | [P0-4](AUDIT-2026-12-04.md#p0-4) |
| ✅ 3 | Move `EqStore.save()` to one background writer with debounce | [P0-5](AUDIT-2026-12-04.md#p0-5) |
| ✅ 4 | Make Mono actually downmix, or rename it | [P0-2](AUDIT-2026-12-04.md#p0-2) |
| ✅ 5 | Persist the sleep timer; smooth the fade; re-arm end-of-track on skip | [P0-3](AUDIT-2026-12-04.md#p0-3) |

Exit criteria: a signed release whose `targetSdkVersion` is current, with no per-touch full-chain
reapply and no main-thread whole-database write.

## M2 — Trust surface

Security and privacy work, all of it independently small.

| # | Item | Finding |
|---|---|---|
| ✅ 1 | Stop `BluetoothAndBootReceiver` from accepting unsolicited actions/extras | [P1-1](AUDIT-2026-12-04.md#p1-1) |
| ✅ 2 | Disable scripted popups; minimise and guard the `KokerYT` bridge | [P1-3](AUDIT-2026-12-04.md#p1-3) |
| ✅ 3 | Flush cookies on lifecycle boundaries only; scope playlist-sync cookies to their host | [P1-4](AUDIT-2026-12-04.md#p1-4) |
| ✅ 4 | Remove `ACCESS_NETWORK_STATE` (or actually use it) | [P1-5](AUDIT-2026-12-04.md#p1-5) |
| ✅ 5 | Stop forcing the player view visible; drive visibility from the controller | [P1-6](AUDIT-2026-12-04.md#p1-6) |
| ✅ 6 | Replace the audio-focus "griefing" shutdown with explicit session pauses | [P1-2](AUDIT-2026-12-04.md#p1-2) |

Exit criteria: no exported component accepts unauthenticated input; the permission list matches
[PRIVACY.md](PRIVACY.md) exactly.

## M3 — Verifiable quality

Make the tree self-checking. This milestone unblocks all the later refactors.

| # | Item | Finding |
|---|---|---|
| ✅ 1 | Commit `build-apk.sh` driving aapt2 → javac → d8 → zipalign → apksigner | [P4-1](AUDIT-2026-12-04.md#p4-1) |
| ✅ 2 | GitHub Actions: `-Xlint:all` compile + test harness on every PR, build + `SHA256SUMS` on tag | [P4-2](AUDIT-2026-12-04.md#p4-2) |
| ✅ 3 | Split the harness into named cases with per-case isolation | [P4-3](AUDIT-2026-12-04.md#p4-3) |
| ✅ 4 | Extract `computeEffectiveGains()` and test it; interpolate the HAL fallback mapping | [P2-8](AUDIT-2026-12-04.md#p2-8), [P2-7](AUDIT-2026-12-04.md#p2-7) |
| ✅ 5 | Validate import envelopes, merge settings by field, regenerate colliding preset IDs | [P2-2](AUDIT-2026-12-04.md#p2-2) |
| ✅ 6 | Add failure logging behind a debug flag so the 120 swallowed exceptions are diagnosable | [P2-1](AUDIT-2026-12-04.md#p2-1) |
| ✅ 7 | Extend `.gitignore` to keystores, IDE files, build output | [P4-7](AUDIT-2026-12-04.md#p4-7) |

Exit criteria: a red PR cannot merge; a release cannot be built from an untested tree; the published
APK's version and checksum are reproducible.

## M4 — Correctness cleanup

| # | Item | Finding |
|---|---|---|
| ✅ 1 | Make `Settings` copy-on-write and swap atomically — readers get snapshots, every write goes through `updateSettings()`, 35 sites converted | [P2-3](AUDIT-2026-12-04.md#p2-3) |
| ✅ 1b | Single source of truth for A/B — verified: one stored id, cleared on delete, derived mode self-heals | [P2-4](AUDIT-2026-12-04.md#p2-4) |
| ✅ 2 | Stop visualiser capture when nothing is visible / screen off — paused in Zen mode, while a panel is open, and whenever the screen is not interactive | [P2-5](AUDIT-2026-12-04.md#p2-5) |
| ✅ 3 | Guard `appWatchTick` on automation-enabled + notification access + screen on | [P2-6](AUDIT-2026-12-04.md#p2-6) |

## M5 — Reachability and polish

| # | Item | Finding |
|---|---|---|
| ✅ 1 | Extract `res/values/strings.xml` — shell, widgets, channel, permissions, measurement, deck dialogs, all Car Mode copy, panel hints, panel body copy and status messages done (218 strings) | [P3-4](AUDIT-2026-12-04.md#p3-4) |
| ✅ 2 | Content descriptions and adjustable virtual views for every canvas control — descriptions, knob scroll actions and per-band deck nodes done | [P3-1](AUDIT-2026-12-04.md#p3-1) |
| ✅ 3 | 48 dp widget targets; `paddingStart`/`End`; readable mini-widget text; contrast pass | [P3-2](AUDIT-2026-12-04.md#p3-2), [P3-3](AUDIT-2026-12-04.md#p3-3), [P3-6](AUDIT-2026-12-04.md#p3-6) |
| ✅ 4 | Adaptive + monochrome icon, `roundIcon` | [P3-5](AUDIT-2026-12-04.md#p3-5), [P5-8](AUDIT-2026-12-04.md#p5-8) |
| ✅ 5 | Dark `windowBackground` to kill the cold-start flash | [P5-2](AUDIT-2026-12-04.md#p5-2) |
| ✅ 6 | Diff widget state before pushing; stop refresh storms | [P5-1](AUDIT-2026-12-04.md#p5-1) |
| ✅ 7 | One dispatcher for sync work, shut down with the service | [P5-4](AUDIT-2026-12-04.md#p5-4) |
| ✅ 8 | Replace all Toasts with one status presenter — `KokerStatus` banner, Toast only when no Activity exists | [P5-6](AUDIT-2026-12-04.md#p5-6) |
| ✅ 9 | Per-permission rationale flows with a usable "not now" path — done for mic, Bluetooth, notifications and Car Mode location | [P5-5](AUDIT-2026-12-04.md#p5-5) |
| ✅ 10 | Continue breaking `MainActivity` into controllers — bottom bar, undo/redo, permissions, backup, preset bar, tilt card, header, visualiser/glow, EQ deck and morph pad extracted; the activity is a composition root | [P5-7](AUDIT-2026-12-04.md#p5-7) |

## Beyond the audit

Items here are product features, not audit findings, so they carry no `P#` id. They are recorded so
the design decisions and their limits stay traceable.

| Feature | Status | Design record |
|---|---|---|
| **Mic Measurement Assistant** — six seconds of pink noise, microphone capture, conservative correction curve saved as a new preset | Shipped and verified in 2.0.8–2.0.14 | [Architecture](ARCHITECTURE.md#measurement-assistant) · [Privacy](PRIVACY.md#microphone--audio-capture) · [Testing](TESTING.md) |
| **Measurement history** — last five applied measurements, each reloadable or comparable A/B against the preset that was active before measuring; rows follow preset renames and are dropped when their preset is deleted | Shipped and verified in 2.0.4–2.0.14 | [Architecture](ARCHITECTURE.md#measurement-assistant) · [Privacy](PRIVACY.md#microphone--audio-capture) · [Testing](TESTING.md) |

Known limits, stated in the UI as well: a single microphone cannot separate speaker, room and its own
response; the absolute level is unknown, so only the shape of the curve is used; mono capture hides
stereo placement; correction is cut-only by default and limited to ±6 dB per band with a 6 dB total
boost budget. A future improvement would be a per-channel measurement and a calibrated mic profile,
neither of which fits the zero-dependency constraint today.

## Housekeeping done in the 2026-12-04 documentation pass

- `SECURITY.md` version table corrected from 1.5.x to the current line
  ([P4-4](AUDIT-2026-12-04.md#p4-4)).
- This documentation set created: [audit](AUDIT-2026-12-04.md),
  [architecture](ARCHITECTURE.md), [building](BUILDING.md), [testing](TESTING.md),
  [privacy](PRIVACY.md), [roadmap](ROADMAP.md), [docs index](README.md), and
  [PR template](../.github/PULL_REQUEST_TEMPLATE.md).
- `README.md` and `CONTRIBUTING.md` now link into the set.

## Explicitly out of scope

Recorded so it does not get re-proposed: adding Gradle/AndroidX, adding a media playback service
behind the WebView player, adding a backend or cloud preset sync, and adding analytics — each would
break a stated constraint in [Architecture](ARCHITECTURE.md#deliberate-constraints) or
[PRIVACY.md](PRIVACY.md).
