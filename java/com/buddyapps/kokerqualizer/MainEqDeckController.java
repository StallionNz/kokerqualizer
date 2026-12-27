package com.buddyapps.kokerqualizer;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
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
    private TextView hintTv;

    private TextView btnBandCount, btnFreqLayout, btnViewMode, btnBrush, btnSmooth, btnTilt,
            btnMorph, btnZen, btnHwy, btnLock, btnUndo, btnRedo, btnReset;

    private boolean exitedSlotBDuringDrag = false;
    private final Handler dragHandler = new Handler(Looper.getMainLooper());
    private boolean dragApplyScheduled = false;
    private final Runnable dragApplyTask = new Runnable() {
        @Override public void run() {
            dragApplyScheduled = false;
            engine.applyCurrent();
            host.refreshTelemetry();
        }
    };

    private void applyDragThrottled() {
        if (dragApplyScheduled) return;
        dragApplyScheduled = true;
        dragHandler.postDelayed(dragApplyTask, 32L);
    }

    private void flushDragApply() {
        if (dragApplyScheduled) {
            dragHandler.removeCallbacks(dragApplyTask);
            dragApplyScheduled = false;
        }
        engine.applyCurrent();
    }

    void cancelPendingDrag() {
        dragHandler.removeCallbacks(dragApplyTask);
        dragApplyScheduled = false;
        exitedSlotBDuringDrag = false;
    }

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
        eqCard.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) {
                cancelPendingDrag();
            }
        });

        HorizontalScrollView toolScroll = new HorizontalScrollView(act);
        toolScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout tools = new LinearLayout(act);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        int gap = UiStyle.dp(act, 6);

        btnBandCount = addToolbarPill(tools, "10-Band", gap, v -> {
            store.updateSettings(s -> s.bandMode = (s.bandMode + 1) % 3);
            engine.rebuildIfNeeded(true);
            EqService.startOrRefresh(act);
            host.refreshAllUi(false);
        });
        btnFreqLayout = addToolbarPill(tools, "ISO", gap, v -> {
            if (store.getSettings().presetLocked) { host.showLockedToast(); return; }
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            if (engine.getCompareMode() == 2) engine.setAbFlatCompare(false);
            pushUndo(p);
            p.carSubMode = !p.carSubMode;
            store.addOrUpdatePreset(p);
            engine.rebuildIfNeeded(true);
            EqService.startOrRefresh(act);
            host.refreshAllUi(false);
        });
        btnViewMode = addToolbarPill(tools, "Sliders", gap, v -> {
            store.updateSettings(s -> s.curveViewMode = !s.curveViewMode);
            host.refreshAllUi(false);
        });
        btnBrush = addToolbarPill(tools, "Brush", gap, v -> {
            store.updateSettings(s -> s.brushMode = !s.brushMode);
            host.refreshAllUi(false);
        });
        btnSmooth = addToolbarPill(tools, "∿ Smooth", gap, v -> {
            if (store.getSettings().presetLocked) { host.showLockedToast(); return; }
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            if (engine.getCompareMode() == 2) engine.setAbFlatCompare(false);
            pushUndo(p);
            EqStore.smoothBands(p);
            host.resetMorphPadBase();
            store.addOrUpdatePreset(p);
            EqService.startOrRefresh(act);
            host.refreshAllUi(true);
        });
        btnTilt = addToolbarPill(tools, "⚖ Tilt", gap, v -> {
            store.updateSettings(s -> s.tiltBarVisible = !s.tiltBarVisible);
            host.refreshAllUi(false);
        });
        btnMorph = addToolbarPill(tools, "✨ Morph", gap, v -> {
            store.updateSettings(s -> s.morphPadVisible = !s.morphPadVisible);
            host.resetMorphPadBase();
            host.refreshAllUi(false);
        });
        btnZen = addToolbarPill(tools, "🧘 Zen", gap, v -> {
            store.updateSettings(s -> s.compactDeckMode = !s.compactDeckMode);
            host.refreshAllUi(false);
        });
        btnHwy = addToolbarPill(tools, "🛣 HWY", gap, v -> {
            store.updateSettings(s -> s.highwayBoost = !s.highwayBoost);
            EqService.startOrRefresh(act);
            host.refreshAllUi(false);
        });
        btnLock = addToolbarPill(tools, "Free", gap, v -> {
            store.setPresetLocked(!store.getSettings().presetLocked);
            host.refreshAllUi(false);
        });
        btnUndo = addToolbarPill(tools, "↶", gap, v -> performUndo());
        btnUndo.setContentDescription("Undo last equalizer change");
        btnRedo = addToolbarPill(tools, "↷", gap, v -> performRedo());
        btnRedo.setContentDescription("Redo equalizer change");
        btnReset = addToolbarPill(tools, "Flat", 0, v -> {
            if (store.getSettings().presetLocked) {
                host.showLockedToast();
                return;
            }
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            if (engine.getCompareMode() == 2) engine.setAbFlatCompare(false);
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
                if (engine.getCompareMode() == 2) {
                    engine.setAbFlatCompare(false);
                    exitedSlotBDuringDrag = true;
                }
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
                applyDragThrottled();
                host.setEqOverlayCurve(
                        bm == EqStore.BANDS_15 ? p.bands15 : p.bands10,
                        store.getSettings().vizEqOverlay);
            }

            @Override
            public void onBandChangeFinished() {
                flushDragApply();
                boolean refreshFull = exitedSlotBDuringDrag;
                exitedSlotBDuringDrag = false;
                host.onGestureCommitted();
                if (refreshFull) {
                    host.refreshAllUi(false);
                } else {
                    host.refreshTelemetry();
                }
            }

            @Override
            public void onBandLongPress(int bandIndex, String freqLabel, float currentDb) {
                cancelPendingDrag();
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

        hintTv = new TextView(act);
        hintTv.setText("±18 dB  •  Double-tap to zero  •  Long-press any band for 0.1 dB fine tune");
        hintTv.setTextColor(UiStyle.TEXT_MUTED);
        hintTv.setTextSize(10.5f);
        hintTv.setGravity(Gravity.CENTER);
        hintTv.setPadding(0, UiStyle.dp(act, 4), 0, 0);
        eqCard.addView(hintTv);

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
        if (eqCardBg != null) {
            eqCardBg.setColor(UiStyle.SURFACE_CARD);
            eqCardBg.setStroke(UiStyle.dp(act, 1), UiStyle.BORDER_SUBTLE);
        }
        if (hintTv != null) hintTv.setTextColor(UiStyle.TEXT_MUTED);
        int accent = UiStyle.resolveAccent(s, p);
        String bmLbl = s.bandMode == EqStore.BANDS_15 ? "15B Pro"
                : (s.bandMode == EqStore.BANDS_10 ? "10-Band" : "5-Band");
        btnBandCount.setText(bmLbl);
        UiStyle.stylePill(act, btnBandCount, s.bandMode >= EqStore.BANDS_10, accent);

        btnFreqLayout.setVisibility(s.bandMode == EqStore.BANDS_15 ? View.GONE : View.VISIBLE);
        btnFreqLayout.setText(p.carSubMode ? "Car Sub" : "ISO");
        UiStyle.stylePill(act, btnFreqLayout, p.carSubMode, accent);

        btnViewMode.setText(s.curveViewMode ? "Curve" : "Sliders");
        UiStyle.stylePill(act, btnViewMode, s.curveViewMode, accent);

        btnBrush.setText(s.brushMode ? "Brush ON" : "Brush");
        UiStyle.stylePill(act, btnBrush, s.brushMode, accent);

        UiStyle.stylePill(act, btnSmooth, false, accent);

        btnTilt.setText(s.tiltBarVisible ? "⚖ Tilt ON" : "⚖ Tilt");
        UiStyle.stylePill(act, btnTilt, s.tiltBarVisible, accent);

        btnMorph.setText(s.morphPadVisible ? "✨ Morph ON" : "✨ Morph");
        UiStyle.stylePill(act, btnMorph, s.morphPadVisible, accent);

        btnZen.setText(s.compactDeckMode ? "🧘 Zen ON" : "🧘 Zen");
        UiStyle.stylePill(act, btnZen, s.compactDeckMode, accent);

        btnHwy.setText(s.highwayBoost ? "🛣 HWY ON" : "🛣 HWY");
        UiStyle.stylePill(act, btnHwy, s.highwayBoost, 0xFF00E676);

        btnLock.setText(s.presetLocked ? "🔒 Locked" : "🔓 Free");
        UiStyle.stylePill(act, btnLock, s.presetLocked, s.presetLocked ? 0xFFFFB300 : accent);

        refreshUndoRedoPills();
        UiStyle.stylePill(act, btnReset, false, accent);

        setDeckState(p, s, active, animate);
    }

    /** Redraw the deck alone, for edits that touch band values but not the toolbar. */
    void setDeckState(EqStore.EqPreset p, EqStore.Settings s, boolean active, boolean animate) {
        int accent = UiStyle.resolveAccent(s, p);
        deck.setState(p.bands10, p.bands15, s.bandMode, p.carSubMode, s.curveViewMode,
                s.brushMode, s.presetLocked, active, accent, animate);
    }

    void refreshUndoRedoPills() {
        EqStore.Settings s = store.getSettings();
        EqStore.EqPreset p = store.getActivePreset();
        int accent = UiStyle.resolveAccent(s, p);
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
        EqStore.Settings s = store.getSettings();
        if (s.presetLocked) {
            host.showLockedToast();
            return;
        }
        EqStore.EqPreset cur = store.getActivePreset();
        String activeId = s.activePresetId;
        while (undoCtrl.canUndo()) {
            EqStore.EqPreset peek = undoCtrl.peekUndo();
            if (peek == null || activeId == null || !activeId.equals(peek.id)) {
                undoCtrl.undo(null);
                continue;
            }
            EqStore.EqPreset prev = undoCtrl.undo(cur);
            if (prev == null) break;
            if (engine.getCompareMode() == 2) engine.setAbFlatCompare(false);
            host.resetMorphPadBase();
            store.addOrUpdatePreset(prev);
            EqService.startOrRefresh(act);
            host.refreshAllUi(true);
            return;
        }
        refreshUndoRedoPills();
    }

    private void performRedo() {
        EqStore.Settings s = store.getSettings();
        if (s.presetLocked) {
            host.showLockedToast();
            return;
        }
        EqStore.EqPreset cur = store.getActivePreset();
        String activeId = s.activePresetId;
        while (undoCtrl.canRedo()) {
            EqStore.EqPreset peek = undoCtrl.peekRedo();
            if (peek == null || activeId == null || !activeId.equals(peek.id)) {
                undoCtrl.redo(null);
                continue;
            }
            EqStore.EqPreset next = undoCtrl.redo(cur);
            if (next == null) break;
            if (engine.getCompareMode() == 2) engine.setAbFlatCompare(false);
            host.resetMorphPadBase();
            store.addOrUpdatePreset(next);
            EqService.startOrRefresh(act);
            host.refreshAllUi(true);
            return;
        }
        refreshUndoRedoPills();
    }

    private TextView addToolbarPill(LinearLayout row, String label, int endMargin,
                                   View.OnClickListener l) {
        TextView tv = UiStyle.makePill(act, label, false, UiStyle.ACCENT_GREEN);
        tv.setOnClickListener(v -> {
            UiStyle.hapticTick(v, act);
            l.onClick(v);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(endMargin);
        row.addView(tv, lp);
        return tv;
    }
}
