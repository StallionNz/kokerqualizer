package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;

/**
 * Owns the quick Bass/Treble tilt card (audit P5-7): two −6..+6 dB seek bars that edit the active
 * preset live, honour Preset Lock, and record one undo entry per drag.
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

    MainTiltController(Context ctx, EqStore store, EqEngine engine,
                       MainUndoController undo, Host host) {
        this.ctx = ctx;
        this.store = store;
        this.engine = engine;
        this.undo = undo;
        this.host = host;
    }

    View buildCard() {
        card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE,
                UiStyle.dp(ctx, 1), UiStyle.dp(ctx, 18)));
        card.setPadding(UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 8),
                UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 8));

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
        bassSeek.setMax(120);
        bassSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int prog, boolean fromUser) {
                if (!fromUser) return;
                EqStore.EqPreset p = store.getActivePreset();
                if (p == null) return;
                if (store.getSettings().presetLocked) {
                    sb.setProgress(Math.round((p.bassTiltDb + 6f) * 10f));
                    host.showLockedToast();
                    return;
                }
                undo.beginDrag(p);
                p.bassTiltDb = Math.round(((prog - 60) / 10f) * 10f) / 10f;
                bassLbl.setText(String.format(Locale.US, "Bass Tilt: %+.1f dB", p.bassTiltDb));
                engine.applyCurrent();
                host.updateTelemetry();
            }

            @Override public void onStartTrackingTouch(SeekBar sb) {}

            @Override public void onStopTrackingTouch(SeekBar sb) {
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
        trebleSeek.setMax(120);
        trebleSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int prog, boolean fromUser) {
                if (!fromUser) return;
                EqStore.EqPreset p = store.getActivePreset();
                if (p == null) return;
                if (store.getSettings().presetLocked) {
                    sb.setProgress(Math.round((p.trebleTiltDb + 6f) * 10f));
                    host.showLockedToast();
                    return;
                }
                undo.beginDrag(p);
                p.trebleTiltDb = Math.round(((prog - 60) / 10f) * 10f) / 10f;
                trebleLbl.setText(String.format(Locale.US, "Treble Tilt: %+.1f dB", p.trebleTiltDb));
                engine.applyCurrent();
                host.updateTelemetry();
            }

            @Override public void onStartTrackingTouch(SeekBar sb) {}

            @Override public void onStopTrackingTouch(SeekBar sb) {
                host.onDragCommitted();
            }
        });
        tCol.addView(trebleSeek);

        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        colLp.rightMargin = UiStyle.dp(ctx, 8);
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
        card.setVisibility(s.tiltBarVisible ? View.VISIBLE : View.GONE);
        bassLbl.setText(String.format(Locale.US, "Bass Tilt: %+.1f dB", p.bassTiltDb));
        bassSeek.setProgress(Math.round((p.bassTiltDb + 6f) * 10f));
        UiStyle.tintSeekBar(bassSeek, accent);
        trebleLbl.setText(String.format(Locale.US, "Treble Tilt: %+.1f dB", p.trebleTiltDb));
        trebleSeek.setProgress(Math.round((p.trebleTiltDb + 6f) * 10f));
        UiStyle.tintSeekBar(trebleSeek, accent);
    }
}
