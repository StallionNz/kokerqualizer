package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;

/**
 * Shake-to-skip gesture controller using the accelerometer (no extra permission).
 *
 * <p>Requires two distinct acceleration impulses above {@link #SHAKE_DELTA_G} within
 * {@link #SHAKE_WINDOW_MS} (spaced at least {@link #PEAK_SPACING_MS} apart) so normal road
 * bumps do not accidentally skip tracks while a deliberate quick shake triggers immediately.
 * Default-off and only registered while the activity is on screen.
 */
public final class ShakeGestureController implements SensorEventListener {

    public interface Listener {
        void onShakeSkip();
    }

    static final float SHAKE_DELTA_G = 1.35f;
    static final long PEAK_SPACING_MS = 120L;
    static final long SHAKE_WINDOW_MS = 700L;
    private static final long COOLDOWN_MS = 1600L;
    private static final float GRAVITY_MS2 = 9.80665f;

    private final SensorManager sensorManager;
    private final Sensor accelerometer;
    private Listener listener;

    private boolean registered = false;
    private int peakCount = 0;
    private long lastPeakMs = 0L;
    private long lastActionMs = 0L;

    public ShakeGestureController(Context ctx) {
        SensorManager sm = (SensorManager) ctx.getApplicationContext()
                .getSystemService(Context.SENSOR_SERVICE);
        this.sensorManager = sm;
        this.accelerometer = sm != null ? sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) : null;
    }

    /** Pure linear-acceleration delta from 1g in units of g; safe against NaN/Infinity. */
    public static float linearGravityDeltaG(float ax, float ay, float az) {
        if (!Float.isFinite(ax) || !Float.isFinite(ay) || !Float.isFinite(az)) return 0f;
        double magG = Math.sqrt((double) ax * ax + (double) ay * ay + (double) az * az) / GRAVITY_MS2;
        if (!Double.isFinite(magG)) return 0f;
        return (float) Math.abs(magG - 1.0);
    }

    public boolean isAvailable() {
        return accelerometer != null;
    }

    public synchronized void setListener(Listener l) {
        this.listener = l;
    }

    public synchronized void start() {
        if (registered || accelerometer == null || sensorManager == null) return;
        try {
            registered = sensorManager.registerListener(
                    this, accelerometer, SensorManager.SENSOR_DELAY_UI);
        } catch (Throwable t) {
            KokerLog.w("ShakeGesture", "registerListener failed", t);
            registered = false;
        }
    }

    public synchronized void stop() {
        if (!registered || sensorManager == null) return;
        try {
            sensorManager.unregisterListener(this);
        } catch (Throwable t) {
            KokerLog.w("ShakeGesture", "unregisterListener failed", t);
        }
        registered = false;
        peakCount = 0;
        lastPeakMs = 0L;
    }

    public synchronized boolean isRunning() {
        return registered;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event == null || event.values == null || event.values.length < 3) return;
        float deltaG = linearGravityDeltaG(event.values[0], event.values[1], event.values[2]);
        if (deltaG < SHAKE_DELTA_G) return;

        long now = SystemClock.elapsedRealtime();
        Listener toFire = null;
        synchronized (this) {
            if (lastActionMs > 0L && now - lastActionMs < COOLDOWN_MS) return;
            if (lastPeakMs > 0L && (now - lastPeakMs) < PEAK_SPACING_MS) return;
            if (lastPeakMs == 0L || (now - lastPeakMs) > SHAKE_WINDOW_MS) {
                peakCount = 1;
                lastPeakMs = now;
                return;
            }
            peakCount++;
            lastPeakMs = now;
            if (peakCount >= 2) {
                peakCount = 0;
                lastPeakMs = 0L;
                lastActionMs = now;
                toFire = listener;
            }
        }
        if (toFire != null) {
            try {
                toFire.onShakeSkip();
            } catch (Throwable t) {
                KokerLog.w("ShakeGesture", "shake listener failed", t);
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // no-op
    }
}
