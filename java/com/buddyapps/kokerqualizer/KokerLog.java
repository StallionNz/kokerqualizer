package com.buddyapps.kokerqualizer;

import android.util.Log;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * One funnel for the failures this app deliberately swallows (audit P2-1).
 *
 * <p>Kokerqualizer is built to survive a broken audio HAL, a corrupt store or a WebView that
 * refuses to start, so most engine code ends in a {@code catch} that keeps the app alive. That
 * resilience stays; what was missing is any way to find out it happened. Every swallowed failure
 * goes through here, lands in a small ring buffer, and the Audio Health Check can show the last
 * few instead of the user (and the issue tracker) guessing.
 *
 * <p>Logcat output is gated: an unconditional {@code Log.w} on the audio thread is itself a cost,
 * and release builds show nothing anyway. Set verbose to force it while debugging.
 */
public final class KokerLog {
    private static final String TAG = "Kokerqualizer";
    private static final int CAPACITY = 40;

    /** A single recorded failure, kept small on purpose: it lives in memory for one session. */
    public static final class Entry {
        public final long atMs;
        public final String tag;
        public final String what;
        public final String error;

        Entry(long atMs, String tag, String what, String error) {
            this.atMs = atMs;
            this.tag = tag;
            this.what = what;
            this.error = error;
        }

        public String summary() {
            return tag + ": " + what + (error.isEmpty() ? "" : " (" + error + ")");
        }
    }

    private static final ArrayDeque<Entry> RING = new ArrayDeque<>();
    private static int recorded = 0;
    private static boolean verbose = false;

    private KokerLog() {}

    /** Force (or silence) logcat output regardless of the system log level. */
    public static void setVerbose(boolean on) { verbose = on; }

    public static boolean isVerbose() { return verbose; }

    /** Record a swallowed failure with its cause. */
    public static void w(String tag, String what, Throwable t) {
        record(tag, what, describe(t));
    }

    /** Record a swallowed failure that has no exception to carry. */
    public static void w(String tag, String what) {
        record(tag, what, "");
    }

    private static void record(String tag, String what, String error) {
        Entry entry = new Entry(System.currentTimeMillis(),
                tag != null ? tag : TAG,
                what != null ? what : "unknown failure",
                error != null ? error : "");
        synchronized (RING) {
            RING.addLast(entry);
            while (RING.size() > CAPACITY) RING.removeFirst();
            recorded++;
        }
        if (verbose || Log.isLoggable(TAG, Log.WARN)) {
            Log.w(TAG, entry.summary());
        }
    }

    private static String describe(Throwable t) {
        if (t == null) return "";
        String msg = t.getMessage();
        return t.getClass().getSimpleName() + (msg != null && !msg.isEmpty() ? (": " + msg) : "");
    }

    /** How many failures have been recorded this session (the ring buffer may hold fewer). */
    public static int count() {
        synchronized (RING) {
            return recorded;
        }
    }

    /** Newest-first snapshot, capped at {@code max} entries. */
    public static List<Entry> recent(int max) {
        List<Entry> out = new ArrayList<>();
        if (max <= 0) return out;
        synchronized (RING) {
            java.util.Iterator<Entry> it = RING.descendingIterator();
            while (it.hasNext() && out.size() < max) out.add(it.next());
        }
        return out;
    }

    /** One line for the Health Check: the most recent failure, or an empty string. */
    public static String lastSummary() {
        synchronized (RING) {
            Entry e = RING.peekLast();
            return e != null ? e.summary() : "";
        }
    }

    public static void reset() {
        synchronized (RING) {
            RING.clear();
            recorded = 0;
        }
    }

    /** One-line, bounded technical detail for read-only Health Check rows. */
    public static String clipForHealth(String raw, int maxChars) {
        if (raw == null) return "";
        String s = raw.trim().replace('\n', ' ').replace('\r', ' ');
        int limit = Math.max(1, maxChars);
        if (s.codePointCount(0, s.length()) <= limit) return s;
        int end = s.offsetByCodePoints(0, limit - 1);
        return s.substring(0, end) + "…";
    }
}
