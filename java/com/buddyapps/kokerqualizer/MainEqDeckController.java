package com.buddyapps.kokerqualizer;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Arrays;

/**
 * Owns the EQ deck card (audit P5-7): its toolbar pills, the {@link EqDeckView} and the band
 * listener that writes edits into the active preset.
 *
 * <p>Band edits, band-mode changes, smoothing, flattening and car-sub mode all go through here, with
 * one undo entry per gesture; the activity only redraws, restarts the service and reports the result.
 * Reactive glow on the card border is driven from {@link #tintGlow} / {@link #resetGlow}.
 */
class MainEqDeckController {
    interface Host {
        void refreshAllUi(boolean animate);

        void resetMorphPadBase();

        void showLockedToast();

        /** A deck drag ended: commit the undo entry and persist the preset. */
        void onGestureCommitted();

        void setEqOverlayCurve(float[] curve, boolean show);

        void refreshTelemetry();
    }

    private final Activity act;
    private final EqStore store;
    private final EqEngine engine;
    private final MainUndoController undoCtrl;
    private final Host host;

    private LinearLayout eqCard;
    private GradientDrawable eqCardBg;
    private EqDeckView deck;

    private TextView btnBandCount, btnFreqLayout, btnViewMode, btnBrush, btnSmooth, btnTilt,
            btnMorph, btnZen, btnHwy, btnLock, btnUndo, btnRedo, btnReset;

    MainEqDeckController(Activity act, EqStore store, EqEngine engine, MainUndoController undoCtrl,
                         Host host) {
        this.act = act;
        this.store = store;
        this.engine = engine;
        this.undoCtrl = undoCtrl;
        this.host = host;
    }

    View build() {
        eqCard = new LinearLayout(act);
        eqCard.setOrientation(LinearLayout.VERTICAL);
        eqCardBg = UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE,
                UiStyle.dp(act, 1), UiStyle.dp(act, 22));
        eqCard.setBackground(eqCardBg);
        eqCard.setPadding(UiStyle.dp(act, 10), UiStyle.dp(act, 12),
                UiStyle.dp(act, 10), UiStyle.dp(act, 10));

        HorizontalScrollView toolScroll = new HorizontalScrollView(act);
        toolScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout tools = new LinearLayout(act);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        int gap = UiStyle.dp(act, 6);

        btnBandCount = addToolbarPill(tools, "10-Band", gap, v -> {
            store.updateSettings(s -> s.bandMode = (s.bandMode + 1) % 3);
            store.save();
            engine.rebuildIfNeeded(true);
            EqService.startOrRefresh(act);
            host.refreshAllUi(false);
        });
        btnFreqLayout = addToolbarPill(tools, "ISO", gap, v -> {
            if (store.getSettings().presetLocked) { host.showLockedToast(); return; }
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            pushUndo(p);
            p.carSubMode = !p.carSubMode;
            store.addOrUpdatePreset(p);
            engine.rebuildIfNeeded(true);
            EqService.startOrRefresh(act);
            host.refreshAllUi(false);
        });
        btnViewMode = addToolbarPill(tools, "Sliders", gap, v -> {
            store.updateSettings(s -> s.curveViewMode = !s.curveViewMode);
            store.save();
            host.refreshAllUi(false);
        });
        btnBrush = addToolbarPill(tools, "Brush", gap, v -> {
            store.updateSettings(s -> s.brushMode = !s.brushMode);
            store.save();
            host.refreshAllUi(false);
        });
        btnSmooth = addToolbarPill(tools, "∿ Smooth", gap, v -> {
            if (store.getSettings().presetLocked) { host.showLockedToast(); return; }
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            pushUndo(p);
            EqStore.smoothBands(p);
            host.resetMorphPadBase();
            store.addOrUpdatePreset(p);
            EqService.startOrRefresh(act);
            host.refreshAllUi(true);
        });
        btnTilt = addToolbarPill(tools, "⚖ Tilt", gap, v -> {
            store.updateSettings(s -> s.tiltBarVisible = !s.tiltBarVisible);
            store.save();
            host.refreshAllUi(false);
        });
        btnMorph = addToolbarPill(tools, "✨ Morph", gap, v -> {
            store.updateSettings(s -> s.morphPadVisible = !s.morphPadVisible);
            store.save();
            host.resetMorphPadBase();
            host.refreshAllUi(false);
        });
        btnZen = addToolbarPill(tools, "🧘 Zen", gap, v -> {
            store.updateSettings(s -> s.compactDeckMode = !s.compactDeckMode);
            store.save();
            host.refreshAllUi(false);
        });
        btnHwy = addToolbarPill(tools, "🛣 HWY", gap, v -> {
            store.updateSettings(s -> s.highwayBoost = !s.highwayBoost);
            store.save();
            EqService.startOrRefresh(act);
            host.refreshAllUi(false);
        });
        btnLock = addToolbarPill(tools, "Free", gap, v -> {
            store.setPresetLocked(!store.getSettings().presetLocked);
            host.refreshAllUi(false);
        });
        btnUndo = addToolbarPill(tools, "↶", gap, v -> performUndo());
        btnRedo = addToolbarPill(tools, "↷", gap, v -> performRedo());
        btnReset = addToolbarPill(tools, "Flat", 0, v -> {
            if (store.getSettings().presetLocked) {
                host.showLockedToast();
                return;
            }
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            pushUndo(p);
            Arrays.fill(p.bands10, 0f);
            Arrays.fill(p.bands15, 0f);
            host.resetMorphPadBase();
            store.addOrUpdatePreset(p);
            EqService.startOrRefresh(act);
            host.refreshAllUi(true);
        });

        toolScroll.addView(tools);
        eqCard.addView(toolScroll);

        deck = new EqDeckView(act);
        deck.setListener(new EqDeckView.Listener() {
            @Override
            public void onBandChanging(int bandIndex, float gainDb) {
                EqStore.EqPreset p = store.getActivePreset();
                if (p == null) return;
                undoCtrl.beginDrag(p);
                int bm = store.getSettings().bandMode;
                if (bm == EqStore.BANDS_15) {
                    if (bandIndex >= 0 && bandIndex < 15) {
                        p.bands15[bandIndex] = gainDb;
                        p.bands10 = EqStore.resample15To10(p.bands15);
                    }
                } else if (bm == EqStore.BANDS_10) {
                    if (bandIndex >= 0 && bandIndex < 10) {
                        p.bands10[bandIndex] = gainDb;
                        p.bands15 = EqStore.resample10To15(p.bands10);
                    }
                } else {
                    EqStore.apply5BandChange(p, bandIndex, gainDb);
                }
                engine.applyCurrent();
                host.setEqOverlayCurve(
                        bm == EqStore.BANDS_15 ? p.bands15 : p.bands10,
                        store.getSettings().vizEqOverlay);
                host.refreshTelemetry();
            }

            @Override
            public void onBandChangeFinished() {
                host.onGestureCommitted();
                host.refreshTelemetry();
            }

            @Override
            public void onBandLongPress(int bandIndex, String freqLabel, float currentDb) {
                EqStore.EqPreset snapshot = undoCtrl.getDragSnapshot();
                if (snapshot != null) {
                    EqStore.EqPreset p = store.getActivePreset();
                    if (p != null && p.id.equals(snapshot.id)) {
                        p.bands10 = Arrays.copyOf(snapshot.bands10, 10);
                        p.bands15 = Arrays.copyOf(snapshot.bands15, 15);
                        engine.applyCurrent();
                    }
                    undoCtrl.clearDrag();
                }
                EqStore.EqPreset cur = store.getActivePreset();
                MainDialogsHelper.showPrecisionFineTuneDialog(
                        act, store, engine, bandIndex, freqLabel, currentDb,
                        () -> {
                            if (cur != null) pushUndo(cur);
                            host.resetMorphPadBase();
                        },
                        () -> host.refreshAllUi(true));
            }

            @Override
            public void onLockedTouch() {
                host.showLockedToast();
            }
        });
        LinearLayout.LayoutParams eqLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiStyle.dp(act, 276));
        eqLp.topMargin = UiStyle.dp(act, 8);
        eqCard.addView(deck, eqLp);

        TextView hint = new TextView(act);
        hint.setText("±18 dB  •  Double-tap to zero  •  Long-press any band for 0.1 dB fine tune");
        hint.setTextColor(UiStyle.TEXT_MUTED);
        hint.setTextSize(10.5f);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, UiStyle.dp(act, 4), 0, 0);
        eqCard.addView(hint);

        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = UiStyle.dp(act, 12);
        eqCard.setLayoutParams(cLp);
        return eqCard;
    }

    View getView() {
        return eqCard;
    }

    /** Push settings, preset and EQ state into the toolbar and the deck. */
    void sync(EqStore.Settings s, EqStore.EqPreset p, boolean active, boolean animate) {
        String bmLbl = s.bandMode == EqStore.BANDS_15 ? "15B Pro"
                : (s.bandMode == EqStore.BANDS_10 ? "10-Band" : "5-Band");
        btnBandCount.setText(bmLbl);
        UiStyle.stylePill(act, btnBandCount, s.bandMode >= EqStore.BANDS_10, p.accentColor);

        btnFreqLayout.setVisibility(s.bandMode == EqStore.BANDS_15 ? View.GONE : View.VISIBLE);
        btnFreqLayout.setText(p.carSubMode ? "Car Sub" : "ISO");
        UiStyle.stylePill(act, btnFreqLayout, p.carSubMode, p.accentColor);

        btnViewMode.setText(s.curveViewMode ? "Curve" : "Sliders");
        UiStyle.stylePill(act, btnViewMode, s.curveViewMode, p.accentColor);

        btnBrush.setText(s.brushMode ? "Brush ON" : "Brush");
        UiStyle.stylePill(act, btnBrush, s.brushMode, p.accentColor);

        UiStyle.stylePill(act, btnSmooth, false, p.accentColor);

        btnTilt.setText(s.tiltBarVisible ? "⚖ Tilt ON" : "⚖ Tilt");
        UiStyle.stylePill(act, btnTilt, s.tiltBarVisible, p.accentColor);

        btnMorph.setText(s.morphPadVisible ? "✨ Morph ON" : "✨ Morph");
        UiStyle.stylePill(act, btnMorph, s.morphPadVisible, p.accentColor);

        btnZen.setText(s.compactDeckMode ? "🧘 Zen ON" : "🧘 Zen");
        UiStyle.stylePill(act, btnZen, s.compactDeckMode, p.accentColor);

        btnHwy.setText(s.highwayBoost ? "🛣 HWY ON" : "🛣 HWY");
        UiStyle.stylePill(act, btnHwy, s.highwayBoost, 0xFF00E676);

        btnLock.setText(s.presetLocked ? "🔒 Locked" : "🔓 Free");
        UiStyle.stylePill(act, btnLock, s.presetLocked, s.presetLocked ? 0xFFFFB300 : p.accentColor);

        refreshUndoRedoPills();
        UiStyle.stylePill(act, btnReset, false, p.accentColor);

        setDeckState(p, s, active, animate);
    }

    /** Redraw the deck alone, for edits that touch band values but not the toolbar. */
    void setDeckState(EqStore.EqPreset p, EqStore.Settings s, boolean active, boolean animate) {
        deck.setState(p.bands10, p.bands15, s.bandMode, p.carSubMode, s.curveViewMode,
                s.brushMode, s.presetLocked, active, p.accentColor, animate);
    }

    void refreshUndoRedoPills() {
        EqStore.EqPreset p = store.getActivePreset();
        int accent = p != null ? p.accentColor : UiStyle.ACCENT_GREEN;
        UiStyle.stylePill(act, btnUndo, undoCtrl.canUndo(), accent);
        UiStyle.stylePill(act, btnRedo, undoCtrl.canRedo(), accent);
    }

    void tintGlow(int accent, int alpha, float bassEnergy) {
        if (eqCardBg != null) {
            eqCardBg.setStroke(UiStyle.dp(act, 1.0f + bassEnergy * 1.0f),
                    EqStore.withAlpha(accent, alpha));
        }
    }

    void resetGlow() {
        if (eqCardBg != null) {
            eqCardBg.setStroke(UiStyle.dp(act, 1), UiStyle.BORDER_SUBTLE);
        }
    }

    private void pushUndo(EqStore.EqPreset p) {
        undoCtrl.pushUndo(p);
    }

    private void performUndo() {
        EqStore.EqPreset prev = undoCtrl.undo(store.getActivePreset());
        if (prev == null) return;
        host.resetMorphPadBase();
        store.addOrUpdatePreset(prev);
        EqService.startOrRefresh(act);
        host.refreshAllUi(true);
    }

    private void performRedo() {
        EqStore.EqPreset next = undoCtrl.redo(store.getActivePreset());
        if (next == null) return;
        host.resetMorphPadBase();
        store.addOrUpdatePreset(next);
        EqService.startOrRefresh(act);
        host.refreshAllUi(true);
    }

    private TextView addToolbarPill(LinearLayout row, String label, int rightMargin,
                                   View.OnClickListener l) {
        TextView tv = UiStyle.makePill(act, label, false, UiStyle.ACCENT_GREEN);
        tv.setOnClickListener(v -> {
            UiStyle.hapticTick(v, act);
            l.onClick(v);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = rightMargin;
        row.addView(tv, lp);
        return tv;
    }
}
