package com.buddyapps.kokerqualizer;

import java.util.Random;

/**
 * Pure analysis for the in-app measurement assistant.
 *
 * <p>The assistant plays pink noise through the current output and records it with the microphone.
 * This class turns those recordings into a per-band response and a correction curve. It has no
 * Android imports on purpose, so the whole pipeline (window, FFT, band averaging, smoothing,
 * limits, interpolation) runs under the plain-Java harness in {@code tests/}.
 *
 * <p>What a single microphone can and cannot tell you is worth stating plainly: the result contains
 * the speaker, the room and the microphone's own response, added together. It is not a calibrated
 * measurement, and inverting it at full strength would amplify the microphone's errors as readily as
 * it flattens the speaker. The defaults here are therefore conservative — one-third-octave bands,
 * a 1 dB deadband, 6 dB per-band cap, a 6 dB total boost budget and cut-only mode in the UI.
 *
 * <p>All levels are relative to digital full scale: the microphone's absolute sensitivity and the
 * device volume are unknown, so only the shape of the curve is used. {@link Result#measuredDb} is
 * normalised so the 80 Hz–8 kHz average is 0 dB.
 */
public final class MeasurementAnalyzer {

    /** FFT length per analysis frame. At 44.1 kHz this is 46 ms and 21.5 Hz per bin. */
    public static final int FFT_SIZE = 2048;

    /** Largest correction per band, in dB. */
    public static final float MAX_BAND_DB = 6f;

    /** Largest sum of all positive (boost) corrections, in dB. */
    public static final float MAX_TOTAL_BOOST_DB = 6f;

    /** Deviations smaller than this are left alone instead of being chased. */
    public static final float DEADBAND_DB = 1f;

    /** Below this frequency the microphone and small speakers are not trusted, so nothing is applied. */
    public static final float LOW_TRUST_HZ = 50f;

    /** Above this frequency the microphone is not trusted, so nothing is applied. */
    public static final float HIGH_TRUST_HZ = 14000f;

    /** Share of clipped input samples above which the result is flagged as clipped. */
    public static final float CLIPPING_LIMIT = 0.02f;

    public static final int QUALITY_USABLE = 0;
    public static final int QUALITY_TOO_QUIET = 1;
    public static final int QUALITY_CLIPPED = 2;
    public static final int QUALITY_SHORT = 3;

    /** Peak band level (dBFS) below which the recording is treated as silence. */
    private static final float MIN_PEAK_DB = -60f;

    /** Frames needed before a result is trusted: about 0.4 s of audio. */
    private static final int MIN_FRAMES = 8;

    /** Power floor so log10 never sees zero. */
    private static final float FLOOR_POWER = 1e-12f;

    private MeasurementAnalyzer() {}

    /** One completed measurement. Every array is owned by the result and must not be modified. */
    public static final class Result {
        public final float[] centersHz;
        /** Measured response per band in dB, normalised to the 80 Hz–8 kHz average. */
        public final float[] measuredDb;
        /** Full-correction suggestion (both cuts and boosts) per band, in dB. */
        public final float[] suggestedDb;
        public final int frames;
        public final float clippingRatio;
        public final boolean levelTooLow;
        public final boolean usable;

        Result(float[] centersHz, float[] measuredDb, float[] suggestedDb,
               int frames, float clippingRatio, boolean levelTooLow, boolean usable) {
            this.centersHz = centersHz;
            this.measuredDb = measuredDb;
            this.suggestedDb = suggestedDb;
            this.frames = frames;
            this.clippingRatio = clippingRatio;
            this.levelTooLow = levelTooLow;
            this.usable = usable;
        }

        public int quality() {
            if (levelTooLow) return QUALITY_TOO_QUIET;
            if (frames < MIN_FRAMES) return QUALITY_SHORT;
            if (clippingRatio > CLIPPING_LIMIT) return QUALITY_CLIPPED;
            if (!usable) return QUALITY_SHORT;
            return QUALITY_USABLE;
        }

        /** Largest cut in the full-correction suggestion, as a negative dB value (0 if none). */
        public float peakCutDb() {
            float out = 0f;
            for (float v : suggestedDb) {
                if (v < out) out = v;
            }
            return out;
        }

        /** Largest boost in the full-correction suggestion, in dB (0 if none). */
        public float peakBoostDb() {
            float out = 0f;
            for (float v : suggestedDb) {
                if (v > out) out = v;
            }
            return out;
        }
    }

    /**
     * Paul Kellet's pink-noise filter, the same stimulus {@code SoundTestEngine} uses for its test
     * tone. Pink noise carries equal energy per octave, which is what makes a flat per-octave
     * target meaningful for a room measurement.
     */
    public static final class PinkNoise {
        private final Random rnd;
        private double b0, b1, b2, b3, b4, b5, b6;

        public PinkNoise() {
            this(0L);
        }

        public PinkNoise(long seed) {
            this.rnd = new Random(seed);
        }

        public float next() {
            double white = rnd.nextDouble() * 2.0 - 1.0;
            b0 = 0.99886 * b0 + white * 0.0555179;
            b1 = 0.99332 * b1 + white * 0.0750759;
            b2 = 0.96900 * b2 + white * 0.1538520;
            b3 = 0.86650 * b3 + white * 0.3104856;
            b4 = 0.55000 * b4 + white * 0.5329522;
            b5 = -0.7616 * b5 - white * 0.0168980;
            double sample = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362) * 0.11;
            b6 = white * 0.115926;
            return (float) Math.max(-1.0, Math.min(1.0, sample));
        }
    }

    /** In-place iterative radix-2 FFT. Non-power-of-two or short inputs are left untouched. */
    public static void fft(float[] re, float[] im) {
        if (re == null || im == null) return;
        int n = re.length;
        if (n < 2 || im.length != n || (n & (n - 1)) != 0) return;

        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                float t = re[i];
                re[i] = re[j];
                re[j] = t;
                t = im[i];
                im[i] = im[j];
                im[j] = t;
            }
        }

        for (int len = 2; len <= n; len <<= 1) {
            double angle = -2.0 * Math.PI / len;
            float wRe = (float) Math.cos(angle);
            float wIm = (float) Math.sin(angle);
            for (int start = 0; start < n; start += len) {
                float curRe = 1f;
                float curIm = 0f;
                for (int k = 0; k < len / 2; k++) {
                    int a = start + k;
                    int b = a + len / 2;
                    float vRe = re[b] * curRe - im[b] * curIm;
                    float vIm = re[b] * curIm + im[b] * curRe;
                    re[b] = re[a] - vRe;
                    im[b] = im[a] - vIm;
                    re[a] = re[a] + vRe;
                    im[a] = im[a] + vIm;
                    float nextRe = curRe * wRe - curIm * wIm;
                    curIm = curRe * wIm + curIm * wRe;
                    curRe = nextRe;
                }
            }
        }
    }

    /**
     * Hann-windowed power spectrum of {@code n} samples starting at {@code offset}.
     *
     * <p>Returns {@code n/2 + 1} bins with a normalisation that puts a full-scale sine at roughly
     * 0.25 (the Hann window's coherent gain is 0.5). Missing input samples are treated as silence.
     * Returns an empty array for a null buffer or a length that is not a power of two.
     */
    public static float[] powerSpectrum(float[] samples, int offset, int n) {
        if (samples == null || n < 2 || (n & (n - 1)) != 0) return new float[0];
        int half = n / 2;
        float[] re = new float[n];
        float[] im = new float[n];
        double twoPi = 2.0 * Math.PI;
        for (int i = 0; i < n; i++) {
            int idx = offset + i;
            float s = (idx >= 0 && idx < samples.length) ? samples[idx] : 0f;
            float w = (float) (0.5 - 0.5 * Math.cos(twoPi * i / (n - 1)));
            re[i] = s * w;
        }
        fft(re, im);
        float[] power = new float[half + 1];
        float norm = (float) n * (float) n / 4f;
        for (int b = 0; b <= half; b++) {
            float p = (re[b] * re[b] + im[b] * im[b]) / norm;
            power[b] = isFinite(p) ? Math.max(0f, p) : 0f;
        }
        return power;
    }

    /** Convenience overload that reads {@link #FFT_SIZE} samples from a PCM-16 buffer. */
    public static float[] powerSpectrum(short[] pcm, int offset) {
        return powerSpectrum(toFloats(pcm, offset, FFT_SIZE), 0, FFT_SIZE);
    }

    /**
     * Joins short microphone reads into {@link #FFT_SIZE} frames. A read shorter than one frame
     * stays pending; a longer read can complete more than one frame. Each returned frame is its
     * own copy.
     */
    public static final class PcmFramer {
        private final short[] pending = new short[FFT_SIZE];
        private int filled;

        public int filled() { return filled; }

        public java.util.List<short[]> append(short[] src, int length) {
            java.util.ArrayList<short[]> frames = new java.util.ArrayList<>();
            if (src == null || length <= 0) return frames;
            int len = Math.min(length, src.length);
            int off = 0;
            while (off < len) {
                int n = Math.min(FFT_SIZE - filled, len - off);
                System.arraycopy(src, off, pending, filled, n);
                filled += n;
                off += n;
                if (filled == FFT_SIZE) {
                    frames.add(java.util.Arrays.copyOf(pending, FFT_SIZE));
                    filled = 0;
                }
            }
            return frames;
        }
    }

    /** PCM-16 samples mapped to -1..1. Out-of-range indices become silence. */
    public static float[] toFloats(short[] pcm, int offset, int n) {
        if (pcm == null || n <= 0) return new float[0];
        float[] out = new float[n];
        for (int i = 0; i < n; i++) {
            int idx = offset + i;
            if (idx >= 0 && idx < pcm.length) out[i] = pcm[idx] / 32768f;
        }
        return out;
    }

    /**
     * Average the spectra per band, normalise to the mid-band average and derive a safe correction.
     *
     * @param spectra      power spectra from {@link #powerSpectrum(float[], int, int)}
     * @param sampleRate   sample rate used to capture the spectra
     * @param centersHz    band centres to report; typically {@code EqStore.ISO_CENTERS}
     * @param clippingRatio share of input samples at or above the PCM rail
     */
    public static Result analyze(float[][] spectra, int sampleRate, float[] centersHz, float clippingRatio) {
        int bands = centersHz == null ? 0 : centersHz.length;
        float[] measured = new float[bands];
        float[] suggested = new float[bands];
        float ratio = isFinite(clippingRatio) ? Math.max(0f, clippingRatio) : 0f;

        if (bands == 0) {
            return new Result(centersHz, measured, suggested, 0, ratio, false, false);
        }
        if (spectra == null || spectra.length == 0 || sampleRate <= 0) {
            return new Result(centersHz, measured, suggested, 0, ratio, true, false);
        }

        double[] sums = new double[bands];
        int frames = 0;
        for (float[] spec : spectra) {
            if (spec == null || spec.length < 3) continue;
            frames++;
            int maxBin = spec.length - 1;
            int fftSize = maxBin * 2;
            for (int i = 0; i < bands; i++) {
                sums[i] += bandPower(spec, maxBin, fftSize, sampleRate, centersHz[i]);
            }
        }
        if (frames == 0) {
            return new Result(centersHz, measured, suggested, 0, ratio, true, false);
        }

        float[] db = new float[bands];
        float peak = -Float.MAX_VALUE;
        for (int i = 0; i < bands; i++) {
            double avg = sums[i] / frames;
            db[i] = (float) (10.0 * Math.log10(Math.max(avg, FLOOR_POWER)));
            if (db[i] > peak) peak = db[i];
        }

        float refSum = 0f;
        int refCount = 0;
        for (int i = 0; i < bands; i++) {
            float c = centersHz[i];
            if (c >= 80f && c <= 8000f) {
                refSum += db[i];
                refCount++;
            }
        }
        float ref = refCount > 0 ? refSum / refCount : mean(db);
        for (int i = 0; i < bands; i++) measured[i] = db[i] - ref;

        boolean quiet = peak < MIN_PEAK_DB;
        boolean usable = frames >= MIN_FRAMES && !quiet;
        if (usable) {
            suggested = safeCorrection(measured, centersHz, false, MAX_BAND_DB, MAX_TOTAL_BOOST_DB);
        }
        return new Result(centersHz, measured, suggested, frames, ratio, quiet, usable);
    }

    /**
     * Turn a measured response into a conservative correction curve.
     *
     * <p>Steps, in order: invert the response, ignore deviations inside {@link #DEADBAND_DB},
     * smooth across neighbours, drop the bands outside the trust window, clamp, optionally keep
     * cuts only, scale the boosts down to the total budget, then round to 0.5 dB so the result is
     * reproducible and readable.
     *
     * @param cutOnly        when true, boosts are dropped entirely (the recommended default)
     * @param maxBandDb      per-band absolute limit
     * @param maxTotalBoostDb maximum sum of all boosts; ignored when {@code cutOnly} is true
     */
    public static float[] safeCorrection(float[] measuredDb, float[] centersHz, boolean cutOnly,
                                         float maxBandDb, float maxTotalBoostDb) {
        if (centersHz == null) return new float[0];
        int n = centersHz.length;
        float[] out = new float[n];
        if (measuredDb == null || measuredDb.length < n) return out;

        float cap = isFinite(maxBandDb) ? Math.max(0f, maxBandDb) : MAX_BAND_DB;
        float budget = isFinite(maxTotalBoostDb) ? Math.max(0f, maxTotalBoostDb) : MAX_TOTAL_BOOST_DB;

        boolean[] trusted = new boolean[n];
        float[] raw = new float[n];
        for (int i = 0; i < n; i++) {
            float c = centersHz[i];
            trusted[i] = isFinite(c) && c >= LOW_TRUST_HZ && c <= HIGH_TRUST_HZ;
            if (!trusted[i]) continue;
            float m = measuredDb[i];
            if (!isFinite(m)) continue;
            float g = -m;
            if (Math.abs(g) < DEADBAND_DB) g = 0f;
            raw[i] = g;
        }

        // One-third-octave bands are already smoothed by nature; this 3-tap pass stops a single
        // narrow microphone artefact from becoming a tone control all of its own. Only trusted
        // neighbours contribute so untrusted roll-off at 31 Hz / 16 kHz never leaks inward.
        for (int i = 0; i < n; i++) {
            if (!trusted[i]) {
                out[i] = 0f;
                continue;
            }
            float wSum = 0.5f;
            float vSum = 0.5f * raw[i];
            if (i > 0 && trusted[i - 1]) {
                wSum += 0.25f;
                vSum += 0.25f * raw[i - 1];
            }
            if (i < n - 1 && trusted[i + 1]) {
                wSum += 0.25f;
                vSum += 0.25f * raw[i + 1];
            }
            out[i] = vSum / wSum;
        }

        float boostSum = 0f;
        for (int i = 0; i < n; i++) {
            if (!trusted[i]) {
                out[i] = 0f;
                continue;
            }
            out[i] = clamp(out[i], -cap, cap);
            if (cutOnly && out[i] > 0f) out[i] = 0f;
            if (out[i] > 0f) boostSum += out[i];
        }

        if (boostSum > budget && boostSum > 0f) {
            float scale = budget / boostSum;
            for (int i = 0; i < n; i++) {
                if (out[i] > 0f) out[i] *= scale;
            }
        }

        for (int i = 0; i < n; i++) {
            out[i] = Math.round(out[i] * 2f) / 2f;
        }

        // Rounding can push the total back over the budget (0.75 dB rounds up to 1.0), so the last
        // pass floors the boosts to 0.5 dB steps instead of leaving the cap exceeded.
        float roundedBoost = 0f;
        for (float v : out) {
            if (v > 0f) roundedBoost += v;
        }
        if (roundedBoost > budget && roundedBoost > 0f) {
            float scale = budget / roundedBoost;
            for (int i = 0; i < n; i++) {
                if (out[i] > 0f) {
                    out[i] = (float) (Math.floor(out[i] * scale * 2f) / 2f);
                }
            }
        }
        return out;
    }

    /**
     * Log-linear gain lookup, used to map the measured bands onto the 10- and 15-band presets.
     * Non-positive or non-finite frequencies are clamped to the nearest measured band.
     */
    public static float gainsAt(float[] centersHz, float[] gains, float hz) {
        if (centersHz == null || gains == null || centersHz.length == 0 || gains.length == 0) return 0f;
        int n = Math.min(centersHz.length, gains.length);
        if (n == 1) return gains[0];
        if (!isFinite(hz)) return 0f;
        float f = Math.max(1f, hz);
        if (f <= centersHz[0]) return gains[0];
        if (f >= centersHz[n - 1]) return gains[n - 1];
        for (int i = 0; i < n - 1; i++) {
            float a = centersHz[i];
            float b = centersHz[i + 1];
            if (!(a > 0f) || !(b > a)) continue;
            if (f >= a && f <= b) {
                double t = (Math.log(f) - Math.log(a)) / (Math.log(b) - Math.log(a));
                return gains[i] + (gains[i + 1] - gains[i]) * (float) t;
            }
        }
        return gains[n - 1];
    }

    /** Mean of the finite values; 0 when there are none. */
    public static float mean(float[] values) {
        if (values == null) return 0f;
        double sum = 0;
        int count = 0;
        for (float v : values) {
            if (!isFinite(v)) continue;
            sum += v;
            count++;
        }
        return count == 0 ? 0f : (float) (sum / count);
    }

    static boolean isFinite(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }

    static float clamp(float v, float min, float max) {
        if (!isFinite(v)) return 0f;
        return Math.max(min, Math.min(max, v));
    }

    private static double bandPower(float[] spec, int maxBin, int fftSize,
                                    int sampleRate, float centerHz) {
        if (spec == null || !(centerHz > 0f) || sampleRate <= 0 || fftSize < 4) return 0;
        double lo = centerHz * 0.8908987; // 2^(-1/6)
        double hi = centerHz * 1.1224620; // 2^(+1/6)
        double loBin = Math.max(0.0, lo * fftSize / sampleRate);
        double hiBin = Math.min((double) maxBin, hi * fftSize / sampleRate);
        if (hiBin <= loBin) {
            int b = Math.max(0, Math.min(maxBin, (int) Math.round(loBin)));
            float p = spec[b];
            return (isFinite(p) && p > 0f) ? p : 0;
        }
        int b0 = Math.max(0, (int) Math.floor(loBin - 0.5));
        int b1 = Math.min(maxBin, (int) Math.ceil(hiBin + 0.5));
        double sum = 0;
        for (int b = b0; b <= b1; b++) {
            double overlap = Math.min(hiBin, b + 0.5) - Math.max(loBin, b - 0.5);
            if (overlap <= 0.0) continue;
            float p = spec[b];
            if (!isFinite(p) || p < 0f) p = 0f;
            sum += p * overlap;
        }
        return sum;
    }
}
