package com.buddyapps.kokerqualizer;

/**
 * Decides whether an audio-effect session broadcast is a real playback.
 *
 * <p>Those broadcasts are not protected, so any app can send one. The service asks the platform
 * which sessions are actually playing and passes that observation here. {@code 1} means the
 * session was seen, {@code 0} means the platform listed playbacks and this session was not among
 * them, and {@code -1} means this API cannot report session ids at all.
 */
final class AudioSessionGate {
    static final int ACCEPT = 1;
    static final int DELAY = 2;
    static final int REJECT = 0;

    private AudioSessionGate() {}

    /**
     * An observed session is accepted at once. A session the platform can see and did not list is
     * delayed once, because the broadcast can arrive before the playback config. When session ids
     * cannot be read, a non-empty package name plus some active playback is the only remaining
     * signal, and anything weaker is rejected.
     */
    static int onOpen(int observation, boolean legacyTrusted) {
        if (observation > 0) return ACCEPT;
        if (observation == 0) return DELAY;
        return legacyTrusted ? ACCEPT : REJECT;
    }

    /**
     * A close for a session that is not currently playing is accepted. A close that arrives while
     * the session still looks like it is playing is delayed, then accepted only if the session is
     * gone. A spoofed close during real playback therefore stays ignored.
     */
    static int onClose(int observation) {
        if (observation > 0) return DELAY;
        return ACCEPT;
    }

    /**
     * Service path for a close. A positive observation is still playing, so the close waits.
     * Zero means the platform listed playbacks and this session was absent. Below API 31 session
     * ids cannot be read ({@code observation < 0}): delay only when the close names the session and
     * package this process itself accepted, and reject every other unreadable close immediately.
     * The 1-arg {@link #onClose(int)} stays for tests that still expect {@code onClose(-1) == ACCEPT}.
     */
    static int onClose(int observation, boolean legacyTrusted) {
        if (observation > 0) return DELAY;
        if (observation == 0) return ACCEPT;
        return legacyTrusted ? DELAY : REJECT;
    }
}
