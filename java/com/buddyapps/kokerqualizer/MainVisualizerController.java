package com.buddyapps.kokerqualizer;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;
import java.util.Random;

/**
 * Owns the spectrum card (audit P5-7): scrollable visual-mode pills (14 styles including
 * procedural ∞ Infinite visuals), Remix & Tall-Canvas pills, the {@link VisualizerView},
 * tap-to-switch/remix, optional 20s auto-cycle, mic hint and telemetry strip, plus the
 * reactive glow that pulses this card's border with the bass energy.
 *
 * <p>Capturing is gated elsewhere (audit P2-5 suspends the engine's visualiser while the card is off
 * screen); this class only draws what arrives through {@link #attach()}.
 */
class MainVisualizerController {
    private static final String TAG = "MainVisualizer";

    interface Host {
        void requestAudioPermission();

        /** The user picked a visualizer style, remixed a seed, or toggled tall canvas. */
        void onSpectrumModeChanged();

        /** Pre-amp auto-trim ran from the clip warning in the telemetry strip. */
        void onAutoTrimApplied();

        void pulseBottomBar(int alpha);

        /** EQ deck card border follows the same bass energy, one step dimmer. */
        void tintDeckGlow(int accent, int alpha, float bassEnergy);

        void resetDeckGlow();
    }

    private static final long AUTO_CYCLE_INTERVAL_MS = 20_000L;

    private final Activity act;
    private final EqStore store;
    private final EqEngine engine;
    private final Host host;
    private final Random seedRng = new Random();
    private final Handler cycleHandler = new Handler(Looper.getMainLooper());

    private LinearLayout vizCard;
    private GradientDrawable vizCardBg;
    private VisualizerView visualizerView;
    private TextView headerLbl;
    private TextView telemetryTv;
    private TextView micHintBtn;
    private TextView remixBtn;
    private TextView tallBtn;
    private TextView fullBtn;
    private final TextView[] modeBtns = new TextView[EqStore.VIZ_MODE_COUNT];
    private volatile long lastGlowMs = 0L;
    private volatile boolean wantGlow = false;
    private boolean attached = false;
    private boolean autoCycleScheduled = false;

    private final Runnable autoCycleTask = new Runnable() {
        @Override
        public void run() {
            autoCycleScheduled = false;
            if (!attached || act.isFinishing() || act.isDestroyed()) return;
            EqStore.Settings s = store.getSettingsSnapshot();
            if (!s.vizAutoCycle || s.compactDeckMode) return;
            if (engine.isVisualizerPaused()) {
                // Visualizer is covered by a drawer sub-panel: wait quietly without mutating settings.
                scheduleAutoCycleIfNeeded(s);
                return;
            }
            int nextMode = (s.visualizerMode + 1) % EqStore.VIZ_MODE_COUNT;
            if (nextMode == EqStore.VIZ_INFINITE) {
                int nextSeed = nextFreshSeed(s.vizSeed);
                store.updateSettings(st -> {
                    st.visualizerMode = nextMode;
                    st.vizSeed = nextSeed;
                });
            } else {
                store.updateSettings(st -> st.visualizerMode = nextMode);
            }
            host.onSpectrumModeChanged();
            scheduleAutoCycleIfNeeded(store.getSettingsSnapshot());
        }
    };

    MainVisualizerController(Activity act, EqStore store, EqEngine engine, Host host) {
        this.act = act;
        this.store = store;
        this.engine = engine;
        this.host = host;
    }

    private int nextFreshSeed(int current) {
        int next = seedRng.nextInt(1_000_000) + 1;
        return next == current ? (next + 7919) : next;
    }

    View build() {
        vizCard = new LinearLayout(act);
        vizCard.setOrientation(LinearLayout.VERTICAL);
        vizCardBg = UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE,
                UiStyle.dp(act, 1), UiStyle.dp(act, 20));
        vizCard.setBackground(vizCardBg);
        vizCard.setPadding(UiStyle.dp(act, 12), UiStyle.dp(act, 10),
                UiStyle.dp(act, 12), UiStyle.dp(act, 8));

        // Header row: title + mic hint + Remix (∞) + Tall toggle + Full-screen
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        headerLbl = new TextView(act);
        headerLbl.setText("SPECTRUM");
        headerLbl.setTextColor(UiStyle.TEXT_MUTED);
        headerLbl.setTextSize(11f);
        headerLbl.setTypeface(null, android.graphics.Typeface.BOLD);
        headerLbl.setSingleLine(true);
        headerLbl.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(headerLbl, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        micHintBtn = new TextView(act);
        micHintBtn.setText("Enable Live Viz");
        micHintBtn.setContentDescription("Enable live microphone visualizer");
        micHintBtn.setTextColor(0xFFFFB300);
        micHintBtn.setTextSize(10.5f);
        micHintBtn.setMinHeight(UiStyle.dp(act, 36));
        micHintBtn.setGravity(Gravity.CENTER);
        micHintBtn.setPaddingRelative(UiStyle.dp(act, 8), UiStyle.dp(act, 6),
                UiStyle.dp(act, 8), UiStyle.dp(act, 6));
        micHintBtn.setOnClickListener(v -> host.requestAudioPermission());
        row.addView(micHintBtn);

        remixBtn = UiStyle.makePill(act, "🎲 Remix", false, UiStyle.ACCENT_GREEN);
        remixBtn.setContentDescription("Generate new infinite visual");
        remixBtn.setTextSize(10.5f);
        remixBtn.setPaddingRelative(UiStyle.dp(act, 9), UiStyle.dp(act, 6),
                UiStyle.dp(act, 9), UiStyle.dp(act, 6));
        remixBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, act);
            int nextSeed = nextFreshSeed(store.getSettingsSnapshot().vizSeed);
            store.updateSettings(s -> {
                s.visualizerMode = EqStore.VIZ_INFINITE;
                s.vizSeed = nextSeed;
            });
            host.onSpectrumModeChanged();
            KokerStatus.show(act, EqStore.describeInfiniteVisual(nextSeed));
        });
        row.addView(remixBtn, UiStyle.wrapLp(UiStyle.dp(act, 4), 0));

        tallBtn = UiStyle.makePill(act, "⤢", false, UiStyle.ACCENT_GREEN);
        tallBtn.setContentDescription("Expand visualizer height");
        tallBtn.setTextSize(11f);
        tallBtn.setMinWidth(UiStyle.dp(act, 36));
        tallBtn.setPaddingRelative(UiStyle.dp(act, 9), UiStyle.dp(act, 6),
                UiStyle.dp(act, 9), UiStyle.dp(act, 6));
        tallBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, act);
            store.updateSettings(s -> s.vizTallCanvas = !s.vizTallCanvas);
            host.onSpectrumModeChanged();
        });
        row.addView(tallBtn, UiStyle.wrapLp(UiStyle.dp(act, 4), 0));

        fullBtn = UiStyle.makePill(act, "⛶ Full", false, UiStyle.ACCENT_GREEN);
        fullBtn.setContentDescription("Open full-screen visualizer");
        fullBtn.setTextSize(10.5f);
        fullBtn.setPaddingRelative(UiStyle.dp(act, 9), UiStyle.dp(act, 6),
                UiStyle.dp(act, 9), UiStyle.dp(act, 6));
        fullBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, act);
            try {
                act.startActivity(new Intent(act, FullscreenVizActivity.class));
            } catch (Throwable t) {
                KokerLog.w(TAG, "could not open full-screen visualizer", t);
            }
        });
        row.addView(fullBtn, UiStyle.wrapLp(UiStyle.dp(act, 4), 0));
        vizCard.addView(row);

        // Scrollable mode selector strip (all 14 styles)
        HorizontalScrollView modeScroll = new HorizontalScrollView(act);
        modeScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout modeRow = new LinearLayout(act);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < EqStore.VIZ_MODE_COUNT; i++) {
            final int mode = i;
            modeBtns[i] = UiStyle.makePill(act, EqStore.VIZ_MODE_LABELS[i], i == 0, UiStyle.ACCENT_GREEN);
            modeBtns[i].setTextSize(10.5f);
            modeBtns[i].setPaddingRelative(UiStyle.dp(act, 9), UiStyle.dp(act, 6),
                    UiStyle.dp(act, 9), UiStyle.dp(act, 6));
            modeBtns[i].setOnClickListener(v -> {
                UiStyle.hapticTick(v, act);
                if (mode == EqStore.VIZ_INFINITE && store.getSettingsSnapshot().visualizerMode == EqStore.VIZ_INFINITE) {
                    int nextSeed = nextFreshSeed(store.getSettingsSnapshot().vizSeed);
                    store.updateSettings(s -> s.vizSeed = nextSeed);
                    host.onSpectrumModeChanged();
                    KokerStatus.show(act, EqStore.describeInfiniteVisual(nextSeed));
                } else {
                    store.updateSettings(s -> s.visualizerMode = mode);
                    host.onSpectrumModeChanged();
                }
            });
            modeRow.addView(modeBtns[i], UiStyle.wrapLp(i > 0 ? UiStyle.dp(act, 4) : 0, 0));
        }
        modeScroll.addView(modeRow);
        LinearLayout.LayoutParams msLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        msLp.topMargin = UiStyle.dp(act, 6);
        vizCard.addView(modeScroll, msLp);

        visualizerView = new VisualizerView(act);
        visualizerView.setOnClickListener(v -> {
            EqStore.Settings s = store.getSettingsSnapshot();
            if (!s.vizTapToSwitch) return;
            UiStyle.hapticTick(v, act);
            if (s.visualizerMode == EqStore.VIZ_INFINITE) {
                int nextSeed = nextFreshSeed(s.vizSeed);
                store.updateSettings(st -> st.vizSeed = nextSeed);
                host.onSpectrumModeChanged();
                KokerStatus.show(act, EqStore.describeInfiniteVisual(nextSeed));
            } else {
                int nextMode = (s.visualizerMode + 1) % EqStore.VIZ_MODE_COUNT;
                store.updateSettings(st -> st.visualizerMode = nextMode);
                host.onSpectrumModeChanged();
                KokerStatus.show(act, nextMode == EqStore.VIZ_INFINITE
                        ? EqStore.describeInfiniteVisual(store.getSettingsSnapshot().vizSeed)
                        : ("Visualizer: " + EqStore.vizModeLabel(nextMode)));
            }
        });
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiStyle.dp(act, 84));
        vLp.topMargin = UiStyle.dp(act, 6);
        vizCard.addView(visualizerView, vLp);

        telemetryTv = new TextView(act);
        telemetryTv.setTextColor(UiStyle.TEXT_MUTED);
        telemetryTv.setTextSize(10.5f);
        telemetryTv.setSingleLine(true);
        telemetryTv.setEllipsize(TextUtils.TruncateAt.END);
        telemetryTv.setGravity(Gravity.CENTER);
        telemetryTv.setPadding(0, UiStyle.dp(act, 6), 0, UiStyle.dp(act, 2));
        telemetryTv.setOnClickListener(v -> {
            if (engine.getClipCount() > 0) {
                UiStyle.hapticTick(v, act);
                if (store.getSettings().presetLocked) {
                    KokerStatus.show(act, R.string.status_preset_locked);
                    return;
                }
                if (engine.autoTrimPreamp()) {
                    EqService.startOrRefresh(act);
                    host.onAutoTrimApplied();
                }
            }
        });
        telemetryTv.setClickable(false);
        vizCard.addView(telemetryTv);

        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = UiStyle.dp(act, 10);
        vizCard.setLayoutParams(cLp);
        return vizCard;
    }

    View getView() {
        return vizCard;
    }

    /** Register the frame callback; call from {@code onResume}, pair with {@link #detach()}. */
    void attach() {
        attached = true;
        lastGlowMs = 0L;
        EqStore.Settings snap = store.getSettingsSnapshot();
        wantGlow = snap.reactiveGlow || snap.bottomBarPulse;
        engine.setVisualizerListener((bars, wave, l, r, clip, bassEnergy) -> {
            visualizerView.updateAudio(bars, wave, l, r, clip);
            long now = SystemClock.uptimeMillis();
            boolean glow = wantGlow;
            if (now - lastGlowMs > (glow ? 50L : 200L)) {
                lastGlowMs = now;
                act.runOnUiThread(() -> {
                    if (act.isFinishing() || act.isDestroyed()) return;
                    if (glow) applyReactiveGlow(bassEnergy);
                    refreshTelemetry();
                });
            }
        });
        scheduleAutoCycleIfNeeded(snap);
    }

    void detach() {
        attached = false;
        autoCycleScheduled = false;
        cycleHandler.removeCallbacks(autoCycleTask);
        engine.setVisualizerListener(null);
    }

    private void scheduleAutoCycleIfNeeded(EqStore.Settings s) {
        if (!attached || s == null || !s.vizAutoCycle || s.compactDeckMode) {
            if (autoCycleScheduled) {
                cycleHandler.removeCallbacks(autoCycleTask);
                autoCycleScheduled = false;
            }
            return;
        }
        if (!autoCycleScheduled) {
            autoCycleScheduled = true;
            cycleHandler.postDelayed(autoCycleTask, AUTO_CYCLE_INTERVAL_MS);
        }
    }

    /** Push settings, preset and EQ state into the card. */
    void sync(EqStore.Settings s, EqStore.EqPreset p, boolean active) {
        wantGlow = s.reactiveGlow || s.bottomBarPulse;
        if (vizCardBg != null) vizCardBg.setColor(UiStyle.SURFACE_CARD);
        if (!s.reactiveGlow || !active) {
            if (vizCardBg != null) vizCardBg.setStroke(UiStyle.dp(act, 1), UiStyle.BORDER_SUBTLE);
            host.resetDeckGlow();
        }
        if (vizCard != null) vizCard.setVisibility(s.compactDeckMode ? View.GONE : View.VISIBLE);
        int accent = UiStyle.resolveAccent(s, p);
        visualizerView.setMode(s.visualizerMode);
        visualizerView.setVizSeed(s.vizSeed);
        visualizerView.setPalette(s.vizPalette);
        visualizerView.setGlowIntensity(s.vizGlowIntensity);
        visualizerView.setParticleDensity(s.vizParticleDensity);
        visualizerView.setAccentColor(accent);
        visualizerView.setEqActive(active);
        visualizerView.setDecaySpeed(s.vizDecaySpeed);
        visualizerView.setGradientBars(s.vizGradientBars);
        visualizerView.setInteractiveAccessibility(
                s.vizTapToSwitch,
                s.visualizerMode == EqStore.VIZ_INFINITE
                        ? "Visualizer canvas. Tap to remix infinite visual"
                        : "Visualizer canvas. Tap to switch visual style");
        setEqOverlayCurve(s.bandMode == EqStore.BANDS_15 ? p.bands15 : p.bands10, s.vizEqOverlay);

        int desiredH = UiStyle.dp(act, s.vizTallCanvas ? 156 : 84);
        ViewGroup.LayoutParams vLp = visualizerView.getLayoutParams();
        if (vLp != null && vLp.height != desiredH) {
            vLp.height = desiredH;
            visualizerView.setLayoutParams(vLp);
        }

        if (headerLbl != null) {
            headerLbl.setTextColor(UiStyle.TEXT_MUTED);
            headerLbl.setText(s.visualizerMode == EqStore.VIZ_INFINITE
                    ? EqStore.describeInfiniteVisual(s.vizSeed)
                    : ("SPECTRUM • " + EqStore.vizModeLabel(s.visualizerMode)));
        }
        if (remixBtn != null) {
            UiStyle.stylePill(act, remixBtn, s.visualizerMode == EqStore.VIZ_INFINITE, accent);
        }
        if (tallBtn != null) {
            tallBtn.setContentDescription(s.vizTallCanvas
                    ? "Collapse visualizer height"
                    : "Expand visualizer height");
            UiStyle.stylePill(act, tallBtn, s.vizTallCanvas, accent);
        }
        if (fullBtn != null) {
            UiStyle.stylePill(act, fullBtn, false, accent);
        }
        for (int i = 0; i < modeBtns.length; i++) {
            UiStyle.stylePill(act, modeBtns[i], s.visualizerMode == i, accent);
        }
        boolean hasMic = act.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        micHintBtn.setVisibility(hasMic ? View.GONE : View.VISIBLE);
        scheduleAutoCycleIfNeeded(s);
    }

    /** The EQ curve overlay follows every band edit, without a full UI refresh. */
    void setEqOverlayCurve(float[] curve, boolean enabled) {
        visualizerView.setEqOverlayCurve(curve, enabled);
    }

    void refreshTelemetry() {
        if (telemetryTv == null) return;
        EqStore.Settings s = store.getSettings();
        String route = engine.getActiveOutputRouteLabel();
        float ag = engine.getLastAutoGainDb();
        float mbc = engine.getLastMbcAmount();
        String agStr = s.autoGain ? String.format(Locale.US, "AG %+.1fdB", ag) : "AG OFF";
        String mbcStr = mbc > 2f ? String.format(Locale.US, "MBC %d%%", Math.round(mbc)) : "MBC OFF";
        float loud = engine.getLastLoudnessBoostDb();
        String loudStr = (s.autoLoudness && loud > 0.2f)
                ? String.format(Locale.US, " • Loud +%.1fdB", loud) : "";
        int clips = engine.getClipCount();
        float pkDb = engine.getLastPeakDbfs();
        String clipStr = clips > 0
                ? String.format(Locale.US, " • ⚠ %d CLIPS (Tap Trim)", clips)
                : (pkDb > -55f ? String.format(Locale.US, " • Peak %.0fdB", pkDb) : " • Safe");
        telemetryTv.setText(route + " • " + agStr + " • " + mbcStr + loudStr + clipStr);
        telemetryTv.setTextColor(clips > 0 ? 0xFFFF5252 : UiStyle.TEXT_MUTED);
        telemetryTv.setClickable(clips > 0);
        telemetryTv.setMinHeight(clips > 0 ? UiStyle.dp(act, 36) : 0);
        telemetryTv.setContentDescription(clips > 0
                ? (clips + " audio clips detected. Tap to auto-trim preamp by minus 2 decibels")
                : null);
    }

    private void applyReactiveGlow(float bassEnergy) {
        if (act.isFinishing() || act.isDestroyed()) return;
        EqStore.Settings s = store.getSettings();
        EqStore.EqPreset p = store.getActivePreset();
        if (p == null || !s.eqEnabled || engine.isAbFlatCompare()) return;
        int accent = UiStyle.resolveAccent(s, p);
        int alpha = Math.min(240, Math.round(35 + bassEnergy * 195));
        if (s.reactiveGlow) {
            if (vizCardBg != null) {
                vizCardBg.setStroke(UiStyle.dp(act, 1.0f + bassEnergy * 1.4f),
                        EqStore.withAlpha(accent, alpha));
            }
            host.tintDeckGlow(accent, Math.max(30, alpha - 25), bassEnergy);
        }
        if (s.bottomBarPulse) {
            host.pulseBottomBar(Math.min(255, Math.round(45 + bassEnergy * 210)));
        }
    }
}
