package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * Hand-wave gesture controller using the proximity sensor (no extra permission).
 *
 * <p>Standard proximity sensors report only near/far, not left/right direction. We map
 * gestures as:
 * <ul>
 *   <li>One short wave (near → far) = next track (when {@link #setSkipEnabled} is on)</li>
 *   <li>Two short waves within {@link #DOUBLE_WAVE_WINDOW_MS} = previous track (when skip is on)</li>
 *   <li>Cover &amp; hold for {@link #HOLD_PLAY_PAUSE_MS} = play / pause (when {@link #setHoldEnabled} is on)</li>
 * </ul>
 *
 * <p>Both modes are default-off and the sensor only runs while explicitly started.
 */
public final class WaveGestureController implements SensorEventListener {

    public interface Listener {
        void onWaveNext();
        void onWavePrevious();
        default void onWaveHoldPlayPause() {}
    }

    static final long WAVE_MAX_MS = 850L;            // near->far must complete within this for a wave
    static final long HOLD_PLAY_PAUSE_MS = 900L;     // steady cover triggers play/pause
    static final long DOUBLE_WAVE_WINDOW_MS = 1200L; // second wave confirms "previous"
    private static final long COOLDOWN_MS = 900L;

    private final Context appCtx;
    private final SensorManager sensorManager;
    private final Sensor proximity;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Listener listener;

    private boolean skipEnabled = true;
    private boolean holdEnabled = false;
    private boolean registered = false;
    private boolean near = false;
    private boolean holdTriggered = false;
    private long nearAtMs = 0L;
    private long lastWaveAtMs = 0L;
    private int pendingWaveCount = 0;
    private long lastActionMs = 0L;

    private final Runnable confirmWave = new Runnable() {
        @Override
        public void run() {
            final int count;
            final Listener listener;
            synchronized (WaveGestureController.this) {
                count = pendingWaveCount;
                pendingWaveCount = 0;
                listener = WaveGestureController.this.listener;
                if (!skipEnabled || count <= 0 || listener == null) return;
                long now = SystemClock.elapsedRealtime();
                if (lastActionMs > 0L && now - lastActionMs < COOLDOWN_MS) return;
                lastActionMs = now;
            }
            try {
                if (count >= 2) listener.onWavePrevious();
                else listener.onWaveNext();
            } catch (Throwable t) {
                KokerLog.w("WaveGesture", "wave listener failed", t);
            }
        }
    };

    private final Runnable confirmHold = new Runnable() {
        @Override
        public void run() {
            final Listener l;
            synchronized (WaveGestureController.this) {
                if (!registered || !near || !holdEnabled || holdTriggered || listener == null) return;
                long now = SystemClock.elapsedRealtime();
                if (lastActionMs > 0L && now - lastActionMs < COOLDOWN_MS) return;
                holdTriggered = true;
                pendingWaveCount = 0;
                handler.removeCallbacks(confirmWave);
                lastActionMs = now;
                l = listener;
            }
            try {
                l.onWaveHoldPlayPause();
            } catch (Throwable t) {
                KokerLog.w("WaveGesture", "wave hold listener failed", t);
            }
        }
    };

    public WaveGestureController(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
        SensorManager sm = (SensorManager) appCtx.getSystemService(Context.SENSOR_SERVICE);
        this.sensorManager = sm;
        this.proximity = sm != null ? sm.getDefaultSensor(Sensor.TYPE_PROXIMITY) : null;
    }

    public boolean isAvailable() {
        return proximity != null;
    }

    public synchronized void setListener(Listener l) {
        this.listener = l;
    }

    public synchronized void setSkipEnabled(boolean enabled) {
        this.skipEnabled = enabled;
        if (!enabled) {
            pendingWaveCount = 0;
            handler.removeCallbacks(confirmWave);
        }
    }

    public synchronized void setHoldEnabled(boolean enabled) {
        this.holdEnabled = enabled;
        if (!enabled) {
            handler.removeCallbacks(confirmHold);
        }
    }

    public synchronized void start() {
        if (registered || proximity == null || sensorManager == null) return;
        try {
            registered = sensorManager.registerListener(this, proximity, SensorManager.SENSOR_DELAY_UI);
        } catch (Throwable t) {
            KokerLog.w("WaveGesture", "registerListener failed", t);
            registered = false;
        }
    }

    public synchronized void stop() {
        if (!registered || sensorManager == null) return;
        try {
            sensorManager.unregisterListener(this);
        } catch (Throwable t) {
            KokerLog.w("WaveGesture", "unregisterListener failed", t);
        }
        registered = false;
        near = false;
        holdTriggered = false;
        nearAtMs = 0L;
        pendingWaveCount = 0;
        handler.removeCallbacks(confirmWave);
        handler.removeCallbacks(confirmHold);
    }

    public synchronized boolean isRunning() {
        return registered;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event == null || event.values == null || event.values.length == 0) return;
        float value = event.values[0];
        float max = proximity != null ? proximity.getMaximumRange() : 5f;
        boolean nowNear = value < Math.min(max, 5f) && value < (max * 0.5f + 0.1f);
        long now = SystemClock.elapsedRealtime();

        synchronized (this) {
            if (nowNear && !near) {
                near = true;
                holdTriggered = false;
                nearAtMs = now;
                if (holdEnabled) {
                    handler.removeCallbacks(confirmHold);
                    handler.postDelayed(confirmHold, HOLD_PLAY_PAUSE_MS);
                }
                return;
            }
            if (!nowNear && near) {
                near = false;
                handler.removeCallbacks(confirmHold);
                long held = now - nearAtMs;
                boolean wasHold = holdTriggered;
                holdTriggered = false;
                if (!wasHold && skipEnabled && held >= 30L && held <= WAVE_MAX_MS) {
                    onWaveDetected(now);
                }
            }
        }
    }

    private void onWaveDetected(long now) {
        if (lastActionMs > 0L && now - lastActionMs < COOLDOWN_MS) return;
        // If a previous wave is waiting, promote or keep double-wave (previous).
        if (pendingWaveCount >= 1 && (now - lastWaveAtMs) <= DOUBLE_WAVE_WINDOW_MS) {
            pendingWaveCount = 2;
            lastWaveAtMs = now;
            handler.removeCallbacks(confirmWave);
            // Confirm quickly; don't wait whole window.
            handler.postDelayed(confirmWave, 180L);
            return;
        }
        pendingWaveCount = 1;
        lastWaveAtMs = now;
        handler.removeCallbacks(confirmWave);
        handler.postDelayed(confirmWave, DOUBLE_WAVE_WINDOW_MS);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // no-op
    }
}
