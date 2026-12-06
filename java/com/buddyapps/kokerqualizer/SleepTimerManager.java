package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.util.Locale;

/**
 * Sleep Timer (#32): Supports 15m / 30m / 60m / End of Track countdown
 * with smooth 5-second DSP fade-out before triggering Stop All & Exit!
 *
 * Audit P0-3: the deadline is persisted, so process death no longer silently cancels a
 * running timer, and the fade only re-applies the DSP chain when the attenuation has
 * actually moved instead of on every tick.
 */
public class SleepTimerManager {
    public interface Listener {
        void onSleepTimerChanged();
    }

    private static final String PREFS = "kokerqualizer_sleep_prefs";
    private static final String KEY_DEADLINE = "deadline_ms";
    private static final String KEY_TRACK_END = "stop_after_track";

    /** Only re-apply the effect chain when the fade moved by at least this much. */
    private static final float FADE_STEP_DB = 1.0f;

    private static SleepTimerManager instance;
    private final Context appCtx;
    private final Handler handler = new Handler(Looper.getMainLooper());

    // Read from the WebView bridge thread as well as the main thread.
    private volatile long endTimeMs = 0L;
    private volatile boolean stopAfterCurrentTrack = false;
    private volatile Listener listener;
    private volatile String statusLabel = "⏰ Sleep";
    private volatile float appliedFadeDb = 0f;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (endTimeMs <= 0L) return;
            long remMs = endTimeMs - System.currentTimeMillis();
            if (remMs <= 0L) {
                endTimeMs = 0L;
                stopAfterCurrentTrack = false;
                appliedFadeDb = 0f;
                EqEngine.get(appCtx).setSleepFadeDb(0f);
                persist();
                updateStatusLabel();
                notifyListener();
                EqService.shutdownAppAndMusic(appCtx);
                return;
            }
            if (remMs <= 5000L) {
                // Smooth 5-second fade-out right before sleep shutdown. Each step that
                // crosses FADE_STEP_DB re-applies the chain; the rest are skipped.
                float targetDb = -(1f - (remMs / 5000f)) * 32f;
                if (Math.abs(targetDb - appliedFadeDb) >= FADE_STEP_DB) {
                    appliedFadeDb = targetDb;
                    EqEngine.get(appCtx).setSleepFadeDb(targetDb);
                    EqEngine.get(appCtx).applyCurrent();
                }
                updateStatusLabel();
                notifyListener();
                handler.postDelayed(this, 200);
            } else {
                updateStatusLabel();
                notifyListener();
                handler.postDelayed(this, 1000);
            }
        }
    };

    public static synchronized SleepTimerManager get(Context ctx) {
        if (instance == null) instance = new SleepTimerManager(ctx.getApplicationContext());
        return instance;
    }

    private SleepTimerManager(Context ctx) {
        this.appCtx = ctx;
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public boolean isActive() {
        return endTimeMs > 0L || stopAfterCurrentTrack;
    }

    public boolean isStopAfterTrack() {
        return stopAfterCurrentTrack;
    }

    public void startMinutes(int minutes) {
        cancel();
        if (minutes <= 0) return;
        endTimeMs = System.currentTimeMillis() + minutes * 60_000L;
        appliedFadeDb = 0f;
        persist();
        updateStatusLabel();
        handler.post(tick);
        notifyListener();
    }

    public void setStopAfterCurrentTrack() {
        cancel();
        stopAfterCurrentTrack = true;
        persist();
        updateStatusLabel();
        notifyListener();
    }

    public void cancel() {
        cancelSilent();
        EqEngine.get(appCtx).applyCurrent();
    }

    public void cancelSilent() {
        handler.removeCallbacks(tick);
        endTimeMs = 0L;
        stopAfterCurrentTrack = false;
        appliedFadeDb = 0f;
        EqEngine.get(appCtx).setSleepFadeDb(0f);
        persist();
        updateStatusLabel();
        notifyListener();
    }

    /**
     * Re-arm a countdown that was running when the process died. Called by EqService on
     * start, so a timer started before an OEM cleanup keeps counting after the restart.
     */
    public void restorePendingTimer() {
        if (isActive()) return;
        SharedPreferences p = prefs();
        long deadline = p.getLong(KEY_DEADLINE, 0L);
        boolean trackEnd = p.getBoolean(KEY_TRACK_END, false);
        if (deadline > 0L) {
            if (deadline <= System.currentTimeMillis()) {
                // Expired while nothing was running: clear persisted state and any stale fade.
                EqEngine engine = EqEngine.get(appCtx);
                boolean hadFade = appliedFadeDb != 0f || engine.getSleepFadeDb() != 0f;
                cancelSilent();
                if (hadFade && engine.isEngineActive()) {
                    engine.applyCurrent();
                }
                return;
            }
            endTimeMs = deadline;
            stopAfterCurrentTrack = false;
            appliedFadeDb = EqEngine.get(appCtx).getSleepFadeDb();
            updateStatusLabel();
            handler.removeCallbacks(tick);
            handler.post(tick);
            notifyListener();
        } else if (trackEnd) {
            stopAfterCurrentTrack = true;
            updateStatusLabel();
            notifyListener();
        }
    }

    /**
     * Called when an in-app track finishes (possibly from the WebView bridge thread).
     * Returns true if Sleep Timer handled shutdown. All teardown work is moved to the
     * main thread because it touches services, notifications and Activity UI.
     */
    public boolean onTrackFinished() {
        if (!stopAfterCurrentTrack) return false;
        stopAfterCurrentTrack = false;
        endTimeMs = 0L;
        handler.removeCallbacks(tick);
        appliedFadeDb = 0f;
        EqEngine.get(appCtx).setSleepFadeDb(0f);
        persist();
        updateStatusLabel();
        notifyListener();
        handler.post(() -> EqService.shutdownAppAndMusic(appCtx));
        return true;
    }

    public String getStatusLabel() {
        return statusLabel;
    }

    private SharedPreferences prefs() {
        return appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private void persist() {
        try {
            prefs().edit()
                    .putLong(KEY_DEADLINE, endTimeMs)
                    .putBoolean(KEY_TRACK_END, stopAfterCurrentTrack)
                    .apply();
        } catch (Throwable t) {
            KokerLog.w("SleepTimer", "timer state could not be persisted", t);
        }
    }

    private void updateStatusLabel() {
        if (stopAfterCurrentTrack) {
            statusLabel = "⏰ Track End";
            return;
        }
        if (endTimeMs <= 0L) {
            statusLabel = "⏰ Sleep";
            return;
        }
        long remSec = Math.max(0L, (endTimeMs - System.currentTimeMillis()) / 1000L);
        long mins = remSec / 60L;
        long secs = remSec % 60L;
        statusLabel = mins >= 1
                ? String.format(Locale.US, "⏰ %d:%02d", mins, secs)
                : String.format(Locale.US, "⏰ %ds", secs);
    }

    private void notifyListener() {
        Listener l = listener;
        if (l != null) handler.post(l::onSleepTimerChanged);
    }
}
