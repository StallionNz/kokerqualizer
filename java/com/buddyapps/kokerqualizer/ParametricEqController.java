package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Arrays;
import java.util.Locale;

/**
 * Collapsible 5-band Parametric EQ card on the Main Deck.
 * Lets users tune surgical custom bell filters (Frequency 20 Hz–18 kHz log scale,
 * Gain -15..+15 dB, Q width 0.4–8.0) on top of the fixed graphic EQ.
 */
final class ParametricEqController {
    interface Host {
        void ensureDragSnapshot();
        void commitDragSnapshot();
        void pushUndo(EqStore.EqPreset preset);
        void refreshTelemetry();
        void refreshUndoRedoPills();
        void refreshAllUi(boolean animate);
        void showLockedToast();
    }

    private final Context ctx;
    private final EqStore store;
    private final EqEngine engine;
    private final Host host;

    private LinearLayout card;
    private TextView togglePill, expandPill, resetPill, summaryTv;
    private LinearLayout editorBox;
    private final TextView[] bandTabs = new TextView[EqStore.PEQ_BANDS];
    private TextView freqLbl, gainLbl, qLbl;
    private SeekBar freqSeek, gainSeek, qSeek;

    private int selectedBand = 0;
    private boolean expanded = false;
    private boolean syncing = false;
    private boolean trackingTouch = false;
    private boolean dragActive = false;
    private int dragBand = 0;
    private String dragPresetId = null;
    private EqStore.EqPreset dragBackup = null;

    private final Handler dragHandler = new Handler(Looper.getMainLooper());
    private boolean dragApplyScheduled = false;
    private final Runnable dragApplyTask = new Runnable() {
        @Override public void run() {
            dragApplyScheduled = false;
            engine.applyCurrent();
            host.refreshTelemetry();
        }
    };

    ParametricEqController(Context ctx, EqStore store, EqEngine engine, Host host) {
        this.ctx = ctx;
        this.store = store;
        this.engine = engine;
        this.host = host;
    }

    public void cancelPendingDrag() {
        dragHandler.removeCallbacks(dragApplyTask);
        dragApplyScheduled = false;
        trackingTouch = false;
        revertActiveDrag();
    }

    private void revertActiveDrag() {
        boolean hadDrag = dragActive;
        EqStore.EqPreset backup = dragBackup;
        String presetId = dragPresetId;
        dragActive = false;
        dragBackup = null;
        dragPresetId = null;
        if (hadDrag && backup != null && presetId != null) {
            EqStore.EqPreset orig = store.findPreset(presetId);
            if (orig != null) orig.restoreFrom(backup);
            engine.applyCurrent();
        }
    }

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

    View buildCard() {
        card = DrawerPanels.makeCard(ctx, UiStyle.BORDER_SUBTLE);
        card.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) {
                cancelPendingDrag();
            }
        });

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(ctx);
        title.setText("🎛 PARAMETRIC EQ");
        title.setTextColor(UiStyle.TEXT_MUTED);
        title.setTextSize(10.5f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setLetterSpacing(0.08f);
        hdr.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        togglePill = UiStyle.makePill(ctx, "OFF", false, UiStyle.ACCENT_GREEN);
        togglePill.setTextSize(10f);
        togglePill.setPadding(UiStyle.dp(ctx, 9), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 9), UiStyle.dp(ctx, 4));
        togglePill.setContentDescription("Toggle Parametric EQ");
        togglePill.setOnClickListener(v -> {
            if (store.getSettings().presetLocked) { host.showLockedToast(); return; }
            UiStyle.hapticTick(v, ctx);
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            host.pushUndo(p);
            p.parametricEnabled = !p.parametricEnabled;
            if (p.parametricEnabled) expanded = true;
            store.addOrUpdatePreset(p);
            EqService.startOrRefresh(ctx);
            host.refreshAllUi(false);
        });
        hdr.addView(togglePill, UiStyle.wrapLp(UiStyle.dp(ctx, 6), 0));

        resetPill = UiStyle.makePill(ctx, "Reset", false, UiStyle.TEXT_MUTED);
        resetPill.setTextSize(10f);
        resetPill.setPadding(UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 4));
        resetPill.setContentDescription("Reset all Parametric EQ bands to 0 dB");
        resetPill.setOnClickListener(v -> {
            if (store.getSettings().presetLocked) { host.showLockedToast(); return; }
            UiStyle.hapticTick(v, ctx);
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            host.pushUndo(p);
            p.peqFreqs = Arrays.copyOf(EqStore.DEFAULT_PEQ_FREQS, EqStore.PEQ_BANDS);
            p.peqGains = new float[EqStore.PEQ_BANDS];
            p.peqQ = Arrays.copyOf(EqStore.DEFAULT_PEQ_Q, EqStore.PEQ_BANDS);
            store.addOrUpdatePreset(p);
            EqService.startOrRefresh(ctx);
            host.refreshAllUi(false);
            KokerStatus.show(ctx, "Parametric EQ bands reset to 0 dB");
        });
        hdr.addView(resetPill, UiStyle.wrapLp(UiStyle.dp(ctx, 6), 0));

        expandPill = UiStyle.makePill(ctx, "▼ Tune", false, UiStyle.ACCENT_GREEN);
        expandPill.setTextSize(10f);
        expandPill.setPadding(UiStyle.dp(ctx, 9), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 9), UiStyle.dp(ctx, 4));
        expandPill.setContentDescription("Expand Parametric EQ band editor");
        expandPill.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            expanded = !expanded;
            EqStore.Settings s = store.getSettings();
            EqStore.EqPreset p = store.getActivePreset();
            if (p != null) sync(s, p, UiStyle.resolveAccent(s, p));
        });
        hdr.addView(expandPill, UiStyle.wrapLp(UiStyle.dp(ctx, 6), 0));
        card.addView(hdr);

        summaryTv = new TextView(ctx);
        summaryTv.setTextColor(UiStyle.TEXT_SECONDARY);
        summaryTv.setTextSize(11f);
        summaryTv.setPadding(0, UiStyle.dp(ctx, 5), 0, 0);
        summaryTv.setContentDescription("Parametric EQ summary, tap to expand or collapse");
        summaryTv.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            expanded = !expanded;
            EqStore.Settings s = store.getSettings();
            EqStore.EqPreset p = store.getActivePreset();
            if (p != null) sync(s, p, UiStyle.resolveAccent(s, p));
        });
        card.addView(summaryTv);

        // Expandable 5-Band Editor
        editorBox = new LinearLayout(ctx);
        editorBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ebLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ebLp.topMargin = UiStyle.dp(ctx, 8);

        LinearLayout tabRow = new LinearLayout(ctx);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < EqStore.PEQ_BANDS; i++) {
            final int idx = i;
            bandTabs[i] = UiStyle.makePill(ctx, "B" + (i + 1), i == selectedBand, UiStyle.ACCENT_GREEN);
            bandTabs[i].setTextSize(10.5f);
            bandTabs[i].setPadding(UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 5), UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 5));
            bandTabs[i].setContentDescription("Parametric EQ Band " + (i + 1));
            bandTabs[i].setOnClickListener(v -> {
                if (trackingTouch) return;
                UiStyle.hapticTick(v, ctx);
                selectedBand = idx;
                EqStore.Settings s = store.getSettings();
                EqStore.EqPreset p = store.getActivePreset();
                if (p != null) sync(s, p, UiStyle.resolveAccent(s, p));
            });
            tabRow.addView(bandTabs[i], UiStyle.rowLp(1f, i < EqStore.PEQ_BANDS - 1 ? UiStyle.dp(ctx, 5) : 0));
        }
        editorBox.addView(tabRow);

        freqLbl = makeLabel("Frequency: 55 Hz");
        editorBox.addView(freqLbl);
        freqSeek = makePeqSeek(1000, "Parametric band frequency", (p, band, progress) -> {
            p.peqFreqs = EqStore.normalizePeqFreqs(p.peqFreqs);
            float hz = progressToFreq(progress);
            p.peqFreqs[band] = hz;
            p.parametricEnabled = true;
            freqLbl.setText("Frequency: " + formatHz(hz));
            freqSeek.setContentDescription("Parametric band " + (band + 1) + " frequency, " + formatHz(hz));
        }, band -> {
            EqStore.EqPreset p = store.getActivePreset();
            return p != null ? freqToProgress(EqStore.normalizePeqFreqs(p.peqFreqs)[band]) : 0;
        });
        freqSeek.setContentDescription("Parametric EQ frequency");
        editorBox.addView(freqSeek);

        gainLbl = makeLabel("Gain: 0.0 dB");
        editorBox.addView(gainLbl);
        gainSeek = makePeqSeek(300, "Parametric band gain", (p, band, progress) -> {
            p.peqGains = EqStore.normalizePeqGains(p.peqGains);
            float db = (progress - 150) / 10f;
            p.peqGains[band] = db;
            p.parametricEnabled = true;
            gainLbl.setText(String.format(Locale.US, "Gain: %+.1f dB", db));
            gainSeek.setContentDescription(String.format(Locale.US, "Parametric band %d gain, %+.1f dB", band + 1, db));
        }, band -> {
            EqStore.EqPreset p = store.getActivePreset();
            return p != null ? Math.round((EqStore.normalizePeqGains(p.peqGains)[band] + 15f) * 10f) : 150;
        });
        gainSeek.setContentDescription("Parametric EQ gain");
        editorBox.addView(gainSeek);

        qLbl = makeLabel("Q Width: 1.4 (Medium)");
        editorBox.addView(qLbl);
        qSeek = makePeqSeek(76, "Parametric band Q width", (p, band, progress) -> {
            p.peqQ = EqStore.normalizePeqQ(p.peqQ);
            float q = Math.round((0.4f + progress * 0.1f) * 10f) / 10f;
            p.peqQ[band] = q;
            p.parametricEnabled = true;
            qLbl.setText(formatQLabel(q));
            qSeek.setContentDescription(String.format(Locale.US, "Parametric band %d Q width, %.1f", band + 1, q));
        }, band -> {
            EqStore.EqPreset p = store.getActivePreset();
            return p != null ? Math.round((EqStore.normalizePeqQ(p.peqQ)[band] - 0.4f) * 10f) : 10;
        });
        qSeek.setContentDescription("Parametric EQ Q width");
        editorBox.addView(qSeek);

        card.addView(editorBox, ebLp);
        return card;
    }

    void sync(EqStore.Settings s, EqStore.EqPreset p, int accent) {
        if (card == null || s == null || p == null) return;
        boolean visible = !s.compactDeckMode && s.showParametricEq;
        card.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) return;

        card.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE, UiStyle.dp(ctx, 1), UiStyle.dp(ctx, 18)));
        togglePill.setText(p.parametricEnabled ? "● ON" : "OFF");
        togglePill.setContentDescription(p.parametricEnabled
                ? "Parametric EQ enabled, tap to disable"
                : "Parametric EQ disabled, tap to enable");
        UiStyle.stylePill(ctx, togglePill, p.parametricEnabled, accent);
        expandPill.setText(expanded ? "▲ Hide" : "▼ Tune");
        expandPill.setContentDescription(expanded
                ? "Hide Parametric EQ band editor"
                : "Show Parametric EQ band editor");
        UiStyle.stylePill(ctx, expandPill, expanded, accent);
        UiStyle.stylePill(ctx, resetPill, false, UiStyle.TEXT_MUTED);

        float[] freqs = EqStore.normalizePeqFreqs(p.peqFreqs);
        float[] gains = EqStore.normalizePeqGains(p.peqGains);
        float[] qs = EqStore.normalizePeqQ(p.peqQ);

        StringBuilder sb = new StringBuilder();
        int activeCount = 0;
        for (int i = 0; i < EqStore.PEQ_BANDS; i++) {
            if (Math.abs(gains[i]) >= 0.05f) {
                if (activeCount > 0) sb.append("  •  ");
                sb.append(formatHz(freqs[i])).append(" ")
                        .append(String.format(Locale.US, "%+.1fdB", gains[i]));
                activeCount++;
            }
        }
        if (activeCount == 0) {
            summaryTv.setText(p.parametricEnabled
                    ? "Active (all 5 surgical bands flat — tap Tune to sculpt)"
                    : "5 surgical custom Freq / Gain / Q bands (tap Tune)");
            summaryTv.setTextColor(UiStyle.TEXT_MUTED);
        } else {
            summaryTv.setText((p.parametricEnabled ? "Active: " : "Bypassed: ") + sb);
            summaryTv.setTextColor(p.parametricEnabled ? accent : UiStyle.TEXT_SECONDARY);
        }

        editorBox.setVisibility(expanded ? View.VISIBLE : View.GONE);
        if (!expanded) return;

        for (int i = 0; i < EqStore.PEQ_BANDS; i++) {
            String tag = "B" + (i + 1) + (Math.abs(gains[i]) >= 0.05f ? "*" : "");
            bandTabs[i].setText(tag);
            bandTabs[i].setContentDescription(String.format(Locale.US,
                    "Parametric band %d, %s, %+.1f dB, Q %.1f%s",
                    i + 1, formatHz(freqs[i]), gains[i], qs[i],
                    i == selectedBand ? ", selected" : ""));
            UiStyle.stylePill(ctx, bandTabs[i], i == selectedBand, accent);
        }

        float fc = freqs[selectedBand];
        float g = gains[selectedBand];
        float q = qs[selectedBand];
        freqLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        gainLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        qLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        freqLbl.setText("Frequency: " + formatHz(fc));
        gainLbl.setText(String.format(Locale.US, "Gain: %+.1f dB", g));
        qLbl.setText(formatQLabel(q));

        syncing = true;
        freqSeek.setProgress(freqToProgress(fc));
        gainSeek.setProgress(Math.round((g + 15f) * 10f));
        qSeek.setProgress(Math.max(0, Math.min(76, Math.round((q - 0.4f) * 10f))));
        freqSeek.setContentDescription("Parametric band " + (selectedBand + 1) + " frequency, " + formatHz(fc));
        gainSeek.setContentDescription(String.format(Locale.US, "Parametric band %d gain, %+.1f dB", selectedBand + 1, g));
        qSeek.setContentDescription(String.format(Locale.US, "Parametric band %d Q width, %.1f", selectedBand + 1, q));
        UiStyle.tintSeekBar(freqSeek, accent);
        UiStyle.tintSeekBar(gainSeek, Math.abs(g) >= 0.05f ? accent : UiStyle.TEXT_MUTED);
        UiStyle.tintSeekBar(qSeek, accent);
        syncing = false;
    }

    private interface BandIntSetter { void set(EqStore.EqPreset p, int band, int v); }
    private interface BandIntGetter { int get(int band); }

    private TextView makeLabel(String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(UiStyle.TEXT_SECONDARY);
        tv.setTextSize(11f);
        tv.setPadding(0, UiStyle.dp(ctx, 7), 0, 0);
        return tv;
    }

    private SeekBar makePeqSeek(int max, String description, BandIntSetter setter, BandIntGetter revertGetter) {
        SeekBar sb = new SeekBar(ctx);
        sb.setMax(max);
        sb.setContentDescription(description);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar seekBar) {
                trackingTouch = true;
                if (store.getSettings().presetLocked) return;
                EqStore.EqPreset active = store.getActivePreset();
                if (active == null) return;
                dragActive = true;
                dragBand = selectedBand;
                dragPresetId = active.id;
                dragBackup = active.copy(active.id, active.name, active.builtIn);
                host.ensureDragSnapshot();
            }

            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || syncing) return;
                if (store.getSettings().presetLocked) {
                    host.showLockedToast();
                    if (dragActive) {
                        dragHandler.removeCallbacks(dragApplyTask);
                        dragApplyScheduled = false;
                        revertActiveDrag();
                    }
                    syncing = true;
                    seekBar.setProgress(revertGetter.get(selectedBand));
                    syncing = false;
                    return;
                }
                if (trackingTouch) {
                    if (!dragActive) {
                        EqStore.EqPreset active = store.getActivePreset();
                        if (active == null) return;
                        dragActive = true;
                        dragBand = selectedBand;
                        dragPresetId = active.id;
                        dragBackup = active.copy(active.id, active.name, active.builtIn);
                        host.ensureDragSnapshot();
                    }
                    EqStore.EqPreset cur = store.getActivePreset();
                    if (cur == null || !cur.id.equals(dragPresetId)) {
                        dragHandler.removeCallbacks(dragApplyTask);
                        dragApplyScheduled = false;
                        revertActiveDrag();
                        host.refreshAllUi(false);
                        return;
                    }
                    setter.set(cur, dragBand, progress);
                    applyDragThrottled();
                } else {
                    EqStore.EqPreset cur = store.getActivePreset();
                    if (cur == null) return;
                    host.pushUndo(cur);
                    setter.set(cur, selectedBand, progress);
                    store.addOrUpdatePreset(cur);
                    EqService.startOrRefresh(ctx);
                    host.refreshTelemetry();
                    host.refreshUndoRedoPills();
                }
            }

            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                trackingTouch = false;
                if (!dragActive) return;
                if (store.getSettings().presetLocked) {
                    dragHandler.removeCallbacks(dragApplyTask);
                    dragApplyScheduled = false;
                    revertActiveDrag();
                    host.showLockedToast();
                    host.refreshAllUi(false);
                    return;
                }
                EqStore.EqPreset cur = store.getActivePreset();
                if (cur == null || !cur.id.equals(dragPresetId)) {
                    dragHandler.removeCallbacks(dragApplyTask);
                    dragApplyScheduled = false;
                    revertActiveDrag();
                    host.refreshAllUi(false);
                    return;
                }
                dragActive = false;
                dragBackup = null;
                dragPresetId = null;
                flushDragApply();
                host.commitDragSnapshot();
                store.addOrUpdatePreset(cur);
                EqService.startOrRefresh(ctx);
                host.refreshUndoRedoPills();
                host.refreshAllUi(false);
            }
        });
        return sb;
    }

    private static float progressToFreq(int progress) {
        double frac = Math.max(0, Math.min(1000, progress)) / 1000.0;
        double hz = 20.0 * Math.pow(18000.0 / 20.0, frac);
        return Math.round(hz);
    }

    private static int freqToProgress(float hz) {
        double clamped = Math.max(20.0, Math.min(18000.0, hz));
        double frac = Math.log(clamped / 20.0) / Math.log(18000.0 / 20.0);
        return (int) Math.max(0, Math.min(1000, Math.round(frac * 1000.0)));
    }

    private static String formatHz(float hz) {
        if (hz >= 1000f) return String.format(Locale.US, "%.1fkHz", hz / 1000f);
        return Math.round(hz) + "Hz";
    }

    private static String formatQLabel(float q) {
        String desc = q < 1.0f ? "Wide" : (q > 3.0f ? "Surgical Notch" : "Medium");
        return String.format(Locale.US, "Q Width: %.1f (%s)", q, desc);
    }
}
