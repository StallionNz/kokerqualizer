package com.buddyapps.kokerqualizer;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Offline local audio folder player powered by Android Storage Access Framework (SAF).
 * Plays MP3, FLAC, WAV, M4A, AAC, OGG, and OPUS files from a user-chosen folder with
 * zero storage permissions, full Kokerqualizer DSP audio-session hooking, audio focus
 * etiquette, and Sleep Timer track-end support.
 */
public final class LocalMusicPlayer {
    private static final String TAG = "LocalMusicPlayer";
    private static final String PREFS = "kokerqualizer_local_prefs";
    private static final String KEY_FOLDER_URI = "folder_uri";
    private static final String KEY_FOLDER_LABEL = "folder_label";
    private static final String KEY_SHUFFLE = "shuffle";
    private static final String KEY_REPEAT_ONE = "repeat_one";
    private static final String KEY_LAST_TRACK_URI = "last_track_uri";

    private static final int MAX_SCAN_DEPTH = 3;
    private static final int MAX_TRACKS = 500;

    public interface Listener {
        void onLocalPlayerStateChanged();
    }

    public static final class Track {
        public final Uri uri;
        public final String displayName;
        public final String title;
        public final String format;
        public final long sizeBytes;

        public Track(Uri uri, String displayName, String title, String format, long sizeBytes) {
            this.uri = uri;
            this.displayName = displayName;
            this.title = title;
            this.format = format;
            this.sizeBytes = sizeBytes;
        }
    }

    private static LocalMusicPlayer instance;
    private final Context appCtx;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Random random = new Random();

    private final List<Track> tracks = new ArrayList<>();
    private Uri folderUri;
    private String folderLabel = "";
    private volatile boolean scanning = false;
    private int currentIndex = -1;
    private boolean shuffle = false;
    private boolean repeatOne = false;

    private MediaPlayer player;
    private boolean prepared = false;
    private boolean playing = false;
    private int attachedSessionId = 0;
    private boolean resumeAfterFocusLoss = false;
    private AudioFocusRequest focusRequest;
    /** Bumped on pause, stop, and focus loss so a late onPrepared cannot start. */
    private int playGen = 0;
    private boolean wantPlay = false;
    private int scanGen = 0;
    private boolean scanTruncated = false;

    private final AudioManager.OnAudioFocusChangeListener focusListener = change -> {
        if (change == AudioManager.AUDIOFOCUS_LOSS) {
            resumeAfterFocusLoss = false;
            pauseInternal(false);
            abandonFocus();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            boolean active;
            synchronized (LocalMusicPlayer.this) {
                active = playing || wantPlay;
            }
            if (active) {
                resumeAfterFocusLoss = true;
                pauseInternal(false);
            }
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            synchronized (LocalMusicPlayer.this) {
                if (player != null && prepared) {
                    try { player.setVolume(0.28f, 0.28f); } catch (Throwable ignored) {}
                }
            }
        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
            synchronized (LocalMusicPlayer.this) {
                if (player != null && prepared) {
                    try { player.setVolume(1.0f, 1.0f); } catch (Throwable ignored) {}
                }
            }
            if (resumeAfterFocusLoss) {
                resumeAfterFocusLoss = false;
                play();
            }
        }
    };

    public static synchronized LocalMusicPlayer get(Context ctx) {
        if (instance == null) {
            instance = new LocalMusicPlayer(ctx.getApplicationContext());
        }
        return instance;
    }

    private LocalMusicPlayer(Context ctx) {
        this.appCtx = ctx;
        loadPrefs();
    }

    private SharedPreferences prefs() {
        return appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private void loadPrefs() {
        try {
            SharedPreferences p = prefs();
            String u = p.getString(KEY_FOLDER_URI, null);
            if (u != null && !u.isEmpty()) {
                folderUri = Uri.parse(u);
            }
            folderLabel = p.getString(KEY_FOLDER_LABEL, "");
            shuffle = p.getBoolean(KEY_SHUFFLE, false);
            repeatOne = p.getBoolean(KEY_REPEAT_ONE, false);
        } catch (Throwable t) {
            KokerLog.w(TAG, "could not load local player prefs", t);
        }
    }

    private void savePrefs() {
        try {
            String lastUri = null;
            Track cur = getCurrentTrack();
            if (cur != null && cur.uri != null) lastUri = cur.uri.toString();
            prefs().edit()
                    .putString(KEY_FOLDER_URI, folderUri != null ? folderUri.toString() : null)
                    .putString(KEY_FOLDER_LABEL, folderLabel != null ? folderLabel : "")
                    .putBoolean(KEY_SHUFFLE, shuffle)
                    .putBoolean(KEY_REPEAT_ONE, repeatOne)
                    .putString(KEY_LAST_TRACK_URI, lastUri)
                    .apply();
        } catch (Throwable t) {
            KokerLog.w(TAG, "could not save local player prefs", t);
        }
    }

    public void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        if (l != null) listeners.remove(l);
    }

    private void notifyListeners() {
        mainHandler.post(() -> {
            for (Listener l : listeners) {
                try { l.onLocalPlayerStateChanged(); } catch (Throwable ignored) {}
            }
        });
    }

    public synchronized boolean hasFolder() {
        return folderUri != null;
    }

    public synchronized String getFolderLabel() {
        if (folderLabel != null && !folderLabel.isEmpty()) return folderLabel;
        return folderUri != null ? "Selected Folder" : "No folder selected";
    }

    public boolean isScanning() {
        return scanning;
    }

    /** True when the last successful scan hit the 500-file cap or the depth cap. */
    public synchronized boolean isScanTruncated() {
        return scanTruncated;
    }

    public synchronized List<Track> getTracks() {
        return new ArrayList<>(tracks);
    }

    public synchronized int getTrackCount() {
        return tracks.size();
    }

    public synchronized int getCurrentIndex() {
        return currentIndex;
    }

    public synchronized Track getCurrentTrack() {
        if (currentIndex < 0 || currentIndex >= tracks.size()) return null;
        return tracks.get(currentIndex);
    }

    public synchronized boolean hasActiveTrack() {
        return player != null && getCurrentTrack() != null;
    }

    public synchronized boolean isPlaying() {
        if (!playing || player == null || !prepared) return false;
        try {
            return player.isPlaying();
        } catch (Throwable t) {
            return playing;
        }
    }

    public synchronized String getNowPlayingLabel() {
        Track t = getCurrentTrack();
        if (t == null) return null;
        return "📂 " + t.title + " [" + t.format + "]";
    }

    public synchronized int getPositionMs() {
        if (player == null || !prepared) return 0;
        try {
            return Math.max(0, player.getCurrentPosition());
        } catch (Throwable t) {
            return 0;
        }
    }

    public synchronized int getDurationMs() {
        if (player == null || !prepared) return 0;
        try {
            return Math.max(0, player.getDuration());
        } catch (Throwable t) {
            return 0;
        }
    }

    public synchronized boolean isShuffle() {
        return shuffle;
    }

    public synchronized void setShuffle(boolean on) {
        shuffle = on;
        savePrefs();
        notifyListeners();
    }

    public synchronized boolean isRepeatOne() {
        return repeatOne;
    }

    public synchronized void setRepeatOne(boolean on) {
        repeatOne = on;
        savePrefs();
        notifyListeners();
    }

    public void setFolderUri(Uri treeUri, Runnable onDone) {
        if (treeUri == null) return;
        String label = deriveFolderLabel(treeUri);
        synchronized (this) {
            folderUri = treeUri;
            folderLabel = label;
            savePrefs();
        }
        rescanAsync(onDone);
    }

    public void ensureLoadedAsync(Runnable onDone) {
        synchronized (this) {
            if (folderUri == null || !tracks.isEmpty() || scanning) {
                if (onDone != null) mainHandler.post(onDone);
                return;
            }
        }
        rescanAsync(onDone);
    }

    public void rescanAsync(Runnable onDone) {
        final Uri target;
        final int gen;
        synchronized (this) {
            target = folderUri;
            if (target == null) {
                if (onDone != null) mainHandler.post(onDone);
                return;
            }
            scanGen++;
            gen = scanGen;
            scanning = true;
        }
        notifyListeners();
        KokerWork.submit(() -> {
            List<Track> found = new ArrayList<>();
            boolean[] truncated = new boolean[]{false};
            boolean failed = false;
            String err = null;
            try {
                String rootDocId = DocumentsContract.getTreeDocumentId(target);
                failed = !scanTreeRecursive(appCtx.getContentResolver(), target, rootDocId, 0, found, truncated);
                if (!failed) Collections.sort(found, (a, b) -> a.title.compareToIgnoreCase(b.title));
            } catch (Throwable t) {
                failed = true;
                err = t.getMessage();
                KokerLog.w(TAG, "folder scan failed", t);
            }
            String savedTrackUri = null;
            try {
                savedTrackUri = prefs().getString(KEY_LAST_TRACK_URI, null);
            } catch (Throwable ignored) {}

            MediaPlayer doomed = null;
            int closedSession = 0;
            boolean apply;
            boolean showError = false;
            synchronized (LocalMusicPlayer.this) {
                boolean stale = gen != scanGen || folderUri == null || !folderUri.equals(target);
                if (stale) {
                    apply = false;
                } else if (failed) {
                    scanning = false;
                    apply = false;
                    showError = true;
                } else {
                    String activeUri = null;
                    Track cur = getCurrentTrack();
                    if (cur != null && cur.uri != null) activeUri = cur.uri.toString();
                    if (activeUri == null) activeUri = savedTrackUri;
                    boolean playingThis = player != null && activeUri != null;
                    tracks.clear();
                    tracks.addAll(found);
                    scanTruncated = truncated[0];
                    int matched = -1;
                    if (activeUri != null) {
                        for (int i = 0; i < tracks.size(); i++) {
                            if (tracks.get(i).uri != null && activeUri.equals(tracks.get(i).uri.toString())) {
                                matched = i;
                                break;
                            }
                        }
                    }
                    if (playingThis && matched < 0) {
                        playGen++;
                        wantPlay = false;
                        MediaPlayer[] hold = new MediaPlayer[1];
                        int[] sid = new int[1];
                        detachPlayerLocked(hold, sid);
                        doomed = hold[0];
                        closedSession = sid[0];
                        currentIndex = tracks.isEmpty() ? -1 : 0;
                    } else if (matched >= 0) {
                        currentIndex = matched;
                    } else if (tracks.isEmpty()) {
                        currentIndex = -1;
                    } else if (currentIndex < 0 || currentIndex >= tracks.size()) {
                        currentIndex = 0;
                    }
                    scanning = false;
                    apply = true;
                }
            }
            if (doomed != null || closedSession > 0) finishRelease(doomed, closedSession);
            if (showError) {
                final String detail = err;
                mainHandler.post(() -> KokerStatus.show(appCtx,
                        detail != null && !detail.isEmpty()
                                ? ("Could not scan the music folder: " + detail)
                                : "Could not scan the music folder"));
            }
            if (apply || failed) notifyListeners();
            if (onDone != null) mainHandler.post(onDone);
        });
    }

    /**
     * @return false when a provider query failed. The caller then keeps the previous track list.
     */
    private static boolean scanTreeRecursive(ContentResolver cr, Uri treeUri, String parentDocId,
                                          int depth, List<Track> out, boolean[] truncated) {
        if (parentDocId == null) return true;
        if (depth > MAX_SCAN_DEPTH || out.size() >= MAX_TRACKS) {
            truncated[0] = true;
            return true;
        }
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId);
        String[] proj = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
        };
        List<String> subDirs = new ArrayList<>();
        try (Cursor c = cr.query(childrenUri, proj, null, null, null)) {
            if (c == null) return false;
            while (c.moveToNext()) {
                if (out.size() >= MAX_TRACKS) {
                    truncated[0] = true;
                    break;
                }
                String docId = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                long size = c.isNull(3) ? 0L : c.getLong(3);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    if (depth >= MAX_SCAN_DEPTH) {
                        truncated[0] = true;
                    } else if (docId != null) {
                        subDirs.add(docId);
                    }
                } else if (isSupportedAudioFile(name, mime)) {
                    Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                    String safeName = name != null ? name : "Track";
                    out.add(new Track(docUri, safeName, stripExtension(safeName), fileFormatBadge(safeName), size));
                }
            }
        } catch (Throwable t) {
            KokerLog.w(TAG, "error querying SAF children at depth " + depth, t);
            return false;
        }
        for (String subId : subDirs) {
            if (out.size() >= MAX_TRACKS) {
                truncated[0] = true;
                break;
            }
            if (!scanTreeRecursive(cr, treeUri, subId, depth + 1, out, truncated)) return false;
        }
        return true;
    }

    private static String deriveFolderLabel(Uri treeUri) {
        try {
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            if (docId != null && !docId.isEmpty()) {
                int colon = docId.indexOf(':');
                String tail = colon >= 0 ? docId.substring(colon + 1) : docId;
                if (tail.isEmpty()) return "Storage Root";
                int slash = tail.lastIndexOf('/');
                return slash >= 0 && slash + 1 < tail.length() ? tail.substring(slash + 1) : tail;
            }
        } catch (Throwable ignored) {}
        return "Music Folder";
    }

    public void playTrackAt(int index) {
        final Track track;
        final int gen;
        MediaPlayer previous;
        int previousSession;
        synchronized (this) {
            if (index < 0 || index >= tracks.size()) return;
            currentIndex = index;
            track = tracks.get(index);
            savePrefs();
            playGen++;
            gen = playGen;
            wantPlay = false;
            MediaPlayer[] hold = new MediaPlayer[1];
            int[] sid = new int[1];
            detachPlayerLocked(hold, sid);
            previous = hold[0];
            previousSession = sid[0];
        }
        finishRelease(previous, previousSession);

        // Pause in-app YouTube so both players never overlap
        try {
            YouTubePlayerView.RemoteBridge yt = YouTubePlayerView.getActiveRemoteBridge();
            if (yt != null && yt.isPlaying()) yt.togglePlayPause();
        } catch (Throwable ignored) {}

        if (!requestFocus()) {
            synchronized (this) {
                if (playGen == gen) wantPlay = false;
            }
            KokerLog.w(TAG, "audio focus denied for local playback", null);
            KokerStatus.show(appCtx, "Audio focus is unavailable");
            notifyListeners();
            return;
        }

        MediaPlayer mp = new MediaPlayer();
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            mp.setAudioAttributes(attrs);
            mp.setDataSource(appCtx, track.uri);
            mp.setOnPreparedListener(ready -> {
                boolean start;
                int session = 0;
                synchronized (LocalMusicPlayer.this) {
                    start = player == ready && wantPlay && gen == playGen;
                    if (start) {
                        prepared = true;
                        playing = true;
                        try {
                            attachedSessionId = ready.getAudioSessionId();
                        } catch (Throwable t) {
                            attachedSessionId = 0;
                        }
                        session = attachedSessionId;
                    } else if (player == ready) {
                        player = null;
                        prepared = false;
                        playing = false;
                        attachedSessionId = 0;
                    }
                }
                if (!start) {
                    finishRelease(ready, 0);
                    notifyListeners();
                    return;
                }
                try {
                    ready.start();
                } catch (Throwable t) {
                    KokerLog.w(TAG, "failed to start prepared MediaPlayer", t);
                    MediaPlayer bad = null;
                    int sid = 0;
                    synchronized (LocalMusicPlayer.this) {
                        wantPlay = false;
                        playing = false;
                        if (player == ready) {
                            MediaPlayer[] hold = new MediaPlayer[1];
                            int[] s = new int[1];
                            detachPlayerLocked(hold, s);
                            bad = hold[0];
                            sid = s[0];
                        }
                    }
                    finishRelease(bad != null ? bad : ready, sid);
                    notifyListeners();
                    return;
                }
                boolean still;
                synchronized (LocalMusicPlayer.this) {
                    still = player == ready && wantPlay && gen == playGen;
                    if (!still) session = 0;
                }
                if (!still) {
                    try { ready.pause(); } catch (Throwable ignored) {}
                } else if (session > 0) {
                    EqEngine.get(appCtx).onExternalSessionOpened(session);
                }
                EqService.startOrRefresh(appCtx);
                notifyListeners();
            });
            mp.setOnCompletionListener(done -> {
                synchronized (LocalMusicPlayer.this) {
                    if (player != done) return;
                    playing = false;
                }
                if (SleepTimerManager.get(appCtx).onTrackFinished()) {
                    notifyListeners();
                    return;
                }
                if (isRepeatOne()) {
                    playTrackAt(getCurrentIndex());
                } else {
                    skipNext();
                }
            });
            mp.setOnErrorListener((errMp, what, extra) -> {
                KokerLog.w(TAG, "MediaPlayer error what=" + what + " extra=" + extra, null);
                MediaPlayer doomed = null;
                int sid = 0;
                synchronized (LocalMusicPlayer.this) {
                    if (player == errMp) {
                        playGen++;
                        wantPlay = false;
                        MediaPlayer[] hold = new MediaPlayer[1];
                        int[] s = new int[1];
                        detachPlayerLocked(hold, s);
                        doomed = hold[0];
                        sid = s[0];
                    }
                }
                finishRelease(doomed, sid);
                KokerStatus.show(appCtx, "Could not play " + track.title);
                notifyListeners();
                return true;
            });
            boolean accepted;
            synchronized (this) {
                accepted = playGen == gen;
                if (accepted) {
                    wantPlay = true;
                    player = mp;
                    prepared = false;
                    playing = false;
                }
            }
            if (!accepted) {
                finishRelease(mp, 0);
                notifyListeners();
                return;
            }
            mp.prepareAsync();
            notifyListeners();
        } catch (Throwable t) {
            KokerLog.w(TAG, "could not open track " + track.displayName, t);
            synchronized (this) {
                if (player == mp) {
                    player = null;
                    prepared = false;
                    playing = false;
                    wantPlay = false;
                }
            }
            finishRelease(mp, 0);
            KokerStatus.show(appCtx, "Unable to open " + track.title);
            notifyListeners();
        }
    }

    public void togglePlayPause() {
        if (isPlaying()) {
            pause();
        } else {
            play();
        }
    }

    public void play() {
        int idxToStart = -1;
        synchronized (this) {
            if (player != null && prepared) {
                if (playing) return;
            } else if (!tracks.isEmpty()) {
                idxToStart = currentIndex >= 0 && currentIndex < tracks.size() ? currentIndex : 0;
            } else {
                return;
            }
        }
        if (idxToStart >= 0) {
            playTrackAt(idxToStart);
            return;
        }
        try {
            YouTubePlayerView.RemoteBridge yt = YouTubePlayerView.getActiveRemoteBridge();
            if (yt != null && yt.isPlaying()) yt.togglePlayPause();
        } catch (Throwable ignored) {}
        if (!requestFocus()) {
            KokerLog.w(TAG, "audio focus denied for local playback", null);
            KokerStatus.show(appCtx, "Audio focus is unavailable");
            return;
        }
        final int gen;
        final MediaPlayer toStart;
        synchronized (this) {
            gen = playGen;
            if (player != null && prepared) {
                wantPlay = true;
                toStart = player;
            } else {
                wantPlay = false;
                toStart = null;
            }
        }
        if (toStart == null) return;
        try {
            toStart.setVolume(1.0f, 1.0f);
            toStart.start();
        } catch (Throwable t) {
            KokerLog.w(TAG, "resume failed", t);
            synchronized (this) {
                if (player == toStart) {
                    playing = false;
                    wantPlay = false;
                }
            }
            notifyListeners();
            return;
        }
        boolean still;
        int session = 0;
        synchronized (this) {
            still = player == toStart && wantPlay && playGen == gen;
            if (still) {
                playing = true;
                session = attachedSessionId;
            }
        }
        if (!still) {
            try { toStart.pause(); } catch (Throwable ignored) {}
        } else if (session > 0) {
            EqEngine.get(appCtx).onExternalSessionOpened(session);
        }
        EqService.startOrRefresh(appCtx);
        notifyListeners();
    }

    public void pause() {
        resumeAfterFocusLoss = false;
        pauseInternal(true);
    }

    private void pauseInternal(boolean dropFocus) {
        final MediaPlayer toPause;
        final int sid;
        synchronized (this) {
            playGen++;
            wantPlay = false;
            toPause = (player != null && prepared) ? player : null;
            playing = false;
            sid = attachedSessionId;
        }
        if (toPause != null) {
            try {
                if (toPause.isPlaying()) toPause.pause();
            } catch (Throwable ignored) {}
        }
        if (sid > 0) {
            try {
                EqEngine.get(appCtx).onExternalSessionClosed(sid);
            } catch (Throwable t) {
                KokerLog.w(TAG, "session close on pause failed", t);
            }
        }
        if (dropFocus) abandonFocus();
        notifyListeners();
    }

    public void skipNext() {
        int nextIdx;
        synchronized (this) {
            int n = tracks.size();
            if (n == 0) return;
            if (shuffle && n > 1) {
                int pick = random.nextInt(n - 1);
                nextIdx = (pick >= currentIndex) ? (pick + 1) : pick;
            } else {
                nextIdx = (currentIndex + 1) % n;
            }
        }
        playTrackAt(nextIdx);
    }

    public void skipPrev() {
        synchronized (this) {
            if (player != null && prepared) {
                try {
                    if (player.getCurrentPosition() > 3500) {
                        player.seekTo(0);
                        notifyListeners();
                        return;
                    }
                } catch (Throwable ignored) {}
            }
        }
        int prevIdx;
        synchronized (this) {
            int n = tracks.size();
            if (n == 0) return;
            if (shuffle && n > 1) {
                int pick = random.nextInt(n - 1);
                prevIdx = (pick >= currentIndex) ? (pick + 1) : pick;
            } else {
                prevIdx = (currentIndex - 1 + n) % n;
            }
        }
        playTrackAt(prevIdx);
    }

    public void seekTo(int ms) {
        synchronized (this) {
            if (player != null && prepared) {
                try {
                    int dur = Math.max(0, player.getDuration());
                    int clamped = Math.max(0, Math.min(ms, dur));
                    player.seekTo(clamped);
                } catch (Throwable ignored) {}
            }
        }
        notifyListeners();
    }

    public void stopAndRelease() {
        resumeAfterFocusLoss = false;
        final MediaPlayer mp;
        final int sid;
        synchronized (this) {
            playGen++;
            wantPlay = false;
            MediaPlayer[] hold = new MediaPlayer[1];
            int[] s = new int[1];
            detachPlayerLocked(hold, s);
            mp = hold[0];
            sid = s[0];
        }
        finishRelease(mp, sid);
        abandonFocus();
        notifyListeners();
    }

    /** Caller holds {@code synchronized (this)}. Does not stop, release, or touch EqEngine. */
    private void detachPlayerLocked(MediaPlayer[] outPlayer, int[] outSession) {
        outPlayer[0] = player;
        player = null;
        outSession[0] = attachedSessionId;
        attachedSessionId = 0;
        prepared = false;
        playing = false;
    }

    /** Stop, release, and drop the DSP session outside the player lock. */
    private void finishRelease(MediaPlayer mp, int sessionId) {
        if (mp != null) {
            try { mp.stop(); } catch (Throwable ignored) {}
            try { mp.release(); } catch (Throwable ignored) {}
        }
        if (sessionId > 0) {
            try {
                EqEngine.get(appCtx).onExternalSessionClosed(sessionId);
            } catch (Throwable t) {
                KokerLog.w(TAG, "session close failed", t);
            }
        }
    }

    private boolean requestFocus() {
        try {
            AudioManager am = (AudioManager) appCtx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return false;
            if (focusRequest == null) {
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build();
                focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(attrs)
                        .setOnAudioFocusChangeListener(focusListener, mainHandler)
                        .build();
            }
            return am.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        } catch (Throwable t) {
            KokerLog.w(TAG, "requestAudioFocus error", t);
            return false;
        }
    }

    private void abandonFocus() {
        try {
            AudioManager am = (AudioManager) appCtx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && focusRequest != null) {
                am.abandonAudioFocusRequest(focusRequest);
            }
        } catch (Throwable ignored) {}
    }

    // -------------------------------------------------------------------------
    // Pure helpers (delegated to EqStore so plain-JVM unit tests cover them directly)
    // -------------------------------------------------------------------------
    public static boolean isSupportedAudioFile(String displayName, String mimeType) {
        if (!EqStore.isSupportedAudioFile(displayName, mimeType)) return false;
        String n = displayName == null ? "" : displayName.toLowerCase(Locale.US);
        if (n.endsWith(".wma") || n.endsWith(".alac")) return false;
        return !n.endsWith(".opus") || Build.VERSION.SDK_INT >= 29;
    }

    public static String stripExtension(String name) {
        return EqStore.stripFileExtension(name);
    }

    public static String fileFormatBadge(String displayName) {
        return EqStore.fileFormatBadge(displayName);
    }

    public static String formatTimeMs(int ms) {
        return EqStore.formatDurationMs(ms);
    }
}
