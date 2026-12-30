package com.buddyapps.kokerqualizer;

/**
 * Pure DSP curve math extracted from EqStore (audit batch 4, god-class split).
 * No Android, JSON or persistence dependencies, so every method is unit-testable
 * on the JVM. EqStore keeps delegating wrappers for API compatibility.
 */
public final class EqMath {
    private EqMath() {}

    public static final float GAIN_BUDGET_DB = 12.0f;

    public static float clamp(float v, float min, float max) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return Math.max(min, Math.min(max, 0f));
        return Math.max(min, Math.min(max, v));
    }

    /** Highest band gain in a curve; the auto-gain stage keys off this. */
    public static float peakGainDb(float[] gains) {
        if (gains == null) return 0f;
        float peak = 0f;
        for (float g : gains) {
            if (Float.isNaN(g) || Float.isInfinite(g)) continue;
            if (g > peak) peak = g;
        }
        return peak;
    }

    /** Batch 3 gain budget: cap peak band + preamp/highway/speed + MBC makeup stack. */
    public static float gainBudgetTrimDb(float peakBoostDb, float baseGainDb, float makeupDb) {
        if (Float.isNaN(peakBoostDb) || Float.isInfinite(peakBoostDb)
                || Float.isNaN(baseGainDb) || Float.isInfinite(baseGainDb)
                || Float.isNaN(makeupDb) || Float.isInfinite(makeupDb)) return 0f;
        float stack = Math.max(0f, peakBoostDb) + Math.max(0f, baseGainDb) + Math.max(0f, makeupDb);
        return stack <= GAIN_BUDGET_DB ? 0f : -(stack - GAIN_BUDGET_DB);
    }

    /**
     * Output trim that keeps a boosted curve from clipping the limiter.
     * 0 dB below +1.5 dB of peak boost, then 0.55 dB of cut per dB of excess, capped at 12 dB.
     */
    public static float autoGainCompDb(float peakBoostDb) {
        if (Float.isNaN(peakBoostDb) || Float.isInfinite(peakBoostDb)) return 0f;
        if (peakBoostDb <= 1.5f) return 0f;
        return -Math.min(12.0f, (peakBoostDb - 1.5f) * 0.55f);
    }

    /** Gain of a curve at an arbitrary frequency, interpolated on a log2 axis. */
    public static float interpolateGainAt(float[] gains, float[] centersHz, float targetHz, float maxGainDb) {
        if (gains == null || centersHz == null) return 0f;
        int n = Math.min(gains.length, centersHz.length);
        if (n <= 0) return 0f;
        if (n == 1) return clamp(gains[0], -maxGainDb, maxGainDb);
        float t = log2Hz(targetHz);
        float lo = log2Hz(centersHz[0]);
        float hi = log2Hz(centersHz[n - 1]);
        if (t != t) return 0f; // NaN target
        if (t <= lo) return clamp(gains[0], -maxGainDb, maxGainDb);
        if (t >= hi) return clamp(gains[n - 1], -maxGainDb, maxGainDb);
        for (int i = 1; i < n; i++) {
            float b = log2Hz(centersHz[i]);
            if (t <= b) {
                float a = log2Hz(centersHz[i - 1]);
                float span = b - a;
                float f = span > 1e-4f ? (t - a) / span : 0f;
                float v = gains[i - 1] + (gains[i] - gains[i - 1]) * clamp(f, 0f, 1f);
                return clamp(v, -maxGainDb, maxGainDb);
            }
        }
        return clamp(gains[n - 1], -maxGainDb, maxGainDb);
    }

    /** Resample a curve onto a device band layout, interpolating on a log2 axis. */
    public static float[] resampleGains(float[] gains, float[] sourceCentersHz, int[] targetCentersHz, float maxGainDb) {
        if (targetCentersHz == null || targetCentersHz.length == 0) return new float[0];
        float[] out = new float[targetCentersHz.length];
        for (int i = 0; i < targetCentersHz.length; i++) {
            out[i] = interpolateGainAt(gains, sourceCentersHz, targetCentersHz[i], maxGainDb);
        }
        return out;
    }

    /**
     * True RBJ peaking-biquad magnitude response (dB) at {@code freqHz} for a bell
     * centred at {@code centerHz} with {@code gainDb} peak gain and standard {@code q},
     * evaluated at a 48 kHz reference rate. Replaces the old Lorentzian approximation
     * (batch 6): exact gain at the centre, standard-Q width, and tails that fall like a
     * real biquad instead of spilling into distant bands. Audible: PEQ bells are a
     * little wider near the centre and cleaner far away than before.
     */
    public static float peakingBellGainDb(float freqHz, float centerHz, float gainDb, float q) {
        return peakingBellGainDb(freqHz, centerHz, gainDb, q, 48000f);
    }

    public static float peakingBellGainDb(float freqHz, float centerHz, float gainDb, float q,
                                          float sampleRateHz) {
        if (Float.isNaN(freqHz) || Float.isInfinite(freqHz) || freqHz <= 0f
                || Float.isNaN(centerHz) || Float.isInfinite(centerHz) || centerHz <= 0f
                || Float.isNaN(gainDb) || Float.isInfinite(gainDb) || Math.abs(gainDb) < 0.01f
                || Float.isNaN(q) || Float.isInfinite(q)
                || Float.isNaN(sampleRateHz) || sampleRateHz < 8000f) return 0f;
        double fs = sampleRateHz;
        double fc = Math.min(centerHz, fs * 0.45);
        double f = Math.min(freqHz, fs * 0.49);
        double qq = clamp(q, 0.4f, 8.0f);
        double a = Math.pow(10.0, clamp(gainDb, -15f, 15f) / 40.0);
        double w0 = 2.0 * Math.PI * fc / fs;
        double alpha = Math.sin(w0) / (2.0 * qq);
        double cw0 = Math.cos(w0);
        double[] b = {1.0 + alpha * a, -2.0 * cw0, 1.0 - alpha * a};
        double[] d = {1.0 + alpha / a, -2.0 * cw0, 1.0 - alpha / a};
        double w = 2.0 * Math.PI * f / fs;
        double num = magnitudeSquared(b, w);
        double den = magnitudeSquared(d, w);
        if (!(num > 0.0) || !(den > 0.0)) return 0f;
        return (float) (10.0 * Math.log10(num / den));
    }

    private static double magnitudeSquared(double[] c, double w) {
        return c[0] * c[0] + c[1] * c[1] + c[2] * c[2]
                + 2.0 * (c[0] * c[1] + c[1] * c[2]) * Math.cos(w)
                + 2.0 * c[0] * c[2] * Math.cos(2.0 * w);
    }

    /** Half of the RBJ half-gain bandwidth, in octaves, for standard {@code q}. */
    public static float peakingHalfBandwidthOctaves(float q) {
        if (Float.isNaN(q) || Float.isInfinite(q)) return 0.55f;
        double qq = clamp(q, 0.4f, 8.0f);
        double x = 1.0 / (2.0 * qq);
        return (float) (Math.log(x + Math.sqrt(x * x + 1.0)) / Math.log(2.0));
    }

    /**
     * MBC makeup gain (batch 6): never more than the old linear {@code frac * maxMakeupDb},
     * and no more than half the gain reduction expected at a -12 dBFS reference level.
     * DynamicsProcessing post-gain is static, so full makeup also lifts quiet passages
     * that were never compressed; trimming it to expected GR keeps punch without the
     * loudness jump / limiter load at low MBC amounts. Audible: low punch settings are
     * a little quieter and cleaner; full punch is unchanged.
     */
    public static float mbcMakeupDb(float mbcFrac, float maxMakeupDb, float ratio, float thresholdDb) {
        if (Float.isNaN(mbcFrac) || Float.isInfinite(mbcFrac) || mbcFrac <= 0f
                || Float.isNaN(maxMakeupDb) || maxMakeupDb <= 0f
                || Float.isNaN(ratio) || ratio <= 1.0f
                || Float.isNaN(thresholdDb) || Float.isInfinite(thresholdDb)) return 0f;
        float linear = clamp(mbcFrac, 0f, 1f) * maxMakeupDb;
        double excessDb = -12.0 - thresholdDb;
        if (excessDb <= 0.0) return 0f;
        double expectedGrDb = excessDb * (1.0 - 1.0 / ratio);
        return (float) Math.min(linear, 0.5 * expectedGrDb);
    }

    /** log2 of Hz with a 1 Hz floor; NaN propagates so bad layouts are rejected. */
    public static float log2Hz(float hz) {
        if (Float.isNaN(hz)) return Float.NaN;
        if (Float.isInfinite(hz)) return hz > 0f ? Float.POSITIVE_INFINITY : 0f;
        return (float) (Math.log(Math.max(1f, hz)) / Math.log(2.0));
    }
}
