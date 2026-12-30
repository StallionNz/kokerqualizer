package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.BassBoost;
import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.Equalizer;
import android.media.audiofx.PresetReverb;
import android.media.audiofx.Virtualizer;
import android.media.audiofx.Visualizer;
import android.os.Build;
import android.os.PowerManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ArrayDeque;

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
    /** Package that owned the accepted OPEN for {@link #lastOpenedMediaSession}. */
    private String lastOpenedSessionPackage = "";
    /** Open external sessions, most recent first (batch 3 multi-session). */
    private final ArrayDeque<Integer> openSessions = new ArrayDeque<Integer>();
    private int visualizerSessionId = -1;
    /** True only when the live DynamicsProcessing config actually has PostEq bands. */
    private boolean postEqActive = false;
    private static final int POST_EQ_BANDS = 11;
    private static final float POST_EQ_MIN_HZ = 20f;
    private static final float POST_EQ_MAX_HZ = 20000f;
    private boolean currentSubMode = false;
    private int currentDpBandCount = 10;
    private boolean mbcSupported = false;
    private boolean abFlatCompare = false;
    private int compareMode = 0; // #16: 0=Active(A), 1=Flat, 2=Slot B
    private int soloBandIndex = -1;
    private int soloSpan = 1; // #19: -1=off, 0..14=solo audition band
    private float sleepFadeDb = 0f; // #32: sleep timer smooth fade-out (-32..0 dB)
    private float speedCompStrength = 0f; // Car Mode GPS speed-sensitive EQ & gain boost (0..1)
    private float rampGainOffsetDb = 0f; // #7: smooth gain ramp on switch
    private final Handler rampHandler = new Handler(Looper.getMainLooper());
    /** Visualizer release/start only. Kept off rampHandler so gain-ramp cancels cannot drop a native release. */
    private final Handler vizHandler = new Handler(Looper.getMainLooper());
    private volatile boolean vizRestartPosted = false;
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
    /** Clip counters only. Visualizer callbacks must not take {@code EqEngine.this}. */
    private final Object clipLock = new Object();
    /** Balance/mono cached by applyCurrent so the capture thread does not touch EqStore. */
    private volatile float cachedBalance = 0f;
    private volatile boolean cachedMono = false;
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

    public synchronized void setSpeedCompStrength(float strength) {
        float next = EqStore.clamp(strength, 0f, 1f);
        if (next == speedCompStrength) return;
        this.speedCompStrength = next;
        // A queued GPS callback can arrive after Car Mode pauses. Re-apply only when the
        // compensation is zeroed so a stuck boost cannot stay on the live chain.
        if (engineActive && next == 0f) applyCurrent();
    }

    public synchronized float getSpeedCompStrength() { return speedCompStrength; }
    public float getLiveBassEnergy() { return smoothBassEnergy; }
    public float getLastPeakDbfs() { return lastPeakDbfs; }
    public int getClipCount() {
        synchronized (clipLock) {
            return clipCount;
        }
    }
    public void resetClipCount() {
        synchronized (clipLock) {
            clipCount = 0;
            lastClipSeenMs = 0L;
            lastClipIncrementMs = 0L;
        }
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
    /** Read-only diagnostics for the Audio Health Check. */
    public synchronized int getActiveSessionId() { return activeSessionId; }
    /** True only while the platform Visualizer is actually capturing audio. */
    public synchronized boolean isVisualizerListening() { return visualizerListening; }
    /** True while the floating orb wants bass-energy capture, even if capture is paused. */
    public synchronized boolean isOrbBeatCaptureWanted() { return orbBeatCaptureWanted; }
    public synchronized float getLastAutoGainDb() { return lastAutoGainDb; }
    public synchronized float getLastPeakBoostDb() { return lastPeakBoostDb; }
    public synchronized float getLastMbcAmount() { return lastMbcAmount; }
    public synchronized float getLastLoudnessBoostDb() { return lastLoudnessBoostDb; }

    public String getActiveOutputRouteLabel() {
        try {
            AudioManager am = (AudioManager) appCtx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return "Speaker";
            AudioDeviceInfo d = resolveRoutedOutputDevice(am);
            if (d == null) return "Phone Speaker";
            int t = d.getType();
            if (isBluetoothOutput(t)) {
                CharSequence pn = d.getProductName();
                return pn != null && pn.length() > 0 ? ("BT: " + pn) : "Bluetooth";
            }
            if (isUsbOutput(t)) return "USB-C Audio";
            if (isWiredOutput(t)) return "Wired Headphones";
        } catch (Throwable ignored) {}
        return "Phone Speaker";
    }

    /** Returns {@link EqStore#OUTPUT_BT}, {@code OUTPUT_USB}, {@code OUTPUT_WIRED}, or {@code OUTPUT_SPEAKER}. */
    public int getActiveOutputType() {
        try {
            AudioManager am = (AudioManager) appCtx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return EqStore.OUTPUT_SPEAKER;
            return outputTypeOf(resolveRoutedOutputDevice(am));
        } catch (Throwable ignored) {}
        return EqStore.OUTPUT_SPEAKER;
    }

    /**
     * The device actually playing media, not merely a connected output. API 33+ asks
     * {@code getAudioDevicesForAttributes}; API 31+ falls through to the active playback
     * configuration's device. Both are reflected so a missing method stays quiet. The last
     * resort is the connected-device list, with USB and wired ahead of idle Bluetooth.
     */
    private AudioDeviceInfo resolveRoutedOutputDevice(AudioManager am) {
        if (am == null) return null;
        if (Build.VERSION.SDK_INT >= 33) {
            AudioDeviceInfo routed = reflectDevicesForMedia(am);
            if (routed != null) return routed;
        }
        if (Build.VERSION.SDK_INT >= 31) {
            AudioDeviceInfo playing = reflectActivePlaybackDevice(am);
            if (playing != null) return playing;
        }
        return fallbackConnectedOutput(am);
    }

    private static AudioDeviceInfo reflectDevicesForMedia(AudioManager am) {
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            Method method = AudioManager.class.getMethod("getAudioDevicesForAttributes", AudioAttributes.class);
            Object result = method.invoke(am, attrs);
            if (!(result instanceof List)) return null;
            List<?> list = (List<?>) result;
            for (int i = 0; i < list.size(); i++) {
                Object item = list.get(i);
                if (item instanceof AudioDeviceInfo) {
                    AudioDeviceInfo info = (AudioDeviceInfo) item;
                    if (info.isSink()) return info;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static AudioDeviceInfo reflectActivePlaybackDevice(AudioManager am) {
        try {
            List<AudioPlaybackConfiguration> configs = am.getActivePlaybackConfigurations();
            if (configs == null) return null;
            AudioDeviceInfo started = null;
            AudioDeviceInfo any = null;
            for (int i = 0; i < configs.size(); i++) {
                AudioPlaybackConfiguration config = configs.get(i);
                if (config == null) continue;
                Method method = config.getClass().getMethod("getAudioDeviceInfo");
                Object value = method.invoke(config);
                if (!(value instanceof AudioDeviceInfo)) continue;
                AudioDeviceInfo info = (AudioDeviceInfo) value;
                if (!info.isSink()) continue;
                if (any == null) any = info;
                Integer state = invokePlaybackInt(config, "getPlayerState");
                if (state != null && state == 2) {
                    started = info;
                    break;
                }
            }
            return started != null ? started : any;
        } catch (Throwable ignored) {}
        return null;
    }

    private static Integer invokePlaybackInt(Object target, String name) {
        try {
            Method method = target.getClass().getMethod(name);
            Object value = method.invoke(target);
            if (value instanceof Integer) return (Integer) value;
        } catch (Throwable ignored) {}
        return null;
    }

    @SuppressWarnings("deprecation")
    private static AudioDeviceInfo fallbackConnectedOutput(AudioManager am) {
        AudioDeviceInfo[] outs;
        try {
            outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
        } catch (Throwable t) {
            return null;
        }
        if (outs == null) return null;
        boolean a2dpOn = false;
        try { a2dpOn = am.isBluetoothA2dpOn(); } catch (Throwable ignored) {}
        AudioDeviceInfo bt = null;
        AudioDeviceInfo usb = null;
        AudioDeviceInfo wired = null;
        for (int i = 0; i < outs.length; i++) {
            AudioDeviceInfo d = outs[i];
            if (d == null) continue;
            int t = d.getType();
            if (bt == null && isBluetoothOutput(t)) bt = d;
            else if (usb == null && isUsbOutput(t)) usb = d;
            else if (wired == null && isWiredOutput(t)) wired = d;
        }
        if (a2dpOn && bt != null) return bt;
        if (usb != null) return usb;
        if (wired != null) return wired;
        return null;
    }

    private static boolean isBluetoothOutput(int type) {
        return type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                || type == AudioDeviceInfo.TYPE_BLE_HEADSET
                || type == AudioDeviceInfo.TYPE_BLE_SPEAKER;
    }

    private static boolean isUsbOutput(int type) {
        return type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_USB_DEVICE;
    }

    private static boolean isWiredOutput(int type) {
        return type == AudioDeviceInfo.TYPE_WIRED_HEADSET || type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES;
    }

    private static int outputTypeOf(AudioDeviceInfo device) {
        if (device == null) return EqStore.OUTPUT_SPEAKER;
        int t = device.getType();
        if (isBluetoothOutput(t)) return EqStore.OUTPUT_BT;
        if (isUsbOutput(t)) return EqStore.OUTPUT_USB;
        if (isWiredOutput(t)) return EqStore.OUTPUT_WIRED;
        return EqStore.OUTPUT_SPEAKER;
    }

    public synchronized int getLastOpenedMediaSession() {
        return lastOpenedMediaSession;
    }

    /** Package stored when an OPEN for {@link #lastOpenedMediaSession} was accepted. */
    public synchronized void noteOpenedSessionPackage(String pkg) {
        if (pkg == null) {
            lastOpenedSessionPackage = "";
            return;
        }
        lastOpenedSessionPackage = pkg.trim();
    }

    /**
     * A close may be trusted on API 28–30 only when it names the session this process accepted
     * and the same non-empty package that opened it.
     */
    public synchronized boolean closeMatchesLastOpened(int sessionId, String pkg) {
        if (sessionId <= 0 || sessionId != lastOpenedMediaSession) return false;
        if (pkg == null || lastOpenedSessionPackage == null || lastOpenedSessionPackage.isEmpty()) return false;
        String got = pkg.trim();
        return !got.isEmpty() && got.equals(lastOpenedSessionPackage);
    }

    public synchronized void onExternalSessionOpened(int sessionId) {
        if (sessionId <= 0) return;
        openSessions.remove(Integer.valueOf(sessionId));
        openSessions.addFirst(Integer.valueOf(sessionId));
        while (openSessions.size() > 8) openSessions.removeLast();
        lastOpenedMediaSession = sessionId;
        EqStore.Settings s = EqStore.get(appCtx).getSettingsSnapshot();
        if (s.hookMode == EqStore.HOOK_DUAL || s.hookMode == EqStore.HOOK_SESSION) {
            rebuildIfNeeded(true);
            applyCurrent();
        }
    }

    public synchronized void onExternalSessionClosed(int sessionId) {
        openSessions.remove(Integer.valueOf(sessionId));
        if (sessionId == lastOpenedMediaSession) {
            lastOpenedMediaSession = openSessions.isEmpty() ? 0 : openSessions.peekFirst().intValue();
            if (lastOpenedMediaSession == 0) lastOpenedSessionPackage = "";
            EqStore.Settings s = EqStore.get(appCtx).getSettingsSnapshot();
            if (s.hookMode == EqStore.HOOK_DUAL || s.hookMode == EqStore.HOOK_SESSION) {
                rebuildIfNeeded(true);
                applyCurrent();
            }
        }
    }

    /** Foreground start failed: drop the live chain so widgets and the tile stop claiming it. */
    public synchronized void noteServiceTornDown() {
        stopVisualizer();
        releaseDsp();
        lastAutoGainDb = 0f;
        lastPeakBoostDb = 0f;
        lastMbcAmount = 0f;
        lastLoudnessBoostDb = 0f;
        updateStatus("Engine stopped", false);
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

        if (!force && ((dp != null && !dp.hasControl()) || (fallbackEq != null && !fallbackEq.hasControl()))) {
            KokerLog.w(TAG, "Lost audio effect control; rebuilding");
            force = true;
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
        // Prefer a real PostEq. If this HAL rejects it, keep DynamicsProcessing and leave PEQ on PreEq.
        if (tryCreateDynamicsProcessing(sessionId, subMode, bandCount, true, true)) {
            mbcSupported = true;
            postEqActive = true;
            return true;
        }
        if (tryCreateDynamicsProcessing(sessionId, subMode, bandCount, false, true)) {
            mbcSupported = false;
            postEqActive = true;
            return true;
        }
        if (tryCreateDynamicsProcessing(sessionId, subMode, bandCount, true, false)) {
            mbcSupported = true;
            postEqActive = false;
            return true;
        }
        if (tryCreateDynamicsProcessing(sessionId, subMode, bandCount, false, false)) {
            mbcSupported = false;
            postEqActive = false;
            return true;
        }
        mbcSupported = false;
        postEqActive = false;
        dp = null;
        return false;
    }

    private boolean tryCreateDynamicsProcessing(int sessionId, boolean subMode, int bandCount,
                                                boolean enableMbc, boolean enablePostEq) {
        try {
            DynamicsProcessing.Config.Builder builder = new DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2,
                    true,
                    bandCount,
                    enableMbc,
                    enableMbc ? 3 : 0,
                    enablePostEq,
                    enablePostEq ? POST_EQ_BANDS : 0,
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

                if (enablePostEq) {
                    float[] postCutoffs = new float[POST_EQ_BANDS];
                    fillLogPostCutoffs(postCutoffs);
                    DynamicsProcessing.Eq post = config.getPostEqByChannelIndex(ch);
                    post.setEnabled(true);
                    for (int b = 0; b < POST_EQ_BANDS; b++) {
                        DynamicsProcessing.EqBand band = post.getBand(b);
                        band.setEnabled(true);
                        band.setCutoffFrequency(postCutoffs[b]);
                        band.setGain(0f);
                    }
                }
            }

            dp = new DynamicsProcessing(0, sessionId, config);
            dp.setEnabled(true);
            return true;
        } catch (Throwable t) {
            KokerLog.w(TAG, "DynamicsProcessing init failed (bands=" + bandCount
                    + ", mbc=" + enableMbc + ", postEq=" + enablePostEq + ")", t);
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

    private static void fillLogPostCutoffs(float[] cutoffs) {
        int n = cutoffs.length;
        for (int i = 0; i < n; i++) {
            double t = (i + 1) / (double) n;
            cutoffs[i] = (float) (POST_EQ_MIN_HZ * Math.pow(POST_EQ_MAX_HZ / POST_EQ_MIN_HZ, t));
        }
        cutoffs[n - 1] = POST_EQ_MAX_HZ;
        enforceStrictCutoffs(cutoffs);
    }

    /**
     * 11 PostEq bands. Disabled (or no audible bells) stays at 0 dB. Enabled bells are bracketed
     * by the same half-bandwidth {@code computeParametricContributionDb} uses, then gaps are split
     * or merged until there are exactly 11 strictly increasing cutoffs ending at 20 kHz.
     */
    private static void buildPostEqCurve(EqStore.EqPreset p, float[] cutoffs, float[] gains) {
        fillLogPostCutoffs(cutoffs);
        for (int i = 0; i < gains.length; i++) gains[i] = 0f;
        if (p == null || !p.parametricEnabled) return;

        float[] freqs = EqStore.normalizePeqFreqs(p.peqFreqs);
        float[] peqGains = EqStore.normalizePeqGains(p.peqGains);
        float[] qs = EqStore.normalizePeqQ(p.peqQ);
        ArrayList<float[]> bells = new ArrayList<float[]>();
        for (int k = 0; k < EqStore.PEQ_BANDS; k++) {
            if (Math.abs(peqGains[k]) < 0.05f) continue;
            double fc = Math.max(POST_EQ_MIN_HZ, freqs[k]);
            double q = Math.max(0.4, qs[k]);
            double half = EqMath.peakingHalfBandwidthOctaves((float) q); // batch 6: RBJ half-gain width
            float lo = (float) Math.max(POST_EQ_MIN_HZ, fc * Math.pow(2.0, -half));
            float hi = (float) Math.min(POST_EQ_MAX_HZ, fc * Math.pow(2.0, half));
            if (hi < lo + 1f) hi = Math.min(POST_EQ_MAX_HZ, lo + 1f);
            bells.add(new float[]{lo, hi});
        }
        if (bells.isEmpty()) return;
        bells.sort((a, b) -> Float.compare(a[0], b[0]));

        ArrayList<float[]> merged = new ArrayList<float[]>();
        for (int i = 0; i < bells.size(); i++) {
            float[] bell = bells.get(i);
            if (merged.isEmpty() || bell[0] > merged.get(merged.size() - 1)[1]) {
                merged.add(new float[]{bell[0], bell[1]});
            } else {
                float[] prev = merged.get(merged.size() - 1);
                if (bell[1] > prev[1]) prev[1] = bell[1];
            }
        }

        ArrayList<PostSpan> spans = new ArrayList<PostSpan>();
        float cursor = POST_EQ_MIN_HZ;
        for (int i = 0; i < merged.size(); i++) {
            float[] bell = merged.get(i);
            float lo = Math.max(cursor, bell[0]);
            float hi = Math.min(POST_EQ_MAX_HZ, Math.max(lo + 1f, bell[1]));
            if (lo > cursor + 1f) spans.add(new PostSpan(cursor, lo, false));
            if (hi > lo) spans.add(new PostSpan(lo, hi, true));
            cursor = Math.max(cursor, hi);
            if (cursor >= POST_EQ_MAX_HZ) break;
        }
        if (cursor < POST_EQ_MAX_HZ - 0.5f) spans.add(new PostSpan(cursor, POST_EQ_MAX_HZ, false));
        if (spans.isEmpty()) spans.add(new PostSpan(POST_EQ_MIN_HZ, POST_EQ_MAX_HZ, false));
        spans.get(spans.size() - 1).hi = POST_EQ_MAX_HZ;

        while (spans.size() > POST_EQ_BANDS) {
            int narrow = narrowest(spans, true);
            if (narrow < 0) narrow = narrowest(spans, false);
            if (narrow < 0) break;
            mergeSpanIntoNeighbor(spans, narrow);
        }
        while (spans.size() < POST_EQ_BANDS) {
            int idx = widest(spans, true);
            if (idx < 0) idx = widest(spans, false);
            if (idx < 0) break;
            PostSpan span = spans.get(idx);
            float width = span.hi - span.lo;
            if (width < 2f) break;
            float mid = (float) Math.sqrt(Math.max(1f, span.lo) * span.hi);
            if (!(mid > span.lo + 0.5f && mid < span.hi - 0.5f)) mid = span.lo + width * 0.5f;
            spans.add(idx + 1, new PostSpan(mid, span.hi, span.bell));
            span.hi = mid;
        }

        int n = Math.min(POST_EQ_BANDS, spans.size());
        float prev = POST_EQ_MIN_HZ;
        boolean[] bellBand = new boolean[POST_EQ_BANDS];
        for (int i = 0; i < n; i++) {
            PostSpan span = spans.get(i);
            float hi = (i == n - 1) ? POST_EQ_MAX_HZ : span.hi;
            cutoffs[i] = hi;
            bellBand[i] = span.bell;
            prev = hi;
        }
        for (int i = n; i < POST_EQ_BANDS; i++) {
            cutoffs[i] = POST_EQ_MAX_HZ;
            bellBand[i] = false;
        }
        enforceStrictCutoffs(cutoffs);
        prev = POST_EQ_MIN_HZ;
        for (int i = 0; i < POST_EQ_BANDS; i++) {
            float hi = cutoffs[i];
            if (!bellBand[i]) {
                gains[i] = 0f;
            } else {
                float center = (float) Math.sqrt(Math.max(prev, 1f) * hi);
                gains[i] = EqStore.computeParametricContributionDb(p, center);
            }
            prev = hi;
        }
    }

    private static int widest(ArrayList<PostSpan> spans, boolean gapsOnly) {
        int idx = -1;
        float best = -1f;
        for (int i = 0; i < spans.size(); i++) {
            PostSpan span = spans.get(i);
            if (gapsOnly && span.bell) continue;
            float w = span.hi - span.lo;
            if (w > best) {
                best = w;
                idx = i;
            }
        }
        return idx;
    }

    private static int narrowest(ArrayList<PostSpan> spans, boolean gapsOnly) {
        int idx = -1;
        float best = Float.MAX_VALUE;
        for (int i = 0; i < spans.size(); i++) {
            PostSpan span = spans.get(i);
            if (gapsOnly && span.bell) continue;
            float w = span.hi - span.lo;
            if (w < best) {
                best = w;
                idx = i;
            }
        }
        return idx;
    }

    private static void mergeSpanIntoNeighbor(ArrayList<PostSpan> spans, int index) {
        PostSpan removed = spans.remove(index);
        if (spans.isEmpty()) {
            spans.add(removed);
            return;
        }
        if (index <= 0) {
            PostSpan right = spans.get(0);
            right.lo = removed.lo;
            right.bell = right.bell || removed.bell;
            return;
        }
        if (index >= spans.size()) {
            PostSpan left = spans.get(spans.size() - 1);
            left.hi = removed.hi;
            left.bell = left.bell || removed.bell;
            return;
        }
        PostSpan left = spans.get(index - 1);
        PostSpan right = spans.get(index);
        if ((left.hi - left.lo) <= (right.hi - right.lo)) {
            left.hi = removed.hi;
            left.bell = left.bell || removed.bell;
        } else {
            right.lo = removed.lo;
            right.bell = right.bell || removed.bell;
        }
    }

    private static void enforceStrictCutoffs(float[] cutoffs) {
        int n = cutoffs.length;
        for (int i = 0; i < n; i++) {
            float min = POST_EQ_MIN_HZ + (i + 1);
            float max = POST_EQ_MAX_HZ - (n - 1 - i);
            float v = cutoffs[i];
            if (v < min) v = min;
            if (v > max) v = max;
            if (i > 0 && v <= cutoffs[i - 1]) v = Math.min(max, cutoffs[i - 1] + 1f);
            cutoffs[i] = v;
        }
        cutoffs[n - 1] = POST_EQ_MAX_HZ;
    }

    private static final class PostSpan {
        float lo;
        float hi;
        boolean bell;

        PostSpan(float lo, float hi, boolean bell) {
            this.lo = lo;
            this.hi = hi;
            this.bell = bell;
        }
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
        cachedMono = s.monoAudio;
        cachedBalance = (p != null) ? (EqStore.clamp(p.balance, -100f, 100f) / 100f) : 0f;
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
        cachedMono = s.monoAudio;
        cachedBalance = EqStore.clamp(p.balance, -100f, 100f) / 100f;

        int bc = currentDpBandCount;
        float[] centers = (bc == 15)
                ? EqStore.PRO15_CENTERS
                : (p.carSubMode ? EqStore.SUB_CENTERS : EqStore.ISO_CENTERS);

        // The loudness weight is the only part of the curve that needs live Android state;
        // the arithmetic itself is pure and unit-tested in EqStore (audit P2-8).
        float loudStrength = s.autoLoudness ? computeAutoLoudnessStrength() : 0f;
        lastLoudnessBoostDb = loudStrength * 5.5f;
        float activeSpeedComp = s.carSpeedSensitiveEq ? speedCompStrength : 0f;
        float[] effective = EqStore.computeEffectiveGains(
                p, s, centers, loudStrength, soloBandIndex, soloSpan, activeSpeedComp);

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
        float speedPre = activeSpeedComp * 2.5f;
        float dynRamp = rampGainOffsetDb + sleepFadeDb;
        boolean lateNightLayer = p.nightWhisper || s.useCaseMode == EqStore.USE_MODE_LATE_NIGHT;
        float mbcAmt = EqStore.clamp(
                p.punchMbc
                        + (s.highwayBoost ? 18f : 0f)
                        + (p.analogWarmth ? 15f : 0f)
                        + (p.nightWhisper ? 38f : 0f)
                        + EqStore.useCaseModeMbcBoost(s.useCaseMode),
                0f, 100f);
        lastMbcAmount = mbcAmt;
        // Batch 3 gain budget (audible: extreme stacks get quieter, ceiling honest).
        float mbcFracBudget = mbcAmt / 100f;
        float budgetTrimDb = EqStore.gainBudgetTrimDb(maxPeak,
                p.preampDb + hwyPre + speedPre + autoCompDb,
                EqMath.mbcMakeupDb(mbcFracBudget, 2.8f, 1.4f + mbcFracBudget * 3.2f,
                        -10f - mbcFracBudget * 14f));
        float baseGainL = EqStore.clamp(p.preampDb + hwyPre + speedPre + autoCompDb + budgetTrimDb + leftBalDb + dynRamp, -48f, 15f);
        float baseGainR = EqStore.clamp(p.preampDb + hwyPre + speedPre + autoCompDb + budgetTrimDb + rightBalDb + dynRamp, -48f, 15f);

        if (dp != null) {
            try {
                dp.setEnabled(true);
                dp.setInputGainbyChannel(0, baseGainL);
                dp.setInputGainbyChannel(1, baseGainR);

                float[] postCutoffs = null;
                float[] postGains = null;
                if (postEqActive) {
                    postCutoffs = new float[POST_EQ_BANDS];
                    postGains = new float[POST_EQ_BANDS];
                    buildPostEqCurve(p, postCutoffs, postGains);
                }

                float mbcFrac = mbcAmt / 100f;
                boolean mbcOn = mbcFrac > 0.02f;

                float limFrac = Math.max(p.limiter / 100f, lateNightLayer ? 0.85f : 0f);
                // #8 Selectable Limiter Ceiling (-0.1 dB Loud, -1.0 dB Safe, -3.0 dB Studio)
                float ceilingBase = p.limiterCeilingMode == EqStore.LIM_LOUD ? -0.1f
                        : (p.limiterCeilingMode == EqStore.LIM_STUDIO ? -3.0f : -1.0f);
                float thresh = ceilingBase - limFrac * (lateNightLayer ? 4.5f : 2.2f);
                float ratio = 3.0f + limFrac * 17.0f;
                float attack = 5.0f - limFrac * 4.2f;
                float release = 110f - limFrac * 70f;

                for (int ch = 0; ch < 2; ch++) {
                    for (int b = 0; b < bc; b++) {
                        DynamicsProcessing.EqBand band = dp.getPreEqBandByChannelIndex(ch, b);
                        band.setEnabled(true);
                        float preGain = effective[b];
                        if (postEqActive) {
                            // computeEffectiveGains already folded PEQ in for the UI and fallback EQ.
                            preGain -= EqStore.computeParametricContributionDb(p, centers[b]);
                        }
                        band.setGain(preGain);
                        dp.setPreEqBandByChannelIndex(ch, b, band);
                    }
                    if (postEqActive && postCutoffs != null && postGains != null) {
                        for (int b = 0; b < POST_EQ_BANDS; b++) {
                            DynamicsProcessing.EqBand postBand = dp.getPostEqBandByChannelIndex(ch, b);
                            postBand.setEnabled(true);
                            postBand.setCutoffFrequency(postCutoffs[b]);
                            postBand.setGain(postGains[b]);
                            dp.setPostEqBandByChannelIndex(ch, b, postBand);
                        }
                    }

                    if (mbcSupported) {
                        for (int m = 0; m < 3; m++) {
                            DynamicsProcessing.MbcBand mb = dp.getMbcBandByChannelIndex(ch, m);
                            mb.setEnabled(mbcOn);
                            if (mbcOn) {
                                float mbcRatio = m == 0 ? 1.4f + mbcFrac * 3.2f
                                        : (m == 1 ? 1.25f + mbcFrac * 2.2f : 1.3f + mbcFrac * 2.4f);
                                float mbcThreshold = m == 0 ? -10f - mbcFrac * 14f
                                        : (m == 1 ? -12f - mbcFrac * 12f : -14f - mbcFrac * 12f);
                                float maxMakeup = m == 0 ? 2.8f : (m == 1 ? 2.2f : 2.0f);
                                mb.setRatio(mbcRatio);
                                mb.setThreshold(mbcThreshold);
                                // Batch 6: makeup trimmed to expected gain reduction.
                                mb.setPostGain(EqMath.mbcMakeupDb(mbcFrac, maxMakeup, mbcRatio, mbcThreshold));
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
                    lim.setPostGain(0f); // ceiling honesty: no post-limiter makeup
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
                        int mb = Math.round((mapped[b] + Math.min(baseGainL, baseGainR)) * 100f); // fallback parity: preamp/trim/budget folded in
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
                boolean useHwBass = dp != null && p.bassBoost > 5f && p.bassStyle != EqStore.BASS_TIGHT; // no limiter in fallback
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
                // Combine Virtualizer knob + 3D Stereo Width + Use-Case stage boost; temper gently when Crossfeed is active
                float cfAmt = p.crossfeedAmount > 0.5f ? p.crossfeedAmount : (p.crossfeed ? 50f : 0f);
                float widthDelta = (EqStore.clamp(p.stereoWidth, 0f, 100f) - 50f) * 0.9f; // -45..+45
                float modeVirt = EqStore.useCaseModeVirtBoost(s.useCaseMode);
                float rawVirt = EqStore.clamp(p.virtualizer + widthDelta + modeVirt, 0f, 100f);
                float effVirt = rawVirt;
                // Crossfeed only tempers a virtualizer that is already on. It must not enable one
                // on a dry signal (rawVirt <= 2).
                if (cfAmt > 1f && rawVirt > 2f) {
                    float cfBlend = cfAmt / 100f;
                    float gentle = 14f + cfBlend * 18f;
                    effVirt = rawVirt * (1f - cfBlend * 0.55f) + gentle * cfBlend * 0.55f;
                }
                boolean useVirt = dp != null && !s.monoAudio && effVirt > 2f;
                virtualizerFx.setEnabled(useVirt);
                if (useVirt) {
                    short strength = (short) Math.min(1000, Math.round(EqStore.clamp(effVirt, 0f, 100f) * 10f));
                    virtualizerFx.setStrength(strength);
                }
            } catch (Throwable t) {
                KokerLog.w(TAG, "Virtualizer apply failed", t);
            }
        }

        boolean useRev = dp != null && p.reverbMode != EqStore.REVERB_OFF;
        if (useRev) {
            if (reverbFx == null) reverbFx = createPresetReverb(activeSessionId);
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
        String engineTag = (dp != null) ? (mbcSupported ? (bandTag + "+MBC") : bandTag) : "EQ Fallback (limited)";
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
                    if (postEqActive) {
                        for (int b = 0; b < POST_EQ_BANDS; b++) {
                            DynamicsProcessing.EqBand postBand = dp.getPostEqBandByChannelIndex(ch, b);
                            postBand.setGain(0f);
                            dp.setPostEqBandByChannelIndex(ch, b, postBand);
                        }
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

    /**
     * Re-check whether live capture should be running. Used when screen/power state changes so
     * low-power mode can stop work while the screen is off and resume when it comes back.
     */
    public synchronized void refreshVisualizerCaptureState() {
        boolean wantCapture = (vizListener != null && !vizPaused) || orbBeatCaptureWanted;
        if (!wantCapture) {
            if (visualizerListening) stopVisualizer();
            return;
        }
        if (!isScreenInteractive()) {
            boolean lowPower = false;
            try { lowPower = EqStore.get(appCtx).getSettingsSnapshot().lowPowerVisuals; } catch (Throwable ignored) {}
            if (lowPower && visualizerListening) stopVisualizer();
            return; // never start capture while screen is off
        }
        if (!visualizerListening) startVisualizerIfPermitted();
    }

    public void startVisualizerIfPermitted() {
        // Callers such as applyCurrent hold EqEngine.this. Creating or releasing a Visualizer
        // while that lock is held deadlocks the native callback against the same monitor.
        if (Thread.holdsLock(this)) {
            if (!vizRestartPosted) {
                vizRestartPosted = true;
                vizHandler.post(() -> {
                    vizRestartPosted = false;
                    startVisualizerIfPermitted();
                });
            }
            return;
        }
        synchronized (this) {
            if (visualizerListening && visualizer != null && visualizerSessionId == activeSessionId) return;
            boolean wantCapture = (vizListener != null && !vizPaused) || orbBeatCaptureWanted;
            if (!wantCapture) return;
            if (!isScreenInteractive()) return; // never start capture while screen is off
            if (appCtx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                return;
            }
        }
        stopVisualizer();
        synchronized (this) {
            boolean wantCapture = (vizListener != null && !vizPaused) || orbBeatCaptureWanted;
            if (!wantCapture) return;
            if (!isScreenInteractive()) return;
            if (appCtx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                return;
            }
            if (visualizer != null) return;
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
    }

    private void processWave(byte[] raw) {
        if (raw == null || raw.length == 0) return;
        int n = waveBuf.length;
        float step = (float) raw.length / n;
        float peak = 0f;
        float sumSq = 0f;
        int count = raw.length;
        // The capture is one mono 8-bit stream. Odd/even indexes are not left/right.
        for (int i = 0; i < count; i++) {
            float s = ((raw[i] & 0xFF) - 128) / 128f;
            sumSq += s * s;
            float a = Math.abs(s);
            if (a > peak) peak = a;
        }
        for (int i = 0; i < n; i++) {
            int idx = Math.min(raw.length - 1, (int) (i * step));
            waveBuf[i] = ((raw[idx] & 0xFF) - 128) / 128f;
        }

        float rms = (float) Math.sqrt(sumSq / Math.max(1, count));
        float bal = cachedMono ? 0f : cachedBalance;
        float scaleL = bal > 0f ? (1f - bal * 0.85f) : 1f;
        float scaleR = bal < 0f ? (1f + bal * 0.85f) : 1f;

        float targetL = Math.min(1f, (rms * 1.8f + peak * 0.45f) * scaleL);
        float targetR = Math.min(1f, (rms * 1.8f + peak * 0.45f) * scaleR);

        smoothVuL = targetL > smoothVuL ? smoothVuL * 0.4f + targetL * 0.6f : smoothVuL * 0.82f + targetL * 0.18f;
        smoothVuR = targetR > smoothVuR ? smoothVuR * 0.4f + targetR * 0.6f : smoothVuR * 0.82f + targetR * 0.18f;

        lastPeakDbfs = peak > 0.001f ? (float) (20.0 * Math.log10(peak)) : -60f;
        boolean clipping = peak > 0.94f;
        long nowMs = SystemClock.elapsedRealtime();
        boolean staleClip = false;
        synchronized (clipLock) {
            if (clipping) {
                lastClipSeenMs = nowMs;
                if (nowMs - lastClipIncrementMs > 500L) {
                    lastClipIncrementMs = nowMs;
                    // Saturate instead of growing without bound during a long loud passage.
                    clipCount = Math.min(clipCount + 1, MAX_CLIP_COUNT);
                }
            } else if (clipCount > 0 && nowMs - lastClipSeenMs > 10_000L) {
                staleClip = true;
            }
        }
        if (staleClip) {
            // A single loud moment must not leave the red "CLIPS (Tap Trim)" warning up
            // forever. Once the signal has been clean for 10s, retire the stale count.
            resetClipCount();
        }
        VisualizerListener l = vizListener;
        if (l != null && !vizPaused) l.onAudioData(smoothBars, waveBuf, smoothVuL, smoothVuR, clipping, smoothBassEnergy);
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
        // Orb beat capture still updates smoothBassEnergy above; hidden panels must not redraw.
        if (l != null && !vizPaused) l.onAudioData(smoothBars, waveBuf, smoothVuL, smoothVuR, false, smoothBassEnergy);
    }

    public void stopVisualizer() {
        final Visualizer toRelease;
        synchronized (this) {
            visualizerListening = false;
            visualizerSessionId = -1;
            smoothBassEnergy = 0f;
            smoothVuL = 0f;
            smoothVuR = 0f;
            toRelease = visualizer;
            visualizer = null;
        }
        if (toRelease == null) return;
        if (Thread.holdsLock(this)) {
            vizHandler.post(() -> releaseVisualizerNative(toRelease));
        } else {
            releaseVisualizerNative(toRelease);
        }
    }

    private static void releaseVisualizerNative(Visualizer v) {
        try { v.setEnabled(false); } catch (Throwable ignored) {}
        try { v.release(); } catch (Throwable ignored) {}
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
        postEqActive = false;
    }

    private PresetReverb createPresetReverb(int sessionId) {
        PresetReverb created = openPresetReverb(sessionId);
        if (created != null && sessionId > 0 && isAuxiliaryReverb(created)) {
            releaseReverbQuiet(created);
            created = null;
        }
        if (created == null && sessionId > 0) {
            created = openPresetReverb(0);
            if (created != null && isAuxiliaryReverb(created)) {
                releaseReverbQuiet(created);
                created = null;
            }
        }
        return created;
    }

    private PresetReverb openPresetReverb(int sessionId) {
        try {
            return new PresetReverb(0, sessionId);
        } catch (Throwable t) {
            KokerLog.w(TAG, "PresetReverb unavailable for session " + sessionId, t);
            return null;
        }
    }

    private static boolean isAuxiliaryReverb(PresetReverb fx) {
        try {
            AudioEffect.Descriptor descriptor = fx.getDescriptor();
            if (descriptor == null || descriptor.connectMode == null) return false;
            return descriptor.connectMode.toLowerCase(Locale.US).contains("aux");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void releaseReverbQuiet(PresetReverb fx) {
        try { fx.setEnabled(false); } catch (Throwable ignored) {}
        try { fx.release(); } catch (Throwable ignored) {}
    }

    private void updateStatus(String text, boolean active) {
        this.statusText = text;
        this.engineActive = active;
        StatusListener l = statusListener;
        if (l != null) l.onStatusChanged(text, active);
    }
}
