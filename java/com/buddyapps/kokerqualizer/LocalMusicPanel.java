package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

/**
 * UI for the Offline Local Music Folder Player:
 * - Full slide-out drawer panel ({@link #buildLocalMusicPanel})
 * - Compact Main Deck card ({@link DeckCard})
 */
final class LocalMusicPanel {
    private LocalMusicPanel() {}

    static View buildLocalMusicPanel(Context ctx, DrawerPanels.Host host, String[] filterRef) {
        EqStore store = EqStore.get(ctx);
        EqStore.Settings s = store.getSettings();
        EqStore.EqPreset active = store.getActivePreset();
        int accent = UiStyle.resolveAccent(s, active);
        LocalMusicPlayer player = LocalMusicPlayer.get(ctx);
        player.ensureLoadedAsync(null);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);

        // 1. Folder Header Card
        LinearLayout folderCard = DrawerPanels.makeCard(ctx, accent);
        TextView title = new TextView(ctx);
        title.setText("📂  Offline Local Music Folder");
        title.setTextColor(UiStyle.TEXT_PRIMARY);
        title.setTextSize(15.5f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        folderCard.addView(title);

        TextView folderInfo = new TextView(ctx);
        folderInfo.setTextColor(UiStyle.TEXT_SECONDARY);
        folderInfo.setTextSize(12f);
        folderInfo.setPadding(0, UiStyle.dp(ctx, 4), 0, UiStyle.dp(ctx, 10));
        folderInfo.setText(folderStatus(player));
        folderCard.addView(folderInfo);
        final ActivePanel panelState = new ActivePanel(ctx, folderInfo);

        LinearLayout btnRow = new LinearLayout(ctx);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView pickBtn = UiStyle.makePill(ctx, player.hasFolder() ? "📂 Change Folder" : "📂 Pick Music Folder", true, accent);
        pickBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            host.requestPickLocalMusicFolder();
        });
        btnRow.addView(pickBtn, UiStyle.rowLp(1.3f, UiStyle.dp(ctx, 8)));

        TextView scanBtn = UiStyle.makePill(ctx, "↻ Rescan", false, accent);
        scanBtn.setEnabled(player.hasFolder() && !player.isScanning());
        scanBtn.setAlpha(player.hasFolder() ? 1f : 0.45f);
        scanBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            player.rescanAsync(() -> host.onStateMutated());
        });
        btnRow.addView(scanBtn, UiStyle.rowLp(0.8f, UiStyle.dp(ctx, 8)));

        TextView vizBtn = UiStyle.makePill(ctx, "⛶ Full Viz", false, accent);
        vizBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            try {
                ctx.startActivity(new Intent(ctx, FullscreenVizActivity.class));
            } catch (Throwable ignored) {}
        });
        btnRow.addView(vizBtn, UiStyle.rowLp(0.9f, 0));
        folderCard.addView(btnRow);
        root.addView(folderCard);

        // 2. Now Playing & Transport Card
        List<LocalMusicPlayer.Track> allTracks = player.getTracks();
        if (!allTracks.isEmpty()) {
            LinearLayout npCard = DrawerPanels.makeCard(ctx, accent);
            LocalMusicPlayer.Track cur = player.getCurrentTrack();

            LinearLayout npHdr = new LinearLayout(ctx);
            npHdr.setOrientation(LinearLayout.HORIZONTAL);
            npHdr.setGravity(Gravity.CENTER_VERTICAL);

            TextView npTitle = new TextView(ctx);
            npTitle.setText(cur != null ? cur.title : allTracks.get(0).title);
            npTitle.setTextColor(accent);
            npTitle.setTextSize(14.5f);
            npTitle.setTypeface(null, android.graphics.Typeface.BOLD);
            npTitle.setSingleLine(true);
            npTitle.setEllipsize(TextUtils.TruncateAt.END);
            npHdr.addView(npTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView fmtBadge = new TextView(ctx);
            fmtBadge.setText(cur != null ? cur.format : allTracks.get(0).format);
            fmtBadge.setTextColor(accent);
            fmtBadge.setTextSize(10f);
            fmtBadge.setTypeface(null, android.graphics.Typeface.BOLD);
            fmtBadge.setPadding(UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 3), UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 3));
            fmtBadge.setBackground(UiStyle.roundRect(EqStore.withAlpha(accent, 34), accent, UiStyle.dp(ctx, 1), UiStyle.dp(ctx, 8)));
            npHdr.addView(fmtBadge, UiStyle.wrapLp(UiStyle.dp(ctx, 8), 0));
            npCard.addView(npHdr);

            // Progress bar & timestamps
            LinearLayout timeRow = new LinearLayout(ctx);
            timeRow.setOrientation(LinearLayout.HORIZONTAL);
            timeRow.setPadding(0, UiStyle.dp(ctx, 8), 0, UiStyle.dp(ctx, 2));
            TextView posTv = new TextView(ctx);
            posTv.setText(LocalMusicPlayer.formatTimeMs(player.getPositionMs()));
            posTv.setTextColor(UiStyle.TEXT_MUTED);
            posTv.setTextSize(10.5f);
            timeRow.addView(posTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView durTv = new TextView(ctx);
            durTv.setText(LocalMusicPlayer.formatTimeMs(player.getDurationMs()));
            durTv.setTextColor(UiStyle.TEXT_MUTED);
            durTv.setTextSize(10.5f);
            durTv.setGravity(Gravity.END);
            timeRow.addView(durTv);
            npCard.addView(timeRow);

            final boolean[] seeking = {false};
            SeekBar seek = new SeekBar(ctx);
            seek.setContentDescription("Track position");
            seek.setMax(1000);
            UiStyle.tintSeekBar(seek, accent);
            seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    int dur = player.getDurationMs();
                    if (dur > 0) {
                        posTv.setText(LocalMusicPlayer.formatTimeMs((int) ((progress / 1000f) * dur)));
                    }
                }
                @Override public void onStartTrackingTouch(SeekBar sb) { seeking[0] = true; }
                @Override public void onStopTrackingTouch(SeekBar sb) {
                    seeking[0] = false;
                    int dur = player.getDurationMs();
                    if (dur > 0) {
                        player.seekTo((int) ((sb.getProgress() / 1000f) * dur));
                    }
                }
            });
            npCard.addView(seek);

            // Transport controls row
            LinearLayout ctrlRow = new LinearLayout(ctx);
            ctrlRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cLp.topMargin = UiStyle.dp(ctx, 8);

            TextView shufBtn = UiStyle.makePill(ctx, "🔀", player.isShuffle(), accent);
            shufBtn.setContentDescription("Toggle shuffle");
            shufBtn.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                player.setShuffle(!player.isShuffle());
                UiStyle.stylePill(ctx, shufBtn, player.isShuffle(), accent);
            });

            TextView prevBtn = UiStyle.makePill(ctx, "⏮", false, accent);
            prevBtn.setContentDescription("Previous local track");
            prevBtn.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                player.skipPrev();
            });

            TextView playBtn = UiStyle.makePill(ctx, player.isPlaying() ? "⏸ Pause" : "▶ Play", true, accent);
            playBtn.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                player.togglePlayPause();
            });

            TextView nextBtn = UiStyle.makePill(ctx, "⏭", false, accent);
            nextBtn.setContentDescription("Next local track");
            nextBtn.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                player.skipNext();
            });

            TextView repBtn = UiStyle.makePill(ctx, "🔂", player.isRepeatOne(), accent);
            repBtn.setContentDescription("Toggle repeat one");
            repBtn.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                player.setRepeatOne(!player.isRepeatOne());
                UiStyle.stylePill(ctx, repBtn, player.isRepeatOne(), accent);
            });

            int g = UiStyle.dp(ctx, 5);
            ctrlRow.addView(shufBtn, UiStyle.rowLp(0.75f, g));
            ctrlRow.addView(prevBtn, UiStyle.rowLp(0.85f, g));
            ctrlRow.addView(playBtn, UiStyle.rowLp(1.45f, g));
            ctrlRow.addView(nextBtn, UiStyle.rowLp(0.85f, g));
            ctrlRow.addView(repBtn, UiStyle.rowLp(0.75f, 0));
            npCard.addView(ctrlRow, cLp);

            // Live seekbar & play state ticker while panel is attached
            final Handler h = new Handler(Looper.getMainLooper());
            final Runnable progressTick = new Runnable() {
                @Override public void run() {
                    if (!npCard.isAttachedToWindow()) return;
                    LocalMusicPlayer.Track now = player.getCurrentTrack();
                    if (now != null) {
                        npTitle.setText(now.title);
                        fmtBadge.setText(now.format);
                    }
                    playBtn.setText(player.isPlaying() ? "⏸ Pause" : "▶ Play");
                    int dur = player.getDurationMs();
                    int pos = player.getPositionMs();
                    durTv.setText(LocalMusicPlayer.formatTimeMs(dur));
                    if (!seeking[0]) {
                        posTv.setText(LocalMusicPlayer.formatTimeMs(pos));
                        seek.setProgress(dur > 0 ? Math.min(1000, Math.round((pos * 1000f) / dur)) : 0);
                    }
                    h.postDelayed(this, 500);
                }
            };
            npCard.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) {
                    h.removeCallbacks(progressTick);
                    h.post(progressTick);
                }
                @Override public void onViewDetachedFromWindow(View v) {
                    h.removeCallbacks(progressTick);
                }
            });

            root.addView(npCard);

            // 3. Search Filter + Track List Card
            LinearLayout listCard = DrawerPanels.makeCard(ctx, UiStyle.BORDER_SUBTLE);
            EditText search = new EditText(ctx);
            search.setHint("Filter songs by title or format (e.g. flac)...");
            search.setHintTextColor(UiStyle.TEXT_MUTED);
            search.setTextColor(UiStyle.TEXT_PRIMARY);
            search.setTextSize(13f);
            search.setSingleLine(true);
            search.setPadding(UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 9), UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 9));
            search.setBackground(UiStyle.roundRect(UiStyle.SURFACE_ELEV, UiStyle.BORDER_SUBTLE, UiStyle.dp(ctx, 1), UiStyle.dp(ctx, 12)));
            if (filterRef != null && filterRef[0] != null) search.setText(filterRef[0]);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            sLp.bottomMargin = UiStyle.dp(ctx, 10);
            listCard.addView(search, sLp);

            LinearLayout rowsContainer = new LinearLayout(ctx);
            rowsContainer.setOrientation(LinearLayout.VERTICAL);
            listCard.addView(rowsContainer);

            final boolean[] showAll = new boolean[]{false};
            final Runnable[] rowsJob = new Runnable[1];
            rowsJob[0] = () -> {
                rowsContainer.removeAllViews();
                String q = filterRef != null && filterRef[0] != null ? filterRef[0].trim().toLowerCase(Locale.US) : "";
                int curIdx = player.getCurrentIndex();
                int matched = 0;
                int shown = 0;
                for (int i = 0; i < allTracks.size(); i++) {
                    LocalMusicPlayer.Track t = allTracks.get(i);
                    if (!q.isEmpty()
                            && !t.title.toLowerCase(Locale.US).contains(q)
                            && !t.format.toLowerCase(Locale.US).contains(q)) {
                        continue;
                    }
                    matched++;
                    if (!showAll[0] && shown >= INITIAL_ROW_CAP) continue;
                    final int idx = i;
                    boolean isCur = (i == curIdx);
                    LinearLayout row = new LinearLayout(ctx);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 10));
                    row.setBackground(UiStyle.roundRect(
                            isCur ? EqStore.withAlpha(accent, 34) : UiStyle.SURFACE_ELEV,
                            isCur ? accent : UiStyle.BORDER_SUBTLE,
                            UiStyle.dp(ctx, isCur ? 1.2f : 0.8f),
                            UiStyle.dp(ctx, 12)));

                    TextView num = new TextView(ctx);
                    num.setText(isCur && player.isPlaying() ? "▶" : String.valueOf(i + 1));
                    num.setTextColor(isCur ? accent : UiStyle.TEXT_MUTED);
                    num.setTextSize(11.5f);
                    num.setTypeface(null, android.graphics.Typeface.BOLD);
                    num.setMinWidth(UiStyle.dp(ctx, 26));
                    row.addView(num);

                    TextView nameTv = new TextView(ctx);
                    nameTv.setText(t.title);
                    nameTv.setTextColor(isCur ? accent : UiStyle.TEXT_PRIMARY);
                    nameTv.setTextSize(13f);
                    nameTv.setTypeface(null, isCur ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
                    nameTv.setSingleLine(true);
                    nameTv.setEllipsize(TextUtils.TruncateAt.END);
                    row.addView(nameTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                    TextView fmt = new TextView(ctx);
                    fmt.setText(t.format);
                    fmt.setTextColor(isCur ? accent : UiStyle.TEXT_MUTED);
                    fmt.setTextSize(9.5f);
                    fmt.setTypeface(null, android.graphics.Typeface.BOLD);
                    fmt.setPadding(UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 2), UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 2));
                    fmt.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE, UiStyle.dp(ctx, 0.8f), UiStyle.dp(ctx, 6)));
                    row.addView(fmt, UiStyle.wrapLp(UiStyle.dp(ctx, 6), 0));

                    row.setOnClickListener(v -> {
                        UiStyle.hapticTick(v, ctx);
                        player.playTrackAt(idx);
                    });

                    LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    rLp.bottomMargin = UiStyle.dp(ctx, 6);
                    rowsContainer.addView(row, rLp);
                    shown++;
                }
                if (!showAll[0] && matched > INITIAL_ROW_CAP) {
                    TextView more = new TextView(ctx);
                    more.setText("Show all " + matched + " songs");
                    more.setTextColor(accent);
                    more.setTextSize(13f);
                    more.setTypeface(null, android.graphics.Typeface.BOLD);
                    more.setPadding(UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 10));
                    more.setOnClickListener(v -> {
                        showAll[0] = true;
                        rowsJob[0].run();
                    });
                    rowsContainer.addView(more);
                }
                if (shown == 0) {
                    TextView none = new TextView(ctx);
                    none.setText("No songs match \"" + q + "\".");
                    none.setTextColor(UiStyle.TEXT_MUTED);
                    none.setTextSize(12.5f);
                    none.setPadding(UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 8));
                    rowsContainer.addView(none);
                }
            };
            rowsJob[0].run();

            final Handler searchHandler = new Handler(Looper.getMainLooper());
            final Runnable[] pendingSearch = new Runnable[1];
            search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence cs, int st, int c, int a) {}
                @Override public void onTextChanged(CharSequence cs, int st, int b, int c) {
                    if (filterRef != null) filterRef[0] = cs != null ? cs.toString() : "";
                    if (pendingSearch[0] != null) searchHandler.removeCallbacks(pendingSearch[0]);
                    pendingSearch[0] = () -> rowsJob[0].run();
                    searchHandler.postDelayed(pendingSearch[0], SEARCH_DEBOUNCE_MS);
                }
                @Override public void afterTextChanged(Editable e) {}
            });

            root.addView(listCard);
            panelState.npTitle = npTitle;
            panelState.fmtBadge = fmtBadge;
            panelState.playBtn = playBtn;
            panelState.populateRows = rowsJob[0];
        } else if (player.hasFolder() && !player.isScanning()) {
            LinearLayout emptyCard = DrawerPanels.makeCard(ctx, UiStyle.BORDER_SUBTLE);
            TextView msg = new TextView(ctx);
            msg.setText("No audio files found in \"" + player.getFolderLabel() + "\". Pick another folder containing " + formatsPhrase() + " tracks.");
            msg.setTextColor(UiStyle.TEXT_SECONDARY);
            msg.setTextSize(12.5f);
            emptyCard.addView(msg);
            root.addView(emptyCard);
        }

        root.setTag(panelState);
        return root;
    }

    private static final int INITIAL_ROW_CAP = 48;
    private static final long SEARCH_DEBOUNCE_MS = 120L;

    /**
     * Updates the open local-music panel in place. Does not touch the search field,
     * so a playback tick can refresh the header and rows without dropping the keyboard.
     */
    static void refreshActivePanelIfPresent(View container, Context ctx) {
        ActivePanel panel = findActivePanel(container);
        if (panel != null) panel.refresh();
    }

    private static ActivePanel findActivePanel(View v) {
        if (v == null) return null;
        Object tag = v.getTag();
        if (tag instanceof ActivePanel) return (ActivePanel) tag;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) {
                ActivePanel found = findActivePanel(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String formatsPhrase() {
        if (Build.VERSION.SDK_INT >= 29) return "MP3, FLAC, WAV, M4A, AAC, OGG & OPUS";
        return "MP3, FLAC, WAV, M4A, AAC & OGG";
    }

    private static String folderStatus(LocalMusicPlayer player) {
        if (player.isScanning()) return "Scanning " + player.getFolderLabel() + "...";
        if (!player.hasFolder()) {
            return "No folder chosen yet. Plays " + formatsPhrase()
                    + " with full 15-band DSP and zero storage permissions.";
        }
        String text = "Folder: " + player.getFolderLabel() + "  •  " + player.getTrackCount() + " audio files";
        if (player.isScanTruncated()) {
            text += ". Scan stopped at 500 songs or a folder deeper than 3 levels. Some tracks are not listed.";
        }
        return text;
    }

    private static final class ActivePanel {
        final Context ctx;
        final TextView folderInfo;
        TextView npTitle;
        TextView fmtBadge;
        TextView playBtn;
        Runnable populateRows;

        ActivePanel(Context ctx, TextView folderInfo) {
            this.ctx = ctx;
            this.folderInfo = folderInfo;
        }

        void refresh() {
            LocalMusicPlayer player = LocalMusicPlayer.get(ctx);
            if (folderInfo != null) folderInfo.setText(folderStatus(player));
            LocalMusicPlayer.Track now = player.getCurrentTrack();
            if (now != null) {
                if (npTitle != null) npTitle.setText(now.title);
                if (fmtBadge != null) fmtBadge.setText(now.format);
            }
            if (playBtn != null) playBtn.setText(player.isPlaying() ? "⏸ Pause" : "▶ Play");
            if (populateRows != null) populateRows.run();
        }
    }

    /**
     * Compact Offline Music card displayed on the Main Deck when enabled in Settings
     * or while a local track is actively loaded/playing.
     */
    static final class DeckCard {
        private final Context ctx;
        private final Runnable onOpenLibrary;
        private LinearLayout card;
        private TextView badgeTv;
        private TextView trackTv;
        private TextView prevBtn;
        private TextView playBtn;
        private TextView nextBtn;
        private TextView stopBtn;
        private TextView libBtn;

        DeckCard(Context ctx, Runnable onOpenLibrary) {
            this.ctx = ctx;
            this.onOpenLibrary = onOpenLibrary;
        }

        View build() {
            card = DrawerPanels.makeCard(ctx, UiStyle.BORDER_SUBTLE);

            LinearLayout hdr = new LinearLayout(ctx);
            hdr.setOrientation(LinearLayout.HORIZONTAL);
            hdr.setGravity(Gravity.CENTER_VERTICAL);

            TextView title = new TextView(ctx);
            title.setText("📂 OFFLINE MUSIC");
            title.setTextColor(UiStyle.TEXT_MUTED);
            title.setTextSize(10.5f);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            title.setLetterSpacing(0.08f);
            hdr.addView(title);

            badgeTv = new TextView(ctx);
            badgeTv.setTextColor(UiStyle.TEXT_SECONDARY);
            badgeTv.setTextSize(10.5f);
            badgeTv.setSingleLine(true);
            badgeTv.setEllipsize(TextUtils.TruncateAt.END);
            badgeTv.setPadding(UiStyle.dp(ctx, 8), 0, UiStyle.dp(ctx, 8), 0);
            hdr.addView(badgeTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            libBtn = UiStyle.makePill(ctx, "📂 Library", false, UiStyle.ACCENT_GREEN);
            libBtn.setTextSize(10.5f);
            libBtn.setPadding(UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 5), UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 5));
            libBtn.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                if (onOpenLibrary != null) onOpenLibrary.run();
            });
            hdr.addView(libBtn);
            card.addView(hdr);

            trackTv = new TextView(ctx);
            trackTv.setTextSize(13f);
            trackTv.setTypeface(null, android.graphics.Typeface.BOLD);
            trackTv.setSingleLine(true);
            trackTv.setEllipsize(TextUtils.TruncateAt.END);
            trackTv.setPadding(0, UiStyle.dp(ctx, 7), 0, UiStyle.dp(ctx, 8));
            trackTv.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                if (onOpenLibrary != null) onOpenLibrary.run();
            });
            card.addView(trackTv);

            LinearLayout ctrl = new LinearLayout(ctx);
            ctrl.setOrientation(LinearLayout.HORIZONTAL);
            int g = UiStyle.dp(ctx, 6);

            LocalMusicPlayer player = LocalMusicPlayer.get(ctx);
            prevBtn = UiStyle.makePill(ctx, "⏮", false, UiStyle.ACCENT_GREEN);
            prevBtn.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                player.skipPrev();
            });
            playBtn = UiStyle.makePill(ctx, "▶ Play", true, UiStyle.ACCENT_GREEN);
            playBtn.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                if (player.getTrackCount() == 0) {
                    if (onOpenLibrary != null) onOpenLibrary.run();
                } else {
                    player.togglePlayPause();
                }
            });
            nextBtn = UiStyle.makePill(ctx, "⏭", false, UiStyle.ACCENT_GREEN);
            nextBtn.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                player.skipNext();
            });
            stopBtn = UiStyle.makePill(ctx, "⏹", false, 0xFFFF5252);
            stopBtn.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                player.stopAndRelease();
            });

            ctrl.addView(prevBtn, UiStyle.rowLp(0.8f, g));
            ctrl.addView(playBtn, UiStyle.rowLp(1.6f, g));
            ctrl.addView(nextBtn, UiStyle.rowLp(0.8f, g));
            ctrl.addView(stopBtn, UiStyle.rowLp(0.7f, 0));
            card.addView(ctrl);

            return card;
        }

        void sync(EqStore.Settings s, int accent) {
            if (card == null) return;
            LocalMusicPlayer player = LocalMusicPlayer.get(ctx);
            boolean show = (s != null && s.localPlayerEnabled) || player.hasActiveTrack();
            card.setVisibility(show ? View.VISIBLE : View.GONE);
            if (!show) return;

            card.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE, UiStyle.dp(ctx, 1), UiStyle.dp(ctx, 18)));
            UiStyle.stylePill(ctx, libBtn, false, accent);
            UiStyle.stylePill(ctx, prevBtn, false, accent);
            UiStyle.stylePill(ctx, nextBtn, false, accent);
            UiStyle.stylePill(ctx, stopBtn, false, 0xFFFF5252);

            LocalMusicPlayer.Track cur = player.getCurrentTrack();
            boolean playing = player.isPlaying();
            if (cur != null) {
                badgeTv.setText(player.getFolderLabel() + " • " + cur.format);
                trackTv.setText((playing ? "♪ " : "⏸ ") + cur.title);
                trackTv.setTextColor(playing ? accent : UiStyle.TEXT_PRIMARY);
                playBtn.setText(playing ? "⏸ Pause" : "▶ Play");
                UiStyle.stylePill(ctx, playBtn, playing, accent);
            } else if (player.isScanning()) {
                badgeTv.setText("Scanning...");
                trackTv.setText("Scanning " + player.getFolderLabel() + "...");
                trackTv.setTextColor(UiStyle.TEXT_SECONDARY);
                playBtn.setText("▶ Play");
                UiStyle.stylePill(ctx, playBtn, false, accent);
            } else if (player.hasFolder() && player.getTrackCount() > 0) {
                badgeTv.setText(player.getFolderLabel() + " • " + player.getTrackCount() + " songs");
                trackTv.setText("Ready — tap Play or open Library");
                trackTv.setTextColor(UiStyle.TEXT_SECONDARY);
                playBtn.setText("▶ Play");
                UiStyle.stylePill(ctx, playBtn, false, accent);
            } else {
                badgeTv.setText("MP3 • FLAC • WAV");
                trackTv.setText("Tap Library to choose your local music folder");
                trackTv.setTextColor(UiStyle.TEXT_SECONDARY);
                playBtn.setText("📂 Pick Folder");
                UiStyle.stylePill(ctx, playBtn, true, accent);
            }
        }
    }
}
