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

    /** log2 of Hz with a 1 Hz floor; NaN propagates so bad layouts are rejected. */
    public static float log2Hz(float hz) {
        if (Float.isNaN(hz)) return Float.NaN;
        if (Float.isInfinite(hz)) return hz > 0f ? Float.POSITIVE_INFINITY : 0f;
        return (float) (Math.log(Math.max(1f, hz)) / Math.log(2.0));
    }
}
