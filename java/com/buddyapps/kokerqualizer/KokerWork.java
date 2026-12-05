package com.buddyapps.kokerqualizer;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * One background dispatcher for the whole process (audit P5-4).
 *
 * <p>Playlist sync, store saves, car-rule saves and SAF import/export used to create their own
 * executors and threads at the call site, so there was no single place to stop work and no bound on
 * how many threads a busy moment could start. Everything that is "work, not real-time" goes here.
 *
 * <p>The queue is deliberately one thread: these jobs are small and order matters more than
 * parallelism. {@link #shutdown()} is called from {@code EqService.onDestroy()}; a later submit
 * lazily starts a fresh thread, so an activity that outlives the service still works. Real-time
 * audio is not queued here: {@code SoundTestEngine} and {@code MicMeasurementSession} own their
 * threads by design, because a blocking write or read must not wait behind file work.
 */
public final class KokerWork {
    private static final Object LOCK = new Object();
    private static ExecutorService io;

    private KokerWork() {}

    private static ExecutorService io() {
        synchronized (LOCK) {
            if (io == null || io.isShutdown() || io.isTerminated()) {
                io = Executors.newSingleThreadExecutor(new ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "koker-io");
                        t.setPriority(Thread.MIN_PRIORITY);
                        return t;
                    }
                });
            }
            return io;
        }
    }

    /** Queue work off the main thread. Never throws: a rejected task is reported, not fatal. */
    public static void submit(Runnable work) {
        if (work == null) return;
        try {
            io().execute(work);
        } catch (Throwable t) {
            KokerLog.w("KokerWork", "background task rejected", t);
        }
    }

    /** Drop queued work and stop the thread. The next submit starts a new one. */
    public static void shutdown() {
        synchronized (LOCK) {
            if (io != null) {
                io.shutdownNow();
                io = null;
            }
        }
    }
}
