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
 *     java/com/buddyapps/kokerqualizer/EqStore.java \
 *     java/com/buddyapps/kokerqualizer/KokerLog.java \
 *     java/com/buddyapps/kokerqualizer/AutoEqCatalog.java \
 *     java/com/buddyapps/kokerqualizer/MeasurementAnalyzer.java \
 *     java/com/buddyapps/kokerqualizer/YouTubeStore.java \
 *     java/com/buddyapps/kokerqualizer/YouTubePlaylistSync.java \
 *     java/com/buddyapps/kokerqualizer/YouTubeUrls.java \
 *     java/com/buddyapps/kokerqualizer/AudioSessionGate.java \
 *     java/com/buddyapps/kokerqualizer/KokerWork.java \
 *     tests/android/util/Base64.java tests/KokerUnitTests.java &amp;&amp; \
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
        checkClose("NaN peak means no trim", EqStore.autoGainCompDb(Float.NaN), 0f, 0.0001f);
        checkClose("Infinity peak means no trim", EqStore.autoGainCompDb(Float.POSITIVE_INFINITY), 0f, 0.0001f);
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

    private static List<String> readLines(File sourceFile) throws Exception {
        return Files.readAllLines(sourceFile.toPath(), StandardCharsets.UTF_8);
    }

    private static float[][] frames(float[] spectrum, int count) {
        float[][] out = new float[Math.max(0, count)][];
        for (int i = 0; i < out.length; i++) out[i] = spectrum;
        return out;
    }

    /** Fills each one-third-octave window with the requested power, so analysis can be predicted. */
    private static float[] bandSpectrum(float[] centers, int sampleRate, float[] powerPerBand) {
        int n = MeasurementAnalyzer.FFT_SIZE;
        float[] spec = new float[n / 2 + 1];
        for (int i = 0; i < centers.length && i < powerPerBand.length; i++) {
            int b0 = (int) Math.floor(centers[i] * 0.8908987 * n / sampleRate);
            int b1 = (int) Math.ceil(centers[i] * 1.1224620 * n / sampleRate);
            for (int b = Math.max(0, b0); b <= Math.min(spec.length - 1, b1); b++) {
                spec[b] = Math.max(spec[b], powerPerBand[i]);
            }
        }
        return spec;
    }
}
