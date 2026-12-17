package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiofx.BassBoost;
import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.Equalizer;
import android.media.audiofx.PresetReverb;
import android.media.audiofx.Virtualizer;
import android.media.audiofx.Visualizer;
import android.os.PowerManager;
import android.os.Handler;
import android.os.Looper;

public class EqEngine {
    private static final String TAG = "KokerEqEngine";

    public interface VisualizerListener {
        void onAudioData(float[] fftBars, float[] waveform, float vuLeft, float vuRight, boolean clipping, float bassEnergy);
    }

    public interface StatusListener {
        void onStatusChanged(String statusText, boolean active);
    }

    private static EqEngine instance;

    private final Context appCtx;
    private DynamicsProcessing dp;
    private Equalizer fallbackEq;
    private BassBoost bassBoostFx;
    private Virtualizer virtualizerFx;
    private PresetReverb reverbFx;
    private Visualizer visualizer;

    private int activeSessionId = 0;
    private int lastOpenedMediaSession = 0;
    private int visualizerSessionId = -1;
    private boolean currentSubMode = false;
    private int currentDpBandCount = 10;
    private boolean mbcSupported = false;
    private boolean abFlatCompare = false;
    private int compareMode = 0; // #16: 0=Active(A), 1=Flat, 2=Slot B
    private int soloBandIndex = -1;
    private int soloSpan = 1; // #19: -1=off, 0..14=solo audition band
    private float sleepFadeDb = 0f; // #32: sleep timer smooth fade-out (-32..0 dB)
    private float rampGainOffsetDb = 0f; // #7: smooth gain ramp on switch
    private final Handler rampHandler = new Handler(Looper.getMainLooper());
    private int rampStepsLeft = 0;
    private boolean visualizerListening = false;
    /** Audit P2-5: capture is only allowed while the spectrum is on screen and the screen is on. */
    private volatile boolean vizPaused = false;
    /** Keeps bass-energy capture alive while the beat-reactive 3D floating orb is visible. */
    private volatile boolean orbBeatCaptureWanted = false;

    private String statusText = "Initializing...";
    private boolean engineActive = false;

    private float lastAutoGainDb = 0f;
    private float lastPeakBoostDb = 0f;
    private float lastMbcAmount = 0f;
    private float lastLoudnessBoostDb = 0f;
    private volatile float smoothBassEnergy = 0f;
    private volatile float lastPeakDbfs = -60f; // #10
    private volatile int clipCount = 0;         // #10
    private long lastClipIncrementMs = 0L;
    private long lastClipSeenMs = 0L;
    // Bound the red "CLIPS (Tap Trim)" count: sustained clipping must not grow forever.
    private static final int MAX_CLIP_COUNT = 9;

    private volatile VisualizerListener vizListener;
    private StatusListener statusListener;

    private final float[] smoothBars = new float[24];
    private final float[] waveBuf = new float[64];
    private float smoothVuL = 0f;
    private float smoothVuR = 0f;

    public static synchronized EqEngine get(Context ctx) {
        if (instance == null) {
            instance = new EqEngine(ctx.getApplicationContext());
        }
        return instance;
    }

    private EqEngine(Context ctx) {
        this.appCtx = ctx;
    }

    public synchronized void setStatusListener(StatusListener l) {
        this.statusListener = l;
        if (l != null) l.onStatusChanged(statusText, engineActive);
    }

    public synchronized void setVisualizerListener(VisualizerListener l) {
        this.vizListener = l;
        if (l != null && !vizPaused) startVisualizerIfPermitted();
        else if (!orbBeatCaptureWanted) stopVisualizer();
    }

    /**
     * Pause or resume capture without dropping the listener (audit P2-5). The deck pauses while the
     * spectrum is hidden (Zen mode, an open sub-panel); resuming restarts capture only when a
     * listener is still attached, so the app never listens to output nobody is watching.
     */
    public synchronized void setVisualizerPaused(boolean paused) {
        if (vizPaused == paused) return;
        vizPaused = paused;
        if (paused) {
            if (!orbBeatCaptureWanted) stopVisualizer();
        } else if (vizListener != null) {
            startVisualizerIfPermitted();
        }
    }

    public synchronized void setOrbBeatCaptureWanted(boolean wanted) {
        if (orbBeatCaptureWanted == wanted) return;
        orbBeatCaptureWanted = wanted;
        if (wanted) startVisualizerIfPermitted();
        else if (vizListener == null || vizPaused) stopVisualizer();
    }

    public boolean isVisualizerPaused() {
        return vizPaused;
    }

    private boolean isScreenInteractive() {
        try {
            PowerManager pm = (PowerManager) appCtx.getSystemService(Context.POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Throwable t) {
            return true;
        }
    }

    public synchronized void setAbFlatCompare(boolean flat) {
        this.abFlatCompare = flat;
        this.compareMode = flat ? 1 : 0;
        triggerSmoothRamp();
        applyCurrent();
    }

    public synchronized void cycleCompareMode() {
        EqStore store = EqStore.get(appCtx);
        String bId = store.getSettingsSnapshot().comparePresetId;
        boolean hasB = bId != null && store.findPreset(bId) != null && !bId.equals(store.getSettingsSnapshot().activePresetId);
        if (compareMode == 0) {
            compareMode = 1;
            abFlatCompare = true;
        } else if (compareMode == 1 && hasB) {
            compareMode = 2;
            abFlatCompare = false;
        } else {
            compareMode = 0;
            abFlatCompare = false;
        }
        triggerSmoothRamp();
        applyCurrent();
    }

    public synchronized int getCompareMode() { return compareMode; }
    public synchronized boolean isAbFlatCompare() { return abFlatCompare || compareMode == 1; }
    public synchronized void setSoloBandIndex(int idx) { setSoloBandIndex(idx, 1); }

    /** Solo {@code span} DSP bands starting at {@code idx}. 5-band mode uses a span of 2. */
    public synchronized void setSoloBandIndex(int idx, int span) {
        this.soloBandIndex = idx;
        this.soloSpan = Math.max(1, span);
        applyCurrent();
    }
    public synchronized int getSoloBandIndex() { return soloBandIndex; }
    public synchronized void setSleepFadeDb(float db) { this.sleepFadeDb = EqStore.clamp(db, -36f, 0f); }

    public synchronized float getSleepFadeDb() { return sleepFadeDb; }
    public float getLiveBassEnergy() { return smoothBassEnergy; }
    public float getLastPeakDbfs() { return lastPeakDbfs; }
    public int getClipCount() { return clipCount; }
    public synchronized void resetClipCount() {
        clipCount = 0;
        lastClipSeenMs = 0L;
        lastClipIncrementMs = 0L;
    }

    public synchronized boolean autoTrimPreamp() {
        EqStore store = EqStore.get(appCtx);
        if (store.getSettings().presetLocked) return false;
        EqStore.EqPreset p = store.getActivePreset();
        if (p == null) return false;
        p.preampDb = EqStore.clamp(Math.round((p.preampDb - 2.0f) * 10f) / 10f, -12f, 12f);
        if (!store.addOrUpdatePreset(p)) return false;
        resetClipCount();
        applyCurrent();
        return true;
    }

    public synchronized void triggerSmoothRamp() {
        EqStore.Settings s = EqStore.get(appCtx).getSettingsSnapshot();
        if (!s.eqEnabled || !s.smoothGainRamp) {
            rampHandler.removeCallbacksAndMessages(null);
            rampStepsLeft = 0;
            rampGainOffsetDb = 0f;
            return;
        }
        rampHandler.removeCallbacksAndMessages(null);
        rampGainOffsetDb = -10f;
        rampStepsLeft = 6;
        rampHandler.postDelayed(rampTick, 40);
    }

    private final Runnable rampTick = new Runnable() {
        @Override
        public void run() {
            synchronized (EqEngine.this) {
                if (rampStepsLeft <= 1) {
                    rampStepsLeft = 0;
                    rampGainOffsetDb = 0f;
                    applyCurrent();
                    return;
                }
                rampStepsLeft--;
                rampGainOffsetDb = -10f * (rampStepsLeft / 6f);
                applyCurrent();
                rampHandler.postDelayed(this, 40);
            }
        }
    };

    public synchronized String getStatusText() { return statusText; }
    public synchronized boolean isEngineActive() { return engineActive; }
    public synchronized boolean isDynamicsProcessingActive() { return dp != null && engineActive; }
    public synchronized float getLastAutoGainDb() { return lastAutoGainDb; }
    public synchronized float getLastPeakBoostDb() { return lastPeakBoostDb; }
    public synchronized float getLastMbcAmount() { return lastMbcAmount; }
    public synchronized float getLastLoudnessBoostDb() { return lastLoudnessBoostDb; }

    public String getActiveOutputRouteLabel() {
        try {
            AudioManager am = (AudioManager) appCtx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return "Speaker";
            AudioDeviceInfo[] outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            for (AudioDeviceInfo d : outs) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_BLE_HEADSET || t == AudioDeviceInfo.TYPE_BLE_SPEAKER) {
                    CharSequence pn = d.getProductName();
                    return pn != null && pn.length() > 0 ? ("BT: " + pn) : "Bluetooth";
                }
            }
            for (AudioDeviceInfo d : outs) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_USB_HEADSET || t == AudioDeviceInfo.TYPE_USB_DEVICE) return "USB-C Audio";
                if (t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES) return "Wired Headphones";
            }
        } catch (Throwable ignored) {}
        return "Phone Speaker";
    }

    public synchronized void onExternalSessionOpened(int sessionId) {
        if (sessionId <= 0) return;
        lastOpenedMediaSession = sessionId;
        EqStore.Settings s = EqStore.get(appCtx).getSettingsSnapshot();
        if (s.hookMode == EqStore.HOOK_DUAL || s.hookMode == EqStore.HOOK_SESSION) {
            rebuildIfNeeded(true);
            applyCurrent();
        }
    }

    public synchronized void onExternalSessionClosed(int sessionId) {
        if (sessionId == lastOpenedMediaSession) {
            lastOpenedMediaSession = 0;
            EqStore.Settings s = EqStore.get(appCtx).getSettingsSnapshot();
            if (s.hookMode == EqStore.HOOK_DUAL || s.hookMode == EqStore.HOOK_SESSION) {
                rebuildIfNeeded(true);
                applyCurrent();
            }
        }
    }

    private int chooseTargetSession() {
        EqStore.Settings s = EqStore.get(appCtx).getSettingsSnapshot();
        if (s.hookMode == EqStore.HOOK_GLOBAL) return 0;
        if (s.hookMode == EqStore.HOOK_SESSION) return lastOpenedMediaSession;
        return lastOpenedMediaSession > 0 ? lastOpenedMediaSession : 0;
    }

    private EqStore.EqPreset getEffectivePreset(EqStore store) {
        EqStore.EqPreset p = store.getActivePreset();
        if (compareMode == 2) {
            String bId = store.getSettingsSnapshot().comparePresetId;
            if (bId != null) {
                EqStore.EqPreset alt = store.findPreset(bId);
                if (alt != null) return alt;
            }
            compareMode = 0;
        }
        return p;
    }

    public synchronized void rebuildIfNeeded(boolean force) {
        EqStore store = EqStore.get(appCtx);
        EqStore.Settings s = store.getSettingsSnapshot();
        EqStore.EqPreset p = getEffectivePreset(store);
        if (p == null) return;
        int targetSession = chooseTargetSession();
        int desiredBands = (s.bandMode == EqStore.BANDS_15) ? 15 : 10;

        if (!s.eqEnabled) {
            releaseDsp();
            updateStatus("EQ Off", false);
            return;
        }

        if (s.hookMode == EqStore.HOOK_SESSION && targetSession == 0) {
            releaseDsp();
            updateStatus("Waiting for Audio Session", false);
            return;
        }

        if (!force && (dp != null || fallbackEq != null)
                && activeSessionId == targetSession
                && currentSubMode == p.carSubMode
                && currentDpBandCount == desiredBands) {
            return;
        }

        releaseDsp();
        activeSessionId = targetSession;
        currentSubMode = p.carSubMode;
        currentDpBandCount = desiredBands;

        boolean dpOk = initDynamicsProcessing(targetSession, p.carSubMode, desiredBands);
        if (!dpOk && targetSession != 0 && s.hookMode == EqStore.HOOK_DUAL) {
            activeSessionId = 0;
            dpOk = initDynamicsProcessing(0, p.carSubMode, desiredBands);
        }

        if (!dpOk) initFallbackEqualizer(activeSessionId);

        try { bassBoostFx = new BassBoost(0, activeSessionId); } catch (Throwable t) { bassBoostFx = null; KokerLog.w(TAG, "BassBoost unavailable", t); }
        try { virtualizerFx = new Virtualizer(0, activeSessionId); } catch (Throwable t) { virtualizerFx = null; KokerLog.w(TAG, "Virtualizer unavailable", t); }
        reverbFx = null; // Lazily created only when acoustic reverb is actually enabled!

        if (vizListener != null || orbBeatCaptureWanted) startVisualizerIfPermitted();
    }

    private boolean initDynamicsProcessing(int sessionId, boolean subMode, int bandCount) {
        if (tryCreateDynamicsProcessing(sessionId, subMode, bandCount, true)) {
            mbcSupported = true;
            return true;
        }
        if (tryCreateDynamicsProcessing(sessionId, subMode, bandCount, false)) {
            mbcSupported = false;
            return true;
        }
        mbcSupported = false;
        dp = null;
        return false;
    }

    private boolean tryCreateDynamicsProcessing(int sessionId, boolean subMode, int bandCount, boolean enableMbc) {
        try {
            DynamicsProcessing.Config.Builder builder = new DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2,
                    true,
                    bandCount,
                    enableMbc,
                    enableMbc ? 3 : 0,
                    false,
                    0,
                    true
            );
            DynamicsProcessing.Config config = builder.build();
            float[] centers = (bandCount == 15)
                    ? EqStore.PRO15_CENTERS
                    : (subMode ? EqStore.SUB_CENTERS : EqStore.ISO_CENTERS);
            float[] cutoffs = computeCutoffs(centers);
            float[] mbcCutoffs = new float[]{180f, 3200f, 20000f};

            for (int ch = 0; ch < 2; ch++) {
                DynamicsProcessing.Eq eq = config.getPreEqByChannelIndex(ch);
                eq.setEnabled(true);
                for (int b = 0; b < bandCount; b++) {
                    DynamicsProcessing.EqBand band = eq.getBand(b);
                    band.setEnabled(true);
                    band.setCutoffFrequency(cutoffs[b]);
                    band.setGain(0f);
                }

                if (enableMbc) {
                    DynamicsProcessing.Mbc mbc = config.getMbcByChannelIndex(ch);
                    mbc.setEnabled(true);
                    for (int m = 0; m < 3; m++) {
                        DynamicsProcessing.MbcBand mb = mbc.getBand(m);
                        mb.setEnabled(true);
                        mb.setCutoffFrequency(mbcCutoffs[m]);
                        mb.setAttackTime(m == 0 ? 12f : (m == 1 ? 6f : 3f));
                        mb.setReleaseTime(m == 0 ? 120f : (m == 1 ? 80f : 55f));
                        mb.setRatio(1.0f);
                        mb.setThreshold(-18f);
                        mb.setKneeWidth(6f);
                        mb.setNoiseGateThreshold(-90f);
                        mb.setExpanderRatio(1.0f);
                        mb.setPreGain(0f);
                        mb.setPostGain(0f);
                    }
                }

                DynamicsProcessing.Limiter lim = config.getLimiterByChannelIndex(ch);
                lim.setEnabled(true);
                lim.setAttackTime(1.5f);
                lim.setReleaseTime(60f);
                lim.setRatio(10f);
                lim.setThreshold(-1.0f);
                lim.setPostGain(0f);
            }

            dp = new DynamicsProcessing(0, sessionId, config);
            dp.setEnabled(true);
            return true;
        } catch (Throwable t) {
            KokerLog.w(TAG, "DynamicsProcessing init failed (bands=" + bandCount + ", mbc=" + enableMbc + ")", t);
            dp = null;
            return false;
        }
    }

    private void initFallbackEqualizer(int sessionId) {
        try {
            fallbackEq = new Equalizer(0, sessionId);
            fallbackEq.setEnabled(true);
        } catch (Throwable t) {
            fallbackEq = null;
            KokerLog.w(TAG, "Platform Equalizer fallback unavailable", t);
        }
    }

    private static float[] computeCutoffs(float[] centers) {
        float[] cutoffs = new float[centers.length];
        for (int i = 0; i < centers.length - 1; i++) {
            cutoffs[i] = (float) Math.sqrt(centers[i] * centers[i + 1]);
        }
        cutoffs[centers.length - 1] = 20000f;
        return cutoffs;
    }

    private float computeAutoLoudnessStrength() {
        try {
            AudioManager am = (AudioManager) appCtx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return 0f;
            int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            float frac = (float) cur / max;
            if (frac >= 0.72f) return 0f;
            return EqStore.clamp((0.72f - frac) / 0.72f, 0f, 1f);
        } catch (Throwable t) {
            return 0f;
        }
    }

    public synchronized void applyCurrent() {
        EqStore store = EqStore.get(appCtx);
        EqStore.Settings s = store.getSettingsSnapshot();
        EqStore.EqPreset p = store.getActivePreset();
        if (p == null) return;

        if (!s.eqEnabled) {
            releaseDsp();
            lastAutoGainDb = 0f;
            lastPeakBoostDb = 0f;
            lastMbcAmount = 0f;
            lastLoudnessBoostDb = 0f;
            updateStatus("EQ Off", false);
            return;
        }

        rebuildIfNeeded(false);

        if (dp == null && fallbackEq == null) {
            if (s.hookMode == EqStore.HOOK_SESSION && activeSessionId == 0) {
                updateStatus("Waiting for Audio Session", false);
            } else {
                updateStatus("Audio Engine Unavailable", false);
            }
            return;
        }

        if (abFlatCompare || compareMode == 1) {
            applyFlatBypass();
            lastAutoGainDb = 0f;
            lastMbcAmount = 0f;
            lastLoudnessBoostDb = 0f;
            updateStatus("A/B Flat Compare", false);
            return;
        }

        // #16 A/B/C Slot B comparison preset (already aligned with rebuildIfNeeded!)
        p = getEffectivePreset(store);
        if (p == null) return;

        int bc = currentDpBandCount;
        float[] centers = (bc == 15)
                ? EqStore.PRO15_CENTERS
                : (p.carSubMode ? EqStore.SUB_CENTERS : EqStore.ISO_CENTERS);

        // The loudness weight is the only part of the curve that needs live Android state;
        // the arithmetic itself is pure and unit-tested in EqStore (audit P2-8).
        float loudStrength = s.autoLoudness ? computeAutoLoudnessStrength() : 0f;
        lastLoudnessBoostDb = loudStrength * 5.5f;
        float[] effective = EqStore.computeEffectiveGains(p, s, centers, loudStrength, soloBandIndex, soloSpan);

        float maxPeak = EqStore.peakGainDb(effective);
        lastPeakBoostDb = maxPeak;
        float autoCompDb = s.autoGain ? EqStore.autoGainCompDb(maxPeak) : 0f;
        lastAutoGainDb = autoCompDb;

        // Stereo L/R Balance (centered cleanly when the Center / single-speaker mode is active)
        float leftBalDb = 0f;
        float rightBalDb = 0f;
        if (!s.monoAudio) {
            if (p.balance > 1f) leftBalDb = -(p.balance / 100f) * 24f;
            else if (p.balance < -1f) rightBalDb = -(-p.balance / 100f) * 24f;
        }

        float hwyPre = s.highwayBoost ? 1.5f : 0f;
        float dynRamp = rampGainOffsetDb + sleepFadeDb;
        float baseGainL = EqStore.clamp(p.preampDb + hwyPre + autoCompDb + leftBalDb + dynRamp, -48f, 15f);
        float baseGainR = EqStore.clamp(p.preampDb + hwyPre + autoCompDb + rightBalDb + dynRamp, -48f, 15f);

        float mbcAmt = EqStore.clamp(p.punchMbc + (s.highwayBoost ? 18f : 0f) + (p.analogWarmth ? 15f : 0f) + (p.nightWhisper ? 38f : 0f), 0f, 100f);
        lastMbcAmount = mbcAmt;

        if (dp != null) {
            try {
                dp.setEnabled(true);
                dp.setInputGainbyChannel(0, baseGainL);
                dp.setInputGainbyChannel(1, baseGainR);

                float mbcFrac = mbcAmt / 100f;
                boolean mbcOn = mbcFrac > 0.02f;

                float limFrac = Math.max(p.limiter / 100f, p.nightWhisper ? 0.85f : 0f);
                // #8 Selectable Limiter Ceiling (-0.1 dB Loud, -1.0 dB Safe, -3.0 dB Studio)
                float ceilingBase = p.limiterCeilingMode == EqStore.LIM_LOUD ? -0.1f
                        : (p.limiterCeilingMode == EqStore.LIM_STUDIO ? -3.0f : -1.0f);
                float thresh = ceilingBase - limFrac * (p.nightWhisper ? 4.5f : 2.2f);
                float ratio = 3.0f + limFrac * 17.0f;
                float attack = 5.0f - limFrac * 4.2f;
                float release = 110f - limFrac * 70f;

                for (int ch = 0; ch < 2; ch++) {
                    for (int b = 0; b < bc; b++) {
                        DynamicsProcessing.EqBand band = dp.getPreEqBandByChannelIndex(ch, b);
                        band.setEnabled(true);
                        band.setGain(effective[b]);
                        dp.setPreEqBandByChannelIndex(ch, b, band);
                    }

                    if (mbcSupported) {
                        for (int m = 0; m < 3; m++) {
                            DynamicsProcessing.MbcBand mb = dp.getMbcBandByChannelIndex(ch, m);
                            mb.setEnabled(mbcOn);
                            if (mbcOn) {
                                if (m == 0) {
                                    mb.setRatio(1.4f + mbcFrac * 3.2f);
                                    mb.setThreshold(-10f - mbcFrac * 14f);
                                    mb.setPostGain(mbcFrac * 2.8f);
                                } else if (m == 1) {
                                    mb.setRatio(1.25f + mbcFrac * 2.2f);
                                    mb.setThreshold(-12f - mbcFrac * 12f);
                                    mb.setPostGain(mbcFrac * 2.2f);
                                } else {
                                    mb.setRatio(1.3f + mbcFrac * 2.4f);
                                    mb.setThreshold(-14f - mbcFrac * 12f);
                                    mb.setPostGain(mbcFrac * 2.0f);
                                }
                                mb.setKneeWidth(6f + mbcFrac * 4f);
                            }
                            dp.setMbcBandByChannelIndex(ch, m, mb);
                        }
                    }

                    DynamicsProcessing.Limiter lim = dp.getLimiterByChannelIndex(ch);
                    lim.setEnabled(limFrac > 0.02f);
                    lim.setThreshold(thresh);
                    lim.setRatio(ratio);
                    lim.setAttackTime(Math.max(0.5f, attack));
                    lim.setReleaseTime(Math.max(20f, release));
                    lim.setPostGain(limFrac * 0.8f);
                    dp.setLimiterByChannelIndex(ch, lim);
                }
            } catch (Throwable t) {
                KokerLog.w(TAG, "DynamicsProcessing apply failed", t);
            }
        } else if (fallbackEq != null) {
            try {
                fallbackEq.setEnabled(true);
                short numBands = fallbackEq.getNumberOfBands();
                short[] range = fallbackEq.getBandLevelRange();
                if (numBands > 0 && range != null && range.length >= 2) {
                    // Map the authored curve onto whatever band layout the HAL exposes by
                    // interpolating on a log axis, instead of stair-stepping to the nearest
                    // band (audit P2-7). getCenterFreq() reports milliHertz.
                    int[] targetHz = new int[numBands];
                    for (short b = 0; b < numBands; b++) {
                        targetHz[b] = Math.max(1, fallbackEq.getCenterFreq(b) / 1000);
                    }
                    float[] mapped = EqStore.resampleGains(effective, centers, targetHz);
                    for (short b = 0; b < numBands; b++) {
                        int mb = Math.round(mapped[b] * 100f);
                        short level = (short) Math.max(range[0], Math.min(range[1], mb));
                        fallbackEq.setBandLevel(b, level);
                    }
                }
            } catch (Throwable t) {
                KokerLog.w(TAG, "Fallback equalizer apply failed", t);
            }
        }

        if (bassBoostFx != null) {
            try {
                boolean useHwBass = p.bassBoost > 5f && p.bassStyle != EqStore.BASS_TIGHT;
                bassBoostFx.setEnabled(useHwBass);
                if (useHwBass) {
                    float scale = (p.bassStyle == EqStore.BASS_BOOMY) ? 8.5f : 5.0f;
                    short strength = (short) Math.min(1000, Math.round(p.bassBoost * scale));
                    bassBoostFx.setStrength(strength);
                }
            } catch (Throwable t) {
                KokerLog.w(TAG, "BassBoost apply failed", t);
            }
        }

        if (virtualizerFx != null) {
            try {
                // Disable stereo widening in Center mode; gently blend stereo in Headphone Crossfeed (#5)
                boolean useVirt = !s.monoAudio && (p.virtualizer > 2f || p.crossfeed);
                virtualizerFx.setEnabled(useVirt);
                if (useVirt) {
                    float effVirt = p.crossfeed ? Math.min(28f, Math.max(16f, p.virtualizer * 0.45f)) : p.virtualizer;
                    short strength = (short) Math.min(1000, Math.round(effVirt * 10f));
                    virtualizerFx.setStrength(strength);
                }
            } catch (Throwable t) {
                KokerLog.w(TAG, "Virtualizer apply failed", t);
            }
        }

        boolean useRev = p.reverbMode != EqStore.REVERB_OFF;
        if (useRev) {
            if (reverbFx == null) {
                try { reverbFx = new PresetReverb(0, activeSessionId); } catch (Throwable t) { reverbFx = null; }
            }
            if (reverbFx != null) {
                try {
                    short preset = PresetReverb.PRESET_NONE;
                    if (p.reverbMode == EqStore.REVERB_STUDIO) preset = PresetReverb.PRESET_SMALLROOM;
                    else if (p.reverbMode == EqStore.REVERB_CLUB) preset = PresetReverb.PRESET_MEDIUMHALL;
                    else if (p.reverbMode == EqStore.REVERB_HALL) preset = PresetReverb.PRESET_LARGEHALL;
                    else if (p.reverbMode == EqStore.REVERB_CAR) preset = PresetReverb.PRESET_MEDIUMROOM;
                    reverbFx.setPreset(preset);
                    reverbFx.setEnabled(true);
                } catch (Throwable t) {
                    KokerLog.w(TAG, "Reverb apply failed", t);
                }
            }
        } else if (reverbFx != null) {
            try { reverbFx.setEnabled(false); } catch (Throwable ignored) {}
            try { reverbFx.release(); } catch (Throwable ignored) {}
            reverbFx = null;
        }

        String modeTag = activeSessionId > 0 ? ("S#" + activeSessionId) : "Global";
        String bandTag = (bc == 15) ? "15B" : "10B";
        String engineTag = (dp != null) ? (mbcSupported ? (bandTag + "+MBC") : bandTag) : "EQ";
        String extraTag = compareMode == 2 ? " • SLOT B" : (s.highwayBoost ? " • HWY" : (s.monoAudio ? " • CENTER" : ""));
        updateStatus(engineTag + " • " + modeTag + extraTag, true);
    }

    private void applyFlatBypass() {
        if (dp != null) {
            try {
                dp.setInputGainbyChannel(0, 0f);
                dp.setInputGainbyChannel(1, 0f);
                for (int ch = 0; ch < 2; ch++) {
                    for (int b = 0; b < currentDpBandCount; b++) {
                        DynamicsProcessing.EqBand band = dp.getPreEqBandByChannelIndex(ch, b);
                        band.setGain(0f);
                        dp.setPreEqBandByChannelIndex(ch, b, band);
                    }
                    if (mbcSupported) {
                        for (int m = 0; m < 3; m++) {
                            DynamicsProcessing.MbcBand mb = dp.getMbcBandByChannelIndex(ch, m);
                            mb.setEnabled(false);
                            dp.setMbcBandByChannelIndex(ch, m, mb);
                        }
                    }
                    DynamicsProcessing.Limiter lim = dp.getLimiterByChannelIndex(ch);
                    lim.setEnabled(false);
                    dp.setLimiterByChannelIndex(ch, lim);
                }
            } catch (Throwable ignored) {}
        }
        if (fallbackEq != null) try { fallbackEq.setEnabled(false); } catch (Throwable ignored) {}
        if (bassBoostFx != null) try { bassBoostFx.setEnabled(false); } catch (Throwable ignored) {}
        if (virtualizerFx != null) try { virtualizerFx.setEnabled(false); } catch (Throwable ignored) {}
        if (reverbFx != null) try { reverbFx.setEnabled(false); } catch (Throwable ignored) {}
    }

    public synchronized void startVisualizerIfPermitted() {
        if (visualizerListening && visualizer != null && visualizerSessionId == activeSessionId) return;
        boolean wantCapture = (vizListener != null && !vizPaused) || orbBeatCaptureWanted;
        if (!wantCapture || !isScreenInteractive()) return;
        if (appCtx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        stopVisualizer();
        try {
            int session = activeSessionId;
            visualizer = new Visualizer(session);
            visualizerSessionId = session;
            int[] range = Visualizer.getCaptureSizeRange();
            int size = Math.min(512, Math.max(range[0], Math.min(256, range[1])));
            visualizer.setCaptureSize(size);
            int rate = Math.min(Visualizer.getMaxCaptureRate(), 18000);
            visualizer.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override
                public void onWaveFormDataCapture(Visualizer v, byte[] waveform, int samplingRate) {
                    processWave(waveform);
                }

                @Override
                public void onFftDataCapture(Visualizer v, byte[] fft, int samplingRate) {
                    processFft(fft);
                }
            }, rate, true, true);
            visualizer.setEnabled(true);
            visualizerListening = true;
        } catch (Throwable t) {
            KokerLog.w(TAG, "Visualizer unavailable", t);
            stopVisualizer();
        }
    }

    private void processWave(byte[] raw) {
        if (raw == null || raw.length == 0) return;
        int n = waveBuf.length;
        float step = (float) raw.length / n;
        float peakL = 0f, peakR = 0f, sumSqL = 0f, sumSqR = 0f;
        int cnt = 0;

        for (int i = 0; i < n; i++) {
            int idx = Math.min(raw.length - 1, (int) (i * step));
            float s = ((raw[idx] & 0xFF) - 128) / 128f;
            waveBuf[i] = s;
            float a = Math.abs(s);
            if ((i & 1) == 0) { sumSqL += s * s; if (a > peakL) peakL = a; }
            else { sumSqR += s * s; if (a > peakR) peakR = a; }
            cnt++;
        }

        float rmsL = (float) Math.sqrt(sumSqL / Math.max(1, cnt / 2));
        float rmsR = (float) Math.sqrt(sumSqR / Math.max(1, cnt / 2));

        EqStore.Settings st = EqStore.get(appCtx).getSettingsSnapshot();
        EqStore.EqPreset p = EqStore.get(appCtx).getActivePreset();
        float bal = (p != null && !st.monoAudio) ? p.balance / 100f : 0f;
        float scaleL = bal > 0f ? (1f - bal * 0.85f) : 1f;
        float scaleR = bal < 0f ? (1f + bal * 0.85f) : 1f;

        float targetL = Math.min(1f, (rmsL * 1.8f + peakL * 0.45f) * scaleL);
        float targetR = Math.min(1f, (rmsR * 1.8f + peakR * 0.45f) * scaleR);

        smoothVuL = targetL > smoothVuL ? smoothVuL * 0.4f + targetL * 0.6f : smoothVuL * 0.82f + targetL * 0.18f;
        smoothVuR = targetR > smoothVuR ? smoothVuR * 0.4f + targetR * 0.6f : smoothVuR * 0.82f + targetR * 0.18f;

        float maxAmp = Math.max(peakL, peakR);
        lastPeakDbfs = maxAmp > 0.001f ? (float) (20.0 * Math.log10(maxAmp)) : -60f;
        boolean clipping = maxAmp > 0.94f;
        long nowMs = System.currentTimeMillis();
        if (clipping) {
            lastClipSeenMs = nowMs;
            if (nowMs - lastClipIncrementMs > 500L) {
                lastClipIncrementMs = nowMs;
                // Saturate instead of growing without bound during a long loud passage.
                clipCount = Math.min(clipCount + 1, MAX_CLIP_COUNT);
            }
        } else if (clipCount > 0 && nowMs - lastClipSeenMs > 10_000L) {
            // A single loud moment must not leave the red "CLIPS (Tap Trim)" warning up
            // forever. Once the signal has been clean for 10s, retire the stale count.
            resetClipCount();
        }
        VisualizerListener l = vizListener;
        if (l != null) l.onAudioData(smoothBars, waveBuf, smoothVuL, smoothVuR, clipping, smoothBassEnergy);
    }

    private void processFft(byte[] fft) {
        if (fft == null || fft.length < 8) return;
        int bins = fft.length / 2;
        int bars = smoothBars.length;
        float bassSum = 0f;
        for (int i = 0; i < bars; i++) {
            double t0 = (double) i / bars;
            double t1 = (double) (i + 1) / bars;
            int b0 = Math.max(1, (int) Math.pow(bins, t0));
            int b1 = Math.max(b0 + 1, Math.min(bins - 1, (int) Math.pow(bins, t1)));
            float maxMag = 0f;
            for (int b = b0; b <= b1 && (b * 2 + 1) < fft.length; b++) {
                float re = fft[b * 2];
                float im = fft[b * 2 + 1];
                float mag = (float) Math.hypot(re, im);
                if (mag > maxMag) maxMag = mag;
            }
            float db = (float) (20.0 * Math.log10(maxMag + 1.0));
            float norm = EqStore.clamp((db - 2f) / 36f, 0f, 1f);
            smoothBars[i] = norm > smoothBars[i] ? (smoothBars[i] * 0.35f + norm * 0.65f) : (smoothBars[i] * 0.78f + norm * 0.22f);
            if (i < 5) bassSum += smoothBars[i];
        }
        float rawBass = bassSum / 5f;
        smoothBassEnergy = rawBass > smoothBassEnergy
                ? smoothBassEnergy * 0.35f + rawBass * 0.65f
                : smoothBassEnergy * 0.82f + rawBass * 0.18f;

        VisualizerListener l = vizListener;
        // Clipping is measured from the waveform capture; the FFT callback must not
        // report a second, unrelated "clip" signal based on VU level.
        if (l != null) l.onAudioData(smoothBars, waveBuf, smoothVuL, smoothVuR, false, smoothBassEnergy);
    }

    public synchronized void stopVisualizer() {
        visualizerListening = false;
        visualizerSessionId = -1;
        smoothBassEnergy = 0f;
        smoothVuL = 0f;
        smoothVuR = 0f;
        if (visualizer != null) {
            try { visualizer.setEnabled(false); } catch (Throwable ignored) {}
            try { visualizer.release(); } catch (Throwable ignored) {}
            visualizer = null;
        }
    }

    public synchronized void releaseDsp() {
        rampHandler.removeCallbacksAndMessages(null);
        rampStepsLeft = 0;
        rampGainOffsetDb = 0f;
        if (dp != null) { try { dp.setEnabled(false); } catch (Throwable ignored) {} try { dp.release(); } catch (Throwable ignored) {} dp = null; }
        if (fallbackEq != null) { try { fallbackEq.setEnabled(false); } catch (Throwable ignored) {} try { fallbackEq.release(); } catch (Throwable ignored) {} fallbackEq = null; }
        if (bassBoostFx != null) { try { bassBoostFx.setEnabled(false); } catch (Throwable ignored) {} try { bassBoostFx.release(); } catch (Throwable ignored) {} bassBoostFx = null; }
        if (virtualizerFx != null) { try { virtualizerFx.setEnabled(false); } catch (Throwable ignored) {} try { virtualizerFx.release(); } catch (Throwable ignored) {} virtualizerFx = null; }
        if (reverbFx != null) { try { reverbFx.setEnabled(false); } catch (Throwable ignored) {} try { reverbFx.release(); } catch (Throwable ignored) {} reverbFx = null; }
    }

    private void updateStatus(String text, boolean active) {
        this.statusText = text;
        this.engineActive = active;
        StatusListener l = statusListener;
        if (l != null) l.onStatusChanged(text, active);
    }
}
