package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.Locale;

/**
 * Sleep Timer (#32): Supports 15m / 30m / 60m / End of Track countdown
 * with smooth 5-second DSP fade-out before triggering Stop All & Exit!
 */
public class SleepTimerManager {
    public interface Listener {
        void onSleepTimerChanged();
    }

    private static SleepTimerManager instance;
    private final Context appCtx;
    private final Handler handler = new Handler(Looper.getMainLooper());

    // Read from the WebView bridge thread as well as the main thread.
    private volatile long endTimeMs = 0L;
    private volatile boolean stopAfterCurrentTrack = false;
    private volatile Listener listener;
    private volatile String statusLabel = "⏰ Sleep";

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (endTimeMs <= 0L) return;
            long remMs = endTimeMs - System.currentTimeMillis();
            if (remMs <= 0L) {
                endTimeMs = 0L;
                stopAfterCurrentTrack = false;
                EqEngine.get(appCtx).setSleepFadeDb(0f);
                updateStatusLabel();
                notifyListener();
                EqService.shutdownAppAndMusic(appCtx);
                return;
            }
            // Smooth 5-second fade-out right before sleep shutdown
            if (remMs <= 5000L) {
                float frac = 1f - (remMs / 5000f); // 0 -> 1
                EqEngine.get(appCtx).setSleepFadeDb(-frac * 32f);
                EqEngine.get(appCtx).applyCurrent();
                updateStatusLabel();
                notifyListener();
                handler.postDelayed(this, 250);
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
        updateStatusLabel();
        handler.post(tick);
        notifyListener();
    }

    public void setStopAfterCurrentTrack() {
        cancel();
        stopAfterCurrentTrack = true;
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
        EqEngine.get(appCtx).setSleepFadeDb(0f);
        updateStatusLabel();
        notifyListener();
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
        EqEngine.get(appCtx).setSleepFadeDb(0f);
        updateStatusLabel();
        notifyListener();
        handler.post(() -> EqService.shutdownAppAndMusic(appCtx));
        return true;
    }

    public String getStatusLabel() {
        return statusLabel;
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
