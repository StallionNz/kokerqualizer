package com.buddyapps.kokerqualizer;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;
import android.speech.tts.TextToSpeech;

import java.util.Locale;

/**
 * Car Mode companion helper:
 * - #28 Voice-Announced Preset Changes (TTS)
 * - #31 GPS Speed-Linked Highway Boost (auto-engages >= 70 km/h, eases off <= 20 km/h)
 */
public class CarExtrasHelper {
    private static final String TAG = "CarExtrasHelper";

    public interface SpeedCallback {
        void onSpeedUpdated(float kmh, boolean autoEngagedHighway);
    }

    private final Context appCtx;
    private final Object ttsLock = new Object();
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private int ttsGen = 0;
    private String pendingUtterance = null;

    private LocationManager locMgr;
    private LocationListener locListener;
    private SpeedCallback speedCallback;
    private boolean gpsActive = false;
    private int gpsSessionGen = 0;
    private float lastSpeedKmh = -1f;
    private boolean autoEngagedHwy = false;
    private float lastAppliedSpeedStrength = 0f;

    public CarExtrasHelper(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
    }

    public void initTts() {
        final int gen;
        synchronized (ttsLock) {
            if (tts != null) return;
            gen = ++ttsGen;
            ttsReady = false;
        }
        final boolean[] callbackBeforeAssign = new boolean[]{false};
        final int[] earlyStatus = new int[]{-1};
        TextToSpeech created;
        try {
            created = new TextToSpeech(appCtx, status -> {
                TextToSpeech assigned;
                synchronized (ttsLock) {
                    if (gen != ttsGen) return;
                    if (tts == null) {
                        callbackBeforeAssign[0] = true;
                        earlyStatus[0] = status;
                        return;
                    }
                    assigned = tts;
                }
                handleTtsInitResult(gen, assigned, status);
            });
        } catch (Throwable t) {
            KokerLog.w(TAG, "TTS creation failed", t);
            synchronized (ttsLock) {
                if (gen == ttsGen) {
                    tts = null;
                    ttsReady = false;
                    pendingUtterance = null;
                }
            }
            return;
        }

        boolean runEarly;
        int statusToHandle;
        synchronized (ttsLock) {
            if (gen != ttsGen) {
                try { created.shutdown(); } catch (Throwable ignored) {}
                return;
            }
            tts = created;
            runEarly = callbackBeforeAssign[0];
            statusToHandle = earlyStatus[0];
        }
        if (runEarly) {
            handleTtsInitResult(gen, created, statusToHandle);
        }
    }

    private void handleTtsInitResult(int gen, TextToSpeech engineRef, int status) {
        String queued = null;
        if (status == TextToSpeech.SUCCESS && engineRef != null) {
            try {
                int res = engineRef.setLanguage(Locale.US);
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    engineRef.setLanguage(Locale.getDefault());
                }
            } catch (Throwable t) {
                KokerLog.w(TAG, "TTS setLanguage failed", t);
            }
            synchronized (ttsLock) {
                if (gen != ttsGen || tts != engineRef) return;
                ttsReady = true;
                queued = pendingUtterance;
                pendingUtterance = null;
            }
            if (queued != null && !queued.isEmpty()
                    && EqStore.get(appCtx).getSettingsSnapshot().carVoiceAnnounce) {
                speakNow(engineRef, queued);
            }
        } else {
            KokerLog.w(TAG, "TTS init failed (status=" + status + ")", null);
            synchronized (ttsLock) {
                if (gen == ttsGen && tts == engineRef) {
                    tts = null;
                    ttsReady = false;
                    pendingUtterance = null;
                }
            }
            if (engineRef != null) {
                try { engineRef.shutdown(); } catch (Throwable ignored) {}
            }
        }
    }

    private void speakNow(TextToSpeech engineRef, String text) {
        if (engineRef == null || text == null || text.isEmpty()) return;
        try {
            engineRef.speak(text, TextToSpeech.QUEUE_FLUSH, null, "koker_preset");
        } catch (Throwable t) {
            KokerLog.w(TAG, "TTS speak failed", t);
        }
    }

    public void announcePreset(String presetName) {
        if (!EqStore.get(appCtx).getSettingsSnapshot().carVoiceAnnounce) return;
        if (presetName == null) return;
        String clean = presetName.trim();
        if (clean.isEmpty()) return;
        TextToSpeech readyRef = null;
        boolean needInit = false;
        synchronized (ttsLock) {
            if (tts == null) {
                pendingUtterance = clean;
                needInit = true;
            } else if (!ttsReady) {
                pendingUtterance = clean;
            } else {
                readyRef = tts;
            }
        }
        if (needInit) {
            initTts();
        } else if (readyRef != null) {
            speakNow(readyRef, clean);
        }
    }

    public boolean hasLocationPermission() {
        return appCtx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public float getLastSpeedKmh() {
        return lastSpeedKmh;
    }

    public boolean isGpsActive() {
        return gpsActive;
    }

    public boolean isGpsRunning() {
        return gpsActive;
    }

    public boolean startGpsSpeed(SpeedCallback cb) {
        if (!hasLocationPermission()) return false;
        if (gpsActive) {
            speedCallback = cb;
            return true;
        }
        try {
            locMgr = (LocationManager) appCtx.getSystemService(Context.LOCATION_SERVICE);
            if (locMgr == null || !locMgr.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                gpsActive = false;
                return false;
            }
            final int gen = ++gpsSessionGen;
            speedCallback = cb;
            locListener = new LocationListener() {
                @Override
                public void onLocationChanged(Location loc) {
                    if (!gpsActive || gen != gpsSessionGen || loc == null) return;
                    float kmh = loc.hasSpeed() ? (loc.getSpeed() * 3.6f) : 0f;
                    lastSpeedKmh = Math.max(0f, kmh);
                    EqStore store = EqStore.get(appCtx);
                    EqStore.Settings s = store.getSettingsSnapshot();
                    if (s.carGpsHighway) {
                        if (kmh >= 70f && !s.highwayBoost) {
                            store.updateSettings(st -> st.highwayBoost = true);
                            autoEngagedHwy = true;
                            EqService.startOrRefresh(appCtx);
                        } else if (kmh <= 20f && autoEngagedHwy && s.highwayBoost) {
                            store.updateSettings(st -> st.highwayBoost = false);
                            autoEngagedHwy = false;
                            EqService.startOrRefresh(appCtx);
                        }
                    }
                    if (s.carSpeedSensitiveEq) {
                        float strength = EqStore.computeSpeedCompStrength(lastSpeedKmh);
                        if (Math.abs(strength - lastAppliedSpeedStrength) >= 0.08f
                                || (strength == 0f && lastAppliedSpeedStrength > 0f)) {
                            lastAppliedSpeedStrength = strength;
                            EqEngine eng = EqEngine.get(appCtx);
                            eng.setSpeedCompStrength(strength);
                            if (eng.isEngineActive()) eng.applyCurrent();
                        }
                    } else if (lastAppliedSpeedStrength > 0f) {
                        clearSpeedComp();
                    }
                    SpeedCallback activeCb = speedCallback;
                    if (activeCb != null) activeCb.onSpeedUpdated(lastSpeedKmh, autoEngagedHwy);
                }

                @SuppressWarnings("deprecation")
                @Override
                public void onStatusChanged(String provider, int status, Bundle extras) {}

                @Override
                public void onProviderEnabled(String provider) {}

                @Override
                public void onProviderDisabled(String provider) {
                    if (!gpsActive || gen != gpsSessionGen) return;
                    if (LocationManager.GPS_PROVIDER.equals(provider)) {
                        lastSpeedKmh = -1f;
                        SpeedCallback activeCb = speedCallback;
                        if (activeCb != null) activeCb.onSpeedUpdated(-1f, autoEngagedHwy);
                    }
                }
            };
            if (appCtx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    != PackageManager.PERMISSION_GRANTED) {
                gpsActive = false;
                locListener = null;
                speedCallback = null;
                return false;
            }
            locMgr.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2500L, 5f, locListener, Looper.getMainLooper());
            gpsActive = true;
            return true;
        } catch (Throwable t) {
            KokerLog.w(TAG, "failed to start GPS speed tracking", t);
            gpsActive = false;
            locListener = null;
            speedCallback = null;
            return false;
        }
    }

    public void clearAutoHighwayBoost() {
        if (!autoEngagedHwy) return;
        autoEngagedHwy = false;
        try {
            EqStore store = EqStore.get(appCtx);
            if (store.getSettingsSnapshot().highwayBoost) {
                store.updateSettings(st -> st.highwayBoost = false);
                EqEngine eng = EqEngine.get(appCtx);
                if (eng.isEngineActive()) eng.applyCurrent();
                EqService.startOrRefresh(appCtx);
            }
        } catch (Throwable t) {
            KokerLog.w(TAG, "failed to revert auto-engaged highway boost", t);
        }
    }

    public void stopGpsSpeed() {
        gpsSessionGen++;
        gpsActive = false;
        speedCallback = null;
        if (locMgr != null && locListener != null) {
            try { locMgr.removeUpdates(locListener); } catch (Throwable t) {
                KokerLog.w(TAG, "failed to remove GPS updates", t);
            }
        }
        locListener = null;
        lastSpeedKmh = -1f;
        clearAutoHighwayBoost();
        clearSpeedComp();
    }

    public void clearSpeedComp() {
        boolean hadComp = lastAppliedSpeedStrength > 0f;
        lastAppliedSpeedStrength = 0f;
        try {
            EqEngine eng = EqEngine.get(appCtx);
            if (hadComp || eng.getSpeedCompStrength() > 0f) {
                eng.setSpeedCompStrength(0f);
                if (eng.isEngineActive()) eng.applyCurrent();
            }
        } catch (Throwable t) {
            KokerLog.w(TAG, "failed to clear speed-sensitive EQ", t);
        }
    }

    public void release() {
        stopGpsSpeed();
        TextToSpeech toRelease;
        synchronized (ttsLock) {
            ttsGen++;
            ttsReady = false;
            pendingUtterance = null;
            toRelease = tts;
            tts = null;
        }
        if (toRelease != null) {
            try { toRelease.stop(); } catch (Throwable ignored) {}
            try { toRelease.shutdown(); } catch (Throwable ignored) {}
        }
    }
}
