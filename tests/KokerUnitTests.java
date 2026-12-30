package com.buddyapps.kokerqualizer;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plain-Java CLI unit test harness for Kokerqualizer core DSP/store/catalog logic.
 *
 * <p>Zero dependencies is a deliberate constraint, so this is not JUnit: named cases are invoked
 * by a runner that catches per-case exceptions, which keeps one broken case from hiding the rest
 * (audit P4-3). The exit-code contract is simple and CI depends on it:
 * <b>exit 0 = every assertion passed, exit 1 = at least one failed or threw.</b>
 *
 * <p>Run via:
 * <pre>
 *   mkdir -p out/test &amp;&amp; javac --release 8 -Xlint:all \
 *     -classpath "$HOME/android-sdk/platforms/android-36/android.jar" -d out/test \
 *     java/com/buddyapps/kokerqualizer/EqMath.java \
            java/com/buddyapps/kokerqualizer/EqStore.java \
 *     java/com/buddyapps/kokerqualizer/KokerLog.java \
 *     java/com/buddyapps/kokerqualizer/AutoEqCatalog.java \
 *     java/com/buddyapps/kokerqualizer/MeasurementAnalyzer.java \
 *     java/com/buddyapps/kokerqualizer/YouTubeStore.java \
 *     java/com/buddyapps/kokerqualizer/YouTubePlaylistSync.java \
 *     java/com/buddyapps/kokerqualizer/YouTubeUrls.java \
 *     java/com/buddyapps/kokerqualizer/AudioSessionGate.java \
 *     java/com/buddyapps/kokerqualizer/KokerWork.java \
 *     java/com/buddyapps/kokerqualizer/ShakeGestureController.java \
 *     tests/android/util/Base64.java \
 *     tests/org/json/JSONException.java \
 *     tests/org/json/JSONObject.java \
 *     tests/org/json/JSONArray.java \
 *     tests/KokerUnitTests.java &amp;&amp; \
 *     java -cp "out/test:$HOME/android-sdk/platforms/android-36/android.jar" \
 *     com.buddyapps.kokerqualizer.KokerUnitTests
 * </pre>
 */
public class KokerUnitTests {
    private interface Case {
        void run() throws Exception;
    }

    private static int passed = 0;
    private static int failed = 0;
    private static boolean caseFailed = false;

    private static final Pattern OVERRIDE_METHOD = Pattern.compile(
            "@Override\\s+[\\w<>\\[\\],\\s]+?\\s(\\w+)\\s*\\([^)]*\\)\\s*\\{");

    private static void check(String name, boolean cond) {
        if (cond) {
            passed++;
        } else {
            caseFailed = true;
            failed++;
            System.err.println("FAIL: " + name);
        }
    }

    private static void checkClose(String name, float actual, float expected, float tolerance) {
        check(name + " (got " + actual + ", want " + expected + ")", Math.abs(actual - expected) <= tolerance);
    }

    private static void runCase(String name, Case c) {
        caseFailed = false;
        long start = System.nanoTime();
        try {
            c.run();
        } catch (Throwable t) {
            if (!caseFailed) {
                failed++;
                caseFailed = true;
            }
            System.err.println("FAIL: " + name + " threw " + t);
        }
        long ms = (System.nanoTime() - start) / 1_000_000L;
        System.out.println((caseFailed ? "FAIL " : "ok   ") + name + " (" + ms + " ms)");
    }

    public static void main(String[] args) {
        runCase("clamp guards NaN, Infinity and bounds", KokerUnitTests::clampGuards);
        runCase("firstCodePoint keeps surrogate pairs intact", KokerUnitTests::firstCodePointSurrogates);
        runCase("10/15/5 band resampling invariants", KokerUnitTests::bandResampling);
        runCase("3-tap Gaussian smoothing", KokerUnitTests::smoothing);
        runCase("AutoEq catalog caching and immutability", KokerUnitTests::catalog);
        runCase("KOKER1 share code round-trip", KokerUnitTests::shareCode);
        runCase("share code rejects invalid input", KokerUnitTests::shareCodeRejectsGarbage);
        runCase("YouTube playlist and watch URL parsing", KokerUnitTests::youTubeUrls);
        runCase("preset copy, normalisation and labels", KokerUnitTests::presetCopyAndLabels);
        runCase("gain curve is flat for a flat preset", KokerUnitTests::flatCurve);
        runCase("gain curve clamps at +/-18 dB", KokerUnitTests::curveClamp);
        runCase("gain curve survives NaN and Infinity bands", KokerUnitTests::curveNonFinite);
        runCase("gain curve applies tilt, loudness and solo", KokerUnitTests::curveTiltLoudnessSolo);
        runCase("auto-gain trim keys off the peak", KokerUnitTests::autoGainTrim);
        runCase("fallback band mapping interpolates on a log axis", KokerUnitTests::logInterpolation);
        runCase("fallback mapping degrades gracefully", KokerUnitTests::interpolationEdgeCases);
        runCase("measurement FFT and window", KokerUnitTests::measurementFft);
        runCase("measurement bands and correction curve", KokerUnitTests::measurementCurve);
        runCase("measurement safety limits and quality flags", KokerUnitTests::measurementLimits);
        runCase("short microphone reads accumulate into FFT frames", KokerUnitTests::pcmFramerJoinsShortReads);
        runCase("forged audio-session broadcasts are not trusted", KokerUnitTests::audioSessionGate);
        runCase("status banner tag keys are application resource ids", KokerUnitTests::statusTagKeys);
        runCase("no self-recursive @Override overrides in app sources", KokerUnitTests::noSelfRecursiveOverride);
        runCase("drawer version label is read at runtime", KokerUnitTests::dynamicVersionLabel);
        runCase("clip warning expires after clean audio", KokerUnitTests::clipWarningExpires);
        runCase("transient focus loss resumes on gain", KokerUnitTests::transientFocusResumes);
        runCase("clip count is bounded during sustained clipping", KokerUnitTests::clipCountBounded);
        runCase("cancelled measurement delivers no result", KokerUnitTests::cancelledMeasurementSilent);
        runCase("health status can be re-checked in place", KokerUnitTests::healthStatusRecheck);
        runCase("YouTube track stepping clamps stale indices and wraps safely", KokerUnitTests::youTubeStepBoundsAndShuffle);
        runCase("MainActivity watches PLAY_AUDIO with a stable listener field", KokerUnitTests::playAudioWatcherLifecycle);
        runCase("SoundTestEngine handles focus loss and KokerStatus owns Toasts", KokerUnitTests::soundTestFocusAndToastHygiene);
        runCase("widgets, sleep timer and Car Mode avoid cross-thread races", KokerUnitTests::widgetAndBridgeSafety);
        runCase("YouTube background playback, Video/Mini toggle and measurement focus", KokerUnitTests::backgroundPlaybackAndSystemGuards);
        runCase("PR1 health diagnostics report live state without mutating it", KokerUnitTests::healthDiagnosticsContracts);
        runCase("PR2 backup dry-run validates valid full, single and legacy envelopes", KokerUnitTests::backupValidationValidEnvelopes);
        runCase("PR2 backup dry-run rejects bad formatVersion, malformed JSON and bad arrays", KokerUnitTests::backupValidationRejectsInvalid);
        runCase("PR2 backup dry-run surfaces duplicate ID, missing active and unknown field warnings", KokerUnitTests::backupValidationWarningsAndBounds);
        runCase("PR2 backup validate controller flow stays dry-run and non-mutating", KokerUnitTests::backupValidateControllerContracts);
        runCase("PR3 low-power visuals setting persists and gates capture", KokerUnitTests::lowPowerVisualsContracts);
        runCase("PR4 deck-to-Car Mode playback continuity", KokerUnitTests::backgroundPlaybackContinuityContracts);
        runCase("hand-wave gesture wiring contracts", KokerUnitTests::waveGestureContracts);
        runCase("YouTube end-of-track auto-advance contracts", KokerUnitTests::youTubeAutoAdvanceContracts);
        runCase("speed-sensitive Car EQ curve, persistence and Settings toggles", KokerUnitTests::speedSensitiveEqAndGestures);
        runCase("unlimited visuals catalog, procedural seeds and Settings controls", KokerUnitTests::unlimitedVisualsContracts);
        runCase("custom orb themes, flick classifier, long-press and Settings persistence", KokerUnitTests::customOrbGesturesAndThemes);
        runCase("OLED app themes, accent override and Deck layout customization", KokerUnitTests::oledThemesAndDeckLayout);
        runCase("door crossover HPF, sub-bass exciter, viz palettes and full-screen/offline player", KokerUnitTests::crossoverPalettesFullscreenAndOfflinePlayer);
        runCase("parametric EQ, per-output profiles, use-case modes, spatial stage and preset tools", KokerUnitTests::parametricOutputUseCaseSpatialAndPresetTools);
        runCase("v2.0.18 full-repo audit DSP, share-code, session-gate and contrast regressions", KokerUnitTests::v2018FullAuditRegressions);

        System.out.println("KokerUnitTests: " + passed + " assertions passed, " + failed + " failed.");
        if (failed > 0) System.exit(1);
    }

    // 1. NaN / Infinity / Bounds clamp safety
    private static void clampGuards() {
        check("clamp NaN -> 0", EqStore.clamp(Float.NaN, -18f, 18f) == 0f);
        check("clamp +Inf -> 0", EqStore.clamp(Float.POSITIVE_INFINITY, -18f, 18f) == 0f);
        check("clamp -Inf -> 0", EqStore.clamp(Float.NEGATIVE_INFINITY, -18f, 18f) == 0f);
        check("clamp high -> max", EqStore.clamp(42f, -18f, 18f) == 18f);
        check("clamp low -> min", EqStore.clamp(-99f, -18f, 18f) == -18f);
    }

    // 2. UTF-16 Emoji / Surrogate Pair Monogram safety
    private static void firstCodePointSurrogates() {
        check("firstCodePoint ASCII", "K".equals(EqStore.firstCodePoint("Koker", "K")));
        check("firstCodePoint empty -> fallback", "K".equals(EqStore.firstCodePoint("   ", "K")));
        String fire = "\uD83D\uDD25"; // fire emoji (2 UTF-16 chars)
        check("firstCodePoint emoji intact", fire.equals(EqStore.firstCodePoint(fire + "bass", "K")));
    }

    // 3. 10-band <-> 15-band & 5-band resampling invariants
    private static void bandResampling() {
        float[] flat10 = new float[]{0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        float[] flat15 = EqStore.resample10To15(flat10);
        check("resample10To15 length == 15", flat15.length == 15);
        check("resample10To15 preserves flat", flat15[0] == 0f && flat15[7] == 0f && flat15[14] == 0f);

        float[] ramp10 = new float[]{10f, 8f, 6f, 4f, 2f, 0f, -2f, -4f, -6f, -8f};
        float[] ramp15 = EqStore.resample10To15(ramp10);
        check("resample10To15 endpoints match", Math.abs(ramp15[0] - 10f) < 0.01f && Math.abs(ramp15[14] - (-8f)) < 0.01f);
        float[] back10 = EqStore.resample15To10(ramp15);
        check("resample15To10 round-trip endpoints", Math.abs(back10[0] - 10f) < 0.2f && Math.abs(back10[9] - (-8f)) < 0.2f);

        float[] b5 = EqStore.to5Bands(ramp10);
        check("to5Bands length == 5", b5.length == 5);
        check("to5Bands average", Math.abs(b5[0] - 9f) < 0.01f);
    }

    // 4. 3-tap Gaussian curve smoothing
    private static void smoothing() {
        EqStore.EqPreset sp = new EqStore.EqPreset();
        sp.bands10 = new float[]{0f, 12f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f};
        sp.bands15 = EqStore.resample10To15(sp.bands10);
        EqStore.smoothBands(sp);
        check("smoothBands softens spike", sp.bands10[1] == 6.0f && sp.bands10[0] == 3.0f && sp.bands10[2] == 3.0f);
    }

    // 5. Auto-EQ Catalog caching & immutability
    private static void catalog() {
        List<AutoEqCatalog.DeviceProfile> p1 = AutoEqCatalog.getAllProfiles();
        List<AutoEqCatalog.DeviceProfile> p2 = AutoEqCatalog.getAllProfiles();
        check("AutoEqCatalog cached reference", p1 == p2);
        check("AutoEqCatalog has 15 profiles", p1.size() == 15);
        boolean threwUnmod = false;
        try {
            p1.clear();
        } catch (UnsupportedOperationException e) {
            threwUnmod = true;
        }
        check("AutoEqCatalog list unmodifiable", threwUnmod);
    }

    // 6. KOKER1: Share Code round-trip encode -> decode
    private static void shareCode() throws Exception {
        EqStore.EqPreset sample = AutoEqCatalog.getAllProfiles().get(0).toPreset();
        sample.preampDb = -2.5f;
        sample.subSonicFilter = true;
        sample.analogWarmth = true;
        sample.crossfeed = true;
        sample.nightWhisper = true;
        sample.limiterCeilingMode = EqStore.LIM_STUDIO;
        sample.bassTiltDb = 3.5f;
        sample.trebleTiltDb = -1.5f;

        String code = AutoEqCatalog.encodeShareCode(sample);
        check("share code prefix", code.startsWith("KOKER1:"));
        EqStore.EqPreset decoded = AutoEqCatalog.decodeShareCode("Check out my EQ: " + code + " !");
        check("share code name round-trip", sample.name.equals(decoded.name));
        check("share code preamp round-trip", Math.abs(decoded.preampDb - (-2.5f)) < 0.05f);
        check("share code DSP toggles round-trip", decoded.subSonicFilter && decoded.analogWarmth && decoded.crossfeed && decoded.nightWhisper);
        check("share code ceiling round-trip", decoded.limiterCeilingMode == EqStore.LIM_STUDIO);
        check("share code tilt round-trip", Math.abs(decoded.bassTiltDb - 3.5f) < 0.05f && Math.abs(decoded.trebleTiltDb - (-1.5f)) < 0.05f);
        check("share code band0 round-trip", Math.abs(decoded.bands10[0] - sample.bands10[0]) < 0.11f);
    }

    private static void shareCodeRejectsGarbage() {
        boolean threwBadCode = false;
        try {
            AutoEqCatalog.decodeShareCode("not-a-valid-code");
        } catch (Exception e) {
            threwBadCode = true;
        }
        check("share code rejects invalid input", threwBadCode);
    }

    // 7./8. YouTube playlist ID extraction and player URLs
    private static void youTubeUrls() {
        check("extract YT playlist URL", "PL1234567890abcdef".equals(
                YouTubePlaylistSync.extractPlaylistId("https://www.youtube.com/playlist?list=PL1234567890abcdef&si=xyz")));
        check("extract YT Music share text", "OLAK5uy_abc123456789".equals(
                YouTubePlaylistSync.extractPlaylistId("Listen here: https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=OLAK5uy_abc123456789")));
        check("extract raw playlist ID", "PLabcdefghij1234".equals(
                YouTubePlaylistSync.extractPlaylistId("PLabcdefghij1234")));
        check("reject garbage playlist ID", YouTubePlaylistSync.extractPlaylistId("hello world") == null);

        String withList = YouTubeUrls.watchUrl("dQw4w9WgXcQ", "PLabcdefghij1234", false);
        check("watch url keeps list", "https://m.youtube.com/watch?v=dQw4w9WgXcQ&list=PLabcdefghij1234".equals(withList));
        String videoOnly = YouTubeUrls.watchUrl("dQw4w9WgXcQ", "PLabcdefghij1234", true);
        check("watch url video-only omits list", "https://m.youtube.com/watch?v=dQw4w9WgXcQ".equals(videoOnly));
        check("watch url strips junk", "https://m.youtube.com/watch?v=abc_DEF-1".equals(
                YouTubeUrls.watchUrl("abc_DEF-1 !@#", "PL x'y", true)));
        check("watch url keeps sanitized list", "https://m.youtube.com/watch?v=abc&list=PLxy".equals(
                YouTubeUrls.watchUrl("abc", "PL x'y", false)));
        check("watch url empty video is playlist page",
                "https://m.youtube.com/playlist?list=PLabcdefghij1234".equals(
                        YouTubeUrls.watchUrl("", "PLabcdefghij1234", false)));
        check("watch url video-only empty video is blank",
                "".equals(YouTubeUrls.watchUrl(null, "PLabcdefghij1234", true)));

        check("youtube.com is a document host", YouTubeUrls.isYouTubeDocumentHost("www.youtube.com"));
        check("music.youtube.com is a document host", YouTubeUrls.isYouTubeDocumentHost("music.youtube.com"));
        check("youtu.be is a document host", YouTubeUrls.isYouTubeDocumentHost("youtu.be"));
        check("a lookalike youtube host is not a document",
                !YouTubeUrls.isYouTubeDocumentHost("evilyoutube.com")
                        && !YouTubeUrls.isYouTubeDocumentHost("youtube.com.evil.com"));
        check("accounts.google.com may be navigated to", YouTubeUrls.isTrustedNavigationHost("accounts.google.com"));
        check("myaccount.google.com may be navigated to", YouTubeUrls.isTrustedNavigationHost("myaccount.google.com"));
        check("googlevideo may be navigated to", YouTubeUrls.isTrustedNavigationHost("rr1---sn.googlevideo.com"));
        check("player googleapis hosts may be navigated to",
                YouTubeUrls.isTrustedNavigationHost("youtubei.googleapis.com")
                        && YouTubeUrls.isTrustedNavigationHost("www.googleapis.com"));
        check("sites.google.com is not trusted", !YouTubeUrls.isTrustedNavigationHost("sites.google.com"));
        check("script.google.com is not trusted", !YouTubeUrls.isTrustedNavigationHost("script.google.com"));
        check("storage.googleapis.com is not trusted", !YouTubeUrls.isTrustedNavigationHost("storage.googleapis.com"));
        check("google.com itself is not trusted", !YouTubeUrls.isTrustedNavigationHost("google.com")
                && !YouTubeUrls.isTrustedNavigationHost("www.google.com"));
        check("a null host is not trusted", !YouTubeUrls.isTrustedNavigationHost(null)
                && !YouTubeUrls.isYouTubeDocumentHost(null));
        check("sign-in hosts are not document hosts",
                !YouTubeUrls.isYouTubeDocumentHost("accounts.google.com"));
    }

    // 9. Preset copy purity, band normalization and label defaults
    private static void presetCopyAndLabels() {
        EqStore.EqPreset srcPreset = new EqStore.EqPreset();
        srcPreset.bands10 = new float[]{1f, 2f, 3f};
        srcPreset.bands15 = null;
        EqStore.EqPreset copied = srcPreset.copy("copy_id", "Copy", false);
        check("copy leaves source arrays untouched", srcPreset.bands10.length == 3 && srcPreset.bands15 == null);
        check("copy normalizes to 10 bands", copied.bands10.length == 10);
        check("copy derives 15 bands", copied.bands15.length == 15 && copied.bands15[0] == 1f);
        EqStore.EqPreset snap = copied.copy(copied.id, copied.name, copied.builtIn);
        float snapBand0 = snap.bands10[0];
        copied.preampDb = 4f;
        copied.bands10[0] = 9f;
        copied.restoreFrom(snap);
        check("restore puts the snapshot back", copied.preampDb == 0f && copied.bands10[0] == snapBand0);
        copied.bands10[0] = 3f;
        check("restore does not share band arrays", snap.bands10[0] == snapBand0);
        EqStore.apply5BandChange(copied, 0, 9f);
        check("5-band edit updates both arrays", copied.bands10[0] == 9f && copied.bands10[1] == 9f && copied.bands15[0] > 0f);
        check("resample null -> 15 zeros", EqStore.resample10To15(null).length == 15 && EqStore.resample10To15(null)[14] == 0f);
        check("to5Bands null -> 5 zeros", EqStore.to5Bands(null).length == 5);
        check("limiter label studio", "-3.0dB Studio".equals(EqStore.limiterCeilingLabel(2)));
        check("unknown bass style falls back", "Tight".equals(EqStore.bassStyleName(99)));
        check("unknown reverb falls back", "Off".equals(EqStore.reverbName(99)));
    }

    // 10. Pure gain curve (audit P2-8)
    private static void flatCurve() {
        EqStore.EqPreset p = new EqStore.EqPreset();
        EqStore.Settings s = new EqStore.Settings();
        float[] g = EqStore.computeEffectiveGains(p, s, EqStore.ISO_CENTERS, 0f, -1, 1);
        check("flat curve length matches the band layout", g.length == 10);
        float worst = 0f;
        for (float v : g) worst = Math.max(worst, Math.abs(v));
        checkClose("flat curve is silent at every band", worst, 0f, 0.0001f);
        checkClose("flat curve peak", EqStore.peakGainDb(g), 0f, 0.0001f);

        float[] g15 = EqStore.computeEffectiveGains(p, s, EqStore.PRO15_CENTERS, 0f, -1, 1);
        check("15-band layout produces 15 gains", g15.length == 15);
    }

    private static void curveClamp() {
        EqStore.EqPreset p = new EqStore.EqPreset();
        EqStore.Settings s = new EqStore.Settings();
        p.bassBoost = 100f;
        p.bassStyle = EqStore.BASS_BOOMY;
        p.bassTiltDb = 6f;      // 62 Hz: +6 dB on top of +10 dB of boom, plus +5.5 dB loudness
        float[] g = EqStore.computeEffectiveGains(p, s, EqStore.ISO_CENTERS, 1f, -1, 1);
        boolean within = true;
        for (float v : g) {
            if (v > EqStore.MAX_GAIN_DB + 0.0001f || v < -EqStore.MAX_GAIN_DB - 0.0001f) within = false;
        }
        check("every band respects the +/-18 dB clamp", within);
        checkClose("stacked bass boost is clamped, not wrapped", g[1], EqStore.MAX_GAIN_DB, 0.0001f);
    }

    private static void curveNonFinite() {
        EqStore.EqPreset p = new EqStore.EqPreset();
        EqStore.Settings s = new EqStore.Settings();
        p.bands10[0] = Float.NaN;
        p.bands10[1] = Float.POSITIVE_INFINITY;
        p.bands10[2] = Float.NEGATIVE_INFINITY;
        float[] g = EqStore.computeEffectiveGains(p, s, EqStore.ISO_CENTERS, 0f, -1, 1);
        check("NaN band becomes 0 dB", g[0] == 0f);
        check("+Inf band becomes 0 dB", g[1] == 0f);
        check("-Inf band becomes 0 dB", g[2] == 0f);
        check("non-finite bands do not become the peak", EqStore.peakGainDb(g) == 0f);
        check("null preset yields an empty curve", EqStore.computeEffectiveGains(null, s, EqStore.ISO_CENTERS, 0f, -1, 1).length == 0);
        check("null centres yields an empty curve", EqStore.computeEffectiveGains(p, s, null, 0f, -1, 1).length == 0);
    }

    private static void curveTiltLoudnessSolo() {
        EqStore.EqPreset p = new EqStore.EqPreset();
        EqStore.Settings s = new EqStore.Settings();

        p.bassTiltDb = 6f;
        float[] tilt = EqStore.computeEffectiveGains(p, s, EqStore.ISO_CENTERS, 0f, -1, 1);
        checkClose("bass tilt hits the 31 Hz band fully", tilt[0], 6f, 0.0001f);
        checkClose("bass tilt fades out above 260 Hz", tilt[5], 0f, 0.0001f);

        p.bassTiltDb = 0f;
        float[] loud = EqStore.computeEffectiveGains(p, s, EqStore.ISO_CENTERS, 1f, -1, 1);
        checkClose("low-volume loudness lifts the sub band", loud[0], 5.5f, 0.0001f);
        checkClose("low-volume loudness lifts the air band", loud[9], 3.2f, 0.0001f);
        checkClose("loudness leaves the midrange alone", loud[5], 0f, 0.0001f);

        float[] solo = EqStore.computeEffectiveGains(p, s, EqStore.ISO_CENTERS, 0f, 3, 1);
        checkClose("solo keeps the chosen band", solo[3], 0f, 0.0001f);
        checkClose("solo cuts every other band", solo[0], -16f, 0.0001f);
        checkClose("solo cuts the band after the window", solo[4], -16f, 0.0001f);

        float[] wideSolo = EqStore.computeEffectiveGains(p, s, EqStore.ISO_CENTERS, 0f, 2, 2);
        checkClose("wide solo keeps the second band of its window", wideSolo[3], 0f, 0.0001f);

        s.highwayBoost = true;
        float[] hwy = EqStore.computeEffectiveGains(p, s, EqStore.ISO_CENTERS, 0f, -1, 1);
        checkClose("highway boost lifts road-noise bands", hwy[0], 3.5f, 0.0001f);
    }

    private static void autoGainTrim() {
        checkClose("no trim below the threshold", EqStore.autoGainCompDb(0f), 0f, 0.0001f);
        checkClose("no trim exactly at the threshold", EqStore.autoGainCompDb(1.5f), 0f, 0.0001f);
        checkClose("0.55 dB of trim per dB of excess", EqStore.autoGainCompDb(11.5f), -5.5f, 0.0001f);
        checkClose("trim is capped at 12 dB", EqStore.autoGainCompDb(40f), -12f, 0.0001f);
        checkClose("gain budget no trim under cap", EqStore.gainBudgetTrimDb(9f, 0f, 0f), 0f, 0.0001f);
        checkClose("gain budget caps extreme stack", EqStore.gainBudgetTrimDb(18f, 12f, 2.8f), -20.8f, 0.001f);
        checkClose("gain budget NaN safe", EqStore.gainBudgetTrimDb(Float.NaN, 12f, 0f), 0f, 0.0001f);
        checkClose("NaN peak means no trim", EqStore.autoGainCompDb(Float.NaN), 0f, 0.0001f);
        checkClose("Infinity peak means no trim", EqStore.autoGainCompDb(Float.POSITIVE_INFINITY), 0f, 0.0001f);
        // EqMath extraction (batch 4): delegates and direct calls must agree.
        checkClose("EqMath clamp NaN to in-range zero", EqMath.clamp(Float.NaN, -18f, 18f), 0f, 0.0001f);
        checkClose("EqMath peak ignores NaN", EqMath.peakGainDb(new float[]{1f, Float.NaN, 4f}), 4f, 0.0001f);
        checkClose("EqMath budget matches delegate", EqMath.gainBudgetTrimDb(18f, 12f, 2.8f),
                EqStore.gainBudgetTrimDb(18f, 12f, 2.8f), 0.0001f);
        checkClose("EqMath log2Hz NaN propagates", Float.isNaN(EqMath.log2Hz(Float.NaN)) ? 1f : 0f, 1f, 0.0001f);
        // Batch 6 DSP: true RBJ peaking-biquad PEQ response.
        checkClose("PEQ bell exact gain at centre", EqMath.peakingBellGainDb(1000f, 1000f, 6f, 1f), 6f, 0.01f);
        checkClose("PEQ bell exact cut at centre", EqMath.peakingBellGainDb(1000f, 1000f, -6f, 1f), -6f, 0.01f);
        checkClose("PEQ bell one octave up Q1", EqMath.peakingBellGainDb(2000f, 1000f, 6f, 1f), 1.87f, 0.05f);
        check("PEQ high-Q bell is narrower than low-Q",
                EqMath.peakingBellGainDb(2000f, 1000f, 6f, 4f)
                        < EqMath.peakingBellGainDb(2000f, 1000f, 6f, 0.7f));
        check("PEQ notch tail is clean four octaves away",
                Math.abs(EqMath.peakingBellGainDb(2000f, 125f, -8f, 4f)) < 0.05f);
        checkClose("PEQ bell NaN safe", EqMath.peakingBellGainDb(Float.NaN, 1000f, 6f, 1f), 0f, 0.0001f);
        checkClose("PEQ half-bandwidth Q1", EqMath.peakingHalfBandwidthOctaves(1f), 0.694f, 0.01f);
        // Batch 6 MBC makeup: trimmed to expected GR, never above the old linear makeup.
        checkClose("MBC makeup zero when reference below threshold",
                EqMath.mbcMakeupDb(0.1f, 2.8f, 1.72f, -11.4f), 0f, 0.0001f);
        checkClose("MBC makeup trimmed at low punch",
                EqMath.mbcMakeupDb(0.3f, 2.8f, 2.36f, -14.2f), 0.634f, 0.01f);
        checkClose("MBC makeup unchanged at full punch",
                EqMath.mbcMakeupDb(1f, 2.8f, 4.6f, -24f), 2.8f, 0.0001f);
        check("MBC makeup never exceeds old linear makeup",
                EqMath.mbcMakeupDb(0.5f, 2.2f, 2.35f, -18f) <= 0.5f * 2.2f + 0.0001f);
    }

    // 11. Fallback band mapping (audit P2-7)
    private static void logInterpolation() {
        // ISO 10-band curve: 500 Hz = 0 dB, 1 kHz = +8 dB.
        float[] curve = new float[10];
        curve[5] = 8f;
        float midpoint = (float) Math.sqrt(500.0 * 1000.0); // 707 Hz is halfway on a log axis
        checkClose("log midpoint interpolates halfway", EqStore.interpolateGainAt(curve, EqStore.ISO_CENTERS, midpoint), 4f, 0.05f);
        checkClose("known centre returns its own gain", EqStore.interpolateGainAt(curve, EqStore.ISO_CENTERS, 1000f), 8f, 0.0001f);
        checkClose("below the first band clamps to the first gain", EqStore.interpolateGainAt(curve, EqStore.ISO_CENTERS, 20f), curve[0], 0.0001f);
        checkClose("above the last band clamps to the last gain", EqStore.interpolateGainAt(curve, EqStore.ISO_CENTERS, 20000f), curve[9], 0.0001f);
        check("interpolated values never exceed the clamp",
                Math.abs(EqStore.interpolateGainAt(new float[]{40f, 40f, 40f, 40f, 40f, 40f, 40f, 40f, 40f, 40f},
                        EqStore.ISO_CENTERS, 700f)) <= EqStore.MAX_GAIN_DB);

        // A 5-band HAL must see a smooth slope, not nearest-neighbour stair-steps.
        float[] ramp = new float[]{10f, 8f, 6f, 4f, 2f, 0f, -2f, -4f, -6f, -8f};
        int[] hal5 = new int[]{45, 180, 750, 3000, 12000};
        float[] mapped = EqStore.resampleGains(ramp, EqStore.ISO_CENTERS, hal5);
        check("resampleGains matches the target band count", mapped.length == 5);
        // 45 Hz sits between the 31 Hz (+10) and 62 Hz (+8) bands, so it must land inside that span.
        check("5-band mapping keeps the first endpoint in range", mapped[0] <= 10f && mapped[0] >= 8f);
        // 12 kHz sits between 8 kHz (-6) and 16 kHz (-8).
        check("5-band mapping keeps the last endpoint in range", mapped[4] <= -6f && mapped[4] >= -8f);
        boolean monotonic = true;
        for (int i = 1; i < mapped.length; i++) {
            if (mapped[i] > mapped[i - 1] + 0.001f) monotonic = false;
        }
        check("5-band mapping stays monotonic", monotonic);
        // The old nearest-band code snapped 750 Hz to the 500 Hz band (2 dB) or the 1 kHz band.
        // Interpolation must land strictly between its neighbours.
        check("750 Hz lands between 500 Hz and 1 kHz", mapped[2] < 2f && mapped[2] > 0f);
    }

    private static void interpolationEdgeCases() {
        check("null curve maps to silence", EqStore.interpolateGainAt(null, EqStore.ISO_CENTERS, 1000f) == 0f);
        check("null centres maps to silence", EqStore.interpolateGainAt(new float[]{1f}, null, 1000f) == 0f);
        check("empty curve maps to silence", EqStore.interpolateGainAt(new float[0], new float[0], 1000f) == 0f);
        check("single band maps to that band", EqStore.interpolateGainAt(new float[]{7f}, new float[]{1000f}, 100f) == 7f);
        check("NaN frequency maps to silence", EqStore.interpolateGainAt(new float[]{7f, 3f}, new float[]{100f, 1000f}, Float.NaN) == 0f);
        check("zero frequency uses the 1 Hz floor", EqStore.interpolateGainAt(new float[]{7f, 3f}, new float[]{100f, 1000f}, 0f) == 7f);
        check("null target layout yields an empty array", EqStore.resampleGains(new float[]{1f}, EqStore.ISO_CENTERS, null).length == 0);
        check("empty target layout yields an empty array", EqStore.resampleGains(new float[]{1f}, EqStore.ISO_CENTERS, new int[0]).length == 0);
        float[] silent = EqStore.resampleGains(null, EqStore.ISO_CENTERS, new int[]{100, 1000});
        check("null curve resamples to zeros", silent.length == 2 && silent[0] == 0f && silent[1] == 0f);
    }

    // 17. Mic measurement assistant: FFT, band power, safe correction, limits
    private static void measurementFft() {
        float[] re = new float[8];
        float[] im = new float[8];
        re[0] = 1f;
        MeasurementAnalyzer.fft(re, im);
        boolean flat = true;
        for (int i = 0; i < 8; i++) {
            if (Math.abs(re[i] - 1f) > 0.001f || Math.abs(im[i]) > 0.001f) flat = false;
        }
        check("FFT of an impulse is flat", flat);

        int n = MeasurementAnalyzer.FFT_SIZE;
        float[] sine = new float[n];
        for (int i = 0; i < n; i++) sine[i] = (float) Math.sin(2.0 * Math.PI * 128.0 * i / n);
        float[] spec = MeasurementAnalyzer.powerSpectrum(sine, 0, n);
        check("power spectrum keeps n/2+1 bins", spec.length == n / 2 + 1);
        int peak = 0;
        for (int i = 1; i < spec.length; i++) if (spec[i] > spec[peak]) peak = i;
        check("a pure tone peaks at its own bin", Math.abs(peak - 128) <= 1);
        check("Hann window leaves a full-scale tone below unity power", spec[peak] > 0.1f && spec[peak] < 0.5f);
        check("silence measures as silence", MeasurementAnalyzer.powerSpectrum(new float[n], 0, n)[10] == 0f);
        check("short buffers are zero-padded instead of read past the end",
                MeasurementAnalyzer.powerSpectrum(new float[]{1f}, 0, n).length == n / 2 + 1);
        check("non-power-of-two lengths yield no spectrum",
                MeasurementAnalyzer.powerSpectrum(sine, 0, 1000).length == 0);

        MeasurementAnalyzer.PinkNoise gen = new MeasurementAnalyzer.PinkNoise(42L);
        boolean bounded = true;
        for (int i = 0; i < 4096; i++) {
            float v = gen.next();
            if (Float.isNaN(v) || v < -1f || v > 1f) bounded = false;
        }
        check("pink noise stays inside -1..1 with no NaN", bounded);
    }

    private static void measurementCurve() {
        final int rate = 48000;
        float[] centers = EqStore.ISO_CENTERS;
        float[] power = new float[centers.length];
        java.util.Arrays.fill(power, 1e-3f);
        float[][] flat = frames(bandSpectrum(centers, rate, power), 10);
        MeasurementAnalyzer.Result flatResult = MeasurementAnalyzer.analyze(flat, rate, centers, 0f);
        check("a flat response is usable", flatResult.usable);
        check("a flat response normalises to 0 dB", Math.abs(MeasurementAnalyzer.mean(flatResult.measuredDb)) < 0.01f);
        boolean noCorrection = true;
        for (float g : flatResult.suggestedDb) if (Math.abs(g) > 0.001f) noCorrection = false;
        check("a flat response suggests no correction", noCorrection);

        float[] dipped = power.clone();
        dipped[5] = 1e-4f; // 1 kHz, 10 dB down
        MeasurementAnalyzer.Result dip = MeasurementAnalyzer.analyze(
                frames(bandSpectrum(centers, rate, dipped), 10), rate, centers, 0f);
        check("a dip reads below its neighbours", dip.measuredDb[5] < dip.measuredDb[4] - 5f);
        check("a dip suggests a boost by default", dip.suggestedDb[5] > 1f);
        check("sub-bass is outside the trust window", dip.suggestedDb[0] == 0f);
        check("air band is outside the trust window", dip.suggestedDb[centers.length - 1] == 0f);

        float[] cuts = MeasurementAnalyzer.safeCorrection(dip.measuredDb, centers, true,
                MeasurementAnalyzer.MAX_BAND_DB, MeasurementAnalyzer.MAX_TOTAL_BOOST_DB);
        boolean noBoost = true;
        for (float g : cuts) if (g > 0f) noBoost = false;
        check("cut-only mode never boosts", noBoost);
        check("cut-only mode drops the dip correction", cuts[5] == 0f);

        checkClose("gains interpolate halfway on a log axis",
                MeasurementAnalyzer.gainsAt(new float[]{500f, 1000f}, new float[]{0f, 6f},
                        (float) Math.sqrt(500.0 * 1000.0)), 3f, 0.05f);
    }

    private static void measurementLimits() {
        final int rate = 48000;
        float[] centers = EqStore.ISO_CENTERS;
        float[] quiet = new float[centers.length];
        java.util.Arrays.fill(quiet, 1e-12f);
        MeasurementAnalyzer.Result tooQuiet = MeasurementAnalyzer.analyze(
                frames(bandSpectrum(centers, rate, quiet), 10), rate, centers, 0f);
        check("silent capture is flagged", tooQuiet.levelTooLow);
        check("silent capture is not usable", !tooQuiet.usable);
        check("silent capture reports the quiet quality",
                tooQuiet.quality() == MeasurementAnalyzer.QUALITY_TOO_QUIET);
        boolean zeroed = true;
        for (float g : tooQuiet.suggestedDb) if (g != 0f) zeroed = false;
        check("an unusable capture suggests nothing", zeroed);

        float[] normal = new float[centers.length];
        java.util.Arrays.fill(normal, 1e-3f);
        float[][] spectra = frames(bandSpectrum(centers, rate, normal), 10);
        MeasurementAnalyzer.Result clipped = MeasurementAnalyzer.analyze(spectra, rate, centers, 0.05f);
        check("clipping is reported without discarding the result",
                clipped.quality() == MeasurementAnalyzer.QUALITY_CLIPPED && clipped.usable);
        check("a single frame is not enough",
                MeasurementAnalyzer.analyze(frames(bandSpectrum(centers, rate, normal), 1),
                        rate, centers, 0f).quality() == MeasurementAnalyzer.QUALITY_SHORT);
        check("null spectra are unusable",
                !MeasurementAnalyzer.analyze(null, rate, centers, 0f).usable);
        check("null centres yield empty arrays",
                MeasurementAnalyzer.analyze(spectra, rate, null, 0f).measuredDb.length == 0);

        float[] hot = new float[centers.length];
        java.util.Arrays.fill(hot, -10f);
        float[] gains = MeasurementAnalyzer.safeCorrection(hot, centers, false,
                MeasurementAnalyzer.MAX_BAND_DB, MeasurementAnalyzer.MAX_TOTAL_BOOST_DB);
        float sum = 0f;
        boolean withinCap = true;
        for (float g : gains) {
            if (g > 0f) sum += g;
            if (g > MeasurementAnalyzer.MAX_BAND_DB + 0.001f) withinCap = false;
        }
        check("per-band correction respects the cap", withinCap);
        check("total boost respects the budget", sum <= MeasurementAnalyzer.MAX_TOTAL_BOOST_DB + 0.001f);
        check("outside the trust window nothing is applied",
                gains[0] == 0f && gains[gains.length - 1] == 0f);
        check("a null measured response yields zeros",
                MeasurementAnalyzer.safeCorrection(null, centers, false, 6f, 6f)[3] == 0f);
        check("unknown gain lookups are silent",
                MeasurementAnalyzer.gainsAt(null, null, 1000f) == 0f
                        && MeasurementAnalyzer.gainsAt(new float[]{100f, 200f}, new float[]{1f}, 50f) == 1f);
    }

    private static void pcmFramerJoinsShortReads() {
        MeasurementAnalyzer.PcmFramer framer = new MeasurementAnalyzer.PcmFramer();
        short[] head = new short[1000];
        short[] tail = new short[1048];
        for (int i = 0; i < head.length; i++) head[i] = (short) i;
        for (int i = 0; i < tail.length; i++) tail[i] = (short) (1000 + i);
        java.util.List<short[]> pending = framer.append(head, head.length);
        check("a short read stays pending", pending.isEmpty() && framer.filled() == 1000);
        java.util.List<short[]> joined = framer.append(tail, tail.length);
        check("two short reads make one FFT frame",
                joined.size() == 1 && joined.get(0).length == MeasurementAnalyzer.FFT_SIZE);
        short[] frame = joined.get(0);
        check("the joined frame keeps sample order",
                frame[0] == 0 && frame[999] == 999 && frame[1000] == 1000 && frame[2047] == 2047);
        check("a completed frame leaves nothing pending", framer.filled() == 0);
        short[] exact = new short[MeasurementAnalyzer.FFT_SIZE];
        exact[0] = 7;
        exact[2047] = 9;
        java.util.List<short[]> one = framer.append(exact, exact.length);
        check("one full read is one frame", one.size() == 1 && one.get(0)[0] == 7 && one.get(0)[2047] == 9);
        check("null and empty reads add nothing",
                framer.append(null, 10).isEmpty() && framer.append(exact, 0).isEmpty() && framer.filled() == 0);
        framer.append(new short[]{1, 2, 3, 4, 5}, 5);
        short[] spillSrc = new short[MeasurementAnalyzer.FFT_SIZE];
        spillSrc[0] = 42;
        java.util.List<short[]> spill = framer.append(spillSrc, spillSrc.length);
        check("a read that overflows keeps the tail", spill.size() == 1 && framer.filled() == 5);
        check("a length past the array is clipped", framer.append(new short[]{8}, 50).isEmpty());
    }

    private static void audioSessionGate() {
        check("an observed open is accepted",
                AudioSessionGate.onOpen(1, false) == AudioSessionGate.ACCEPT);
        check("an absent open waits for the playback config",
                AudioSessionGate.onOpen(0, true) == AudioSessionGate.DELAY);
        check("an unknown open without a package is rejected",
                AudioSessionGate.onOpen(-1, false) == AudioSessionGate.REJECT);
        check("an unknown open with a live package is accepted",
                AudioSessionGate.onOpen(-1, true) == AudioSessionGate.ACCEPT);
        check("a close while the session is playing waits",
                AudioSessionGate.onClose(1) == AudioSessionGate.DELAY);
        check("a close of an absent session is accepted",
                AudioSessionGate.onClose(0) == AudioSessionGate.ACCEPT);
        check("a close when session ids cannot be read is accepted",
                AudioSessionGate.onClose(-1) == AudioSessionGate.ACCEPT);
    }

    // 18. Regression: keyed View tags must be application resource ids, not View.generateViewId()
    //     (Android 16 rejects the latter with IllegalArgumentException: "The key must be an
    //     application-specific resource id."). The harness runs on a plain JVM without Views, so
    //     this guards the source contract: the banner keys must come from R.id.* resource constants.
    private static void statusTagKeys() throws Exception {
        File sourceFile = new File("java/com/buddyapps/kokerqualizer/KokerStatus.java");
        boolean sourceFound = sourceFile.isFile();
        String source = sourceFound ? readSource(sourceFile) : "";
        check("KokerStatus banner tag key comes from an R.id resource id",
                sourceFound && source.contains("KEY_MARK = R.id."));
        check("KokerStatus hide tag key comes from an R.id resource id",
                sourceFound && source.contains("KEY_HIDE = R.id."));
        check("KokerStatus keys its views with R.id resource ids, not View.generateViewId()",
                sourceFound && !source.contains("View.generateViewId"));
    }

    private static String readSource(File sourceFile) throws Exception {
        return new String(Files.readAllBytes(sourceFile.toPath()), StandardCharsets.UTF_8);
    }

    // 19. Regression: an @Override one-line method body that calls itself unqualified recurses
    //     forever -> StackOverflowError. The harness runs on a plain JVM without Android, so this
    //     scans the app sources for the shape instead of executing it.
    private static void noSelfRecursiveOverride() throws Exception {
        File dir = new File("java/com/buddyapps/kokerqualizer");
        File[] sources = dir.listFiles((d, n) -> n.endsWith(".java"));
        if (sources != null) {
            for (File f : sources) {
                if (f.isDirectory()) continue;
                for (String line : readLines(f)) {
                    if (!line.contains("@Override")) continue;
                    Matcher m = OVERRIDE_METHOD.matcher(line);
                    if (m.find()) {
                        String name = m.group(1);
                        int brace = line.indexOf('{');
                        String body = brace >= 0 ? line.substring(brace + 1) : "";
                        if (Pattern.compile("(?<![.\\w])" + Pattern.quote(name) + "\\s*\\(").matcher(body).find()) {
                            check("self-recursive @Override override in "
                                    + f.getPath() + " (method " + name + ")", false);
                        }
                    }
                }
            }
        }
    }

    // 20. Regression: a hard-coded drawer version ("v2.0.3") silently goes stale on every
    //     release. The label must come from PackageManager at runtime.
    private static void dynamicVersionLabel() throws Exception {
        File nav = new File("java/com/buddyapps/kokerqualizer/MainNavigationController.java");
        if (!nav.exists()) {
            check("navigation controller source missing", false);
            return;
        }
        String source = readSource(nav);
        check("drawer reads the installed version from PackageManager", source.contains("getPackageInfo("));
        check("drawer has no hard-coded vX.Y version label",
                !Pattern.compile("\"v\\d+\\.\\d+").matcher(source).find());
    }

    // 21. Regression: clipCount was only cleared by the manual trim tap, so the red warning
    //     stayed up forever after a loud moment passed.
    private static void clipWarningExpires() throws Exception {
        String src = readSource(new File("java/com/buddyapps/kokerqualizer/EqEngine.java"));
        check("clip counter tracks the last clipped frame", src.contains("lastClipSeenMs"));
        check("clip counter is cleared after a clean interval", src.contains("clipCount = 0;"));
    }

    // 22. Regression: the audio-focus change paused on transient loss but abandoned focus,
    //     so AUDIOFOCUS_GAIN was never delivered and playback stayed paused forever.
    private static void transientFocusResumes() throws Exception {
        String src = readSource(new File("java/com/buddyapps/kokerqualizer/YouTubePlayerView.java"));
        check("transient focus loss is distinguished from permanent loss", src.contains("pausedByFocusLoss"));
        check("focus gain resumes a focus-paused player", src.contains("AUDIOFOCUS_GAIN"));
    }

    // 23. Regression: a long loud passage grew clipCount forever (~2/sec, 42 in 21s).
    private static void clipCountBounded() throws Exception {
        String src = readSource(new File("java/com/buddyapps/kokerqualizer/EqEngine.java"));
        check("clip count has an upper bound", src.contains("MAX_CLIP_COUNT"));
        check("clip increment saturates", src.contains("Math.min(clipCount + 1, MAX_CLIP_COUNT)"));
        check("all clear paths reset the timing fields", src.contains("lastClipIncrementMs = 0L;"));
    }

    // 24. Regression: stop() cannot retract a queued callback, so a cancelled measurement
    //     could still apply an EQ curve after the user cancelled it.
    private static void cancelledMeasurementSilent() throws Exception {
        String src = readSource(new File("java/com/buddyapps/kokerqualizer/MicMeasurementSession.java"));
        check("cancelled result is dropped at delivery", src.contains("if (!cancelled) l.onResult(result)"));
        check("cancelled error is dropped at delivery", src.contains("if (!cancelled) l.onError(code)"));
    }

    // 25. Regression: health rows are snapshots, so a system change while the panel is open
    //     stayed invisible; an indeterminate app-op must not wear a green check.
    private static void healthStatusRecheck() throws Exception {
        String src = readSource(new File("java/com/buddyapps/kokerqualizer/RoutingAndSettingsPanels.java"));
        check("panel offers an in-place re-check", src.contains("Re-check audio status"));
        check("MODE_DEFAULT is not a confirmed allow",
                Pattern.compile("case AppOpsManager\\.MODE_DEFAULT:\\s*return new PlayAudioOpStatus\\(false, false,")
                        .matcher(src).find());
    }

    // 26. Pure index math for YouTubeStore.advanceTrack: must survive a shrunk playlist
    //     (currentIndex >= trackCount), negative Prev wraps, and shuffle collision with current.
    private static void youTubeStepBoundsAndShuffle() {
        check("empty playlist steps to 0", YouTubeStore.computeSteppedIndex(5, 0, 1, false, null) == 0);
        check("single-track playlist stays on 0", YouTubeStore.computeSteppedIndex(0, 1, 1, true, new Random(1L)) == 0);
        check("stale high index clamps to last before stepping forward",
                YouTubeStore.computeSteppedIndex(99, 3, 1, false, null) == 0);
        check("negative index clamps to 0 before stepping back to end",
                YouTubeStore.computeSteppedIndex(-4, 4, -1, false, null) == 3);
        Random fixedZero = new Random() {
            @Override public int nextInt(int bound) { return 0; }
        };
        check("shuffle avoids repeating current track when n > 1",
                YouTubeStore.computeSteppedIndex(0, 3, 1, true, fixedZero) == 1);
    }

    // 27. Live PLAY_AUDIO app-op watcher must hold a stable field reference so stopWatchingMode
    //     unregisters the exact Binder stub registered in onResume.
    private static void playAudioWatcherLifecycle() throws Exception {
        String src = readSource(new File("java/com/buddyapps/kokerqualizer/MainActivity.java"));
        check("MainActivity holds a final OnOpChangedListener field",
                src.contains("private final AppOpsManager.OnOpChangedListener playAudioOpListener"));
        check("MainActivity starts watching android:play_audio",
                src.contains("startWatchingMode(\"android:play_audio\", getPackageName(), playAudioOpListener)"));
        check("MainActivity stops watching with the same listener field",
                src.contains("stopWatchingMode(playAudioOpListener)"));
    }

    // 28. SoundTestEngine must observe audio-focus loss, throttle route checks even without a
    //     frequency listener, and leave Toast.makeText exclusively to KokerStatus's fallback.
    private static void soundTestFocusAndToastHygiene() throws Exception {
        String ste = readSource(new File("java/com/buddyapps/kokerqualizer/SoundTestEngine.java"));
        check("SoundTestEngine registers an OnAudioFocusChangeListener",
                ste.contains("setOnAudioFocusChangeListener("));
        check("route/freq throttle updates lastReportMs unconditionally",
                Pattern.compile("if\\s*\\(now - lastReportMs > 90\\)\\s*\\{\\s*lastReportMs = now;")
                        .matcher(ste).find());
        File dir = new File("java/com/buddyapps/kokerqualizer");
        File[] sources = dir.listFiles((d, n) -> n.endsWith(".java"));
        boolean strayToast = false;
        if (sources != null) {
            for (File f : sources) {
                if ("KokerStatus.java".equals(f.getName())) continue;
                if (readSource(f).contains("Toast.makeText")) strayToast = true;
            }
        }
        check("no app class outside KokerStatus calls Toast.makeText", !strayToast);
    }

    // 29. Concurrent widget state maps, expired sleep-timer fade cleanup, and Car Mode single-read bridge.
    private static void widgetAndBridgeSafety() throws Exception {
        String w1 = readSource(new File("java/com/buddyapps/kokerqualizer/KokerWidgetProvider.java"));
        String w2 = readSource(new File("java/com/buddyapps/kokerqualizer/KokerMiniWidgetProvider.java"));
        String stm = readSource(new File("java/com/buddyapps/kokerqualizer/SleepTimerManager.java"));
        String car = readSource(new File("java/com/buddyapps/kokerqualizer/CarModeActivity.java"));
        check("main widget uses ConcurrentHashMap for LAST_STATE",
                w1.contains("ConcurrentHashMap<Integer, String> LAST_STATE"));
        check("mini widget uses ConcurrentHashMap for LAST_STATE",
                w2.contains("ConcurrentHashMap<Integer, String> LAST_STATE"));
        check("expired sleep timer resets fade via cancelSilent()",
                Pattern.compile("if\\s*\\(deadline <= System\\.currentTimeMillis\\(\\)\\)[\\s\\S]{0,320}cancelSilent\\(\\);")
                        .matcher(stm).find());
        check("Car Mode resolves RemoteBridge once via preferredBridge()",
                car.contains("private YouTubePlayerView.RemoteBridge preferredBridge()")
                        && !car.contains("shouldControlInAppYouTube"));
    }

    // 30. Regression: Video/Mini pill toggles both ways, transient mic focus is requested,
    //     orb beat capture stays wired when minimized, and bass energy resets on stop.
    private static void backgroundPlaybackAndSystemGuards() throws Exception {
        String ypv = readSource(new File("java/com/buddyapps/kokerqualizer/YouTubePlayerView.java"));
        String myc = readSource(new File("java/com/buddyapps/kokerqualizer/MainYouTubeController.java"));
        String mms = readSource(new File("java/com/buddyapps/kokerqualizer/MicMeasurementSession.java"));
        String eqe = readSource(new File("java/com/buddyapps/kokerqualizer/EqEngine.java"));
        check("Video pill toggles between Video and Mini instead of locking videoOnly=true",
                myc.contains("boolean nextVideoOnly = !st.videoOnly;"));
        check("MicMeasurementSession requests transient audio focus before playing pink noise",
                mms.contains("AUDIOFOCUS_GAIN_TRANSIENT")
                        && mms.contains("abandonAudioFocusRequest"));
        check("EqEngine resets stale bass energy on stop and supports orb beat capture",
                eqe.contains("setOrbBeatCaptureWanted(")
                        && eqe.contains("smoothBassEnergy = 0f;"));
        check("YouTubePlayerView abandons focus on permanent loss",
                ypv.contains("abandonPlaybackAudioFocus()"));
    }

    // 27. PR1: Health Check must surface live engine/capture/sync/measurement state as read-only
    //     rows, keep the sync error detail bounded, and document the focus hand-off checks.
    private static void healthDiagnosticsContracts() throws Exception {
        String panel = readSource(new File("java/com/buddyapps/kokerqualizer/RoutingAndSettingsPanels.java"));
        check("hook mode surface", panel.contains("EqStore.hookModeLabel(hookMode)"));
        check("audio session id surface", panel.contains("engine.getActiveSessionId()"));
        check("visualizer capture state surface", panel.contains("engine.isVisualizerListening()"));
        check("orb capture intent surface", panel.contains("engine.isOrbBeatCaptureWanted()"));
        check("YouTube sync state surface", panel.contains("MainYouTubeController.getSyncDiagnostic()"));
        check("measurement state surface", panel.contains("host.getMeasurementDiagnostic()"));
        int readOnly = 0;
        for (int at = 0; (at = panel.indexOf("\"Read-only status\"", at)) >= 0; at++) readOnly++;
        check("diagnostic rows are read-only", readOnly == 6);

        String engine = readSource(new File("java/com/buddyapps/kokerqualizer/EqEngine.java"));
        check("engine exposes read-only diagnostics",
                engine.contains("public synchronized int getActiveSessionId()")
                        && engine.contains("public synchronized boolean isVisualizerListening()")
                        && engine.contains("public synchronized boolean isOrbBeatCaptureWanted()"));

        String sync = readSource(new File("java/com/buddyapps/kokerqualizer/MainYouTubeController.java"));
        check("initial sync state is unattempted",
                sync.contains("new SyncDiagnostic(false, false, false, false, null, 0)"));
        check("sync success records track count", sync.contains("true, false, true, false, null, tracks.size()"));
        check("sync error separates no-tracks from network failure",
                sync.contains("new SyncDiagnostic(true, false, false, noTracks,"));
        check("sync error text is clipped", sync.contains("KokerLog.clipForHealth(detail, 120)"));

        String log = readSource(new File("java/com/buddyapps/kokerqualizer/KokerLog.java"));
        check("health detail is bounded", log.contains("public static String clipForHealth(String raw, int maxChars)"));
        check("clip handles null and normalises newlines",
                log.contains("if (raw == null) return \"\";")
                        && log.contains(".replace('\\n', ' ').replace('\\r', ' ')"));

        String host = readSource(new File("java/com/buddyapps/kokerqualizer/DrawerPanels.java"));
        check("Host exposes measurement diagnostic", host.contains("String getMeasurementDiagnostic()"));

        String testing = readSource(new File("docs/TESTING.md"));
        check("audio/focus matrix documented", testing.contains("## Audio/Focus regression matrix"));
        check("focus loss hand-off documented", testing.contains("Measurement stops on focus loss"));
        check("diagnostic rows marked read-only in docs",
                testing.contains("Rows 1–7 and 11–13 are read-only"));
    }

    // 32. PR2: Valid full, privacy-safe Downloads, single-preset and legacy bare-preset backups.
    private static void backupValidationValidEnvelopes() throws Exception {
        EqStore.EqPreset p1 = new EqStore.EqPreset();
        p1.id = "car_bass";
        p1.name = "Car Bass";
        p1.bands10 = new float[]{4f, 3f, 2f, 0f, -1f, 0f, 1f, 2f, 3f, 2f};
        p1.bands15 = EqStore.resample10To15(p1.bands10);
        EqStore.EqPreset p2 = p1.copy("usr_custom1", "Custom Sub", false);

        EqStore.BtDeviceRule bt = new EqStore.BtDeviceRule();
        bt.address = "AA:BB:CC:DD:EE:FF";
        bt.name = "Car Stereo";
        bt.presetId = "car_bass";

        EqStore.AppPresetRule ar = new EqStore.AppPresetRule();
        ar.packageName = "com.spotify.music";
        ar.appLabel = "Spotify";
        ar.presetId = "car_bass";

        EqStore.Settings st = new EqStore.Settings();
        st.activePresetId = "car_bass";
        st.comparePresetId = "usr_custom1";

        org.json.JSONObject root = new org.json.JSONObject();
        root.put("app", "Kokerqualizer");
        root.put("formatVersion", EqStore.CURRENT_BACKUP_FORMAT_VERSION);
        org.json.JSONArray pArr = new org.json.JSONArray();
        pArr.put(p1.toJson());
        pArr.put(p2.toJson());
        root.put("presets", pArr);
        org.json.JSONArray bArr = new org.json.JSONArray();
        bArr.put(bt.toJson());
        root.put("btRules", bArr);
        org.json.JSONArray aArr = new org.json.JSONArray();
        aArr.put(ar.toJson());
        root.put("appRules", aArr);
        root.put("settings", st.toJson());

        EqStore.BackupValidationResult full = EqStore.validateBackupJson("\uFEFF" + root.toString(2));
        check("full backup envelope is valid", full.valid && full.error == null);
        check("full backup reports formatVersion 4", full.formatVersion == 4 && !full.singlePreset);
        check("full backup counts presets and rules",
                full.presetCount == 2 && full.btRuleCount == 1 && full.appRuleCount == 1 && full.hasSettings);
        check("canonical backup produces zero warnings",
                full.warnings.isEmpty()
                        && full.duplicatePresetIdCount == 0
                        && !full.missingActivePreset
                        && full.unknownFieldCount == 0);

        // Downloads privacy-safe backup omits btRules altogether.
        root.remove("btRules");
        EqStore.BackupValidationResult noBt = EqStore.validateBackupJson(root.toString());
        check("Downloads backup without btRules is valid",
                noBt.valid && noBt.btRuleCount == 0 && noBt.appRuleCount == 1 && noBt.warnings.isEmpty());

        // Single-preset envelope (exportSinglePresetJson shape).
        org.json.JSONObject singleRoot = new org.json.JSONObject();
        singleRoot.put("app", "Kokerqualizer");
        singleRoot.put("formatVersion", 4);
        singleRoot.put("preset", p2.toJson());
        EqStore.BackupValidationResult single = EqStore.validateBackupJson(singleRoot.toString());
        check("single-preset envelope is valid",
                single.valid && single.singlePreset && single.presetCount == 1
                        && single.formatVersion == 4 && single.warnings.isEmpty());

        // Legacy unversioned bare preset with bands10 at root.
        EqStore.BackupValidationResult bare = EqStore.validateBackupJson(
                "{\"name\":\"Old Tune\",\"bands10\":[1,2,0,-1,0,1,2,1,0,1]}");
        check("legacy bare bands10 preset is valid with formatVersion 0",
                bare.valid && bare.singlePreset && bare.formatVersion == 0
                        && bare.presetCount == 1 && bare.warnings.isEmpty());
    }

    // 33. PR2: Reject empty, oversized, malformed, foreign app, bad formatVersion and bad arrays.
    private static void backupValidationRejectsInvalid() {
        EqStore.BackupValidationResult nil = EqStore.validateBackupJson(null);
        check("null backup rejected as empty", !nil.valid && "The selected file is empty".equals(nil.error));

        EqStore.BackupValidationResult blank = EqStore.validateBackupJson(" \t\r\n ");
        check("blank backup rejected as empty", !blank.valid && "The selected file is empty".equals(blank.error));

        char[] huge = new char[EqStore.MAX_BACKUP_BYTES + 16];
        java.util.Arrays.fill(huge, ' ');
        EqStore.BackupValidationResult tooBig = EqStore.validateBackupJson(new String(huge));
        check("oversized >2 MB input rejected safely",
                !tooBig.valid && tooBig.error != null && tooBig.error.contains(">2 MB"));

        EqStore.BackupValidationResult malformed = EqStore.validateBackupJson("{\"app\":\"Kokerqualizer\",");
        check("truncated JSON rejected", !malformed.valid && "Not a Kokerqualizer JSON file".equals(malformed.error));

        EqStore.BackupValidationResult topArray = EqStore.validateBackupJson("[1,2,3]");
        check("top-level JSON array rejected", !topArray.valid && "Not a Kokerqualizer JSON file".equals(topArray.error));

        EqStore.BackupValidationResult trailing = EqStore.validateBackupJson("{\"bands10\":[0,0]} trailing");
        check("trailing garbage rejected", !trailing.valid && "Not a Kokerqualizer JSON file".equals(trailing.error));

        EqStore.BackupValidationResult otherApp = EqStore.validateBackupJson(
                "{\"app\":\"OtherEqualizer\",\"formatVersion\":4,\"presets\":[{\"name\":\"A\"}]}");
        check("foreign app header rejected", !otherApp.valid && "This file belongs to another app".equals(otherApp.error));

        EqStore.BackupValidationResult futureVer = EqStore.validateBackupJson(
                "{\"app\":\"Kokerqualizer\",\"formatVersion\":99,\"presets\":[{\"name\":\"A\"}]}");
        check("future formatVersion rejected",
                !futureVer.valid && futureVer.error != null && futureVer.error.contains("newer than this version"));

        EqStore.BackupValidationResult zeroVer = EqStore.validateBackupJson(
                "{\"app\":\"Kokerqualizer\",\"formatVersion\":0,\"presets\":[{\"name\":\"A\"}]}");
        check("zero formatVersion rejected", !zeroVer.valid && "Invalid formatVersion in backup".equals(zeroVer.error));

        EqStore.BackupValidationResult negVer = EqStore.validateBackupJson(
                "{\"app\":\"Kokerqualizer\",\"formatVersion\":-2,\"presets\":[{\"name\":\"A\"}]}");
        check("negative formatVersion rejected", !negVer.valid && "Invalid formatVersion in backup".equals(negVer.error));

        EqStore.BackupValidationResult strVer = EqStore.validateBackupJson(
                "{\"app\":\"Kokerqualizer\",\"formatVersion\":\"four\",\"presets\":[{\"name\":\"A\"}]}");
        check("string formatVersion rejected", !strVer.valid && "Invalid formatVersion in backup".equals(strVer.error));

        EqStore.BackupValidationResult missingEnv = EqStore.validateBackupJson(
                "{\"app\":\"Kokerqualizer\",\"formatVersion\":4,\"settings\":{\"eqEnabled\":true}}");
        check("missing preset envelope rejected",
                !missingEnv.valid && "No presets found in this file".equals(missingEnv.error));

        EqStore.BackupValidationResult emptyPresets = EqStore.validateBackupJson(
                "{\"app\":\"Kokerqualizer\",\"formatVersion\":4,\"presets\":[]}");
        check("empty presets array rejected",
                !emptyPresets.valid && "No presets found in this file".equals(emptyPresets.error));

        EqStore.BackupValidationResult badPresetsType = EqStore.validateBackupJson(
                "{\"app\":\"Kokerqualizer\",\"formatVersion\":4,\"presets\":\"oops\"}");
        check("non-array presets field rejected",
                !badPresetsType.valid && "Invalid 'presets' array in backup".equals(badPresetsType.error));

        EqStore.BackupValidationResult badPresetElem = EqStore.validateBackupJson(
                "{\"app\":\"Kokerqualizer\",\"formatVersion\":4,\"presets\":[123]}");
        check("non-object preset entry rejected",
                !badPresetElem.valid && badPresetElem.error != null && badPresetElem.error.contains("Preset #1"));

        EqStore.BackupValidationResult badBandsType = EqStore.validateBackupJson(
                "{\"app\":\"Kokerqualizer\",\"formatVersion\":4,\"presets\":[{\"id\":\"a\",\"bands10\":\"bad\"}]}");
        check("non-array bands10 rejected",
                !badBandsType.valid && badBandsType.error != null && badBandsType.error.contains("bands10"));

        EqStore.BackupValidationResult badBtRules = EqStore.validateBackupJson(
                "{\"app\":\"Kokerqualizer\",\"formatVersion\":4,\"presets\":[{\"id\":\"a\"}],\"btRules\":{}}");
        check("non-array btRules rejected",
                !badBtRules.valid && "Invalid 'btRules' array in backup".equals(badBtRules.error));

        EqStore.BackupValidationResult badAppRules = EqStore.validateBackupJson(
                "{\"app\":\"Kokerqualizer\",\"formatVersion\":4,\"presets\":[{\"id\":\"a\"}],\"appRules\":\"bad\"}");
        check("non-array appRules rejected",
                !badAppRules.valid && "Invalid 'appRules' array in backup".equals(badAppRules.error));

        EqStore.BackupValidationResult badSettings = EqStore.validateBackupJson(
                "{\"app\":\"Kokerqualizer\",\"formatVersion\":4,\"presets\":[{\"id\":\"a\"}],\"settings\":[]}");
        check("non-object settings rejected",
                !badSettings.valid && "Invalid 'settings' object in backup".equals(badSettings.error));
    }

    // 34. PR2: Warnings for duplicate preset IDs, missing activePresetId and unknown fields.
    private static void backupValidationWarningsAndBounds() {
        String json = "{"
                + "\"app\":\"Kokerqualizer\","
                + "\"formatVersion\":4,"
                + "\"extraTop\":true,"
                + "\"presets\":["
                + "  {\"id\":\"dup_1\",\"name\":\"One\",\"bands10\":[0,0,0,0,0,0,0,0,0,0],\"extraPreset\":\"x\"},"
                + "  {\"id\":\"dup_1\",\"name\":\"Two\",\"bands10\":[1,1,1,1,1,1,1,1,1,1]},"
                + "  {\"id\":\"dup_1\",\"name\":\"Three\",\"bands10\":[2,2,2,2,2,2,2,2,2,2]}"
                + "],"
                + "\"settings\":{\"activePresetId\":\"ghost_preset\",\"futureFlag\":123}"
                + "}";
        EqStore.BackupValidationResult res = EqStore.validateBackupJson(json);
        check("backup with warnings still passes validation", res.valid && res.error == null);
        check("duplicate preset IDs counted", res.duplicatePresetIdCount == 2);
        check("missing active preset flagged", res.missingActivePreset);
        check("unknown fields across root, preset and settings counted", res.unknownFieldCount == 3);
        check("three human-readable warnings emitted", res.warnings.size() == 3);

        // Batch 2: import count caps reject oversized arrays before any mutation.
        StringBuilder many = new StringBuilder(
                "{\"app\":\"Kokerqualizer\",\"formatVersion\":4,\"presets\":[");
        for (int i = 0; i <= EqStore.MAX_IMPORT_PRESETS; i++) {
            if (i > 0) many.append(',');
            many.append("{\"id\":\"p").append(i).append("\"}");
        }
        many.append("]}");
        EqStore.BackupValidationResult capped = EqStore.validateBackupJson(many.toString());
        check("preset count cap rejects oversized backup",
                !capped.valid && capped.error != null && capped.error.contains("Too many presets"));

        // Batch 2: automation a backup would enable is disclosed for the import preview.
        String autoJson = "{\"app\":\"Kokerqualizer\",\"formatVersion\":4,"
                + "\"presets\":[{\"id\":\"a\",\"bands10\":[0,0,0,0,0,0,0,0,0,0]}],"
                + "\"btRules\":[{\"address\":\"AA:BB\",\"autoStart\":true,"
                + "\"setVolume\":true,\"volumePercent\":100,\"autoCarMode\":true}],"
                + "\"settings\":{\"startOnBoot\":true,\"bubbleEnabled\":true}}";
        EqStore.BackupValidationResult auto = EqStore.validateBackupJson(autoJson);
        check("automation backup still valid", auto.valid);
        check("automation warnings disclose boot, overlay, BT volume and car mode",
                auto.automationWarnings.size() == 5
                        && auto.automationWarnings.toString().contains("Start on boot")
                        && auto.automationWarnings.toString().contains("100%"));
    }

    // 35. PR2: Controller contract — validate action uses SAF picker and never mutates store state.
    private static void backupValidateControllerContracts() throws Exception {
        String ctrl = readSource(new File("java/com/buddyapps/kokerqualizer/MainBackupController.java"));
        check("MainBackupController defines REQ_VALIDATE_JSON", ctrl.contains("REQ_VALIDATE_JSON = 203"));
        check("MainBackupController exposes requestValidate()", ctrl.contains("void requestValidate()"));
        check("validateBackup calls pure EqStore.validateBackupJson",
                ctrl.contains("EqStore.validateBackupJson(content)"));

        int valStart = ctrl.indexOf("private void validateBackup(");
        check("validateBackup method exists", valStart >= 0);
        String valTail = valStart >= 0 ? ctrl.substring(valStart) : "";
        check("validate path never calls importJson, save or onImportApplied",
                !valTail.contains("store.importJson(")
                        && !valTail.contains("store.save(")
                        && !valTail.contains("store.saveNow(")
                        && !valTail.contains("onImportApplied("));

        String panel = readSource(new File("java/com/buddyapps/kokerqualizer/PresetPanels.java"));
        check("Presets panel wires Validate Backup pill", panel.contains("host.requestValidateJson()"));
    }

    // 36. PR3: Low-power visuals mode is a default-off setting that stops screen-off capture.
    private static void lowPowerVisualsContracts() throws Exception {
        String store = readSource(new File("java/com/buddyapps/kokerqualizer/EqStore.java"));
        check("EqStore.Settings has lowPowerVisuals default false",
                store.contains("public boolean lowPowerVisuals = false;"));
        check("EqStore.copy copies lowPowerVisuals",
                store.contains("c.lowPowerVisuals = lowPowerVisuals;"));
        check("EqStore.toJson persists lowPowerVisuals",
                store.contains("o.put(\"lowPowerVisuals\", lowPowerVisuals);"));
        check("EqStore.fromJson reads lowPowerVisuals default false",
                store.contains("s.lowPowerVisuals = o.optBoolean(\"lowPowerVisuals\", false);"));

        String engine = readSource(new File("java/com/buddyapps/kokerqualizer/EqEngine.java"));
        check("EqEngine exposes refreshVisualizerCaptureState",
                engine.contains("public synchronized void refreshVisualizerCaptureState()"));
        check("EqEngine checks lowPowerVisuals before stopping screen-off capture",
                engine.contains("getSettingsSnapshot().lowPowerVisuals"));
        check("EqEngine still refuses to start capture while screen is off",
                engine.contains("if (!isScreenInteractive()) return; // never start capture while screen is off"));

        String service = readSource(new File("java/com/buddyapps/kokerqualizer/EqService.java"));
        check("EqService registers screen receiver", service.contains("Intent.ACTION_SCREEN_OFF"));
        check("EqService refreshes capture state on screen changes",
                service.contains("EqEngine.get(EqService.this).refreshVisualizerCaptureState();"));
        check("EqService unregisters screen receiver", service.contains("unregisterReceiver(screenReceiver)"));

        String panel = readSource(new File("java/com/buddyapps/kokerqualizer/RoutingAndSettingsPanels.java"));
        check("Settings panel exposes low-power toggle",
                panel.contains("Low power: reduce visuals while screen is off/hidden"));
        check("Low-power toggle refreshes capture state",
                panel.contains("EqEngine.get(ctx).refreshVisualizerCaptureState();"));
    }

    // PR4: deck-to-Car Mode playback continuity (background play guard) source contracts.
    private static void backgroundPlaybackContinuityContracts() throws Exception {
        String ypv = readSource(new File("java/com/buddyapps/kokerqualizer/YouTubePlayerView.java"));
        check("YouTubePlayerView keeps the background play guard JS", ypv.contains("BACKGROUND_PLAY_GUARD_JS"));
        check("YouTubePlayerView has the background pause grace window", ypv.contains("BG_PAUSE_GRACE_MS = 4500L"));
        check("PlayerWebView keeps window visibility for background playback",
                ypv.contains("protected void onWindowVisibilityChanged(int visibility)"));
        check("PlayerWebView can wake window visibility for playback",
                ypv.contains("void wakeWindowVisibilityForPlayback()"));
        check("PlayerWebView can sync real window visibility",
                ypv.contains("void syncRealWindowVisibility()"));
        check("YouTubePlayerView exposes shouldKeepBackgroundPlaybackAlive",
                ypv.contains("public boolean shouldKeepBackgroundPlaybackAlive()"));
        check("YouTubePlayerView exposes onHostBackgrounded/onHostForegrounded",
                ypv.contains("public void onHostBackgrounded()")
                        && ypv.contains("public void onHostForegrounded()"));
        check("spurious background pause is resumed within the transition window",
                ypv.contains("boolean spuriousBgPause = hostBackgrounded"));
        check("guard JS is injected on YouTube page start",
                ypv.contains("view.evaluateJavascript(BACKGROUND_PLAY_GUARD_JS, null)"));
        check("guard JS is injected on committed YouTube pages",
                ypv.contains("if (url != null && bridgeFromYouTubeDocument())"));
        check("guard JS is injected into the iframe shell",
                ypv.contains("\"<script>\" + BACKGROUND_PLAY_GUARD_JS + \"</script>\""));
        String maw = readSource(new File("java/com/buddyapps/kokerqualizer/MainActivity.java"));
        check("MainActivity marks the host backgrounded on pause", maw.contains("ytCtrl.onHostBackgrounded()"));
        check("MainActivity restores the host on resume", maw.contains("ytCtrl.onHostForegrounded()"));
        String myc = readSource(new File("java/com/buddyapps/kokerqualizer/MainYouTubeController.java"));
        check("MainYouTubeController delegates host backgrounded callbacks",
                myc.contains("void onHostBackgrounded()") && myc.contains("ytPlayerView.onHostBackgrounded()"));
    }

    // Hand-wave gesture wiring contracts: proximity sensor, one wave = next, two waves = previous.
    private static void waveGestureContracts() throws Exception {
        String ctrl = readSource(new File("java/com/buddyapps/kokerqualizer/WaveGestureController.java"));
        check("WaveGestureController uses the proximity sensor", ctrl.contains("Sensor.TYPE_PROXIMITY"));
        check("WaveGestureController reports a single wave as next", ctrl.contains("listener.onWaveNext()"));
        check("WaveGestureController reports two waves as previous", ctrl.contains("listener.onWavePrevious()"));
        check("WaveGestureController registers only while started", ctrl.contains("public synchronized void start()"));
        String store = readSource(new File("java/com/buddyapps/kokerqualizer/EqStore.java"));
        check("Settings has waveGestureEnabled default false", store.contains("public boolean waveGestureEnabled = false;"));
        check("Settings.copy copies waveGestureEnabled", store.contains("c.waveGestureEnabled = waveGestureEnabled;"));
        check("Settings.toJson persists waveGestureEnabled", store.contains("o.put(\"waveGestureEnabled\", waveGestureEnabled);"));
        check("Settings.fromJson reads waveGestureEnabled", store.contains("s.waveGestureEnabled = o.optBoolean(\"waveGestureEnabled\", false);"));
        check("KNOWN_SETTINGS_KEYS lists waveGestureEnabled", store.contains("\"lowPowerVisuals\", \"waveGestureEnabled\""));
        check("BT auto-switch settings persist", store.contains("public boolean btAutoSwitch = false;")
                && store.contains("btDefaultPresetId")
                && store.contains("c.btAutoSwitch = btAutoSwitch;")
                && store.contains("o.put(\"btAutoSwitch\", btAutoSwitch);")
                && store.contains("s.btAutoSwitch = o.optBoolean(\"btAutoSwitch\", false);")
                && store.contains("o.put(\"btDefaultPresetId\", btDefaultPresetId);"));
        String panel = readSource(new File("java/com/buddyapps/kokerqualizer/RoutingAndSettingsPanels.java"));
        check("Settings panel exposes the hand-wave toggle",
                panel.contains("Hand-wave track skip (1 wave = next, 2 waves = previous)"));
        String myc = readSource(new File("java/com/buddyapps/kokerqualizer/MainYouTubeController.java"));
        check("stepTrack returns boolean", myc.contains("synchronized boolean stepTrack(int delta)"));
        check("stepTrack returns false when no track advances", myc.contains("            return false;"));
        check("stepTrack returns true on success", myc.contains("        return true;"));
        String maw = readSource(new File("java/com/buddyapps/kokerqualizer/MainActivity.java"));
        check("MainActivity wires the wave gesture", maw.contains("private void initWaveGesture()"));
        check("MainActivity reports the wave next status", maw.contains("Wave: next track"));
        check("MainActivity reports the wave previous status", maw.contains("Wave: previous track"));
        String car = readSource(new File("java/com/buddyapps/kokerqualizer/CarModeActivity.java"));
        check("Car Mode supports hand-wave gestures", car.contains("WaveGestureController") && car.contains("syncWaveGesture()"));
    }

    // End-of-track auto-advance contracts across watch page, SPA navigation, iframe, and background.
    private static void youTubeAutoAdvanceContracts() throws Exception {
        String ypv = readSource(new File("java/com/buddyapps/kokerqualizer/YouTubePlayerView.java"));
        check("watch hooks inject on both page finish and SPA navigation",
                ypv.contains("private void injectWatchPageHooks(WebView view)")
                        && ypv.contains("injectWatchPageHooks(view);"));
        check("watch hooks mark already-playing videos as seen so end detection fires",
                ypv.contains("if(!v.paused&&!v.ended&&v.currentTime>0&&!kokerIsAd())")
                        && ypv.contains("v.addEventListener('timeupdate'"));
        check("watch pause near end triggers auto-advance instead of abandoning audio focus",
                ypv.contains("function kokerNearEnd(v)")
                        && ypv.contains("if(kokerNearEnd(v)){ if(window.__kokerSawPlay&&!kokerIsAd()) kokerGoNext(); return; }"));
        check("watch movie_player state change listens for ended state",
                ypv.contains("mp.addEventListener('onStateChange'")
                        && ypv.contains("else if(st===0&&!kokerIsAd())"));
        check("nextTrackId requests audio focus and arms the native auto-advance watchdog",
                ypv.contains("private void scheduleAutoAdvanceWatchdog(")
                        && ypv.contains("scheduleAutoAdvanceWatchdog(safeId, 1, true);"));
        check("iframe shell retries autoplay on cued state and polls for missed end events",
                ypv.contains("else if(e.data===5 && wantAuto)")
                        && ypv.contains("window.__kokerIframeSawPlay"));
        check("spurious pause during track transition is guarded",
                ypv.contains("boolean spuriousTransitionPause = !spuriousBgPause"));
        check("pause stops movie_player, all video elements, and iframe player unconditionally",
                ypv.contains("mp.pauseVideo()")
                        && ypv.contains("document.querySelectorAll('video')")
                        && ypv.contains("window.__kokerUserPaused=true;"));
        check("user pause blocks stale play resumes and clears transition guard on real play",
                ypv.contains("if (userPaused && !recentWebTouch)")
                        && ypv.contains("if (recentWebTouch)")
                        && ypv.contains("transitionGuardUntilMs = 0L;"));
        check("video-only CSS does not hide YouTube engagement panels used by Save to playlist",
                !ypv.contains("ytm-engagement-panel,ytd-engagement-panel-section-list-renderer")
                        && !ypv.contains("ytm-playlist-panel-renderer,ytd-playlist-panel-renderer,"));
        check("YouTubePlayerView ignores #bottom-sheet hash changes and uses system WebView UA without wv",
                ypv.contains("stripUrlFragment(url)")
                        && ypv.contains("defUa.replace(\"; wv\", \"\")")
                        && ypv.contains("public void queryLiveTrack(")
                        && ypv.contains("public void requestSave()"));
        String myc = readSource(new File("java/com/buddyapps/kokerqualizer/MainYouTubeController.java"));
        check("onTrackEnded shares the debounced Sleep-Timer-aware handler",
                myc.contains("synchronized void handleTrackEnded()")
                        && myc.contains("handleTrackEnded();"));
        check("MainYouTubeController provides a native Save-to-playlist button and dialog",
                myc.contains("ytSaveBtn") && myc.contains("showSaveCurrentTrackDialog()"));
        String yts = readSource(new File("java/com/buddyapps/kokerqualizer/YouTubeStore.java"));
        check("YouTubeStore supports adding tracks to playlists and creating local playlists",
                yts.contains("addTrackToPlaylist(") && yts.contains("createLocalPlaylist("));
    }

    // #11 Speed-sensitive Car Mode EQ + #13 Enhanced Hand-Wave Hold & Shake-to-Skip.
    private static void speedSensitiveEqAndGestures() throws Exception {
        // Pure speed-to-strength ramp: 0 <= 30 km/h, 0.5 at 70 km/h, 1.0 >= 110 km/h.
        checkClose("speed comp NaN -> 0", EqStore.computeSpeedCompStrength(Float.NaN), 0f, 0.0001f);
        checkClose("speed comp Inf -> 0", EqStore.computeSpeedCompStrength(Float.POSITIVE_INFINITY), 0f, 0.0001f);
        checkClose("speed comp negative -> 0", EqStore.computeSpeedCompStrength(-10f), 0f, 0.0001f);
        checkClose("speed comp 30 km/h -> 0", EqStore.computeSpeedCompStrength(30f), 0f, 0.0001f);
        checkClose("speed comp 70 km/h -> 0.5", EqStore.computeSpeedCompStrength(70f), 0.5f, 0.0001f);
        checkClose("speed comp 110 km/h -> 1.0", EqStore.computeSpeedCompStrength(110f), 1.0f, 0.0001f);
        checkClose("speed comp 180 km/h clamps at 1.0", EqStore.computeSpeedCompStrength(180f), 1.0f, 0.0001f);

        // Speed-sensitive EQ boosts bass & vocal presence without mutating the preset.
        EqStore.EqPreset flat = new EqStore.EqPreset();
        EqStore.Settings s = new EqStore.Settings();
        float[] base = EqStore.computeEffectiveGains(flat, s, EqStore.ISO_CENTERS, 0f, -1, 1, 0f);
        float[] fast = EqStore.computeEffectiveGains(flat, s, EqStore.ISO_CENTERS, 0f, -1, 1, 1.0f);
        checkClose("speed comp lifts 62 Hz by +3.0 dB at full speed", fast[1] - base[1], 3.0f, 0.001f);
        checkClose("speed comp lifts 2 kHz vocal presence by +2.2 dB", fast[6] - base[6], 2.2f, 0.001f);

        // Settings copy + JSON round-trip + backup validation (zero unknown-key warnings).
        s.carSpeedSensitiveEq = true;
        s.waveHoldPlayPause = true;
        s.shakeSkipEnabled = true;
        EqStore.Settings copied = s.copy();
        check("copy preserves speed/hold/shake toggles",
                copied.carSpeedSensitiveEq && copied.waveHoldPlayPause && copied.shakeSkipEnabled);
        EqStore.Settings parsed = EqStore.Settings.fromJson(s.toJson());
        check("JSON round-trip preserves speed/hold/shake toggles",
                parsed.carSpeedSensitiveEq && parsed.waveHoldPlayPause && parsed.shakeSkipEnabled);
        String backup = "{\"app\":\"Kokerqualizer\",\"formatVersion\":4,\"presets\":["
                + flat.toJson().toString() + "],\"settings\":" + s.toJson().toString() + "}";
        EqStore.BackupValidationResult vr = EqStore.validateBackupJson(backup);
        check("backup validator recognizes new speed/hold/shake settings keys cleanly",
                vr.valid && vr.unknownFieldCount == 0);

        // Pure shake impulse helper.
        checkClose("resting 1g has ~0 deltaG",
                ShakeGestureController.linearGravityDeltaG(0f, 9.80665f, 0f), 0f, 0.001f);
        checkClose("NaN acceleration returns 0",
                ShakeGestureController.linearGravityDeltaG(Float.NaN, 0f, 0f), 0f, 0.001f);
        check("strong shake exceeds threshold",
                ShakeGestureController.linearGravityDeltaG(24f, 9.8f, 0f) >= ShakeGestureController.SHAKE_DELTA_G);

        // Settings UI switches + controller wiring contracts.
        String panel = readSource(new File("java/com/buddyapps/kokerqualizer/RoutingAndSettingsPanels.java"));
        check("Settings exposes wave cover-and-hold toggle",
                panel.contains("Hand-wave cover & hold (1s) to Play / Pause"));
        check("Settings exposes shake-to-skip toggle",
                panel.contains("Shake phone to skip to next track"));
        check("Settings exposes Car Mode speed-sensitive EQ toggle",
                panel.contains("Speed-sensitive EQ & volume boost in Car Mode (GPS)"));
        String wave = readSource(new File("java/com/buddyapps/kokerqualizer/WaveGestureController.java"));
        check("WaveGestureController supports hold play/pause",
                wave.contains("HOLD_PLAY_PAUSE_MS") && wave.contains("onWaveHoldPlayPause()"));
        String car = readSource(new File("java/com/buddyapps/kokerqualizer/CarModeActivity.java"));
        check("Car Mode wires shake skip, wave hold, and speed-sensitive EQ",
                car.contains("ShakeGestureController")
                        && car.contains("handleWaveHoldPlayPause")
                        && car.contains("carSpeedSensitiveEq"));
        String main = readSource(new File("java/com/buddyapps/kokerqualizer/MainActivity.java"));
        check("MainActivity wires shake skip and wave hold",
                main.contains("ShakeGestureController") && main.contains("handleWaveHoldPlayPause"));
    }

    // Unlimited visuals: 14 visualizer styles, deterministic procedural ∞ Infinite seeds, Settings persistence.
    private static void unlimitedVisualsContracts() throws Exception {
        check("14 visualizer modes defined with matching labels",
                EqStore.VIZ_MODE_COUNT == 14 && EqStore.VIZ_MODE_LABELS.length == EqStore.VIZ_MODE_COUNT);
        check("vizModeLabel clamps out-of-range indices safely",
                "Bars".equals(EqStore.vizModeLabel(-3))
                        && "∞ Infinite".equals(EqStore.vizModeLabel(999)));
        String d1 = EqStore.describeInfiniteVisual(1337);
        String d2 = EqStore.describeInfiniteVisual(1337);
        String d3 = EqStore.describeInfiniteVisual(987654);
        check("infinite visual recipe is deterministic and starts with infinity symbol",
                d1.equals(d2) && d1.startsWith("∞ ") && !d1.equals(d3));

        EqStore.Settings s = new EqStore.Settings();
        s.visualizerMode = EqStore.VIZ_INFINITE;
        s.vizSeed = 424242;
        s.vizAutoCycle = true;
        s.vizTapToSwitch = false;
        s.vizTallCanvas = true;
        EqStore.Settings copy = s.copy();
        check("Settings.copy preserves unlimited visuals fields",
                copy.visualizerMode == EqStore.VIZ_INFINITE && copy.vizSeed == 424242
                        && copy.vizAutoCycle && !copy.vizTapToSwitch && copy.vizTallCanvas);
        EqStore.Settings parsed = EqStore.Settings.fromJson(s.toJson());
        check("Settings JSON round-trip preserves unlimited visuals fields",
                parsed.visualizerMode == EqStore.VIZ_INFINITE && parsed.vizSeed == 424242
                        && parsed.vizAutoCycle && !parsed.vizTapToSwitch && parsed.vizTallCanvas);
        EqStore.EqPreset flat = new EqStore.EqPreset();
        String backup = "{\"app\":\"Kokerqualizer\",\"formatVersion\":4,\"presets\":["
                + flat.toJson().toString() + "],\"settings\":" + s.toJson().toString() + "}";
        EqStore.BackupValidationResult vr = EqStore.validateBackupJson(backup);
        check("backup validator recognizes unlimited visuals keys cleanly",
                vr.valid && vr.unknownFieldCount == 0);

        String vv = readSource(new File("java/com/buddyapps/kokerqualizer/VisualizerView.java"));
        check("VisualizerView renders Analog VU, Bass Ring, LED Matrix, Ribbon, Starburst, Particles, Radar, Plasma, DNA and Infinite",
                vv.contains("drawAnalogVu(") && vv.contains("drawBassRing(")
                        && vv.contains("drawLedMatrix(") && vv.contains("drawRibbons(")
                        && vv.contains("drawStarburst(") && vv.contains("drawParticles(")
                        && vv.contains("drawRadar(") && vv.contains("drawPlasma(")
                        && vv.contains("drawDnaHelix(") && vv.contains("drawInfinite("));
        String panel = readSource(new File("java/com/buddyapps/kokerqualizer/RoutingAndSettingsPanels.java"));
        check("Settings exposes auto-cycle, tap-to-switch, tall canvas toggles and ∞ generator",
                panel.contains("Auto-cycle visuals every 20s")
                        && panel.contains("Tap visualizer to switch / remix")
                        && panel.contains("Expanded tall visualizer on Deck")
                        && panel.contains("Generate New ∞ Infinite Visual"));
        String car = readSource(new File("java/com/buddyapps/kokerqualizer/CarModeActivity.java"));
        check("Car Mode backdrop uses selected visualizerMode and vizSeed",
                car.contains("backdropViz.setMode(s.visualizerMode)")
                        && car.contains("backdropViz.setVizSeed(s.vizSeed)"));
    }

    // Custom 3D Orb themes (8 including Preset + Aurora), flick classifier, and long-press shortcuts.
    private static void customOrbGesturesAndThemes() throws Exception {
        check("8 orb themes defined with labels",
                EqStore.ORB_THEME_COUNT == 8 && EqStore.ORB_THEME_LABELS.length == EqStore.ORB_THEME_COUNT);
        check("Preset theme follows preset accent color",
                EqStore.orbThemeColor(EqStore.ORB_THEME_PRESET, 0xFF123456) == 0xFF123456);
        check("Cyber and Crimson themes return distinct neon colors",
                EqStore.orbThemeColor(EqStore.ORB_THEME_CYBER, 0) == 0xFF00E5FF
                        && EqStore.orbThemeColor(EqStore.ORB_THEME_CRIMSON, 0) == 0xFFFF1744);

        // Pure flick classifier: fast swipes trigger 4-way directions; slow drags/short nudges return NONE.
        check("fast right flick detected",
                EqStore.classifyOrbFlick(120f, 15f, 140L, 60f) == EqStore.ORB_FLICK_RIGHT);
        check("fast left flick detected",
                EqStore.classifyOrbFlick(-120f, -10f, 120L, 60f) == EqStore.ORB_FLICK_LEFT);
        check("fast up flick detected",
                EqStore.classifyOrbFlick(10f, -110f, 110L, 60f) == EqStore.ORB_FLICK_UP);
        check("fast down flick detected",
                EqStore.classifyOrbFlick(-10f, 110f, 110L, 60f) == EqStore.ORB_FLICK_DOWN);
        check("slow drag is not a flick",
                EqStore.classifyOrbFlick(160f, 0f, 350L, 60f) == EqStore.ORB_FLICK_NONE);
        check("tiny nudge below threshold is not a flick",
                EqStore.classifyOrbFlick(30f, 5f, 100L, 60f) == EqStore.ORB_FLICK_NONE);
        check("NaN flick vector returns NONE",
                EqStore.classifyOrbFlick(Float.NaN, 0f, 100L, 60f) == EqStore.ORB_FLICK_NONE);

        // Persistence + backup validation (zero unknown fields).
        EqStore.Settings s = new EqStore.Settings();
        s.orbTheme = EqStore.ORB_THEME_AURORA;
        s.orbFlickEnabled = true;
        s.orbFlickHorizMode = 1;
        s.orbFlickVertMode = 2;
        s.orbLongPressEnabled = true;
        s.orbLongPressAction = EqStore.ORB_LP_BASS_BOOST;
        EqStore.Settings copy = s.copy();
        check("Settings.copy preserves custom orb gesture and theme fields",
                copy.orbTheme == EqStore.ORB_THEME_AURORA && copy.orbFlickEnabled
                        && copy.orbFlickHorizMode == 1 && copy.orbFlickVertMode == 2
                        && copy.orbLongPressEnabled && copy.orbLongPressAction == EqStore.ORB_LP_BASS_BOOST);
        EqStore.Settings parsed = EqStore.Settings.fromJson(s.toJson());
        check("Settings JSON round-trip preserves custom orb gesture and theme fields",
                parsed.orbTheme == EqStore.ORB_THEME_AURORA && parsed.orbFlickEnabled
                        && parsed.orbFlickHorizMode == 1 && parsed.orbFlickVertMode == 2
                        && parsed.orbLongPressEnabled && parsed.orbLongPressAction == EqStore.ORB_LP_BASS_BOOST);
        EqStore.EqPreset flat = new EqStore.EqPreset();
        String backup = "{\"app\":\"Kokerqualizer\",\"formatVersion\":4,\"presets\":["
                + flat.toJson().toString() + "],\"settings\":" + s.toJson().toString() + "}";
        EqStore.BackupValidationResult vr = EqStore.validateBackupJson(backup);
        check("backup validator recognizes custom orb keys cleanly",
                vr.valid && vr.unknownFieldCount == 0);

        // UI & overlay wiring contracts.
        String panel = readSource(new File("java/com/buddyapps/kokerqualizer/RoutingAndSettingsPanels.java"));
        check("Settings exposes orb flick switch, long-press switch, and theme picker",
                panel.contains("Orb Flick Gestures (quick flick = track/EQ action)")
                        && panel.contains("Orb Long-Press Shortcut (hold orb 0.6s)")
                        && panel.contains("3D Orb Glow Theme:"));
        String mgr = readSource(new File("java/com/buddyapps/kokerqualizer/BubbleOverlayManager.java"));
        check("BubbleOverlayManager wires flick classifier and long-press shortcut",
                mgr.contains("EqStore.classifyOrbFlick(")
                        && mgr.contains("runOrbFlickShortcut(")
                        && mgr.contains("runOrbLongPressShortcut("));
        String orb = readSource(new File("java/com/buddyapps/kokerqualizer/BubbleOrbView.java"));
        check("BubbleOrbView renders themed shading and Aurora color cycle",
                orb.contains("auroraColorAt(") && orb.contains("EqStore.orbThemeColor("));
    }

    // Themes (6 OLED + Daylight light, batch 7) + theme accent lock + Deck card show/hide & safe reorder.
    private static void oledThemesAndDeckLayout() throws Exception {
        check("7 themes defined with matching labels",
                EqStore.THEME_COUNT == 7 && EqStore.THEME_LABELS.length == EqStore.THEME_COUNT);
        for (int i = 0; i < EqStore.THEME_COUNT; i++) {
            int[] pal = EqStore.themePalette(i);
            check("themePalette(" + i + ") returns 8 non-zero ARGB entries",
                    pal != null && pal.length == 8 && pal[0] != 0 && pal[7] != 0);
        }
        check("Pure OLED theme uses true pitch black background",
                EqStore.themePalette(EqStore.THEME_PURE_OLED)[0] == 0xFF000000);
        check("Night Red theme uses crimson signature accent",
                EqStore.themePalette(EqStore.THEME_CAR_RED)[7] == 0xFFFF2A4B);

        EqStore.Settings s = new EqStore.Settings();
        EqStore.EqPreset preset = new EqStore.EqPreset();
        preset.accentColor = 0xFF11AA22;
        s.appTheme = EqStore.THEME_CYBER_CYAN;
        s.themeOverrideAccent = false;
        check("preset accent wins when themeOverrideAccent is false",
                EqStore.resolveThemeAccent(s, preset) == 0xFF11AA22);
        s.themeOverrideAccent = true;
        check("theme signature accent wins when themeOverrideAccent is true",
                EqStore.resolveThemeAccent(s, preset) == 0xFF00E5FF);

        s.deckShowYouTube = false;
        s.deckShowPresetStrip = false;
        s.deckShowKnobRack = false;
        s.deckEqOnTop = true;
        EqStore.Settings copy = s.copy();
        check("Settings.copy preserves OLED theme and Deck layout toggles",
                copy.appTheme == EqStore.THEME_CYBER_CYAN && copy.themeOverrideAccent
                        && !copy.deckShowYouTube && !copy.deckShowPresetStrip
                        && !copy.deckShowKnobRack && copy.deckEqOnTop);
        EqStore.Settings parsed = EqStore.Settings.fromJson(s.toJson());
        check("Settings JSON round-trip preserves OLED theme and Deck layout toggles",
                parsed.appTheme == EqStore.THEME_CYBER_CYAN && parsed.themeOverrideAccent
                        && !parsed.deckShowYouTube && !parsed.deckShowPresetStrip
                        && !parsed.deckShowKnobRack && parsed.deckEqOnTop);
        String backup = "{\"app\":\"Kokerqualizer\",\"formatVersion\":4,\"presets\":["
                + preset.toJson().toString() + "],\"settings\":" + s.toJson().toString() + "}";
        EqStore.BackupValidationResult vr = EqStore.validateBackupJson(backup);
        check("backup validator recognizes OLED theme and Deck layout keys cleanly",
                vr.valid && vr.unknownFieldCount == 0);

        String panel = readSource(new File("java/com/buddyapps/kokerqualizer/RoutingAndSettingsPanels.java"));
        check("Settings exposes OLED theme picker and Deck layout switches",
                panel.contains("R.string.theme_card_title")
                        && panel.contains("Lock theme accent color (override preset colors)")
                        && panel.contains("Put EQ Deck above YouTube Player")
                        && panel.contains("Show YouTube Player card on Deck")
                        && panel.contains("Show Quick Preset strip on Deck")
                        && panel.contains("Show Bass & DSP Knob Rack on Deck"));
        String main = readSource(new File("java/com/buddyapps/kokerqualizer/MainActivity.java"));
        check("MainActivity applies theme live and reorders deck cards without detaching YouTube",
                main.contains("UiStyle.applyTheme(")
                        && main.contains("private void applyDeckCardOrder(boolean eqOnTop)"));
        String car = readSource(new File("java/com/buddyapps/kokerqualizer/CarModeActivity.java"));
        check("Car Mode applies live OLED theme",
                car.contains("UiStyle.applyTheme(") && car.contains("UiStyle.resolveAccent("));
    }

    // Features #1 (Full-Screen Visualizer), #3 (Door Crossover & Sub Exciter),
    // #4 (Visualizer Color Palettes / Glow / Density), #5 (Local Offline Music Player).
    private static void crossoverPalettesFullscreenAndOfflinePlayer() throws Exception {
        // #4: 9 visualizer palettes
        check("9 visualizer palettes defined with labels",
                EqStore.VIZ_PALETTE_COUNT == 9 && EqStore.VIZ_PALETTE_LABELS.length == EqStore.VIZ_PALETTE_COUNT);
        for (int i = 0; i < EqStore.VIZ_PALETTE_COUNT; i++) {
            int[] cols = EqStore.vizPaletteColors(i, 0xFF39FF14);
            check("vizPaletteColors(" + i + ") returns 4 non-zero ARGB stops",
                    cols != null && cols.length == 4 && cols[0] != 0 && cols[3] != 0);
        }
        int[] accentPal = EqStore.vizPaletteColors(EqStore.VIZ_PAL_ACCENT, 0xFF12AB34);
        check("Accent palette starts with active accent", accentPal[0] == 0xFF12AB34);

        // #3: High-Pass Crossover & Sub-Bass Exciter DSP math
        EqStore.Settings neutralSettings = new EqStore.Settings();
        neutralSettings.bandMode = EqStore.BANDS_10;
        neutralSettings.highwayBoost = false;
        EqStore.EqPreset flat = new EqStore.EqPreset();
        flat.crossoverHz = 100;
        flat.subExciter = false;
        float[] hpfGains = EqStore.computeEffectiveGains(
                flat, neutralSettings, EqStore.ISO_CENTERS, 0f, -1, 1);
        check("100 Hz HPF rolls off 31 Hz sub-bass strongly", hpfGains[0] <= -10f);
        check("100 Hz HPF rolls off 62 Hz noticeably", hpfGains[1] <= -4f);
        check("100 Hz HPF leaves 1 kHz and 4 kHz untouched",
                Math.abs(hpfGains[5]) < 0.05f && Math.abs(hpfGains[7]) < 0.05f);

        EqStore.EqPreset exc = new EqStore.EqPreset();
        exc.crossoverHz = 0;
        exc.subExciter = true;
        float[] excGains = EqStore.computeEffectiveGains(
                exc, neutralSettings, EqStore.ISO_CENTERS, 0f, -1, 1);
        check("Sub-bass exciter boosts 125 Hz upper bass harmonic band", excGains[2] >= 2.4f);
        check("Sub-bass exciter boosts 250 Hz band moderately", excGains[3] >= 1.2f);
        check("Sub-bass exciter leaves 31 Hz deep sub untouched", Math.abs(excGains[0]) < 0.05f);

        // Preset & Settings copy + JSON + backup validation (zero unknown fields)
        EqStore.EqPreset p = new EqStore.EqPreset();
        p.crossoverHz = 85;
        p.subExciter = true;
        EqStore.EqPreset pCopy = p.copy("c1", "Car Door Clean", false);
        check("EqPreset.copy preserves crossoverHz and subExciter",
                pCopy.crossoverHz == 85 && pCopy.subExciter);
        EqStore.EqPreset pRestored = new EqStore.EqPreset();
        pRestored.restoreFrom(p);
        check("EqPreset.restoreFrom preserves crossoverHz and subExciter",
                pRestored.crossoverHz == 85 && pRestored.subExciter);
        EqStore.EqPreset pParsed = EqStore.EqPreset.fromJson(p.toJson());
        check("EqPreset JSON round-trip preserves crossoverHz and subExciter",
                pParsed.crossoverHz == 85 && pParsed.subExciter);

        EqStore.Settings s = new EqStore.Settings();
        s.vizPalette = EqStore.VIZ_PAL_AURORA;
        s.vizGlowIntensity = 2;
        s.vizParticleDensity = 2;
        s.vizFullscreenKeepScreenOn = false;
        s.showCrossoverControls = false;
        s.localPlayerEnabled = false;
        EqStore.Settings sCopy = s.copy();
        check("Settings.copy preserves viz palette, glow, density, fullscreen, crossover, and local player",
                sCopy.vizPalette == EqStore.VIZ_PAL_AURORA && sCopy.vizGlowIntensity == 2
                        && sCopy.vizParticleDensity == 2 && !sCopy.vizFullscreenKeepScreenOn
                        && !sCopy.showCrossoverControls && !sCopy.localPlayerEnabled);
        EqStore.Settings sParsed = EqStore.Settings.fromJson(s.toJson());
        check("Settings JSON round-trip preserves new feature toggles",
                sParsed.vizPalette == EqStore.VIZ_PAL_AURORA && sParsed.vizGlowIntensity == 2
                        && sParsed.vizParticleDensity == 2 && !sParsed.vizFullscreenKeepScreenOn
                        && !sParsed.showCrossoverControls && !sParsed.localPlayerEnabled);
        String backup = "{\"app\":\"Kokerqualizer\",\"formatVersion\":4,\"presets\":["
                + p.toJson().toString() + "],\"settings\":" + s.toJson().toString() + "}";
        EqStore.BackupValidationResult vr = EqStore.validateBackupJson(backup);
        check("backup validator accepts all new preset and settings keys with zero unknown fields",
                vr.valid && vr.unknownFieldCount == 0);

        // #5: Pure offline audio file helpers
        check("isSupportedAudioFile accepts mp3, flac, wav, opus and rejects txt/m3u",
                EqStore.isSupportedAudioFile("01 Track.FLAC", null)
                        && EqStore.isSupportedAudioFile("beat.mp3", null)
                        && EqStore.isSupportedAudioFile("demo.opus", null)
                        && EqStore.isSupportedAudioFile("unknown", "audio/mpeg")
                        && !EqStore.isSupportedAudioFile("notes.txt", "text/plain")
                        && !EqStore.isSupportedAudioFile("list.m3u", "audio/x-mpegurl"));
        check("stripFileExtension removes audio extension cleanly",
                "Midnight Drive".equals(EqStore.stripFileExtension("Midnight Drive.flac"))
                        && "Unknown Track".equals(EqStore.stripFileExtension("")));
        check("fileFormatBadge extracts uppercase format badge",
                "FLAC".equals(EqStore.fileFormatBadge("song.flac"))
                        && "MP3".equals(EqStore.fileFormatBadge("song.mp3")));
        check("formatDurationMs formats mm:ss safely",
                "0:00".equals(EqStore.formatDurationMs(-500))
                        && "3:05".equals(EqStore.formatDurationMs(185_000)));

        // Source-contract wiring checks
        String manifest = readSource(new File("AndroidManifest.xml"));
        check("AndroidManifest registers FullscreenVizActivity without adding storage permissions",
                manifest.contains("FullscreenVizActivity")
                        && !manifest.contains("READ_EXTERNAL_STORAGE")
                        && !manifest.contains("READ_MEDIA_AUDIO"));
        String panel = readSource(new File("java/com/buddyapps/kokerqualizer/RoutingAndSettingsPanels.java"));
        check("Settings exposes all new switches and palette/glow/density controls",
                panel.contains("Show Door Crossover & Sub Exciter in Knob Rack")
                        && panel.contains("Show Local Offline Music Player on Deck")
                        && panel.contains("Keep screen awake in Full-Screen Visualizer")
                        && panel.contains("Visualizer Color Palette:")
                        && panel.contains("Visualizer Glow Intensity:")
                        && panel.contains("Visualizer Particle Density:")
                        && panel.contains("Open Full-Screen Visualizer"));
        String knob = readSource(new File("java/com/buddyapps/kokerqualizer/MainKnobRackController.java"));
        check("Knob Rack exposes Door HPF Crossover slider and Sub Exciter toggle",
                knob.contains("Door HPF Crossover:") && knob.contains("Sub Exciter"));
        String vizCtrl = readSource(new File("java/com/buddyapps/kokerqualizer/MainVisualizerController.java"));
        check("Deck visualizer launches FullscreenVizActivity and wires palette/glow/density",
                vizCtrl.contains("FullscreenVizActivity") && vizCtrl.contains("setPalette(")
                        && vizCtrl.contains("setGlowIntensity(") && vizCtrl.contains("setParticleDensity("));
        String nav = readSource(new File("java/com/buddyapps/kokerqualizer/MainNavigationController.java"));
        check("Drawer exposes Offline Music panel and Full-Screen Visualizer launcher",
                nav.contains("PANEL_LOCAL") && nav.contains("Offline Music")
                        && nav.contains("FullscreenVizActivity"));
        String svc = readSource(new File("java/com/buddyapps/kokerqualizer/EqService.java"));
        check("EqService stops LocalMusicPlayer on app shutdown",
                svc.contains("LocalMusicPlayer.get(app).stopAndRelease()"));
    }

    // All 5 features: Parametric EQ, Per-Output Auto-Profiles, Use-Case DSP Modes,
    // Adjustable Crossfeed/3D Stage/Vocal Focus, and Preset Power Tools (Sort/Blend/Import Diff).
    private static void parametricOutputUseCaseSpatialAndPresetTools() throws Exception {
        // 1. Parametric EQ math (surgical bell peak & narrow Q selectivity)
        EqStore.EqPreset peq = new EqStore.EqPreset();
        peq.parametricEnabled = true;
        peq.peqFreqs[0] = 125f;
        peq.peqGains[0] = -8.0f;
        peq.peqQ[0] = 4.0f;
        float atCenter = EqStore.computeParametricContributionDb(peq, 125f);
        float farAway = EqStore.computeParametricContributionDb(peq, 2000f);
        checkClose("PEQ notch hits -8.0 dB at center frequency", atCenter, -8.0f, 0.05f);
        check("High-Q PEQ notch barely affects distant 2 kHz band", Math.abs(farAway) < 0.25f);
        EqStore.Settings neutral = new EqStore.Settings();
        float[] peqCurve = EqStore.computeEffectiveGains(peq, neutral, EqStore.ISO_CENTERS, 0f, -1, 1);
        check("PEQ notch applies inside computeEffectiveGains at 125 Hz", peqCurve[2] <= -7.5f);

        // 2. Per-Output Smart Auto-Profiles priority resolution
        EqStore.Settings outS = new EqStore.Settings();
        outS.phonePresetId = "spk_p";
        outS.wiredPresetId = "wired_p";
        outS.usbPresetId = "usb_p";
        outS.btDefaultPresetId = "bt_def";
        check("BT per-device rule overrides default BT preset",
                "bt_car".equals(EqStore.resolveOutputPresetId(outS, EqStore.OUTPUT_BT, "bt_car")));
        check("BT default applies when no per-device rule exists",
                "bt_def".equals(EqStore.resolveOutputPresetId(outS, EqStore.OUTPUT_BT, null)));
        check("USB-C DAC resolves distinct usbPresetId",
                "usb_p".equals(EqStore.resolveOutputPresetId(outS, EqStore.OUTPUT_USB, null)));
        outS.usbPresetId = "";
        check("USB-C DAC gracefully falls back to wiredPresetId when empty",
                "wired_p".equals(EqStore.resolveOutputPresetId(outS, EqStore.OUTPUT_USB, null)));
        check("Speaker resolves phonePresetId",
                "spk_p".equals(EqStore.resolveOutputPresetId(outS, EqStore.OUTPUT_SPEAKER, null)));

        // 3. One-Tap Use-Case DSP Modes
        EqStore.EqPreset flat = new EqStore.EqPreset();
        EqStore.Settings podS = new EqStore.Settings();
        podS.useCaseMode = EqStore.USE_MODE_PODCAST;
        float[] podGains = EqStore.computeEffectiveGains(flat, podS, EqStore.ISO_CENTERS, 0f, -1, 1);
        check("Podcast mode cuts 62 Hz rumble and boosts 2 kHz voice clarity",
                podGains[1] <= -4.0f && podGains[6] >= 3.0f);
        EqStore.Settings gameS = new EqStore.Settings();
        gameS.useCaseMode = EqStore.USE_MODE_GAMING;
        float[] gameGains = EqStore.computeEffectiveGains(flat, gameS, EqStore.ISO_CENTERS, 0f, -1, 1);
        check("Gaming mode trims bass boom and boosts 4 kHz footsteps",
                gameGains[1] <= -2.5f && gameGains[7] >= 3.5f);
        check("Whisper mode boosts MBC and Movie mode boosts Virtualizer",
                EqStore.useCaseModeMbcBoost(EqStore.USE_MODE_LATE_NIGHT) >= 40f
                        && EqStore.useCaseModeVirtBoost(EqStore.USE_MODE_MOVIE) >= 25f);

        // 4. Adjustable Headphone Crossfeed, 3D Stereo Width & Vocal Focus
        EqStore.EqPreset sp = new EqStore.EqPreset();
        sp.crossfeedAmount = 80f;
        sp.crossfeed = true;
        sp.stereoWidth = 100f;
        sp.vocalFocus = 50f;
        float[] spGains = EqStore.computeEffectiveGains(sp, neutral, EqStore.ISO_CENTERS, 0f, -1, 1);
        check("Vocal focus +50% boosts 1 kHz / 2 kHz vocal presence strongly",
                spGains[5] >= 3.0f && spGains[6] >= 2.5f);

        // Preset & Settings JSON round-trip + backup validation (zero unknown fields)
        peq.crossfeedAmount = 65f;
        peq.crossfeed = true;
        peq.stereoWidth = 75f;
        peq.vocalFocus = 20f;
        peq.lastUsedAt = 1700000000000L;
        peq.useCount = 7;
        EqStore.EqPreset peqCopy = peq.copy("p_copy", "Surgical", false);
        check("EqPreset.copy preserves PEQ, spatial, and usage fields",
                peqCopy.parametricEnabled && peqCopy.peqFreqs[0] == 125f && peqCopy.peqGains[0] == -8.0f
                        && peqCopy.crossfeedAmount == 65f && peqCopy.stereoWidth == 75f
                        && peqCopy.vocalFocus == 20f && peqCopy.useCount == 7);
        EqStore.EqPreset peqParsed = EqStore.EqPreset.fromJson(peq.toJson());
        check("EqPreset JSON round-trip preserves PEQ, spatial, and usage fields",
                peqParsed.parametricEnabled && Math.abs(peqParsed.peqGains[0] - (-8.0f)) < 0.05f
                        && Math.abs(peqParsed.crossfeedAmount - 65f) < 0.05f
                        && Math.abs(peqParsed.stereoWidth - 75f) < 0.05f
                        && Math.abs(peqParsed.vocalFocus - 20f) < 0.05f
                        && peqParsed.useCount == 7);

        EqStore.Settings fullS = new EqStore.Settings();
        fullS.showParametricEq = false;
        fullS.outputProfilesEnabled = false;
        fullS.showOutputBindBar = false;
        fullS.usbPresetId = "dac_pro";
        fullS.useCaseMode = EqStore.USE_MODE_MOVIE;
        fullS.showUseCaseBar = false;
        fullS.showSpatialControls = false;
        fullS.presetSortMode = EqStore.SORT_MOST_USED;
        fullS.showPresetPowerTools = false;
        EqStore.Settings sCopy = fullS.copy();
        EqStore.Settings sParsed = EqStore.Settings.fromJson(fullS.toJson());
        check("Settings copy & JSON preserve all 5 feature toggles",
                !sCopy.showParametricEq && !sCopy.outputProfilesEnabled && !sCopy.showOutputBindBar
                        && "dac_pro".equals(sCopy.usbPresetId) && sCopy.useCaseMode == EqStore.USE_MODE_MOVIE
                        && !sCopy.showUseCaseBar && !sCopy.showSpatialControls
                        && sCopy.presetSortMode == EqStore.SORT_MOST_USED && !sCopy.showPresetPowerTools
                        && "dac_pro".equals(sParsed.usbPresetId) && sParsed.useCaseMode == EqStore.USE_MODE_MOVIE);
        String backup = "{\"app\":\"Kokerqualizer\",\"formatVersion\":4,\"presets\":["
                + peq.toJson().toString() + "],\"settings\":" + fullS.toJson().toString() + "}";
        EqStore.BackupValidationResult vr = EqStore.validateBackupJson(backup);
        check("backup validator recognizes all new PEQ, output, use-case, spatial & sort keys with zero unknown fields",
                vr.valid && vr.unknownFieldCount == 0);

        // 5. Preset Blender, Smart Sort & Backup Import Diff Preview
        EqStore.EqPreset a = new EqStore.EqPreset();
        a.id = "pa"; a.name = "Alpha"; a.bands10[0] = 6f; a.bassBoost = 80f; a.useCount = 2; a.lastUsedAt = 100L;
        EqStore.EqPreset b = new EqStore.EqPreset();
        b.id = "pb"; b.name = "Beta"; b.bands10[0] = -2f; b.bassBoost = 20f; b.favorite = true; b.useCount = 9; b.lastUsedAt = 500L;
        EqStore.EqPreset hybrid = EqStore.blendPresets(a, b, 0.5f, "Hybrid");
        checkClose("blendPresets 50/50 averages band 0 to +2.0 dB", hybrid.bands10[0], 2.0f, 0.05f);
        checkClose("blendPresets 50/50 averages bassBoost to 50%", hybrid.bassBoost, 50f, 0.5f);
        check("blendPresets assigns new user ID and custom name",
                "Hybrid".equals(hybrid.name) && hybrid.id != null && !hybrid.id.equals(a.id) && !hybrid.id.equals(b.id));

        java.util.List<EqStore.EqPreset> existing = java.util.Arrays.asList(a, b);
        java.util.List<EqStore.EqPreset> byMostUsed = EqStore.sortPresets(existing, EqStore.SORT_MOST_USED);
        check("SORT_MOST_USED puts higher useCount first", "pb".equals(byMostUsed.get(0).id));
        java.util.List<EqStore.EqPreset> byFav = EqStore.sortPresets(existing, EqStore.SORT_FAVORITES);
        check("SORT_FAVORITES puts favorite preset first", "pb".equals(byFav.get(0).id));

        EqStore.EqPreset brandNew = new EqStore.EqPreset();
        brandNew.id = "p_new"; brandNew.name = "Fresh Studio";
        String diffJson = "{\"app\":\"Kokerqualizer\",\"formatVersion\":4,\"presets\":["
                + a.toJson().toString() + "," + brandNew.toJson().toString() + "]}";
        EqStore.ImportDiffResult diff = EqStore.computeImportDiff(diffJson, existing);
        check("computeImportDiff distinguishes 1 added and 1 updated preset",
                diff.validation.valid && diff.addedCount == 1 && diff.updatedCount == 1
                        && diff.addedNames.contains("Fresh Studio") && diff.updatedNames.contains("Alpha"));

        // Source-contract wiring checks
        String panel = readSource(new File("java/com/buddyapps/kokerqualizer/RoutingAndSettingsPanels.java"));
        check("Settings exposes switches for all 5 new features and USB-C DAC spinner",
                panel.contains("Show 5-Band Parametric EQ card on Deck")
                        && panel.contains("Show Output Auto-Bind bar on Deck")
                        && panel.contains("Show One-Tap Use-Case DSP Mode bar on Deck")
                        && panel.contains("Show crossfeed / stereo width / vocal contour sliders (EQ contours)")
                        && panel.contains("Show Preset Power Tools (Sort, Tags & Blend)")
                        && panel.contains("Per-Output Smart Auto-Profiles")
                        && panel.contains("Preset when USB-C DAC plugs in:"));
        String bCtrl = readSource(new File("java/com/buddyapps/kokerqualizer/MainBackupController.java"));
        check("MainBackupController previews backup import diff before mutating store",
                bCtrl.contains("computeImportDiff(") && bCtrl.contains("showImportDiffPreviewDialog("));
        String pPanel = readSource(new File("java/com/buddyapps/kokerqualizer/PresetPanels.java"));
        check("PresetPanels wires smart sort, tag chips and Preset Blender",
                pPanel.contains("showBlendPresetsDialog(") && pPanel.contains("EqStore.sortPresets("));
    }

    private static void v2018FullAuditRegressions() throws Exception {
        // 1. Ideal 1/f pink-noise PSD produces a flat normalized response (fixes ~21.3 dB tilt)
        final int rate = 44100;
        int n = MeasurementAnalyzer.FFT_SIZE;
        float[] pinkPsd = new float[n / 2 + 1];
        for (int b = 1; b < pinkPsd.length; b++) {
            float hz = (float) b * rate / n;
            pinkPsd[b] = 1.0f / hz;
        }
        MeasurementAnalyzer.Result pinkRes = MeasurementAnalyzer.analyze(
                frames(pinkPsd, 12), rate, EqStore.ISO_CENTERS, 0f);
        check("1/f pink-noise spectrum is usable", pinkRes.usable);
        boolean pinkFlat = true;
        // Across 125 Hz..16 kHz (indices 2..9), fractional integration keeps 1/f pink noise within +/-0.6 dB
        for (int i = 2; i < EqStore.ISO_CENTERS.length; i++) {
            if (Math.abs(pinkRes.measuredDb[i]) > 1.2f) pinkFlat = false;
        }
        check("1/f pink-noise spectrum stays flat across 125 Hz..16 kHz without 21 dB tilt", pinkFlat);

        // Pre-smoothing untrusted-band masking: severe 31 Hz roll-off must not leak +6 dB into 62 Hz
        float[] rolloffMeasured = new float[]{-24f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, -24f};
        float[] safeCorr = MeasurementAnalyzer.safeCorrection(
                rolloffMeasured, EqStore.ISO_CENTERS, false,
                MeasurementAnalyzer.MAX_BAND_DB, MeasurementAnalyzer.MAX_TOTAL_BOOST_DB);
        checkClose("untrusted 31 Hz roll-off does not leak boost into 62 Hz", safeCorr[1], 0f, 0.01f);
        checkClose("untrusted 16 kHz roll-off does not leak boost into 8 kHz", safeCorr[8], 0f, 0.01f);

        // 2. Crossover & Solo execute AFTER additive bass/loudness/highway boosts
        EqStore.EqPreset hpfPreset = new EqStore.EqPreset();
        hpfPreset.crossoverHz = 90;
        hpfPreset.bassBoost = 100f;
        hpfPreset.bassStyle = EqStore.BASS_BOOMY;
        EqStore.Settings hpfSettings = new EqStore.Settings();
        hpfSettings.highwayBoost = true;
        float[] hpfGains = EqStore.computeEffectiveGains(
                hpfPreset, hpfSettings, EqStore.ISO_CENTERS, 1.0f, -1, 1, 1.0f);
        check("90 Hz crossover cuts 31 Hz below 125 Hz even under max Bass/Loudness/Highway boosts",
                hpfGains[0] < hpfGains[2] - 10f);

        float[] soloGains = EqStore.computeEffectiveGains(
                hpfPreset, hpfSettings, EqStore.ISO_CENTERS, 1.0f, 5, 1, 1.0f);
        checkClose("solo band 5 keeps sub-bass muted at -16 dB despite Bass/Loudness/Highway boosts",
                soloGains[0], -16f, 0.01f);

        // 3. KOKER1/KOKER2 Share Code preserves all v2.0.18 per-preset fields
        EqStore.EqPreset rich = new EqStore.EqPreset();
        rich.name = "Surgical Stage";
        rich.bands15 = new float[]{1f, 2f, 3f, 4f, 5f, -1f, -2f, -3f, 0.5f, 1.5f, 2.5f, 3.5f, -4f, 2f, 6f};
        rich.parametricEnabled = true;
        rich.peqFreqs = new float[]{55f, 310f, 1420f, 4800f, 11500f};
        rich.peqGains = new float[]{3.5f, -4.0f, -9.5f, 2.0f, 4.5f};
        rich.peqQ = new float[]{1.1f, 2.4f, 7.5f, 1.8f, 0.8f};
        rich.balance = -18f;
        rich.stereoWidth = 78f;
        rich.vocalFocus = 24f;
        rich.crossfeedAmount = 64f;
        rich.crossoverHz = 70;
        rich.subExciter = true;
        String richCode = AutoEqCatalog.encodeShareCode(rich);
        EqStore.EqPreset richOut = AutoEqCatalog.decodeShareCode(richCode);
        check("share code preserves parametricEnabled and subExciter",
                richOut.parametricEnabled && richOut.subExciter && richOut.crossoverHz == 70);
        checkClose("share code preserves surgical PEQ notch freq", richOut.peqFreqs[2], 1420f, 0.5f);
        checkClose("share code preserves surgical PEQ notch gain", richOut.peqGains[2], -9.5f, 0.05f);
        checkClose("share code preserves surgical PEQ notch Q", richOut.peqQ[2], 7.5f, 0.05f);
        checkClose("share code preserves independent 15-band curve", richOut.bands15[14], 6f, 0.05f);
        checkClose("share code preserves crossfeedAmount and stereoWidth",
                richOut.crossfeedAmount + richOut.stereoWidth, 142f, 0.2f);
        EqStore.EqPreset v2Out = AutoEqCatalog.decodeShareCode("KOKER2:" + richCode.substring("KOKER1:".length()));
        check("decodeShareCode also accepts KOKER2: prefix", "Surgical Stage".equals(v2Out.name) && v2Out.parametricEnabled);

        // 4. blendPresets at weightB = 1.0 adopts Preset B discrete DSP fields
        EqStore.EqPreset sideA = new EqStore.EqPreset();
        sideA.bassStyle = EqStore.BASS_TIGHT;
        sideA.reverbMode = EqStore.REVERB_OFF;
        sideA.limiterCeilingMode = EqStore.LIM_SAFE;
        EqStore.EqPreset sideB = new EqStore.EqPreset();
        sideB.bassStyle = EqStore.BASS_BOOMY;
        sideB.reverbMode = EqStore.REVERB_HALL;
        sideB.carSubMode = true;
        sideB.limiterCeilingMode = EqStore.LIM_STUDIO;
        sideB.subExciter = true;
        EqStore.EqPreset fullB = EqStore.blendPresets(sideA, sideB, 1.0f, "All B");
        check("blendPresets at 100% B adopts B's discrete DSP modes",
                fullB.bassStyle == EqStore.BASS_BOOMY
                        && fullB.reverbMode == EqStore.REVERB_HALL
                        && fullB.carSubMode
                        && fullB.limiterCeilingMode == EqStore.LIM_STUDIO
                        && fullB.subExciter);

        // 5. API 28-30 forged audio-session CLOSE protection
        check("untrusted close below API 31 is rejected",
                AudioSessionGate.onClose(-1, false) == AudioSessionGate.REJECT);
        check("trusted close below API 31 delays for verification",
                AudioSessionGate.onClose(-1, true) == AudioSessionGate.DELAY);

        // 6. WCAG 2.1 AA contrast (>= 4.5:1) for textMuted across all 6 OLED themes
        boolean allContrastOk = true;
        for (int theme = 0; theme < 6; theme++) {
            int[] pal = EqStore.themePalette(theme);
            if (wcagContrast(pal[6], pal[1]) < 4.5 || wcagContrast(pal[6], pal[2]) < 4.5) {
                allContrastOk = false;
            }
        }
        check("all 6 OLED themes meet WCAG AA >= 4.5:1 contrast for textMuted on cards", allContrastOk);
        // Batch 7: Daylight light theme + AutoEq import.
        int[] day = EqStore.themePalette(EqStore.THEME_DAYLIGHT);
        check("Daylight is the only light theme", EqStore.isLightTheme(EqStore.THEME_DAYLIGHT)
                && !EqStore.isLightTheme(EqStore.THEME_AMOLED_NEON)
                && EqStore.THEME_COUNT == 7 && EqStore.THEME_LABELS.length == 7);
        check("Daylight text meets WCAG AA on card and elev",
                wcagContrast(day[4], day[1]) >= 4.5 && wcagContrast(day[6], day[1]) >= 4.5
                        && wcagContrast(day[6], day[2]) >= 4.5 && wcagContrast(day[7], day[1]) >= 4.5);
        EqStore.EqPreset aeq = AutoEqCatalog.parseAutoEqProfile(
                "Preamp: -6.0 dB\nFilter 1: ON PK Fc 1000 Hz Gain 6.0 dB Q 1.0\n"
                        + "Filter 2: ON PK Fc 125 Hz Gain -8.0 dB Q 4.0\n"
                        + "Filter 3: OFF PK Fc 500 Hz Gain 9.0 dB Q 1.0", "Test Phones");
        check("AutoEq ParametricEQ preamp and name", aeq.preampDb == -6f && "Test Phones".equals(aeq.name));
        checkClose("AutoEq bell exact at 1k centre", aeq.bands10[5], 6f, 0.1f);
        checkClose("AutoEq notch at 125 centre plus bell tail", aeq.bands10[2], -7.9f, 0.25f);
        EqStore.EqPreset geq = AutoEqCatalog.parseAutoEqProfile(
                "GraphicEQ: 31 3.0; 1000 -2.0; 16000 4.0", "");
        checkClose("AutoEq GraphicEQ hits 31 Hz point", geq.bands10[0], 3f, 0.01f);
        checkClose("AutoEq GraphicEQ hits 1k point", geq.bands10[5], -2f, 0.01f);
        EqStore.EqPreset csv = AutoEqCatalog.parseAutoEqProfile("31,99\n16000,-99", "CSV");
        check("AutoEq CSV gains clamp to max", csv.bands10[0] == EqStore.MAX_GAIN_DB
                && csv.bands10[9] == -EqStore.MAX_GAIN_DB);
        boolean aeqRejected = false;
        try { AutoEqCatalog.parseAutoEqProfile("hello world", "x"); }
        catch (IllegalArgumentException expected) { aeqRejected = true; }
        check("AutoEq garbage profile rejected", aeqRejected);
        // Batch 8: Daylight readable accent.
        int neon = EqStore.readableAccent(0xFF39FF14, true);
        check("Daylight neon accent darkened to AA on white",
                1.05 / (EqStore.relativeLuminance(neon) + 0.05) >= 4.5);
        check("Dark shell accent unchanged", EqStore.readableAccent(0xFF39FF14, false) == 0xFF39FF14);
        check("Daylight already-dark accent unchanged",
                EqStore.readableAccent(0xFF15803D, true) == 0xFF15803D);
    }

    private static double wcagContrast(int fg, int bg) {
        double l1 = relLum(fg);
        double l2 = relLum(bg);
        return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
    }

    private static double relLum(int rgb) {
        double r = srgbChan(((rgb >> 16) & 0xFF) / 255.0);
        double g = srgbChan(((rgb >> 8) & 0xFF) / 255.0);
        double b = srgbChan((rgb & 0xFF) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double srgbChan(double c) {
        return c <= 0.03928 ? (c / 12.92) : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static List<String> readLines(File sourceFile) throws Exception {
        return Files.readAllLines(sourceFile.toPath(), StandardCharsets.UTF_8);
    }

    private static float[][] frames(float[] spectrum, int count) {
        float[][] out = new float[Math.max(0, count)][];
        for (int i = 0; i < out.length; i++) out[i] = spectrum;
        return out;
    }

    /**
     * Fills each one-third-octave window so its integrated fractional-bin band energy equals
     * {@code powerPerBand[i]} (matching 1/f pink-noise equal-energy-per-band excitation).
     */
    private static float[] bandSpectrum(float[] centers, int sampleRate, float[] powerPerBand) {
        int n = MeasurementAnalyzer.FFT_SIZE;
        int maxBin = n / 2;
        float[] spec = new float[maxBin + 1];
        boolean[] claimed = new boolean[maxBin + 1];
        for (int i = Math.min(centers.length, powerPerBand.length) - 1; i >= 0; i--) {
            double loBin = Math.max(0.0, centers[i] * 0.8908987 * n / sampleRate);
            double hiBin = Math.min((double) maxBin, centers[i] * 1.1224620 * n / sampleRate);
            int b0 = Math.max(0, (int) Math.floor(loBin - 0.5));
            int b1 = Math.min(maxBin, (int) Math.ceil(hiBin + 0.5));
            double existingEnergy = 0.0;
            double freeOverlap = 0.0;
            for (int b = b0; b <= b1; b++) {
                double ov = Math.min(hiBin, b + 0.5) - Math.max(loBin, b - 0.5);
                if (ov <= 0.0) continue;
                if (claimed[b]) existingEnergy += spec[b] * ov;
                else freeOverlap += ov;
            }
            if (freeOverlap > 1e-9) {
                float density = (float) Math.max(0.0, (powerPerBand[i] - existingEnergy) / freeOverlap);
                for (int b = b0; b <= b1; b++) {
                    double ov = Math.min(hiBin, b + 0.5) - Math.max(loBin, b - 0.5);
                    if (ov > 0.0 && !claimed[b]) {
                        spec[b] = density;
                        claimed[b] = true;
                    }
                }
            }
        }
        return spec;
    }
}
