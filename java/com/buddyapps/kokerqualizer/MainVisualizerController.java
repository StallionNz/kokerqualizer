package com.buddyapps.kokerqualizer;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * Owns the spectrum card (audit P5-7): mode pills, the {@link VisualizerView}, the mic hint and the
 * telemetry strip, plus the reactive glow that pulses this card's border with the bass energy.
 *
 * <p>Capturing is gated elsewhere (audit P2-5 suspends the engine's visualiser while the card is off
 * screen); this class only draws what arrives through {@link #attach()}.
 */
class MainVisualizerController {
    interface Host {
        void requestAudioPermission();

        /** The user picked Bars / Wave / VU / Mirror. */
        void onSpectrumModeChanged();

        /** Pre-amp auto-trim ran from the clip warning in the telemetry strip. */
        void onAutoTrimApplied();

        void pulseBottomBar(int alpha);

        /** EQ deck card border follows the same bass energy, one step dimmer. */
        void tintDeckGlow(int accent, int alpha, float bassEnergy);

        void resetDeckGlow();
    }

    private static final String[] MODE_LABELS = {"Bars", "Wave", "VU", "Mirror"};

    private final Activity act;
    private final EqStore store;
    private final EqEngine engine;
    private final Host host;

    private LinearLayout vizCard;
    private GradientDrawable vizCardBg;
    private VisualizerView visualizerView;
    private TextView telemetryTv;
    private TextView micHintBtn;
    private final TextView[] modeBtns = new TextView[4];
    private long lastGlowMs = 0L;

    MainVisualizerController(Activity act, EqStore store, EqEngine engine, Host host) {
        this.act = act;
        this.store = store;
        this.engine = engine;
        this.host = host;
    }

    View build() {
        vizCard = new LinearLayout(act);
        vizCard.setOrientation(LinearLayout.VERTICAL);
        vizCardBg = UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE,
                UiStyle.dp(act, 1), UiStyle.dp(act, 20));
        vizCard.setBackground(vizCardBg);
        vizCard.setPadding(UiStyle.dp(act, 12), UiStyle.dp(act, 10),
                UiStyle.dp(act, 12), UiStyle.dp(act, 8));

        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView lbl = new TextView(act);
        lbl.setText("SPECTRUM");
        lbl.setTextColor(UiStyle.TEXT_MUTED);
        lbl.setTextSize(11f);
        lbl.setTypeface(null, android.graphics.Typeface.BOLD);
        row.addView(lbl, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        micHintBtn = new TextView(act);
        micHintBtn.setText("Enable Live Viz");
        micHintBtn.setTextColor(0xFFFFB300);
        micHintBtn.setTextSize(10.5f);
        micHintBtn.setPadding(UiStyle.dp(act, 8), UiStyle.dp(act, 4),
                UiStyle.dp(act, 8), UiStyle.dp(act, 4));
        micHintBtn.setOnClickListener(v -> host.requestAudioPermission());
        row.addView(micHintBtn);

        for (int i = 0; i < MODE_LABELS.length; i++) {
            final int mode = i;
            modeBtns[i] = UiStyle.makePill(act, MODE_LABELS[i], i == 0, UiStyle.ACCENT_GREEN);
            modeBtns[i].setTextSize(10f);
            modeBtns[i].setPadding(UiStyle.dp(act, 8), UiStyle.dp(act, 4),
                    UiStyle.dp(act, 8), UiStyle.dp(act, 4));
            modeBtns[i].setOnClickListener(v -> {
                UiStyle.hapticTick(v, act);
                store.updateSettings(s -> s.visualizerMode = mode);
                store.save();
                host.onSpectrumModeChanged();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = UiStyle.dp(act, 4);
            row.addView(modeBtns[i], lp);
        }
        vizCard.addView(row);

        visualizerView = new VisualizerView(act);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiStyle.dp(act, 80));
        vLp.topMargin = UiStyle.dp(act, 6);
        vizCard.addView(visualizerView, vLp);

        telemetryTv = new TextView(act);
        telemetryTv.setTextColor(UiStyle.TEXT_MUTED);
        telemetryTv.setTextSize(10.5f);
        telemetryTv.setSingleLine(true);
        telemetryTv.setEllipsize(TextUtils.TruncateAt.END);
        telemetryTv.setGravity(Gravity.CENTER);
        telemetryTv.setPadding(0, UiStyle.dp(act, 4), 0, 0);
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
        lastGlowMs = 0L;
        engine.setVisualizerListener((bars, wave, l, r, clip, bassEnergy) -> {
            visualizerView.updateAudio(bars, wave, l, r, clip);
            long now = System.currentTimeMillis();
            boolean wantGlow = store.getSettings().reactiveGlow || store.getSettings().bottomBarPulse;
            if (now - lastGlowMs > (wantGlow ? 50 : 200)) {
                lastGlowMs = now;
                act.runOnUiThread(() -> {
                    if (wantGlow) applyReactiveGlow(bassEnergy);
                    refreshTelemetry();
                });
            }
        });
    }

    void detach() {
        engine.setVisualizerListener(null);
    }

    /** Push settings, preset and EQ state into the card. */
    void sync(EqStore.Settings s, EqStore.EqPreset p, boolean active) {
        if (!s.reactiveGlow || !active) {
            if (vizCardBg != null) vizCardBg.setStroke(UiStyle.dp(act, 1), UiStyle.BORDER_SUBTLE);
            host.resetDeckGlow();
        }
        if (vizCard != null) vizCard.setVisibility(s.compactDeckMode ? View.GONE : View.VISIBLE);
        int accent = p.accentColor;
        visualizerView.setMode(s.visualizerMode);
        visualizerView.setAccentColor(accent);
        visualizerView.setEqActive(active);
        visualizerView.setDecaySpeed(s.vizDecaySpeed);
        visualizerView.setGradientBars(s.vizGradientBars);
        setEqOverlayCurve(s.bandMode == EqStore.BANDS_15 ? p.bands15 : p.bands10, s.vizEqOverlay);
        for (int i = 0; i < modeBtns.length; i++) {
            UiStyle.stylePill(act, modeBtns[i], s.visualizerMode == i, accent);
        }
        boolean hasMic = act.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        micHintBtn.setVisibility(hasMic ? View.GONE : View.VISIBLE);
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
    }

    private void applyReactiveGlow(float bassEnergy) {
        if (act.isFinishing() || act.isDestroyed()) return;
        EqStore.Settings s = store.getSettings();
        EqStore.EqPreset p = store.getActivePreset();
        if (p == null || !s.eqEnabled || engine.isAbFlatCompare()) return;
        int accent = p.accentColor;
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
