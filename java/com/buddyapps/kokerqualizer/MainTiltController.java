package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;

/**
 * Owns the quick Bass/Treble tilt card (audit P5-7): two −6..+6 dB seek bars that edit the active
 * preset live, honour Preset Lock, throttle DSP applies, and record one undo entry per drag.
 */
class MainTiltController {
    interface Host {
        /** Called once per finished drag so undo/redo and the DSP can settle together. */
        void onDragCommitted();

        void showLockedToast();

        /** The live telemetry strip reflects engine values that change while a tilt is dragged. */
        void updateTelemetry();
    }

    private final Context ctx;
    private final EqStore store;
    private final EqEngine engine;
    private final MainUndoController undo;
    private final Host host;

    private LinearLayout card;
    private TextView bassLbl, trebleLbl;
    private SeekBar bassSeek, trebleSeek;
    private boolean syncing = false;

    private final Handler dragHandler = new Handler(Looper.getMainLooper());
    private boolean dragApplyScheduled = false;
    private final Runnable dragApplyTask = new Runnable() {
        @Override public void run() {
            dragApplyScheduled = false;
            engine.applyCurrent();
            host.updateTelemetry();
        }
    };

    MainTiltController(Context ctx, EqStore store, EqEngine engine,
                       MainUndoController undo, Host host) {
        this.ctx = ctx;
        this.store = store;
        this.engine = engine;
        this.undo = undo;
        this.host = host;
    }

    private void applyDragThrottled() {
        if (dragApplyScheduled) return;
        dragApplyScheduled = true;
        dragHandler.postDelayed(dragApplyTask, 32L);
    }

    private void flushDragApply() {
        dragHandler.removeCallbacks(dragApplyTask);
        dragApplyScheduled = false;
        engine.applyCurrent();
        host.updateTelemetry();
    }

    void cancelPendingDrags() {
        dragHandler.removeCallbacks(dragApplyTask);
        dragApplyScheduled = false;
    }

    View buildCard() {
        card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE,
                UiStyle.dp(ctx, 1), UiStyle.dp(ctx, 18)));
        card.setPadding(UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 8),
                UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 8));
        card.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) { cancelPendingDrags(); }
        });

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout bCol = new LinearLayout(ctx);
        bCol.setOrientation(LinearLayout.VERTICAL);
        bassLbl = new TextView(ctx);
        bassLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        bassLbl.setTextSize(11f);
        bassLbl.setTypeface(null, android.graphics.Typeface.BOLD);
        bCol.addView(bassLbl);
        bassSeek = new SeekBar(ctx);
        bassSeek.setId(View.generateViewId());
        bassSeek.setMax(120);
        bassSeek.setContentDescription("Bass Tilt");
        bassLbl.setLabelFor(bassSeek.getId());
        bassSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int prog, boolean fromUser) {
                if (!fromUser || syncing) return;
                EqStore.EqPreset p = store.getActivePreset();
                if (p == null) return;
                if (store.getSettings().presetLocked) {
                    cancelPendingDrags();
                    syncing = true;
                    sb.setProgress(Math.round((p.bassTiltDb + 6f) * 10f));
                    syncing = false;
                    host.showLockedToast();
                    return;
                }
                if (engine.getCompareMode() == 2) {
                    engine.setAbFlatCompare(false);
                }
                undo.beginDrag(p);
                p.bassTiltDb = Math.round(((prog - 60) / 10f) * 10f) / 10f;
                String lbl = String.format(Locale.US, "Bass Tilt: %+.1f dB", p.bassTiltDb);
                bassLbl.setText(lbl);
                bassSeek.setContentDescription(lbl);
                applyDragThrottled();
            }

            @Override public void onStartTrackingTouch(SeekBar sb) {}

            @Override public void onStopTrackingTouch(SeekBar sb) {
                if (store.getSettings().presetLocked || !undo.isDragging()) {
                    cancelPendingDrags();
                    return;
                }
                flushDragApply();
                host.onDragCommitted();
            }
        });
        bCol.addView(bassSeek);

        LinearLayout tCol = new LinearLayout(ctx);
        tCol.setOrientation(LinearLayout.VERTICAL);
        trebleLbl = new TextView(ctx);
        trebleLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        trebleLbl.setTextSize(11f);
        trebleLbl.setTypeface(null, android.graphics.Typeface.BOLD);
        tCol.addView(trebleLbl);
        trebleSeek = new SeekBar(ctx);
        trebleSeek.setId(View.generateViewId());
        trebleSeek.setMax(120);
        trebleSeek.setContentDescription("Treble Tilt");
        trebleLbl.setLabelFor(trebleSeek.getId());
        trebleSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int prog, boolean fromUser) {
                if (!fromUser || syncing) return;
                EqStore.EqPreset p = store.getActivePreset();
                if (p == null) return;
                if (store.getSettings().presetLocked) {
                    cancelPendingDrags();
                    syncing = true;
                    sb.setProgress(Math.round((p.trebleTiltDb + 6f) * 10f));
                    syncing = false;
                    host.showLockedToast();
                    return;
                }
                if (engine.getCompareMode() == 2) {
                    engine.setAbFlatCompare(false);
                }
                undo.beginDrag(p);
                p.trebleTiltDb = Math.round(((prog - 60) / 10f) * 10f) / 10f;
                String lbl = String.format(Locale.US, "Treble Tilt: %+.1f dB", p.trebleTiltDb);
                trebleLbl.setText(lbl);
                trebleSeek.setContentDescription(lbl);
                applyDragThrottled();
            }

            @Override public void onStartTrackingTouch(SeekBar sb) {}

            @Override public void onStopTrackingTouch(SeekBar sb) {
                if (store.getSettings().presetLocked || !undo.isDragging()) {
                    cancelPendingDrags();
                    return;
                }
                flushDragApply();
                host.onDragCommitted();
            }
        });
        tCol.addView(trebleSeek);

        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        colLp.setMarginEnd(UiStyle.dp(ctx, 8));
        row.addView(bCol, colLp);
        row.addView(tCol, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row);

        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = UiStyle.dp(ctx, 10);
        card.setLayoutParams(cLp);
        return card;
    }

    /** Show/hide the card and mirror the active preset's tilt values onto the bars. */
    void sync(EqStore.Settings s, EqStore.EqPreset p, int accent) {
        if (card == null) return;
        card.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE,
                UiStyle.dp(ctx, 1), UiStyle.dp(ctx, 18)));
        card.setVisibility(s.tiltBarVisible ? View.VISIBLE : View.GONE);
        int resolvedAccent = UiStyle.resolveAccent(s, p);

        bassLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        trebleLbl.setTextColor(UiStyle.TEXT_SECONDARY);

        String bassTxt = String.format(Locale.US, "Bass Tilt: %+.1f dB", p.bassTiltDb);
        String trebleTxt = String.format(Locale.US, "Treble Tilt: %+.1f dB", p.trebleTiltDb);
        bassLbl.setText(bassTxt);
        trebleLbl.setText(trebleTxt);
        bassSeek.setContentDescription(bassTxt);
        trebleSeek.setContentDescription(trebleTxt);

        syncing = true;
        bassSeek.setProgress(Math.round((p.bassTiltDb + 6f) * 10f));
        trebleSeek.setProgress(Math.round((p.trebleTiltDb + 6f) * 10f));
        syncing = false;

        UiStyle.tintSeekBar(bassSeek, resolvedAccent);
        UiStyle.tintSeekBar(trebleSeek, resolvedAccent);
    }
}
