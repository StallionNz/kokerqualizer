package com.buddyapps.kokerqualizer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Random;

import android.os.Handler;
import android.os.Looper;

/**
 * Owns the collapsible in-app YouTube playlist player card, playback controls,
 * background playlist sync scheduler, and Car Mode / Floating Orb RemoteBridge.
 */
class MainYouTubeController {
    private static final long AUTO_ADVANCE_GUARD_MS = 1800L;
    private static final long PREF_SAVE_DEBOUNCE_MS = 600L;
    private static final long PLAYLIST_SYNC_INTERVAL_MS = 15L * 60L * 1000L;

    interface Host {
        void openYouTubePanel();
        void showSleepTimerDialog();
        void onRefreshDeckRequested();
        void onRefreshYouTubeSubPanelIfOpen();
        void onStopSoundTest();
        boolean isHostDestroyed();
        DrawerPanels.Host getDrawerHost();
    }

    private final Activity activity;
    private final EqStore store;
    private final YouTubeStore ytStore;
    private final Host host;

    private LinearLayout ytCard;
    private LinearLayout ytEmptyRow;
    private LinearLayout ytPlayerContent;
    private TextView ytHeaderTitle;
    private TextView ytSyncBtn;
    private TextView ytVideoToggleBtn;
    private TextView ytListBtn;
    private YouTubePlayerView ytPlayerView;
    private TextView ytTrackTitle;
    private TextView ytTrackSub;
    private TextView ytPrevBtn, ytPlayBtn, ytNextBtn, ytShuffleBtn, ytRepeatBtn, ytSpeedBtn, ytSleepBtn, ytSaveBtn;

    /** Read-only sync diagnostics for the Health Check; updated on the main thread. */
    static final class SyncDiagnostic {
        final boolean attempted;
        final boolean syncing;
        final boolean ok;
        final boolean noTracks;
        final String detail;
        final int trackCount;

        SyncDiagnostic(boolean attempted, boolean syncing, boolean ok, boolean noTracks,
                       String detail, int trackCount) {
            this.attempted = attempted;
            this.syncing = syncing;
            this.ok = ok;
            this.noTracks = noTracks;
            this.detail = detail;
            this.trackCount = trackCount;
        }
    }

    private static volatile SyncDiagnostic SYNC_DIAGNOSTIC =
            new SyncDiagnostic(false, false, false, false, null, 0);

    static SyncDiagnostic getSyncDiagnostic() { return SYNC_DIAGNOSTIC; }

    private volatile YouTubeStore.Track activeDirectTrack = null;
    private int consecutiveYtErrors = 0;
    private String unavailableVideoId = "";
    private int unavailableError2Count = 0;
    private final Handler ytAutoSyncHandler = new Handler(Looper.getMainLooper());
    private final Random ytRandom = new Random();
    private boolean ytSyncing = false;
    private boolean videoHeightPending = false;
    private final Handler ytWebSaveHandler = new Handler(Looper.getMainLooper());
    private final Runnable ytWebSaveTask;

    private final Runnable ytPeriodicSync = new Runnable() {
        @Override
        public void run() {
            if (ytStore != null && ytStore.getState().autoSyncOnStartup && ytStore.getActivePlaylist() != null) {
                syncActiveYouTubePlaylist(false);
            }
            ytAutoSyncHandler.postDelayed(this, PLAYLIST_SYNC_INTERVAL_MS);
        }
    };

    MainYouTubeController(Activity activity, EqStore store, YouTubeStore ytStore, Host host) {
        this.activity = activity;
        this.store = store;
        this.ytStore = ytStore;
        this.host = host;
        this.ytWebSaveTask = () -> KokerWork.submit(this.ytStore::save);
    }

    View buildCard() {
        ytCard = new LinearLayout(activity);
        ytCard.setOrientation(LinearLayout.VERTICAL);
        ytCard.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE, UiStyle.dp(activity, 1), UiStyle.dp(activity, 20)));
        ytCard.setPadding(UiStyle.dp(activity, 12), UiStyle.dp(activity, 10), UiStyle.dp(activity, 12), UiStyle.dp(activity, 10));

        // Compact prompt when no playlist added yet
        ytEmptyRow = new LinearLayout(activity);
        ytEmptyRow.setOrientation(LinearLayout.HORIZONTAL);
        ytEmptyRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView emptyLbl = new TextView(activity);
        emptyLbl.setText("🎵  Load a YouTube playlist inside Kokerqualizer");
        emptyLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        emptyLbl.setTextSize(12.5f);
        ytEmptyRow.addView(emptyLbl, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView addBtn = UiStyle.makePill(activity, "+ Add", true, UiStyle.ACCENT_GREEN);
        addBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, activity);
            DrawerPanels.showAddYouTubePlaylistDialog(activity, host.getDrawerHost());
        });
        ytEmptyRow.addView(addBtn);
        ytCard.addView(ytEmptyRow);

        // Full in-app YouTube Player content when a playlist exists
        ytPlayerContent = new LinearLayout(activity);
        ytPlayerContent.setOrientation(LinearLayout.VERTICAL);

        LinearLayout hdr = new LinearLayout(activity);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        ytHeaderTitle = new TextView(activity);
        ytHeaderTitle.setText("🎵 YouTube Playlist");
        ytHeaderTitle.setTextColor(UiStyle.TEXT_PRIMARY);
        ytHeaderTitle.setTextSize(12.5f);
        ytHeaderTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        ytHeaderTitle.setSingleLine(true);
        ytHeaderTitle.setEllipsize(TextUtils.TruncateAt.END);
        hdr.addView(ytHeaderTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        ytSyncBtn = UiStyle.makePill(activity, "↻", false, UiStyle.ACCENT_GREEN);
        ytSyncBtn.setTextSize(11f);
        ytSyncBtn.setPadding(UiStyle.dp(activity, 8), UiStyle.dp(activity, 4), UiStyle.dp(activity, 8), UiStyle.dp(activity, 4));
        ytSyncBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, activity);
            syncActiveYouTubePlaylist(true);
        });
        int gap5 = UiStyle.dp(activity, 5);
        hdr.addView(ytSyncBtn, UiStyle.wrapLp(gap5, 0));

        ytVideoToggleBtn = UiStyle.makePill(activity, "🎬 Video", true, UiStyle.ACCENT_GREEN);
        ytVideoToggleBtn.setTextSize(10.5f);
        ytVideoToggleBtn.setPadding(UiStyle.dp(activity, 8), UiStyle.dp(activity, 4), UiStyle.dp(activity, 8), UiStyle.dp(activity, 4));
        ytVideoToggleBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, activity);
            YouTubeStore.YtState st = ytStore.getState();
            boolean nextVideoOnly = !st.videoOnly;
            ytStore.setVideoOnly(nextVideoOnly);
            if (ytPlayerView != null) ytPlayerView.setVideoOnly(nextVideoOnly);
            refreshCard();
            if (nextVideoOnly) scrollPlayerIntoView();
        });
        hdr.addView(ytVideoToggleBtn, UiStyle.wrapLp(gap5, 0));

        ytListBtn = UiStyle.makePill(activity, "≡ List", false, UiStyle.ACCENT_GREEN);
        ytListBtn.setTextSize(10.5f);
        ytListBtn.setPadding(UiStyle.dp(activity, 9), UiStyle.dp(activity, 4), UiStyle.dp(activity, 9), UiStyle.dp(activity, 4));
        ytListBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, activity);
            host.openYouTubePanel();
        });
        hdr.addView(ytListBtn, UiStyle.wrapLp(gap5, 0));
        ytPlayerContent.addView(hdr);

        ytPlayerView = new YouTubePlayerView(activity);
        ytPlayerView.setListener(new YouTubePlayerView.Listener() {
            @Override
            public void onPlaybackStateChanged(boolean playing) {
                if (playing) consecutiveYtErrors = 0;
                refreshCard();
            }

            @Override
            public String nextTrackIdForAutoplay() {
                return autoAdvanceTrackId();
            }

            @Override
            public void onTrackEnded() {
                handleTrackEnded();
            }

            @Override
            public void onSaveRequested() {
                showSaveCurrentTrackDialog();
            }

            @Override
            public void onFallbackToFullWeb(String reason) {
                KokerStatus.show(activity, reason);
            }

            @Override
            public void onWebUrlVisited(String url) {
                if (ytStore != null && url != null && url.contains("youtube.com/watch")) {
                    ytStore.assignLastWebUrl(url);
                    // WebView page finishes fire on the main thread; write prefs off-thread
                    // and coalesce rapid navigation into a single save.
                    ytWebSaveHandler.removeCallbacks(ytWebSaveTask);
                    ytWebSaveHandler.postDelayed(ytWebSaveTask, PREF_SAVE_DEBOUNCE_MS);
                }
            }

            @Override
            public void onTrackUnavailable(int errorCode) {
                if (!beginUnavailableSkip(errorCode)) return;
                KokerStatus.show(activity, R.string.status_track_unavailable);
                stepTrack(1);
            }
        });
        LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiStyle.dp(activity, 190));
        pvLp.topMargin = UiStyle.dp(activity, 8);
        ytPlayerContent.addView(ytPlayerView, pvLp);

        ytTrackTitle = new TextView(activity);
        ytTrackTitle.setTextColor(UiStyle.TEXT_PRIMARY);
        ytTrackTitle.setTextSize(13.5f);
        ytTrackTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        ytTrackTitle.setSingleLine(true);
        ytTrackTitle.setEllipsize(TextUtils.TruncateAt.END);
        ytTrackTitle.setPadding(0, UiStyle.dp(activity, 8), 0, 0);
        ytPlayerContent.addView(ytTrackTitle);

        ytTrackSub = new TextView(activity);
        ytTrackSub.setTextColor(UiStyle.TEXT_MUTED);
        ytTrackSub.setTextSize(11f);
        ytTrackSub.setSingleLine(true);
        ytTrackSub.setEllipsize(TextUtils.TruncateAt.END);
        ytPlayerContent.addView(ytTrackSub);

        LinearLayout ctrlRow = new LinearLayout(activity);
        ctrlRow.setOrientation(LinearLayout.HORIZONTAL);
        ctrlRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        crLp.topMargin = UiStyle.dp(activity, 8);

        ytPrevBtn = UiStyle.makePill(activity, "⏮ Prev", false, UiStyle.ACCENT_GREEN);
        ytPrevBtn.setOnClickListener(v -> { UiStyle.hapticTick(v, activity); stepTrack(-1); });

        ytPlayBtn = UiStyle.makePill(activity, "▶ Play", true, UiStyle.ACCENT_GREEN);
        ytPlayBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, activity);
            ytPlayerView.togglePlayPause();
            refreshCard();
        });

        ytNextBtn = UiStyle.makePill(activity, "Next ⏭", false, UiStyle.ACCENT_GREEN);
        ytNextBtn.setOnClickListener(v -> { UiStyle.hapticTick(v, activity); stepTrack(1); });

        ytShuffleBtn = UiStyle.makePill(activity, "🔀", false, UiStyle.ACCENT_GREEN);
        ytShuffleBtn.setPadding(UiStyle.dp(activity, 8), UiStyle.dp(activity, 5), UiStyle.dp(activity, 8), UiStyle.dp(activity, 5));
        ytShuffleBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, activity);
            ytStore.setShuffle(!ytStore.getState().shuffle);
            refreshCard();
        });

        int cGap = UiStyle.dp(activity, 5);
        ctrlRow.addView(ytPrevBtn, UiStyle.rowLp(1f, cGap));
        ctrlRow.addView(ytPlayBtn, UiStyle.rowLp(1f, cGap));
        ctrlRow.addView(ytNextBtn, UiStyle.rowLp(1f, cGap));
        ctrlRow.addView(ytShuffleBtn, UiStyle.wrapLp(0, 0));
        ytPlayerContent.addView(ctrlRow, crLp);

        LinearLayout extraRow = new LinearLayout(activity);
        extraRow.setOrientation(LinearLayout.HORIZONTAL);
        extraRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams erLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        erLp.topMargin = UiStyle.dp(activity, 6);

        ytRepeatBtn = UiStyle.makePill(activity, "🔁 Repeat", false, UiStyle.ACCENT_GREEN);
        ytRepeatBtn.setTextSize(10.5f);
        ytRepeatBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, activity);
            ytStore.setRepeatOne(!ytStore.getState().repeatOne);
            refreshCard();
        });

        ytSpeedBtn = UiStyle.makePill(activity, "1.0x", false, UiStyle.ACCENT_GREEN);
        ytSpeedBtn.setTextSize(10.5f);
        ytSpeedBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, activity);
            float cur = ytStore.getState().playbackSpeed;
            float next = cur < 0.9f ? 1.0f : (cur < 1.15f ? 1.25f : (cur < 1.4f ? 1.5f : 0.75f));
            ytStore.setPlaybackSpeed(next);
            if (ytPlayerView != null) ytPlayerView.setPlaybackSpeed(next);
            refreshCard();
        });

        ytSleepBtn = UiStyle.makePill(activity, "⏰ Sleep", false, UiStyle.ACCENT_GREEN);
        ytSleepBtn.setTextSize(10.5f);
        ytSleepBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, activity);
            host.showSleepTimerDialog();
        });

        ytSaveBtn = UiStyle.makePill(activity, "🔖 Save", false, UiStyle.ACCENT_GREEN);
        ytSaveBtn.setTextSize(10.5f);
        ytSaveBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, activity);
            showSaveCurrentTrackDialog();
        });

        extraRow.addView(ytRepeatBtn, UiStyle.rowLp(1f, cGap));
        extraRow.addView(ytSpeedBtn, UiStyle.rowLp(0.8f, cGap));
        extraRow.addView(ytSleepBtn, UiStyle.rowLp(1f, cGap));
        extraRow.addView(ytSaveBtn, UiStyle.rowLp(0.95f, 0));
        ytPlayerContent.addView(extraRow, erLp);

        ytCard.addView(ytPlayerContent);

        LinearLayout.LayoutParams ytLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ytLp.bottomMargin = UiStyle.dp(activity, 10);
        ytCard.setLayoutParams(ytLp);
        return ytCard;
    }

    void initializePlaybackAndBridge() {
        YouTubePlayerView.setActiveRemoteBridge(new YouTubePlayerView.RemoteBridge() {
            @Override public void playNext() { activity.runOnUiThread(() -> stepTrack(1)); }
            @Override public void playPrev() { activity.runOnUiThread(() -> stepTrack(-1)); }
            @Override public void togglePlayPause() { activity.runOnUiThread(() -> { if (ytPlayerView != null) ytPlayerView.togglePlayPause(); }); }
            @Override public void stopAll() {
                activity.runOnUiThread(() -> {
                    host.onStopSoundTest();
                    stopAndReset();
                });
            }
            @Override public boolean isPlaying() { return ytPlayerView != null && ytPlayerView.isPlaying(); }
            @Override public String getNowPlayingLabel() {
                YouTubeStore.Track t = activeDirectTrack != null ? activeDirectTrack : ytStore.getCurrentTrack();
                if (t == null) return null;
                return t.channel.isEmpty() ? ("♪ " + t.title) : ("♪ " + t.title + " — " + t.channel);
            }
        });

        YouTubeStore.SavedPlaylist startPl = ytStore.getActivePlaylist();
        YouTubeStore.YtState ys = ytStore.getState();
        ytPlayerView.setPlaybackSpeed(ys.playbackSpeed);
        ytPlayerView.setVideoOnly(ys.videoOnly);
        if (startPl != null) {
            ytPlayerView.setFullWebMode(ys.fullWebMode);
            YouTubeStore.Track cur = ytStore.getCurrentTrack();
            // A saved watch URL is the scrolled YouTube page, often a different row than the
            // selected song. Always reopen the song the app is actually on.
            if (cur != null) {
                ytPlayerView.loadTrack(cur.videoId, startPl.playlistId, ys.autoPlayOnStartup);
            } else if (ys.fullWebMode && !ys.videoOnly) {
                ytPlayerView.loadTrack(null, startPl.playlistId, ys.autoPlayOnStartup);
            }
            if (ys.autoSyncOnStartup) {
                syncActiveYouTubePlaylist(false);
            }
        } else if (ys.lastWebUrl != null && !ys.lastWebUrl.isEmpty()) {
            ytPlayerView.setFullWebMode(true);
            ytPlayerView.loadDirectUrl(ys.lastWebUrl);
        } else if (ys.fullWebMode) {
            ytPlayerView.setFullWebMode(true);
            ytPlayerView.loadDirectUrl("https://m.youtube.com/");
        }
        ytAutoSyncHandler.postDelayed(ytPeriodicSync, PLAYLIST_SYNC_INTERVAL_MS);
    }

    void stopAndReset() {
        if (ytPlayerView != null) ytPlayerView.stopAndReset();
    }

    void onHostBackgrounded() {
        if (ytPlayerView != null) ytPlayerView.onHostBackgrounded();
    }

    void onHostForegrounded() {
        if (ytPlayerView != null) ytPlayerView.onHostForegrounded();
    }

    boolean canGoBackInWeb() {
        return ytPlayerView != null && ytPlayerView.canGoBackInWeb();
    }

    void goBackInWeb() {
        if (ytPlayerView != null) ytPlayerView.goBackInWeb();
    }

    void destroy() {
        ytAutoSyncHandler.removeCallbacksAndMessages(null);
        ytWebSaveHandler.removeCallbacks(ytWebSaveTask);
        KokerWork.submit(ytStore::save);
        YouTubePlayerView.setActiveRemoteBridge(null);
        if (ytPlayerView != null) ytPlayerView.destroyPlayer();
    }

    void refreshCard() {
        if (ytCard == null || ytStore == null) return;
        EqStore.Settings eqS = store.getSettings();
        EqStore.EqPreset eqP = store.getActivePreset();
        int accent = UiStyle.resolveAccent(eqS, eqP);
        ytCard.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE, UiStyle.dp(activity, 1), UiStyle.dp(activity, 20)));
        if (ytTrackTitle != null) ytTrackTitle.setTextColor(UiStyle.TEXT_PRIMARY);
        if (ytTrackSub != null) ytTrackSub.setTextColor(UiStyle.TEXT_MUTED);
        YouTubeStore.SavedPlaylist pl = ytStore.getActivePlaylist();
        YouTubeStore.YtState ys = ytStore.getState();

        boolean webOnly = pl == null && ys.fullWebMode;
        if (pl == null && !webOnly) {
            ytEmptyRow.setVisibility(View.VISIBLE);
            ytPlayerContent.setVisibility(View.GONE);
            return;
        }
        ytEmptyRow.setVisibility((pl != null || ys.fullWebMode) ? View.GONE : View.VISIBLE);
        ytPlayerContent.setVisibility(View.VISIBLE);

        int total = pl != null ? pl.tracks.size() : 0;
        int curNum = total > 0 ? (ys.currentIndex + 1) : 0;
        if (webOnly) {
            ytHeaderTitle.setText("🌐 YouTube Web");
        } else {
            ytHeaderTitle.setText("🎵 " + pl.name + (total > 0 ? ("  (" + curNum + "/" + total + ")") : ""));
        }
        ytHeaderTitle.setTextColor(accent);

        ytSyncBtn.setText(ytSyncing ? "…" : "↻");
        UiStyle.stylePill(activity, ytSyncBtn, ytSyncing, accent);

        ytVideoToggleBtn.setText(ys.videoOnly ? "🎬 Video" : "🎧 Mini");
        UiStyle.stylePill(activity, ytVideoToggleBtn, ys.videoOnly, accent);
        if (ytPlayerView != null) {
            ViewGroup.LayoutParams lp = ytPlayerView.getLayoutParams();
            int desiredH;
            if (ys.videoOnly) {
                desiredH = videoOnlyHeightPx();
            } else {
                boolean expanded = ys.videoExpanded;
                int fullH = ytPlayerView.isFullWebActive() ? 330 : 205;
                desiredH = UiStyle.dp(activity, expanded ? fullH : 116);
            }
            if (lp != null && lp.height != desiredH) {
                lp.height = desiredH;
                ytPlayerView.setLayoutParams(lp);
            }
            if (ys.videoOnly && ytPlayerView.getWidth() <= 0 && !videoHeightPending) {
                videoHeightPending = true;
                ytPlayerView.post(() -> {
                    videoHeightPending = false;
                    if (ytPlayerView != null && ytPlayerView.getWidth() > 0) refreshCard();
                });
            }
        }

        UiStyle.stylePill(activity, ytListBtn, false, accent);

        YouTubeStore.Track cur = webOnly ? null
                : (activeDirectTrack != null ? activeDirectTrack : ytStore.getCurrentTrack());
        if (cur != null) {
            ytTrackTitle.setText(cur.title);
            ytTrackSub.setText(cur.channel.isEmpty()
                    ? (activeDirectTrack != null ? "Queued / History" : (ys.fullWebMode ? "Full YouTube Mode" : "In-App Player"))
                    : (cur.channel + (cur.duration.isEmpty() ? "" : ("  •  " + cur.duration))));
        } else if (webOnly) {
            ytTrackTitle.setText("Browse or sign in to YouTube");
            ytTrackSub.setText("Tap ≡ List to add a playlist");
        } else {
            ytTrackTitle.setText(ytSyncing ? "Syncing tracks from YouTube..." : "Tap ↻ to sync tracks (or use Full YT Mode)");
            ytTrackSub.setText("Playlist ID: " + pl.playlistId);
        }

        boolean playing = ytPlayerView != null && ytPlayerView.isPlaying();
        ytPlayBtn.setText(playing ? "⏸ Pause" : "▶ Play");
        UiStyle.stylePill(activity, ytPlayBtn, playing, accent);
        UiStyle.stylePill(activity, ytPrevBtn, false, accent);
        UiStyle.stylePill(activity, ytNextBtn, false, accent);
        UiStyle.stylePill(activity, ytShuffleBtn, ys.shuffle, accent);

        if (ytRepeatBtn != null) {
            ytRepeatBtn.setText(ys.repeatOne ? "🔂 Repeat 1" : "🔁 Repeat");
            UiStyle.stylePill(activity, ytRepeatBtn, ys.repeatOne, accent);
        }
        if (ytSpeedBtn != null) {
            ytSpeedBtn.setText(formatSpeedLabel(ys.playbackSpeed));
            UiStyle.stylePill(activity, ytSpeedBtn, Math.abs(ys.playbackSpeed - 1.0f) > 0.05f, accent);
        }
        if (ytSleepBtn != null) {
            SleepTimerManager stm = SleepTimerManager.get(activity);
            ytSleepBtn.setText(stm.getStatusLabel());
            UiStyle.stylePill(activity, ytSleepBtn, stm.isActive(), 0xFFFFB300);
        }
        if (ytSaveBtn != null) {
            UiStyle.stylePill(activity, ytSaveBtn, false, accent);
        }
        int qSz = ytStore.getQueueSize();
        if (qSz > 0 && ytTrackSub != null && !webOnly) {
            ytTrackSub.setText(ytTrackSub.getText() + "  •  " + qSz + " queued next");
        }
    }

    private long lastAutoAdvanceMs = 0;

    /**
     * WebView bridge thread. Choose the next song and return its id so the page can
     * start it immediately. A fresh page load from here would stay paused.
     */
    synchronized String autoAdvanceTrackId() {
        long now = System.currentTimeMillis();
        if (now - lastAutoAdvanceMs < AUTO_ADVANCE_GUARD_MS) return "";
        if (SleepTimerManager.get(activity).onTrackFinished()) {
            lastAutoAdvanceMs = now;
            return "";
        }
        lastAutoAdvanceMs = now;

        YouTubeStore.ResolvedTrack resolved = ytStore.advanceTrack(
                1, true, true, activeDirectTrack, ytRandom);
        if (resolved == null || resolved.track == null
                || resolved.track.videoId == null || resolved.track.videoId.isEmpty()) {
            return "";
        }
        activeDirectTrack = resolved.direct ? resolved.track : null;
        final float speed = resolved.playbackSpeed;
        final boolean refreshSub = !resolved.direct;
        activity.runOnUiThread(() -> {
            if (host.isHostDestroyed()) return;
            if (ytPlayerView != null) ytPlayerView.setPlaybackSpeed(speed);
            refreshCard();
            if (refreshSub) host.onRefreshYouTubeSubPanelIfOpen();
            scrollPlayerIntoView();
        });
        return resolved.track.videoId;
    }

    /**
     * Main-thread end-of-track handler (iframe mode / fallback). Shares the same debounce lock
     * and Sleep Timer gate as {@link #autoAdvanceTrackId()} so a track end never double-skips
     * or bypasses Sleep Timer's End-of-Track shutdown.
     */
    synchronized void handleTrackEnded() {
        long now = System.currentTimeMillis();
        if (now - lastAutoAdvanceMs < AUTO_ADVANCE_GUARD_MS) return;
        if (SleepTimerManager.get(activity).onTrackFinished()) {
            lastAutoAdvanceMs = now;
            return;
        }
        lastAutoAdvanceMs = now;

        YouTubeStore.ResolvedTrack resolved = ytStore.advanceTrack(
                1, true, true, activeDirectTrack, ytRandom);
        if (resolved == null || resolved.track == null
                || resolved.track.videoId == null || resolved.track.videoId.isEmpty()) {
            return;
        }
        activeDirectTrack = resolved.direct ? resolved.track : null;
        ytPlayerView.setPlaybackSpeed(resolved.playbackSpeed);
        ytPlayerView.loadTrack(resolved.track.videoId, resolved.playlistId, true);
        refreshCard();
        if (!resolved.direct) host.onRefreshYouTubeSubPanelIfOpen();
        scrollPlayerIntoView();
    }

    boolean isPlayerViewActive() {
        YouTubeStore.Track t = ytStore != null ? ytStore.getCurrentTrack() : null;
        return ytPlayerView != null && t != null;
    }

    boolean togglePlayPause() {
        if (ytPlayerView == null || !isPlayerViewActive()) return false;
        ytPlayerView.togglePlayPause();
        refreshCard();
        return true;
    }

    synchronized boolean stepTrack(int delta) {
        YouTubeStore.ResolvedTrack resolved = ytStore.advanceTrack(
                delta, false, delta > 0, activeDirectTrack, ytRandom);
        if (resolved == null || resolved.track == null
                || resolved.track.videoId == null || resolved.track.videoId.isEmpty()) {
            KokerStatus.show(activity, R.string.status_sync_first);
            return false;
        }
        activeDirectTrack = resolved.direct ? resolved.track : null;
        ytPlayerView.setPlaybackSpeed(resolved.playbackSpeed);
        ytPlayerView.loadTrack(resolved.track.videoId, resolved.playlistId, true);
        refreshCard();
        if (!resolved.direct) host.onRefreshYouTubeSubPanelIfOpen();
        scrollPlayerIntoView();
        return true;
    }

    void syncActiveYouTubePlaylist(boolean showToast) {
        YouTubeStore.SavedPlaylist pl = ytStore.getActivePlaylist();
        if (pl == null || ytSyncing) return;
        if (pl.playlistId == null || pl.playlistId.trim().isEmpty()) {
            if (showToast) KokerStatus.show(activity, "Local Kokerqualizer playlist (" + pl.tracks.size() + " tracks)");
            return;
        }
        ytSyncing = true;
        SYNC_DIAGNOSTIC = new SyncDiagnostic(true, true, false, false, null, 0);
        refreshCard();
        final String targetId = pl.id;
        final boolean hadNoTracks = pl.tracks.isEmpty();

        YouTubePlaylistSync.syncAsync(pl.playlistId, new YouTubePlaylistSync.Callback() {
            @Override
            public void onSuccess(String fetchedTitle, List<YouTubeStore.Track> tracks) {
                onSuccess(fetchedTitle, tracks, false);
            }

            @Override
            public void onSuccess(String fetchedTitle, List<YouTubeStore.Track> tracks, boolean fromRss) {
                ytSyncing = false;
                boolean kept = ytStore.updatePlaylistTracks(targetId, fetchedTitle, tracks, fromRss);
                if (!kept) {
                    SYNC_DIAGNOSTIC = new SyncDiagnostic(true, false, false, false,
                            KokerLog.clipForHealth("partial rss feed kept previous playlist", 120), 0);
                    if (host.isHostDestroyed()) return;
                    if (showToast) {
                        KokerStatus.show(activity, "Kept your playlist. YouTube only returned a short feed.");
                    }
                    refreshCard();
                    return;
                }
                SYNC_DIAGNOSTIC = new SyncDiagnostic(true, false, true, false, null, tracks.size());
                if (host.isHostDestroyed()) return;
                if (hadNoTracks && tracks != null && !tracks.isEmpty()) {
                    YouTubeStore.SavedPlaylist active = ytStore.getActivePlaylist();
                    if (active != null && active.id.equals(targetId)) {
                        ytPlayerView.loadTrack(tracks.get(0).videoId, active.playlistId, ytStore.getState().autoPlayOnStartup);
                        scrollPlayerIntoView();
                    }
                }
                if (showToast) {
                    KokerStatus.show(activity, activity.getString(R.string.status_sync_done, tracks.size()));
                }
                host.onRefreshDeckRequested();
            }

            @Override
            public void onError(boolean noTracks, String detail) {
                ytSyncing = false;
                SYNC_DIAGNOSTIC = new SyncDiagnostic(true, false, false, noTracks,
                        KokerLog.clipForHealth(detail, 120), 0);
                if (host.isHostDestroyed()) return;
                if (showToast) {
                    String text = noTracks
                            ? activity.getString(R.string.status_sync_no_tracks)
                            : activity.getString(R.string.status_sync_failed,
                                    detail != null ? detail
                                            : activity.getString(R.string.status_sync_network_error));
                    KokerStatus.showLong(activity, text);
                }
                refreshCard();
            }
        });
    }

    synchronized void onPlayTrack(int index) {
        YouTubeStore.ResolvedTrack resolved = ytStore.selectTrackAt(index);
        if (resolved == null || resolved.track == null) return;
        activeDirectTrack = null;
        ytPlayerView.setPlaybackSpeed(resolved.playbackSpeed);
        ytPlayerView.loadTrack(resolved.track.videoId, resolved.playlistId, true);
        refreshCard();
        host.onRefreshYouTubeSubPanelIfOpen();
        scrollPlayerIntoView();
    }

    synchronized void onPlayDirectTrack(YouTubeStore.Track track) {
        if (track == null || track.videoId == null || track.videoId.isEmpty()) return;
        YouTubeStore.SavedPlaylist pl = ytStore.getActivePlaylist();
        int idx = indexOfVideo(pl, track.videoId);
        if (idx >= 0) {
            activeDirectTrack = null;
            YouTubeStore.ResolvedTrack resolved = ytStore.selectTrackAt(idx);
            if (resolved == null || resolved.track == null) return;
            ytPlayerView.setPlaybackSpeed(resolved.playbackSpeed);
            ytPlayerView.loadTrack(resolved.track.videoId, resolved.playlistId, true);
        } else {
            activeDirectTrack = track;
            ytStore.recordHistory(track);
            ytPlayerView.setPlaybackSpeed(ytStore.getState().playbackSpeed);
            ytPlayerView.loadTrack(track.videoId, null, true);
        }
        refreshCard();
        scrollPlayerIntoView();
    }

    private static int indexOfVideo(YouTubeStore.SavedPlaylist pl, String videoId) {
        if (pl == null || videoId == null || pl.tracks == null) return -1;
        for (int i = 0; i < pl.tracks.size(); i++) {
            YouTubeStore.Track t = pl.tracks.get(i);
            if (t != null && videoId.equals(t.videoId)) return i;
        }
        return -1;
    }

    synchronized void onPlaylistChanged() {
        activeDirectTrack = null;
        ytStore.assignLastWebUrl(null);
        ytStore.save();
        YouTubeStore.SavedPlaylist pl = ytStore.getActivePlaylist();
        if (pl != null) {
            YouTubeStore.YtState state = ytStore.getState();
            ytPlayerView.setFullWebMode(state.fullWebMode);
            YouTubeStore.Track cur = ytStore.getCurrentTrack();
            if (cur != null) {
                ytPlayerView.loadTrack(cur.videoId, pl.playlistId, true);
            } else if (state.fullWebMode && !state.videoOnly) {
                ytPlayerView.loadTrack(null, pl.playlistId, true);
            } else {
                // A fresh/empty playlist must not leave the previous playlist's video playing.
                ytPlayerView.stopAndReset();
            }
            scrollPlayerIntoView();
        } else if (ytPlayerView != null) {
            ytPlayerView.stopAndReset();
        }
        host.onRefreshDeckRequested();
    }

    /** Bring the YouTube card to the top of the main scroller, then the video to the top of the player. */
    private void scrollPlayerIntoView() {
        if (ytCard == null) return;
        ytCard.post(() -> {
            int y = 0;
            View node = ytCard;
            while (node != null && !(node.getParent() instanceof ScrollView)) {
                y += node.getTop();
                if (!(node.getParent() instanceof View)) {
                    node = null;
                    break;
                }
                node = (View) node.getParent();
            }
            if (node != null && node.getParent() instanceof ScrollView) {
                y += node.getTop();
                ((ScrollView) node.getParent()).smoothScrollTo(0, Math.max(0, y - UiStyle.dp(activity, 6)));
            }
            if (ytPlayerView != null) ytPlayerView.revealVideo();
        });
    }

    private int videoOnlyHeightPx() {
        // Tall enough for the YouTube player itself. A tight 16:9 crop showed only the
        // black page behind the picture.
        boolean web = ytPlayerView != null && ytPlayerView.isFullWebActive();
        return UiStyle.dp(activity, web ? 330 : 205);
    }

    /** Saves the currently playing track to a Kokerqualizer playlist or opens it in the YouTube app. */
    private void showSaveCurrentTrackDialog() {
        if (ytPlayerView == null || host.isHostDestroyed()) return;
        final YouTubeStore.Track fallback = activeDirectTrack != null ? activeDirectTrack : ytStore.getCurrentTrack();
        ytPlayerView.queryLiveTrack((liveId, liveTitle, liveAuthor) -> {
            if (host.isHostDestroyed()) return;
            String vid = (liveId != null && !liveId.isEmpty())
                    ? liveId
                    : (fallback != null ? fallback.videoId : "");
            if (vid == null || vid.isEmpty()) {
                KokerStatus.show(activity, "Play a song first to save it");
                return;
            }
            String title = (liveTitle != null && !liveTitle.isEmpty())
                    ? liveTitle
                    : (fallback != null && !fallback.title.isEmpty() ? fallback.title : ("YouTube Track " + vid));
            String channel = (liveAuthor != null && !liveAuthor.isEmpty())
                    ? liveAuthor
                    : (fallback != null ? fallback.channel : "");
            String dur = (fallback != null && vid.equals(fallback.videoId)) ? fallback.duration : "";
            final YouTubeStore.Track track = new YouTubeStore.Track(vid, title, channel, dur);

            final List<YouTubeStore.SavedPlaylist> playlists = ytStore.getPlaylists();
            final String[] items = new String[playlists.size() + 2];
            for (int i = 0; i < playlists.size(); i++) {
                YouTubeStore.SavedPlaylist pl = playlists.get(i);
                items[i] = "🎵 " + pl.name + " (" + pl.tracks.size() + ")";
            }
            items[playlists.size()] = "+ New Kokerqualizer playlist…";
            items[playlists.size() + 1] = "▶ Open in YouTube app (save to YT account)";

            AlertDialog dlg = new AlertDialog.Builder(activity)
                    .setTitle("Save: " + title)
                    .setItems(items, (d, which) -> {
                        if (which < playlists.size()) {
                            YouTubeStore.SavedPlaylist target = playlists.get(which);
                            boolean added = ytStore.addTrackToPlaylist(target.id, track);
                            KokerStatus.show(activity, added
                                    ? ("Saved to " + target.name)
                                    : ("Already in " + target.name));
                            refreshCard();
                            host.onRefreshYouTubeSubPanelIfOpen();
                        } else if (which == playlists.size()) {
                            showCreateLocalPlaylistDialog(track);
                        } else {
                            openInYouTubeApp(track.videoId);
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .create();
            dlg.setOnDismissListener(d -> {
                if (ytPlayerView != null) {
                    ytPlayerView.dismissYouTubeBottomSheet();
                    ytPlayerView.postDelayed(ytPlayerView::dismissYouTubeBottomSheet, 220);
                }
            });
            dlg.show();
        });
    }

    private void showCreateLocalPlaylistDialog(final YouTubeStore.Track initialTrack) {
        EditText et = new EditText(activity);
        et.setHint("Playlist name (e.g. Car Bangers)");
        et.setSingleLine(true);
        int pad = UiStyle.dp(activity, 16);
        et.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(activity)
                .setTitle("New Kokerqualizer Playlist")
                .setView(et)
                .setPositiveButton("Create & Save", (d, w) -> {
                    String name = et.getText().toString().trim();
                    YouTubeStore.SavedPlaylist created = ytStore.createLocalPlaylist(
                            name.isEmpty() ? "My Playlist" : name, initialTrack);
                    KokerStatus.show(activity, "Saved to " + created.name);
                    refreshCard();
                    host.onRefreshYouTubeSubPanelIfOpen();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void openInYouTubeApp(String videoId) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://www.youtube.com/watch?v=" + YouTubeUrls.sanitize(videoId)));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(i);
        } catch (Throwable t) {
            KokerStatus.show(activity, "Could not open YouTube app");
        }
    }

    void onFullWebChanged(boolean fullWeb) {
        if (!fullWeb && ytStore != null && ytStore.getActivePlaylist() == null) {
            ytStore.assignLastWebUrl(null);
            ytStore.save();
        }
        if (ytPlayerView != null) {
            ytPlayerView.setFullWebMode(fullWeb);
        }
        refreshCard();
    }

    /**
     * Error 2 must be seen twice on the same video. Every skip shares the auto-advance
     * debounce and stops after four consecutive failures.
     */
    private synchronized boolean beginUnavailableSkip(int errorCode) {
        String vid = ytPlayerView != null ? ytPlayerView.getCurrentVideoId() : null;
        if (vid == null) vid = "";
        if (errorCode == 2) {
            if (vid.equals(unavailableVideoId)) {
                unavailableError2Count++;
            } else {
                unavailableVideoId = vid;
                unavailableError2Count = 1;
            }
            if (unavailableError2Count < 2) return false;
        } else {
            unavailableVideoId = vid;
            unavailableError2Count = 0;
        }
        long now = System.currentTimeMillis();
        if (now - lastAutoAdvanceMs < AUTO_ADVANCE_GUARD_MS) return false;
        if (consecutiveYtErrors >= 4) return false;
        consecutiveYtErrors++;
        lastAutoAdvanceMs = now;
        return true;
    }

    /** Cycle labels stay exact. {@code %.2g} turns 1.25 into 1.3. */
    private static String formatSpeedLabel(float speed) {
        if (Math.abs(speed - 0.75f) < 0.02f) return "0.75x";
        if (Math.abs(speed - 1.0f) < 0.02f) return "1x";
        if (Math.abs(speed - 1.25f) < 0.02f) return "1.25x";
        if (Math.abs(speed - 1.5f) < 0.02f) return "1.5x";
        String raw = Float.toString(speed);
        if (raw.endsWith(".0")) raw = raw.substring(0, raw.length() - 2);
        return raw + "x";
    }
}
