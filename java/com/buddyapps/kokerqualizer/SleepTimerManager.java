package com.buddyapps.kokerqualizer;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.lang.reflect.Field;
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
    private final Object timerLock = new Object();

    // Read from the WebView bridge thread as well as the main thread.
    private volatile long endTimeMs = 0L;
    private volatile boolean stopAfterCurrentTrack = false;
    private volatile Listener listener;
    private volatile String statusLabel = "⏰ Sleep";
    private volatile float appliedFadeDb = 0f;
    private boolean localFadeWarned = false;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            long remMs;
            boolean expired = false;
            synchronized (timerLock) {
                if (endTimeMs <= 0L) return;
                remMs = endTimeMs - System.currentTimeMillis();
                if (remMs <= 0L) {
                    endTimeMs = 0L;
                    stopAfterCurrentTrack = false;
                    appliedFadeDb = 0f;
                    expired = true;
                }
            }
            if (expired) {
                cancelExpireAlarm();
                persistClearSync();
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
                    EqEngine engine = EqEngine.get(appCtx);
                    engine.setSleepFadeDb(targetDb);
                    engine.applyCurrent();
                    if (!engine.isDynamicsProcessingActive()) {
                        setLocalPlayerLinearGain((float) Math.pow(10.0, targetDb / 20.0));
                    } else {
                        setLocalPlayerLinearGain(1f);
                    }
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
        synchronized (timerLock) {
            endTimeMs = System.currentTimeMillis() + minutes * 60_000L;
            stopAfterCurrentTrack = false;
            appliedFadeDb = 0f;
        }
        persistArmed();
        scheduleExpireAlarm();
        updateStatusLabel();
        handler.post(tick);
        notifyListener();
    }

    public void setStopAfterCurrentTrack() {
        cancel();
        synchronized (timerLock) {
            stopAfterCurrentTrack = true;
            endTimeMs = 0L;
        }
        persistArmed();
        updateStatusLabel();
        notifyListener();
    }

    public void cancel() {
        cancelSilent();
        EqEngine.get(appCtx).applyCurrent();
    }

    public void cancelSilent() {
        synchronized (timerLock) {
            handler.removeCallbacks(tick);
            endTimeMs = 0L;
            stopAfterCurrentTrack = false;
            appliedFadeDb = 0f;
        }
        cancelExpireAlarm();
        EqEngine.get(appCtx).setSleepFadeDb(0f);
        setLocalPlayerLinearGain(1f);
        persistClearSync();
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
            scheduleExpireAlarm();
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
        synchronized (timerLock) {
            if (!stopAfterCurrentTrack) return false;
            stopAfterCurrentTrack = false;
            endTimeMs = 0L;
            handler.removeCallbacks(tick);
            appliedFadeDb = 0f;
        }
        cancelExpireAlarm();
        persistClearSync();
        updateStatusLabel();
        notifyListener();
        handler.post(() -> EqService.shutdownAppAndMusic(appCtx));
        return true;
    }

    /**
     * Backup for the in-process tick. Doze can stall the handler; this inexact elapsed
     * alarm still arrives. A second fire after the tick already shut down is a no-op.
     */
    public void onAlarmFired() {
        boolean fire;
        synchronized (timerLock) {
            long deadline = endTimeMs;
            if (deadline <= 0L) {
                try {
                    deadline = prefs().getLong(KEY_DEADLINE, 0L);
                } catch (Throwable ignored) {
                    deadline = 0L;
                }
            }
            fire = deadline > 0L && deadline <= System.currentTimeMillis();
            if (fire) {
                endTimeMs = 0L;
                stopAfterCurrentTrack = false;
                appliedFadeDb = 0f;
                handler.removeCallbacks(tick);
            }
        }
        if (!fire) return;
        cancelExpireAlarm();
        persistClearSync();
        updateStatusLabel();
        notifyListener();
        EqService.shutdownAppAndMusic(appCtx);
    }

    public String getStatusLabel() {
        return statusLabel;
    }

    private SharedPreferences prefs() {
        return appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private void persistArmed() {
        long deadline;
        boolean track;
        synchronized (timerLock) {
            deadline = endTimeMs;
            track = stopAfterCurrentTrack;
        }
        try {
            prefs().edit()
                    .putLong(KEY_DEADLINE, deadline)
                    .putBoolean(KEY_TRACK_END, track)
                    .apply();
        } catch (Throwable t) {
            KokerLog.w("SleepTimer", "timer state could not be persisted", t);
        }
    }

    /** Synchronous clear so process death cannot re-arm an expired timer. */
    private void persistClearSync() {
        try {
            prefs().edit()
                    .putLong(KEY_DEADLINE, 0L)
                    .putBoolean(KEY_TRACK_END, false)
                    .commit();
        } catch (Throwable t) {
            KokerLog.w("SleepTimer", "timer state could not be persisted", t);
        }
    }

    private void scheduleExpireAlarm() {
        long deadline = endTimeMs;
        if (deadline <= 0L) return;
        try {
            AlarmManager am = (AlarmManager) appCtx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            long delay = Math.max(0L, deadline - System.currentTimeMillis());
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME,
                    SystemClock.elapsedRealtime() + delay, expireIntent());
        } catch (Throwable t) {
            KokerLog.w("SleepTimer", "sleep alarm could not be scheduled", t);
        }
    }

    private void cancelExpireAlarm() {
        try {
            AlarmManager am = (AlarmManager) appCtx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            am.cancel(expireIntent());
        } catch (Throwable t) {
            KokerLog.w("SleepTimer", "sleep alarm could not be cancelled", t);
        }
    }

    private PendingIntent expireIntent() {
        Intent intent = new Intent(appCtx, EqService.class);
        intent.setAction(EqService.ACTION_SLEEP_EXPIRE);
        intent.setPackage(appCtx.getPackageName());
        return PendingIntent.getService(appCtx, 77, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /**
     * LocalMusicPlayer has no public volume setter. When DynamicsProcessing is down, scale the
     * private player so the last five seconds still fade.
     */
    private void setLocalPlayerLinearGain(float lin) {
        try {
            LocalMusicPlayer player = LocalMusicPlayer.get(appCtx);
            Field field = LocalMusicPlayer.class.getDeclaredField("player");
            field.setAccessible(true);
            Object value = field.get(player);
            if (!(value instanceof MediaPlayer)) return;
            float gain = lin < 0f ? 0f : (lin > 1f ? 1f : lin);
            ((MediaPlayer) value).setVolume(gain, gain);
        } catch (Throwable t) {
            if (!localFadeWarned) {
                localFadeWarned = true;
                KokerLog.w("SleepTimer", "local player fade unavailable", t);
            }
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
