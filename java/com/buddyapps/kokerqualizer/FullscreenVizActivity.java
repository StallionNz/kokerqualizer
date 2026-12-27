package com.buddyapps.kokerqualizer;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Random;

/**
 * Full-screen OLED Visualizer & Now-Playing showcase mode.
 *
 * <p>Displays all 14 visualizer styles (including procedural ∞ Infinite visuals and custom color
 * palettes) edge-to-edge with a translucent floating HUD (top: mode/remix/palette/exit,
 * bottom: live track, transport controls, preset cycle, and mode strip). Tap canvas to
 * hide/show HUD; swipe left/right to cycle visual styles.
 */
public class FullscreenVizActivity extends Activity {
    private static final long AUTO_CYCLE_MS = 20_000L;
    private static final int REQ_AUDIO_PERMISSION = 3101;

    private EqStore store;
    private EqEngine engine;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random rng = new Random();

    private FrameLayout rootFrame;
    private VisualizerView vizView;
    private LinearLayout topHud;
    private LinearLayout bottomHud;
    private HorizontalScrollView modeScroll;
    private TextView modeTitleTv;
    private TextView micHintBtn;
    private TextView paletteBtn;
    private TextView nowPlayingTv;
    private TextView presetBtn;
    private TextView playPauseBtn;
    private final TextView[] modeBtns = new TextView[EqStore.VIZ_MODE_COUNT];
    private boolean hudVisible = true;
    private int lastScrolledMode = -1;
    private float downX, downY;

    private final Runnable nowPlayingPoller = new Runnable() {
        @Override
        public void run() {
            refreshNowPlaying();
            handler.postDelayed(this, 1400L);
        }
    };

    private final Runnable autoCycleTask = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            EqStore.Settings s = store.getSettingsSnapshot();
            if (!s.vizAutoCycle) return;
            int nextMode = (s.visualizerMode + 1) % EqStore.VIZ_MODE_COUNT;
            if (nextMode == EqStore.VIZ_INFINITE) {
                int nextSeed = nextSeed(s.vizSeed);
                store.updateSettings(st -> {
                    st.visualizerMode = nextMode;
                    st.vizSeed = nextSeed;
                });
            } else {
                store.updateSettings(st -> st.visualizerMode = nextMode);
            }
            syncVisuals();
            handler.postDelayed(this, AUTO_CYCLE_MS);
        }
    };

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!isFinishing() && !isDestroyed()) {
                syncVisuals();
            }
        }
    };

    private final BroadcastReceiver shutdownReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            finish();
        }
    };

    private int nextSeed(int current) {
        int next = rng.nextInt(1_000_000) + 1;
        return next == current ? (next + 7919) : next;
    }

    @SuppressWarnings("deprecation")
    private void applyLegacyBlackBars() {
        if (Build.VERSION.SDK_INT < 35) {
            getWindow().setStatusBarColor(0xFF000000);
            getWindow().setNavigationBarColor(0xFF000000);
        }
    }

    @SuppressWarnings("deprecation")
    private void applySystemBarsVisibility(boolean showBars) {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController ctrl = getWindow().getInsetsController();
            if (ctrl != null) {
                ctrl.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                ctrl.setSystemBarsAppearance(
                        0,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                if (showBars) {
                    ctrl.show(WindowInsets.Type.systemBars());
                } else {
                    ctrl.hide(WindowInsets.Type.systemBars());
                }
            }
        } else {
            View decor = getWindow().getDecorView();
            if (decor != null) {
                int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
                if (!showBars) {
                    flags |= View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION;
                }
                decor.setSystemUiVisibility(flags);
            }
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = EqStore.get(this);
        UiStyle.applyTheme(store.getSettings().appTheme);
        engine = EqEngine.get(this);

        applyLegacyBlackBars();

        buildLayout();
        setContentView(rootFrame);

        int pad = UiStyle.dp(this, 12);
        UiStyle.applyEdgeToEdgeInsets(rootFrame, topHud, pad, bottomHud, pad);

        IntentFilter sf = new IntentFilter(EqService.ACTION_APP_SHUTDOWN);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(shutdownReceiver, sf, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(shutdownReceiver, sf);
        }
    }

    private void buildLayout() {
        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(0xFF000000);

        vizView = new VisualizerView(this);
        vizView.setInteractiveAccessibility(true, "Visualizer canvas. Tap to hide controls");
        vizView.setOnClickListener(v -> toggleHud());
        vizView.setOnTouchListener((v, ev) -> {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downX = ev.getRawX();
                downY = ev.getRawY();
                return true;
            } else if (action == MotionEvent.ACTION_UP) {
                float dx = ev.getRawX() - downX;
                float dy = ev.getRawY() - downY;
                float swipeMin = UiStyle.dpf(this, 68f);
                if (Math.abs(dx) > swipeMin && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                    UiStyle.hapticTick(v, this);
                    stepVisualMode(dx < 0 ? 1 : -1);
                } else if (Math.abs(dx) < UiStyle.dpf(this, 18f) && Math.abs(dy) < UiStyle.dpf(this, 18f)) {
                    v.performClick();
                }
                return true;
            }
            return false;
        });
        rootFrame.addView(vizView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Top floating HUD bar
        topHud = new LinearLayout(this);
        topHud.setOrientation(LinearLayout.HORIZONTAL);
        topHud.setGravity(Gravity.CENTER_VERTICAL);
        topHud.setBackgroundColor(0x9905060A);
        int hPad = UiStyle.dp(this, 14);
        int vPad = UiStyle.dp(this, 10);
        topHud.setPadding(hPad, vPad, hPad, vPad);

        modeTitleTv = new TextView(this);
        modeTitleTv.setTextColor(UiStyle.TEXT_PRIMARY);
        modeTitleTv.setTextSize(14f);
        modeTitleTv.setTypeface(null, android.graphics.Typeface.BOLD);
        modeTitleTv.setSingleLine(true);
        modeTitleTv.setEllipsize(TextUtils.TruncateAt.END);
        topHud.addView(modeTitleTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        micHintBtn = UiStyle.makePill(this, "🎤 Enable Mic", true, 0xFFFFB300);
        micHintBtn.setContentDescription("Grant microphone access for live visualizer");
        micHintBtn.setTextSize(11f);
        micHintBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO_PERMISSION);
        });
        topHud.addView(micHintBtn, UiStyle.wrapLp(UiStyle.dp(this, 6), 0));

        TextView remixBtn = UiStyle.makePill(this, "🎲 Remix", false, UiStyle.ACCENT_GREEN);
        remixBtn.setContentDescription("Generate new infinite visual");
        remixBtn.setTextSize(11f);
        remixBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            int seed = nextSeed(store.getSettingsSnapshot().vizSeed);
            store.updateSettings(s -> {
                s.visualizerMode = EqStore.VIZ_INFINITE;
                s.vizSeed = seed;
            });
            syncVisuals();
            KokerStatus.show(this, EqStore.describeInfiniteVisual(seed));
        });
        topHud.addView(remixBtn, UiStyle.wrapLp(UiStyle.dp(this, 6), 0));

        paletteBtn = UiStyle.makePill(this, "🎨 Accent", false, UiStyle.ACCENT_GREEN);
        paletteBtn.setContentDescription("Cycle visualizer color palette");
        paletteBtn.setTextSize(11f);
        paletteBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            int nextPal = (store.getSettingsSnapshot().vizPalette + 1) % EqStore.VIZ_PALETTE_COUNT;
            store.updateSettings(s -> s.vizPalette = nextPal);
            syncVisuals();
            KokerStatus.show(this, "Palette: " + EqStore.VIZ_PALETTE_LABELS[nextPal]);
        });
        topHud.addView(paletteBtn, UiStyle.wrapLp(UiStyle.dp(this, 6), 0));

        TextView exitBtn = UiStyle.makePill(this, "✕", false, 0xFFFF5252);
        exitBtn.setContentDescription("Close full-screen visualizer");
        exitBtn.setTextSize(13f);
        exitBtn.setMinWidth(UiStyle.dp(this, 44));
        exitBtn.setMinHeight(UiStyle.dp(this, 44));
        exitBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            finish();
        });
        topHud.addView(exitBtn, UiStyle.wrapLp(UiStyle.dp(this, 6), 0));

        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        rootFrame.addView(topHud, topLp);

        // Bottom floating HUD bar: now-playing, transport controls, preset pill, 14-style strip
        bottomHud = new LinearLayout(this);
        bottomHud.setOrientation(LinearLayout.VERTICAL);
        bottomHud.setBackgroundColor(0xAA05060A);
        bottomHud.setPadding(hPad, vPad, hPad, vPad);

        LinearLayout infoRow = new LinearLayout(this);
        infoRow.setOrientation(LinearLayout.HORIZONTAL);
        infoRow.setGravity(Gravity.CENTER_VERTICAL);

        nowPlayingTv = new TextView(this);
        nowPlayingTv.setTextColor(UiStyle.TEXT_PRIMARY);
        nowPlayingTv.setTextSize(13f);
        nowPlayingTv.setTypeface(null, android.graphics.Typeface.BOLD);
        nowPlayingTv.setSingleLine(true);
        nowPlayingTv.setEllipsize(TextUtils.TruncateAt.END);
        infoRow.addView(nowPlayingTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        presetBtn = UiStyle.makePill(this, "Preset", false, UiStyle.ACCENT_GREEN);
        presetBtn.setContentDescription("Switch to next equalizer preset");
        presetBtn.setTextSize(11f);
        presetBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            cyclePreset();
        });
        infoRow.addView(presetBtn, UiStyle.wrapLp(UiStyle.dp(this, 8), 0));
        bottomHud.addView(infoRow);

        LinearLayout mediaRow = new LinearLayout(this);
        mediaRow.setOrientation(LinearLayout.HORIZONTAL);
        mediaRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mrLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mrLp.topMargin = UiStyle.dp(this, 8);

        int gap = UiStyle.dp(this, 8);
        int mediaH = UiStyle.dp(this, 44);
        TextView prevBtn = UiStyle.makePill(this, "⏮ Prev", false, UiStyle.ACCENT_GREEN);
        prevBtn.setContentDescription("Previous track");
        prevBtn.setTextSize(13f);
        prevBtn.setMinHeight(mediaH);
        prevBtn.setOnClickListener(v -> { UiStyle.hapticTick(v, this); dispatchMedia(-1); });

        playPauseBtn = UiStyle.makePill(this, "⏯ Play", true, UiStyle.ACCENT_GREEN);
        playPauseBtn.setContentDescription("Play or pause");
        playPauseBtn.setTextSize(13f);
        playPauseBtn.setMinHeight(mediaH);
        playPauseBtn.setOnClickListener(v -> { UiStyle.hapticTick(v, this); dispatchMedia(0); });

        TextView nextBtn = UiStyle.makePill(this, "Next ⏭", false, UiStyle.ACCENT_GREEN);
        nextBtn.setContentDescription("Next track");
        nextBtn.setTextSize(13f);
        nextBtn.setMinHeight(mediaH);
        nextBtn.setOnClickListener(v -> { UiStyle.hapticTick(v, this); dispatchMedia(1); });

        mediaRow.addView(prevBtn, UiStyle.rowLp(1f, gap));
        mediaRow.addView(playPauseBtn, UiStyle.rowLp(1.25f, gap));
        mediaRow.addView(nextBtn, UiStyle.rowLp(1f, 0));
        bottomHud.addView(mediaRow, mrLp);

        modeScroll = new HorizontalScrollView(this);
        modeScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < EqStore.VIZ_MODE_COUNT; i++) {
            final int m = i;
            modeBtns[i] = UiStyle.makePill(this, EqStore.VIZ_MODE_LABELS[i], false, UiStyle.ACCENT_GREEN);
            modeBtns[i].setTextSize(11f);
            modeBtns[i].setOnClickListener(v -> {
                UiStyle.hapticTick(v, this);
                if (m == EqStore.VIZ_INFINITE && store.getSettingsSnapshot().visualizerMode == EqStore.VIZ_INFINITE) {
                    int seed = nextSeed(store.getSettingsSnapshot().vizSeed);
                    store.updateSettings(s -> s.vizSeed = seed);
                } else {
                    store.updateSettings(s -> s.visualizerMode = m);
                }
                syncVisuals();
            });
            modeRow.addView(modeBtns[i], UiStyle.wrapLp(i > 0 ? UiStyle.dp(this, 5) : 0, 0));
        }
        modeScroll.addView(modeRow);
        LinearLayout.LayoutParams msLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        msLp.topMargin = UiStyle.dp(this, 8);
        bottomHud.addView(modeScroll, msLp);

        FrameLayout.LayoutParams botLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        rootFrame.addView(bottomHud, botLp);
    }

    private void toggleHud() {
        hudVisible = !hudVisible;
        int vis = hudVisible ? View.VISIBLE : View.GONE;
        topHud.setVisibility(vis);
        bottomHud.setVisibility(vis);
        vizView.setInteractiveAccessibility(
                true,
                hudVisible
                        ? "Visualizer canvas. Tap to hide controls"
                        : "Visualizer canvas. Controls hidden. Tap to show controls");
        applySystemBarsVisibility(hudVisible);
    }

    private void stepVisualMode(int delta) {
        EqStore.Settings s = store.getSettingsSnapshot();
        if (s.visualizerMode == EqStore.VIZ_INFINITE && delta > 0) {
            int seed = nextSeed(s.vizSeed);
            store.updateSettings(st -> st.vizSeed = seed);
            syncVisuals();
            KokerStatus.show(this, EqStore.describeInfiniteVisual(seed));
            return;
        }
        int next = ((s.visualizerMode + delta) % EqStore.VIZ_MODE_COUNT + EqStore.VIZ_MODE_COUNT) % EqStore.VIZ_MODE_COUNT;
        store.updateSettings(st -> st.visualizerMode = next);
        syncVisuals();
        KokerStatus.show(this, next == EqStore.VIZ_INFINITE
                ? EqStore.describeInfiniteVisual(store.getSettingsSnapshot().vizSeed)
                : EqStore.vizModeLabel(next));
    }

    private void cyclePreset() {
        List<EqStore.EqPreset> list = store.getPresets();
        if (list == null || list.size() <= 1) return;
        String activeId = store.getSettingsSnapshot().activePresetId;
        int idx = 0;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(activeId)) { idx = i; break; }
        }
        EqStore.EqPreset next = list.get((idx + 1) % list.size());
        store.setActivePreset(next.id);
        engine.setAbFlatCompare(false);
        engine.triggerSmoothRamp();
        EqService.startOrRefresh(this);
        syncVisuals();
        KokerStatus.show(this, "Preset: " + next.name);
    }

    private boolean preferLocalPlayer() {
        LocalMusicPlayer local = LocalMusicPlayer.get(this);
        if (!local.hasActiveTrack()) return false;
        if (local.isPlaying()) return true;
        YouTubePlayerView.RemoteBridge yt = YouTubePlayerView.getActiveRemoteBridge();
        if (yt != null && yt.isPlaying()) return false;
        return !KokerMediaListenerService.isPlayingNow(this);
    }

    /** Resolve the volatile bridge once so shutdown cannot null-race between two reads. */
    private YouTubePlayerView.RemoteBridge preferredBridge() {
        YouTubePlayerView.RemoteBridge yt = YouTubePlayerView.getActiveRemoteBridge();
        if (yt == null || yt.getNowPlayingLabel() == null) return null;
        if (yt.isPlaying()) return yt;
        return KokerMediaListenerService.isPlayingNow(this) ? null : yt;
    }

    private void dispatchMedia(int dir) {
        if (preferLocalPlayer()) {
            LocalMusicPlayer local = LocalMusicPlayer.get(this);
            if (dir < 0) local.skipPrev();
            else if (dir > 0) local.skipNext();
            else local.togglePlayPause();
            handler.postDelayed(this::refreshNowPlaying, 200);
            return;
        }
        YouTubePlayerView.RemoteBridge yt = preferredBridge();
        if (yt != null) {
            if (dir < 0) yt.playPrev();
            else if (dir > 0) yt.playNext();
            else yt.togglePlayPause();
        } else {
            if (dir < 0) KokerMediaListenerService.skipPrev(this);
            else if (dir > 0) KokerMediaListenerService.skipNext(this);
            else KokerMediaListenerService.playPause(this);
        }
        handler.postDelayed(this::refreshNowPlaying, 250);
    }

    private void scrollModeStripTo(int modeIdx) {
        if (modeScroll == null || modeIdx < 0 || modeIdx >= modeBtns.length) return;
        final TextView target = modeBtns[modeIdx];
        if (target == null) return;
        modeScroll.post(() -> {
            if (isFinishing() || isDestroyed() || modeScroll == null) return;
            int scrollX = target.getLeft() - (modeScroll.getWidth() - target.getWidth()) / 2;
            modeScroll.smoothScrollTo(Math.max(0, scrollX), 0);
        });
    }

    private void syncVisuals() {
        EqStore.Settings s = store.getSettingsSnapshot();
        UiStyle.applyTheme(s.appTheme);
        EqStore.EqPreset p = store.getActivePreset();
        int accent = UiStyle.resolveAccent(s, p);
        boolean active = s.eqEnabled && !engine.isAbFlatCompare();

        vizView.setMode(s.visualizerMode);
        vizView.setVizSeed(s.vizSeed);
        vizView.setPalette(s.vizPalette);
        vizView.setGlowIntensity(s.vizGlowIntensity);
        vizView.setParticleDensity(s.vizParticleDensity);
        vizView.setAccentColor(accent);
        vizView.setEqActive(active);
        vizView.setDecaySpeed(s.vizDecaySpeed);
        vizView.setGradientBars(s.vizGradientBars);
        if (p != null) {
            vizView.setEqOverlayCurve(s.bandMode == EqStore.BANDS_15 ? p.bands15 : p.bands10, s.vizEqOverlay);
        }

        modeTitleTv.setTextColor(UiStyle.TEXT_PRIMARY);
        modeTitleTv.setText(s.visualizerMode == EqStore.VIZ_INFINITE
                ? EqStore.describeInfiniteVisual(s.vizSeed)
                : EqStore.vizModeLabel(s.visualizerMode));

        boolean hasMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        if (micHintBtn != null) {
            micHintBtn.setVisibility(hasMic ? View.GONE : View.VISIBLE);
        }

        int palIdx = Math.max(0, Math.min(EqStore.VIZ_PALETTE_COUNT - 1, s.vizPalette));
        paletteBtn.setText("🎨 " + EqStore.VIZ_PALETTE_LABELS[palIdx]);
        UiStyle.stylePill(this, paletteBtn, s.vizPalette != EqStore.VIZ_PAL_ACCENT, accent);
        if (p != null) {
            presetBtn.setText("★ " + p.name);
            UiStyle.stylePill(this, presetBtn, true, accent);
        }
        for (int i = 0; i < modeBtns.length; i++) {
            UiStyle.stylePill(this, modeBtns[i], s.visualizerMode == i, accent);
        }
        if (s.visualizerMode != lastScrolledMode) {
            lastScrolledMode = s.visualizerMode;
            scrollModeStripTo(s.visualizerMode);
        }
        refreshNowPlaying();
    }

    private void refreshNowPlaying() {
        if (nowPlayingTv == null || playPauseBtn == null) return;
        EqStore.Settings s = store.getSettingsSnapshot();
        EqStore.EqPreset p = store.getActivePreset();
        int accent = UiStyle.resolveAccent(s, p);

        if (preferLocalPlayer()) {
            LocalMusicPlayer local = LocalMusicPlayer.get(this);
            String lbl = local.getNowPlayingLabel();
            boolean playing = local.isPlaying();
            nowPlayingTv.setText(lbl != null ? lbl : "📂 Offline Music");
            playPauseBtn.setText(playing ? "⏸ Pause" : "▶ Play");
            UiStyle.stylePill(this, playPauseBtn, playing, accent);
            return;
        }
        YouTubePlayerView.RemoteBridge yt = preferredBridge();
        if (yt != null) {
            boolean playing = yt.isPlaying();
            nowPlayingTv.setText(yt.getNowPlayingLabel());
            playPauseBtn.setText(playing ? "⏸ Pause" : "▶ Play");
            UiStyle.stylePill(this, playPauseBtn, playing, accent);
            return;
        }
        String ext = KokerMediaListenerService.getNowPlayingLabel(this);
        boolean extPlaying = KokerMediaListenerService.isPlayingNow(this);
        nowPlayingTv.setText(ext != null ? ext : "♪ Tap canvas to hide/show controls • Swipe for visuals");
        playPauseBtn.setText(extPlaying ? "⏸ Pause" : "▶ Play");
        UiStyle.stylePill(this, playPauseBtn, extPlaying, accent);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_AUDIO_PERMISSION) {
            boolean granted = grantResults != null && grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted) {
                engine.setVisualizerPaused(false);
                engine.startVisualizerIfPermitted();
            } else {
                KokerStatus.show(this, R.string.perm_audio_without);
            }
            syncVisuals();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        EqStore.Settings s = store.getSettingsSnapshot();
        if (s.vizFullscreenKeepScreenOn) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        applySystemBarsVisibility(hudVisible);

        IntentFilter stateFilter = new IntentFilter(EqService.ACTION_STATE_BROADCAST);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(stateReceiver, stateFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(stateReceiver, stateFilter);
        }

        engine.setVisualizerPaused(false);
        engine.setVisualizerListener((bars, wave, l, r, clip, bass) ->
                vizView.updateAudio(bars, wave, l, r, clip));
        syncVisuals();
        handler.removeCallbacks(nowPlayingPoller);
        handler.postDelayed(nowPlayingPoller, 350L);
        handler.removeCallbacks(autoCycleTask);
        if (s.vizAutoCycle) {
            handler.postDelayed(autoCycleTask, AUTO_CYCLE_MS);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacksAndMessages(null);
        try { unregisterReceiver(stateReceiver); } catch (Throwable ignored) {}
        engine.setVisualizerListener(null);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        try { unregisterReceiver(shutdownReceiver); } catch (Throwable ignored) {}
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        lastScrolledMode = -1;
        syncVisuals();
    }
}
