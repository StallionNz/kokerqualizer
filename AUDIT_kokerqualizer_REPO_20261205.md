# Audit: kokerqualizer — repo — 2026-12-05

**Scope:** repository root at the current checkout. `build/` is gitignored generated output and was not judged. No live device, no network calls against YouTube or GitHub Actions.
**Source ref:** `9a5e798` on `main`; worktree clean when the sweep ran
**Load assumed:** one person on their own phone. Other installed apps are a lower-trust principal. YouTube pages loaded in the in-app view are a lower-trust principal.
**Method:** `audit_sweep.py` full sweep, then a read of manifests, CI, the store, the audio service, the YouTube view, preset-lock call sites, and the measurement session. An attacker pass and a maintainer pass were done in this session before the findings below were kept. Citations were checked with `check_citations.py`.

## Executive summary

| Severity | Count |
|---|---|
| critical | 0 |
| high | 1 |
| medium | 5 |
| low | 2 |

**Recommendation:** fix before next release
**Coverage:** 93 files profiled. 8 read in full. About 20 skimmed on the paths that matter. The rest of the UI, resources, and doc bodies were not read line by line.
**Confidence:** high for the cited paths, medium overall because most of the 54 source files were not read end to end

This is a partial audit. The gaps are named below. Nothing here was treated as a complete clean bill.

## What this project does

Kokerqualizer is a pure-Java Android equalizer (`com.buddyapps.kokerqualizer`, version 2.0.3). It applies a graphic EQ and related effects to audio on the phone, draws a floating orb and a car screen, and plays YouTube playlists inside a WebView. It is built for one person, not for many users on a server. Other apps on the same phone, and pages inside the YouTube view, are the trust boundaries that matter.

## Findings

### [P1] Reject audio-session broadcasts that any app can forge — `java/com/buddyapps/kokerqualizer/EqService.java:309`

- **Axis:** security
- **Severity:** high
- **Verdict:** confirmed
- **Evidence:** `registerDynamicReceivers` adds `AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION` and `ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION` and, on API 33+, registers that receiver with `Context.RECEIVER_EXPORTED` and no broadcast permission (`java/com/buddyapps/kokerqualizer/EqService.java:303`). The older branch registers the same filter with the two-argument `registerReceiver`, which is exported by default (`java/com/buddyapps/kokerqualizer/EqService.java:311`). `onExternalSessionOpened` stores any session id greater than 0 and rebuilds the effect chain (`java/com/buddyapps/kokerqualizer/EqEngine.java:239`). With the default hook mode `HOOK_DUAL` (`java/com/buddyapps/kokerqualizer/EqStore.java:328`), `chooseTargetSession` uses that id (`java/com/buddyapps/kokerqualizer/EqEngine.java:264`). The manifest comment says other apps cannot reach these actions (`AndroidManifest.xml:74`). That was true only of the manifest receiver. The runtime receiver puts them back.
- **Scenario:** While the EQ is on and hook mode is Dual, another installed app sends `android.media.action.OPEN_AUDIO_EFFECT_CONTROL_SESSION` with `android.media.extra.AUDIO_SESSION` set to a positive integer and `setPackage("com.buddyapps.kokerqualizer")`. The engine drops the current chain and attaches to that session. A matching `CLOSE` sets `lastOpenedMediaSession` back to 0 and releases the chain (`java/com/buddyapps/kokerqualizer/EqEngine.java:249`).
- **Consequence:** Any app on the phone can pull the equalizer off the user's music or shut the effect chain off. The control the December audit said it had closed is not closed.
- **Fix:** Keep the receiver exported only if music apps must still deliver this broadcast, and ignore an open or close whose session id is not one you just observed from a real playback. Do not treat a bare positive integer as proof. Marking the receiver not-exported would also block legitimate music apps, so that alone is the wrong fix.
- **Verify:** From a second test app, send the open action with session id `1` while a song is playing through Kokerqualizer in Dual mode. Before the fix the effect chain rebuilds onto session 1. After the fix the chain stays on the session that was actually playing.
- **Confidence:** high — the register call, the session store, the default hook mode, and the target picker were all read. No device broadcast was sent.

### [P1] Clear the component before the YouTube view launches an intent — `java/com/buddyapps/kokerqualizer/YouTubePlayerView.java:120`

- **Axis:** security
- **Severity:** medium
- **Verdict:** confirmed
- **Evidence:** `shouldOverrideUrlLoading` blocks `javascript`, `file`, `data`, and `content`. Every other scheme, including `intent`, is turned into an activity start. An `intent:` URL is parsed with `Intent.URI_INTENT_SCHEME` (`java/com/buddyapps/kokerqualizer/YouTubePlayerView.java:120`). The code adds `FLAG_ACTIVITY_NEW_TASK` and, for `intent:` URLs, `CATEGORY_BROWSABLE`, then calls `startActivity` (`java/com/buddyapps/kokerqualizer/YouTubePlayerView.java:123`). It never calls `setComponent(null)` or `setSelector(null)`, and it does not check `isForMainFrame()`.
- **Scenario:** The in-app YouTube page, or an iframe or redirect inside it, navigates to `intent:#Intent;component=some.exported.activity;end` or to an `intent:` URL that carries `FLAG_GRANT_READ_URI_PERMISSION`. The WebView launches that component from this app.
- **Consequence:** A page the user did not choose as an Android intent can open a specific activity on the phone, including this app's own activities, and can carry grant flags that were embedded in the URL.
- **Fix:** After `parseUri`, set the component and the selector to null, keep only `CATEGORY_BROWSABLE`, and drop grant flags. Do this for main-frame navigations the user would expect to leave the page, and do not call `startActivity` for subframe loads.
- **Verify:** Load a test page in the player WebView that navigates to an `intent:` URL naming `CarModeActivity`. Before the fix, Car Mode opens. After the fix, the explicit component is dropped and that private activity does not open.
- **Confidence:** high — the parse and the launch are in one method. Whether a given YouTube page actually redirects to `intent:` was not measured on a phone.

### [P2] Stop treating every Google host as YouTube — `java/com/buddyapps/kokerqualizer/YouTubePlayerView.java:598`

- **Axis:** security
- **Severity:** medium
- **Verdict:** confirmed
- **Evidence:** `isTrustedYouTubeHost` returns true for any host equal to `google.com` or ending in `.google.com`, `.googleapis.com`, `.gstatic.com`, or `.ytimg.com` (`java/com/buddyapps/kokerqualizer/YouTubePlayerView.java:598`). A trusted https URL is loaded inside the WebView (`java/com/buddyapps/kokerqualizer/YouTubePlayerView.java:117`). The same WebView exposes `KokerYT` to every frame (`java/com/buddyapps/kokerqualizer/YouTubePlayerView.java:307`). `sites.google.com` and `script.google.com` match `.google.com`. `storage.googleapis.com` matches `.googleapis.com`. Those hosts serve HTML that other people publish.
- **Scenario:** In full web mode the user follows a link, or the page redirects, to `https://sites.google.com/...` or `https://storage.googleapis.com/.../page.html`. That page stays in the WebView and calls `KokerYT.nextTrackId()`, `KokerYT.onState(0)`, or `KokerYT.openCurrentWatch()`.
- **Consequence:** The page learns the next video id in the user's queue and can mark the track ended, which advances playback, or force the watch page to load. It does not get the YouTube cookies through the Java bridge. Same-origin rules still hide those.
- **Fix:** Allow only the YouTube hosts the player needs, plus the Google accounts host used for sign-in. Do not allow `sites.google.com`, `script.google.com`, or `storage.googleapis.com`.
- **Verify:** Call `loadDirectUrl("https://sites.google.com/")`. Before the fix the page loads in the player. After the fix the method returns without loading it. A page on an allowed host that iframes a sites.google.com document should also fail to see `KokerYT` if the interface is limited to the YouTube origin.
- **Confidence:** high for the host match and the bridge. Medium for how often a normal session navigates there. The code path does not depend on that frequency.

### [P1] Enforce preset lock in the store, not only on some buttons — `java/com/buddyapps/kokerqualizer/BubblePopupController.java:255`

- **Axis:** correctness
- **Severity:** medium
- **Verdict:** confirmed
- **Evidence:** Deck knobs and the reverb pills return early when `presetLocked` is set (`java/com/buddyapps/kokerqualizer/MainKnobRackController.java:147`). These paths write the live preset and then save it with no such check: the orb bass, punch, and preamp sliders (`java/com/buddyapps/kokerqualizer/BubblePopupController.java:255`, `java/com/buddyapps/kokerqualizer/BubblePopupController.java:267`, `java/com/buddyapps/kokerqualizer/BubblePopupController.java:280`, saved at `java/com/buddyapps/kokerqualizer/BubblePopupController.java:376`); the Car Mode bass slider and the landscape knob, whose lock flag is hardcoded false (`java/com/buddyapps/kokerqualizer/CarModeActivity.java:552`, `java/com/buddyapps/kokerqualizer/CarModeActivity.java:596`, `java/com/buddyapps/kokerqualizer/CarModeActivity.java:607`); the ISO / Car Sub pill, which flips `carSubMode` (`java/com/buddyapps/kokerqualizer/MainEqDeckController.java:85`); and clip auto-trim, which subtracts 2 dB from preamp (`java/com/buddyapps/kokerqualizer/EqEngine.java:171`, called from `java/com/buddyapps/kokerqualizer/MainVisualizerController.java:126`). `addOrUpdatePreset` does not look at the lock.
- **Scenario:** The user turns Preset Lock on, then moves Bass Boost on the orb or in Car Mode, taps ISO, or taps the clip counter.
- **Consequence:** The locked preset changes and is written to storage. Lock only covers the controls that remembered to check it.
- **Fix:** Make one write path for preset edits, and refuse it while `presetLocked` is true. Call that path from the orb, Car Mode, the ISO pill, and auto-trim.
- **Verify:** Lock a preset, move the orb bass slider, leave the app, and reopen it. Before the fix the bass value stuck. After the fix it is unchanged and the lock message is shown. Repeat for the Car Mode knob, the ISO pill, and the clip-counter tap.
- **Confidence:** high — each writer was read, and the deck knobs were read as the control that does check the lock.

### [P2] Keep short microphone reads instead of dropping them — `java/com/buddyapps/kokerqualizer/MicMeasurementSession.java:186`

- **Axis:** correctness
- **Severity:** medium
- **Verdict:** confirmed
- **Evidence:** The capture loop asks `AudioRecord.read` for `FFT_SIZE` samples (2048) (`java/com/buddyapps/kokerqualizer/MicMeasurementSession.java:159`, `java/com/buddyapps/kokerqualizer/MicMeasurementSession.java:169`). A frame is stored only when `read == MeasurementAnalyzer.FFT_SIZE` (`java/com/buddyapps/kokerqualizer/MicMeasurementSession.java:186`). A shorter positive read is counted for clipping and then discarded. `MeasurementAnalyzer` marks the run unusable when fewer than 8 frames were stored (`java/com/buddyapps/kokerqualizer/MeasurementAnalyzer.java:55`, `java/com/buddyapps/kokerqualizer/MeasurementAnalyzer.java:289`). `AudioRecord.read` is allowed to return fewer samples than requested.
- **Scenario:** The HAL returns 1024 samples at a time for the whole six-second capture. Every read fails the equality check. `frames` stays 0. The assistant reports an unusable measurement.
- **Consequence:** The new measurement assistant can finish a full listen and still produce no curve, on a phone whose recorder does not fill 2048 samples per read. Samples that were captured are thrown away, so retrying does not help if the chunk size stays short.
- **Fix:** Append samples into a rolling buffer and run the FFT on every full 2048 you have accumulated. Do not require a single `read` to return the whole frame.
- **Verify:** A unit test that feeds the capture loop three reads of 1024 samples from a known tone should produce at least one spectrum frame. Today that input produces zero frames.
- **Confidence:** medium — the drop is certain from the source. How often this phone's recorder returns a short read was not measured.

### [P2] Pin the CI actions to a commit — `.github/workflows/ci.yml:27`

- **Axis:** security
- **Severity:** medium
- **Verdict:** confirmed
- **Evidence:** The workflow checks out the repo and builds a signed APK on every push and pull request (`.github/workflows/ci.yml:5`, `.github/workflows/ci.yml:40`). Every action is a moving tag: `actions/checkout@v4` (`.github/workflows/ci.yml:18`), `actions/setup-java@v4` (`.github/workflows/ci.yml:21`), `android-actions/setup-android@v3` (`.github/workflows/ci.yml:27`), `actions/cache@v4` (`.github/workflows/ci.yml:35`), `actions/upload-artifact@v4` (`.github/workflows/ci.yml:73`). `android-actions/setup-android` is a third-party action and it runs before `build-apk.sh`. The job also caches `~/.android/debug.keystore` and uploads the APK.
- **Scenario:** The owner of `android-actions/setup-android` moves the `v3` tag to a new commit. The next push to this repo runs that commit with the checkout on disk.
- **Consequence:** That step can change `build-apk.sh` or the packaged classes before the APK is signed and uploaded. Anyone who installs the CI artifact gets the substituted build. The job token is `contents: read`, so it cannot push to the repo. It can still replace the artifact.
- **Fix:** Pin each action to a full commit SHA. Pin the third-party Android setup first.
- **Verify:** `ci.yml` contains 40-character SHAs and no `@v3` or `@v4` tags. Re-run the workflow and confirm the APK still builds.
- **Confidence:** high that the tags are unpinned. The tag has not been observed moving.

### [P3] Show why a backup import failed — `java/com/buddyapps/kokerqualizer/MainBackupController.java:124`

- **Axis:** correctness
- **Severity:** low
- **Verdict:** confirmed
- **Evidence:** A backup over 2 MB throws `IllegalArgumentException` with the text `Backup file too large (>2 MB)` (`java/com/buddyapps/kokerqualizer/MainBackupController.java:115`). The catch that wraps the read ignores that text and always shows `status_import_failed` (`java/com/buddyapps/kokerqualizer/MainBackupController.java:123`). Export uses `t.getMessage()` in its failure string (`java/com/buddyapps/kokerqualizer/MainBackupController.java:93`).
- **Scenario:** The user imports a backup larger than 2 MB.
- **Consequence:** The banner says the import failed, with no mention of the size limit. The same banner is used for a corrupt file, so the user cannot tell which fix to try.
- **Fix:** Pass `t.getMessage()` into the import failure string, the way export already does.
- **Verify:** Import a file larger than 2 MB. The banner should contain `Backup file too large`.
- **Confidence:** high — both the throw and the catch were read.

### [P3] Snapshot presets before the background writer encodes them — `java/com/buddyapps/kokerqualizer/EqStore.java:678`

- **Axis:** correctness
- **Severity:** low
- **Verdict:** confirmed
- **Evidence:** Settings writes go through `updateSettings`, which copies, swaps, then saves (`java/com/buddyapps/kokerqualizer/EqStore.java:816`). Preset edits do not. `getActivePreset` returns the live object (`java/com/buddyapps/kokerqualizer/EqStore.java:852`). The deck writes `bands10` and `bands15` on that object before it takes the store lock (`java/com/buddyapps/kokerqualizer/MainEqDeckController.java:170`). `saveNow` holds the lock and calls `toJson()` on those same objects (`java/com/buddyapps/kokerqualizer/EqStore.java:678`). A writer already inside `toJson` can observe a mix of old and new band values. The dirty flag schedules another flush, so a finished gesture usually persists the final curve. `getActivePreset` also assigns `settings.activePresetId` when the stored id is missing and does not save (`java/com/buddyapps/kokerqualizer/EqStore.java:850`).
- **Scenario:** A band drag's `save()` is already encoding when the next touch writes a new band value, and the process is killed after the first `apply()` and before the follow-up flush. Or the stored active preset id points at a deleted preset: the UI repairs it in memory, the process dies, and the bad id is still on disk.
- **Consequence:** The saved curve can be a mix of two gestures, or the active preset id stays wrong across a restart until some later save.
- **Fix:** Copy the preset list under the store lock at the start of `saveNow`, and encode the copies. When `getActivePreset` repairs a missing id, call `save()`.
- **Verify:** A test that mutates `bands10` on the live preset while `saveNow` is reading it should still commit one consistent array. Killing the process is not required for that test if the encoder snapshots first.
- **Confidence:** medium — the missing snapshot and the unsaved id write are in the source. The kill window was not reproduced.

## Needs validation

| # | Hypothesis | Exposure | Blocked at | Missing fact | Safe plan | Linked evidence |
|---|---|---|---|---|---|---|
| 1 | `android.media.VOLUME_CHANGED_ACTION` on the same exported receiver lets any app force `applyCurrent` when auto-loudness is on | internal | whether that action is a protected broadcast | the protected-broadcast list in the Android version this phone runs | read the platform manifest for that action name; do not send the broadcast at a live device | `java/com/buddyapps/kokerqualizer/EqService.java:274` |

## Rejected / considered and dropped

| Item | Why it was dropped |
|---|---|
| Widget power and preset buttons are an exported toggle any app can send | `onReceive` checks `WidgetActionAuth` before it changes settings. The token is a two-UUID string in a private preference, and the `PendingIntent` is immutable. |
| Other apps can send the Bluetooth connect broadcasts and start the service in a loop | `ACL_CONNECTED`, `ACL_DISCONNECTED`, and `A2DP` connection-state broadcasts are platform-protected. A normal app's `sendBroadcast` does not deliver them. |
| A backup import can grow without a limit and exhaust memory | `MainBackupController` stops at 2 MB before `importJson`. |
| `youtube.com` suffix matching allows `evilyoutube.com` | The check is equality or `endsWith(".youtube.com")`, so the dot is required. |
| Playlist id is concatenated into a YouTube URL without `sanitize` | `loadTrack` assigns `currentPlaylistId = sanitize(playlistId)` before the load on the empty-video branch. `setFullWebMode` sanitizes too. |
| The debug keystore password in `build-apk.sh` is a leaked secret | It is the public Android debug identity (`android` / `androiddebugkey`), used only when no release keystore is set. The value is not repeated here. |
| `MainActivity` is documented as 626 lines and the file is 627 | `wc -l` counts the trailing newline. Not a behaviour change. |
| Every `catch (Throwable ignored)` is a defect | Cleanup of unregister and `release` is allowed to ignore a second failure. The December audit already recorded which swallows are deliberate. New silent failures were not promoted unless a user-visible result was wrong. |

## Coverage

| Area | Files | Treatment |
|---|---|---|
| Manifest, `app.properties`, CI workflow | 3 | full read |
| Widget auth and both widget providers, boot receiver, `YouTubeUrls` | 5 | full read |
| `EqService` receiver and commands, `EqEngine` session attach, `EqStore` settings and save, `YouTubePlayerView` navigation and bridge | 4 | skimmed; the cited methods were read |
| Preset lock call sites (deck, knobs, orb, car, auto-trim, morph pad) | 6 | cited methods read |
| `MicMeasurementSession`, `MeasurementAnalyzer` frame gate, backup import | 3 | cited methods read |
| `build-apk.sh` signing tail, harness case list, README and testing claims | 4 | skimmed |
| Other `java/` UI, `res/`, doc bodies, license | the rest of the 93 | not read line by line |

Sweep profiled 93 text files (54 tier 1, 39 tier 2), 1,027,971 bytes. `build/` was excluded as generated output. Profiled is not the same as judged.

Not read: line-by-line contents of `AudioToolsPanels.java`, `PresetPanels.java`, `RoutingAndSettingsPanels.java`, `DrawerPanels.java`, `BubbleOrbView.java`, `VisualizerView.java`, `SoundTestEngine.java`, `YouTubeStore.java`, `YouTubeDrawerPanel.java`, `MainYouTubeController.java`, and the resource XML. `startActivity` sites in those files were grepped; the ones found open Car Mode, system settings, or a share sheet, not a parsed web intent.

## Method and limits

- Sweep: `audit_sweep.py --root . --temp`, 93 files, no credential-shaped hits, no odd Unicode.
- Reading: one session. Attacker pass on exported receivers, WebView navigation, cookies, and the JavaScript bridge. Maintainer pass on preset lock, store writes, measurement capture, import errors, and CI pins.
- Verification: each kept finding was checked against a control that would have made it false (widget token, protected Bluetooth broadcasts, sanitize-before-load, deck knobs that do honour the lock). `check_citations.py` was run on this file.
- Limits: no phone, so no broadcast was sent and no `AudioRecord` chunk size was measured. The unit harness was not executed in this pass. CI was not re-run.

## The one thing

Ignore an audio-effect session broadcast unless that session is one the app can see actually playing, and clear the component and selector on every intent the YouTube view launches.

Verdict: fix the session broadcast and the WebView intent before the next release.
Not checked: on-device audio, how often this phone's recorder returns a short read, and the UI files listed as not read.
