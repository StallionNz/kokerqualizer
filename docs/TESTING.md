# Testing

What is tested, what is not, and how to run it. The short version: a plain-Java harness exercises the
model, codec and gain-curve layer. The curve arithmetic that used to be trapped inside
`EqEngine.applyCurrent()` now lives in pure `EqStore` functions and is covered here
([audit P2-8](AUDIT-2026-12-04.md#p2-8)); what remains untested is the Android plumbing around it —
effect binding, session handling, lifecycle and every `View`.

Related: [Building](BUILDING.md) · [Architecture](ARCHITECTURE.md) · [Audit](AUDIT-2026-12-04.md) · [Roadmap](ROADMAP.md)

## The harness

| | |
|---|---|
| Entry point | `tests/KokerUnitTests.java` — `public static void main(String[])` |
| Support | `tests/android/util/Base64.java` and `tests/org/json/*.java` — pure-JVM test shims, see below |
| Framework | none — a `check(String name, boolean cond)` assertion helper plus a `runCase(...)` runner that isolates each case |
| Exit status | `0` all passed, `1` if any assertion failed or a case threw — safe for CI |
| Shipped in APK | no |

Each check is one line: `check("clamp NaN -> 0", EqStore.clamp(Float.NaN, -18f, 18f) == 0f);`.
Checks live in named `private static void` cases that `main` registers with `runCase`, which catches
anything the case throws and keeps going, so one broken case cannot hide the rest
([audit P4-3](AUDIT-2026-12-04.md#p4-3)). Each case prints `ok   <name> (N ms)` or `FAIL <name>`;
failed assertions print `FAIL: <name>` to stderr, and the run ends with
`KokerUnitTests: N assertions passed, M failed.`

**Why the Base64 and JSON shims exist:** `AutoEqCatalog` uses `android.util.Base64` for the `KOKER1:`
share code, and `EqStore` uses `org.json.JSONObject` / `JSONArray` for backup and preset JSON. On a
desktop JVM both packages come from `android.jar` as stubs that throw `RuntimeException("Stub!")`, so
`tests/android/util/Base64.java` and `tests/org/json/{JSONException,JSONObject,JSONArray}.java` are
compiled ahead of the platform jar and shadow them during CLI tests (none of `tests/` is shipped in
the APK). Any new test that needs another `android.util` class will need the same treatment — which
is a strong argument for keeping pure logic in classes that do not import `android.*`.

## Run it

```bash
export ANDROID_HOME="$HOME/android-sdk"
PLATFORM="$ANDROID_HOME/platforms/android-36/android.jar"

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
echo "exit=$?"
```

The same class list is documented in the header comment of `KokerUnitTests.java` — keep the two in
sync. CI runs exactly this list ([audit P4-2](AUDIT-2026-12-04.md#p4-2), `.github/workflows/ci.yml`),
while `build-apk.sh` owns the shipping build ([P4-1](AUDIT-2026-12-04.md#p4-1)).

Only the classes actually referenced are compiled, which is why the list is explicit rather than
`find java -name '*.java'`: compiling a `View` subclass pulls in the whole framework and fails on a
plain JVM.

## What is covered

| Area | Checks |
|---|---|
| Numeric safety | `clamp` with `NaN`, `±Infinity`, above-max, below-min |
| Text safety | `firstCodePoint` with ASCII, blank input, surrogate pairs (emoji monogram) |
| Band math | `resample10To15`, `to5Bands`, including `null` input |
| Band editing | `apply5BandChange` keeps 10- and 15-band arrays consistent |
| Preset copying | `EqPreset.copy()` normalises to 10 bands, derives 15, leaves the source untouched |
| Labels | `limiterCeilingLabel`, `bassStyleName`, `reverbName` — including unknown-index fallback |
| Share codes | `KOKER1:` encode/decode round-trip |
| Catalog | `AutoEqCatalog` profile caching |
| YouTube parsing | playlist URL parsing across both known page schemas, and the player host allowlist (document hosts versus sign-in, media and rejected Google hosts) |
| Session broadcasts | `AudioSessionGate` accepts an observed playback, delays a session the platform did not list, and rejects an unknown open that names no package |
| Measurement capture | `PcmFramer` joins short microphone reads into one FFT frame and keeps the leftover tail |
| Gain curve | `computeEffectiveGains` — flat preset, ±18 dB clamp, NaN/Infinity bands, tilt, loudness weight, solo window, highway boost ([P2-8](AUDIT-2026-12-04.md#p2-8)) |
| Auto-gain | `peakGainDb` and `autoGainCompDb` — threshold, 0.55 dB/dB slope, 12 dB cap, non-finite input |
| Band mapping | `interpolateGainAt` / `resampleGains` — log-axis midpoint, endpoint clamping, monotonicity, empty and null layouts ([P2-7](AUDIT-2026-12-04.md#p2-7)) |
| Measurement DSP | Impulse FFT flatness, tone peak bin, Hann normalisation, zero-padding, band response, normalisation, dip → boost, cut-only, trust window, deadband, ±6 dB cap, 6 dB boost budget, quality flags, log-axis gain mapping ([architecture](ARCHITECTURE.md#measurement-assistant)) |
| Backup dry-run validation | `EqStore.validateBackupJson` — full v4 envelope, Downloads privacy backup (no `btRules`), single-preset and legacy bare `bands10` envelopes, empty/oversized (>2 MB), truncated/non-object/trailing JSON, foreign `app`, invalid/future `formatVersion`, wrong-type inner arrays/objects, and warnings for duplicate preset IDs, missing `activePresetId` and unknown fields |

That list is the project's real safety net: it is why a preset cannot corrupt itself through a bad
slider value, and why the curve a 5-band HAL receives is the same shape the deck draws.

## What is not covered

Ranked by risk — these are the tests worth writing next:

1. **`EqStore` persistence round-trip** — save → load → compare, and the migration path for
   `formatVersion` ([P2-2](AUDIT-2026-12-04.md#p2-2)). The store needs a `Context`, so this either
   needs a fake prefs layer or a pure serialise/deserialise entry point.
2. **`EqStore.importJson` live store mutation** — dry-run envelope/type/warning validation is covered via `EqStore.validateBackupJson`, while live `SharedPreferences` merge behaviour still awaits a fake prefs layer ([P2-2](AUDIT-2026-12-04.md#p2-2)).
3. **Sleep timer** — deadline persistence and end-of-track re-arm
   ([P0-3](AUDIT-2026-12-04.md#p0-3)).
4. **Intent handling** — extra validation in `BluetoothAndBootReceiver`
   ([P1-1](AUDIT-2026-12-04.md#p1-1)).
5. **`Settings` snapshot isolation** — a test that mutates settings from one thread while the curve
   is computed from another, once [P2-3](AUDIT-2026-12-04.md#p2-3) makes `Settings` immutable.
6. **Anything visual** — no instrumentation, no screenshot tests, no emulator job. All UI verification
   is manual and described in [CONTRIBUTING.md](../CONTRIBUTING.md#pull-request-checklist).
7. **Measurement capture on real hardware** — `MeasurementAnalyzer` is covered, but `AudioRecord`,
   `AudioTrack`, device mic response, speaker placement and room acoustics are not. The first real
   check is the manual matrix row below.

<a id="adding-a-test"></a>
## Adding a test

1. Write a `private static void` method, then register it in `main` with
   `runCase("what it proves", KokerUnitTests::yourMethod)` — never call it directly, or one throw
   aborts the remaining cases.
2. Use one `check(...)` per assertion with a name that reads as a sentence.
3. If it needs Android types, check whether the logic can be extracted into a pure static method
   first — that is the preferred fix, because it improves the production code too.
4. Run the harness and confirm the exit status is `0`.
5. If you had to add a class to the `javac` list, update the header comment and this page.

<a id="manual-test-matrix"></a>
## Manual test matrix

Until instrumented tests exist, every release must be hand-checked against this table. It is the same
checklist referenced from the PR template.

| Scenario | What to confirm |
|---|---|
| Fresh install, no permissions | Deck loads, EQ applies, no crash, permission prompts appear one at a time |
| Preset drag | No jank, curve follows the finger, sound follows the curve |
| Rotation, portrait ↔ landscape | Deck, orb and Car Mode re-layout; no lost knob focus; an open sub-panel and the preset chip strip re-fit without a recreate ([P5-3](AUDIT-2026-12-04.md#p5-3)) |
| Bluetooth connect / disconnect | Auto-start, assigned preset, return-to-speaker on disconnect; one connection starts the service once, not twice ([P1-1](AUDIT-2026-12-04.md#p1-1)) |
| Screen off for 10 minutes | DSP still applied, battery not visibly drained, visualiser not capturing |
| Sleep timer 15 min | Audio fades and stops; survives a process death only after
[P0-3](AUDIT-2026-12-04.md#p0-3) |
| Widget buttons | All three work; a broadcast from another app is rejected |
| In-app YouTube | Sign-in persists, playlist syncs, embed fallback works |
| Shutdown ⏻ | Effect released, orb removed, notification gone, other apps paused |
| TalkBack | Every deck band is focusable and adjustable in 0.5 dB steps, the rotary knobs expose scroll actions, and the morph pad/orb announce their state ([P3-1](AUDIT-2026-12-04.md#p3-1)) |
| Mic measurement | Six seconds of pink noise on speakers; a usable result shows per-band cuts; the previous preset is restored on stop and on leaving the panel; the new preset is not applied over the old one |
| Measurement history | Create two measured presets; both appear newest-first with time and cut/boost summary; **Load** activates one; **A/B** activates it and taps compare against the earlier preset; deleting a row keeps the preset; rename a measured preset and its row shows the new name; delete a measured preset and its row disappears (and an A/B row pointing at it falls back to flat) |
| Status banner | Copy a preset, queue a track and set a sleep timer in quick succession: one banner replaces the previous message, TalkBack announces it, tapping dismisses it, and nothing stacks at the bottom of the screen |

<a id="audio-focus-regression-matrix"></a>
## Audio/Focus regression matrix

Audio routing and audio focus are the easiest things to break without a crash. Work through this
matrix after any change to `EqEngine`, `EqService`, `MicMeasurementSession`, `SoundTestEngine`,
`YouTubePlayerView` or the Health Check. Every row is a manual check on a real device; watch the
**Audio Health Check** panel while you do it, since its read-only rows report the live state.

| # | Setup | Action | What to confirm |
|---|---|---|---|
| 1 | EQ on, playing music on speaker | Open Audio Health Check | **DSP Hook Mode & Audio Session** shows the configured hook and the same session id the player uses; **Live Audio Capture** matches what you can see (bars/glow moving means "Capturing"). |
| 2 | Music playing | Connect Bluetooth, then disconnect | The DSP row's **Output** label follows the device; no double service start; music returns to the speaker after disconnect. |
| 3 | Settings → hook mode | Switch between Global, Session and Dual | **DSP Hook Mode** label changes on the next Health Check refresh; audio keeps playing; no forced engine re-init loop. |
| 4 | Orb glow on, mic granted | Lock the screen, then unlock | While locked, **Live Audio Capture** is either "Idle" or "paused". After unlock it returns to "Capturing" without a permission prompt. |
| 5 | Mic permission denied | Reopen Health Check | **Live Audio Capture** warns instead of claiming capture; **Song Skip** and mic rows show their own independent status; granting permission changes only the capture rows. |
| 6 | No playlist synced this install | Open Health Check | **YouTube Playlist Sync** says "No playlist sync attempted this session" with no error badge. |
| 7 | YouTube tab, sync a playlist | Sync while online, then offline; sync a private/empty playlist | Row shows "Last sync OK — N track(s)", then "Last sync failed..." when offline, and "found no tracks" for private/empty. No toast is duplicated on a failed sync. |
| 8 | Mic measurement | Start a run, watch Health Check, then let it finish and stop it early a second time | Row shows "Running — mic capture + pink-noise stimulus" while active, then "Idle" afterwards. Audio focus is abandoned: another app can play immediately after the run. |
| 9 | Mic measurement + incoming call | Start a run, let a call take focus | Measurement stops on focus loss, EQ state is restored, row returns to "Idle"; no stuck pink noise after the call. |
| 10 | Sound test + other app | Start a sound test, launch another music app | Sound test stops on focus loss and does not fight the other app; no AudioTrack leak on repeated start/stop. |
| 11 | PLAY_AUDIO app-op blocked | Force-stop from a locked-down setup, reopen Health Check | **Android Audio Output** stays amber/known-blocked and does not show a green check; the read-only rows never claim a permission was granted. |
| 12 | Recoverable errors | Trigger a swallowed failure (e.g. deny mic then enable glow), reopen Health Check | **Recoverable Engine Errors** counts it and shows a bounded last summary; **Clear Log** resets to "None this session" and does not touch audio state. |
| 13 | Deck with a playing in-app YouTube track | Tap CAR in the deck bottom bar | The deck track keeps playing in Car Mode (now-playing strip shows the track and the play/pause state follows the deck player); returning to the deck keeps playback. |

Rows 1–7 and 11–13 are read-only: a failing row must never "fix" itself by changing routing, DSP,
permissions or focus. Rows 8–10 are the focus hand-off cases where a leaked `AudioFocusRequest` or a
missed `abandonAudioFocusRequest` shows up as audio that keeps playing after the app should have
yielded.

## See also

- [Building](BUILDING.md#run-the-tests) — the same commands in the build context
- [Architecture](ARCHITECTURE.md) — why `EqEngine` is hard to test today
- [Audit](AUDIT-2026-12-04.md#p2-8) — the testability finding
- [Roadmap](ROADMAP.md) — when coverage work is scheduled
