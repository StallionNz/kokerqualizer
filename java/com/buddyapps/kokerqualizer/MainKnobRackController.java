package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;

/**
 * Owns the Mastering Rack UI card: 6 Hi-Fi rotary knobs (Bass, Punch MBC, Preamp,
 * Limiter, 3D Virtualizer, L/R Balance), global DSP toggles, Limiter Ceiling,
 * Bass Style, and Acoustic Space Reverb selectors.
 */
class MainKnobRackController {
    interface Host {
        void ensureDragSnapshot();
        void commitDragSnapshot();
        default void clearDragSnapshot() {}
        void pushUndo(EqStore.EqPreset preset);
        void resetMorphPadBase();
        void refreshTelemetry();
        void refreshUndoRedoPills();
        void refreshAllUi(boolean animate);
        void showLockedToast();
    }

    private interface KnobSetter { void set(float v); }

    private final Context ctx;
    private final EqStore store;
    private final EqEngine engine;
    private final Host host;

    private LinearLayout knobRackCard;
    private TextView rackTitle, ceilingLbl, bassStyleLbl, spaceLbl;
    private RotaryKnobView knobBass, knobPunch, knobPreamp, knobLimiter, knobVirt, knobBalance;
    private final TextView[] bassStyleBtns = new TextView[3];
    private final TextView[] reverbBtns = new TextView[5];
    private final TextView[] limCeilingBtns = new TextView[3];
    private TextView autoGainPill, loudnessPill, monoPill, subCutPill, warmthPill, xfeedPill, nightPill;
    private LinearLayout crossoverBox;
    private TextView crossoverLbl;
    private SeekBar crossoverSeek;
    private TextView exciterPill;
    private boolean syncingCrossover = false;

    private LinearLayout spatialBox;
    private TextView xfeedValLbl, widthValLbl, vocalValLbl;
    private SeekBar xfeedSeek, widthSeek, vocalSeek;
    private boolean syncingSpatial = false;

    /**
     * Audit P0-4: onValueChanging fires continuously during a drag and each call used to
     * rebuild the entire DSP chain. Updates are coalesced to roughly one per 32 ms, with a
     * guaranteed trailing apply so the value the user released on is always the one applied.
     */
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
        dragHandler.removeCallbacks(dragApplyTask);
        dragApplyScheduled = false;
        engine.applyCurrent();
    }

    void cancelPendingDrags() {
        dragHandler.removeCallbacks(dragApplyTask);
        dragApplyScheduled = false;
    }

    private void exitSlotBIfComparing() {
        if (engine.getCompareMode() == 2) {
            engine.setAbFlatCompare(false);
        }
    }

    MainKnobRackController(Context ctx, EqStore store, EqEngine engine, Host host) {
        this.ctx = ctx;
        this.store = store;
        this.engine = engine;
        this.host = host;
    }

    View buildCard() {
        knobRackCard = new LinearLayout(ctx);
        LinearLayout card = knobRackCard;
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE, UiStyle.dp(ctx, 1), UiStyle.dp(ctx, 22)));
        card.setPadding(UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 14), UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 14));
        card.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) { cancelPendingDrags(); }
        });

        LinearLayout topRow = new LinearLayout(ctx);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        rackTitle = new TextView(ctx);
        rackTitle.setText("MASTERING RACK");
        rackTitle.setTextColor(UiStyle.TEXT_MUTED);
        rackTitle.setTextSize(11f);
        rackTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        topRow.addView(rackTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        loudnessPill = UiStyle.makePill(ctx, "Loudness", false, EqStore.DEFAULT_ACCENT);
        loudnessPill.setTextSize(10f);
        loudnessPill.setPaddingRelative(UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 4));
        loudnessPill.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            store.updateSettings(s -> s.autoLoudness = !s.autoLoudness);
            EqService.startOrRefresh(ctx);
            host.refreshAllUi(false);
        });
        int pGapPx = UiStyle.dp(ctx, 5);
        topRow.addView(loudnessPill, UiStyle.wrapLp(0, pGapPx));

        // Labelled "Center": this centres the stereo image and disables widening, it does
        // not sum L+R into real mono (audit P0-2). The setting key keeps its old name so
        // existing user preferences keep loading.
        monoPill = UiStyle.makePill(ctx, "Center", false, EqStore.DEFAULT_ACCENT);
        monoPill.setTextSize(10f);
        monoPill.setPaddingRelative(UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 4));
        monoPill.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            store.updateSettings(s -> s.monoAudio = !s.monoAudio);
            EqService.startOrRefresh(ctx);
            host.refreshAllUi(false);
        });
        topRow.addView(monoPill, UiStyle.wrapLp(0, pGapPx));

        autoGainPill = UiStyle.makePill(ctx, "Auto-Gain", true, EqStore.DEFAULT_ACCENT);
        autoGainPill.setTextSize(10f);
        autoGainPill.setPaddingRelative(UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 4));
        autoGainPill.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            store.updateSettings(s -> s.autoGain = !s.autoGain);
            EqService.startOrRefresh(ctx);
            host.refreshAllUi(false);
        });
        topRow.addView(autoGainPill);
        card.addView(topRow);

        // SubCut, Analog Warmth, Crossfeed, Night Whisper DSP Row
        LinearLayout dspRow = new LinearLayout(ctx);
        dspRow.setOrientation(LinearLayout.HORIZONTAL);
        dspRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams drLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        drLp.topMargin = UiStyle.dp(ctx, 8);

        subCutPill = UiStyle.makePill(ctx, "SubCut", false, EqStore.DEFAULT_ACCENT);
        subCutPill.setTextSize(10f);
        subCutPill.setPaddingRelative(UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 4));
        subCutPill.setOnClickListener(v -> {
            if (store.getSettings().presetLocked) { host.showLockedToast(); return; }
            UiStyle.hapticTick(v, ctx);
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            exitSlotBIfComparing();
            host.pushUndo(p);
            p.subSonicFilter = !p.subSonicFilter;
            store.addOrUpdatePreset(p);
            EqService.startOrRefresh(ctx);
            host.refreshAllUi(false);
        });

        warmthPill = UiStyle.makePill(ctx, "Warmth", false, EqStore.DEFAULT_ACCENT);
        warmthPill.setTextSize(10f);
        warmthPill.setPaddingRelative(UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 4));
        warmthPill.setOnClickListener(v -> {
            if (store.getSettings().presetLocked) { host.showLockedToast(); return; }
            UiStyle.hapticTick(v, ctx);
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            exitSlotBIfComparing();
            host.pushUndo(p);
            p.analogWarmth = !p.analogWarmth;
            store.addOrUpdatePreset(p);
            EqService.startOrRefresh(ctx);
            host.refreshAllUi(false);
        });

        xfeedPill = UiStyle.makePill(ctx, "XFeed", false, EqStore.DEFAULT_ACCENT);
        xfeedPill.setTextSize(10f);
        xfeedPill.setPaddingRelative(UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 4));
        xfeedPill.setOnClickListener(v -> {
            if (store.getSettings().presetLocked) { host.showLockedToast(); return; }
            UiStyle.hapticTick(v, ctx);
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            exitSlotBIfComparing();
            host.pushUndo(p);
            boolean nextCf = !(p.crossfeed || p.crossfeedAmount > 0.5f);
            p.crossfeed = nextCf;
            p.crossfeedAmount = nextCf ? 50f : 0f;
            store.addOrUpdatePreset(p);
            EqService.startOrRefresh(ctx);
            host.refreshAllUi(false);
        });

        nightPill = UiStyle.makePill(ctx, "🌙 Night", false, EqStore.DEFAULT_ACCENT);
        nightPill.setTextSize(10f);
        nightPill.setPaddingRelative(UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 4));
        nightPill.setOnClickListener(v -> {
            if (store.getSettings().presetLocked) { host.showLockedToast(); return; }
            UiStyle.hapticTick(v, ctx);
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            exitSlotBIfComparing();
            host.pushUndo(p);
            p.nightWhisper = !p.nightWhisper;
            store.addOrUpdatePreset(p);
            EqService.startOrRefresh(ctx);
            host.refreshAllUi(false);
        });

        int dGapPx = UiStyle.dp(ctx, 5);
        dspRow.addView(subCutPill, UiStyle.rowLp(1f, dGapPx));
        dspRow.addView(warmthPill, UiStyle.rowLp(1f, dGapPx));
        dspRow.addView(xfeedPill, UiStyle.rowLp(1f, dGapPx));
        dspRow.addView(nightPill, UiStyle.rowLp(1f, 0));
        card.addView(dspRow, drLp);

        // Adjustable High-Pass Door-Rattle Crossover (Off / 30–120 Hz) + Sub-Bass Exciter Row
        crossoverBox = new LinearLayout(ctx);
        crossoverBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = UiStyle.dp(ctx, 8);

        LinearLayout xoTop = new LinearLayout(ctx);
        xoTop.setOrientation(LinearLayout.HORIZONTAL);
        xoTop.setGravity(Gravity.CENTER_VERTICAL);

        crossoverLbl = new TextView(ctx);
        crossoverLbl.setText("Door HPF Crossover: Off");
        crossoverLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        crossoverLbl.setTextSize(11.5f);
        xoTop.addView(crossoverLbl, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        exciterPill = UiStyle.makePill(ctx, "🔥 Sub Exciter", false, EqStore.DEFAULT_ACCENT);
        exciterPill.setTextSize(10f);
        exciterPill.setPaddingRelative(UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 4));
        exciterPill.setOnClickListener(v -> {
            if (store.getSettings().presetLocked) { host.showLockedToast(); return; }
            UiStyle.hapticTick(v, ctx);
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            exitSlotBIfComparing();
            host.pushUndo(p);
            p.subExciter = !p.subExciter;
            store.addOrUpdatePreset(p);
            EqService.startOrRefresh(ctx);
            host.refreshAllUi(false);
        });
        xoTop.addView(exciterPill);
        crossoverBox.addView(xoTop);

        crossoverSeek = new SeekBar(ctx);
        crossoverSeek.setId(View.generateViewId());
        crossoverSeek.setMax(91); // 0=Off, 1..91 -> 30..120 Hz
        crossoverSeek.setContentDescription("Door HPF Crossover: Off");
        crossoverLbl.setLabelFor(crossoverSeek.getId());
        crossoverSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser || syncingCrossover) return;
                if (store.getSettings().presetLocked) {
                    cancelPendingDrags();
                    host.clearDragSnapshot();
                    host.showLockedToast();
                    EqStore.EqPreset cur = store.getActivePreset();
                    if (cur != null) {
                        syncingCrossover = true;
                        sb.setProgress(cur.crossoverHz >= 30 ? (cur.crossoverHz - 29) : 0);
                        syncingCrossover = false;
                    }
                    return;
                }
                exitSlotBIfComparing();
                host.ensureDragSnapshot();
                EqStore.EqPreset p = store.getActivePreset();
                if (p == null) return;
                int hz = progress <= 0 ? 0 : (29 + progress);
                p.crossoverHz = hz;
                String lbl = hz > 0 ? ("Door HPF Crossover: " + hz + " Hz") : "Door HPF Crossover: Off";
                crossoverLbl.setText(lbl);
                crossoverSeek.setContentDescription(lbl);
                applyDragThrottled();
            }

            @Override public void onStartTrackingTouch(SeekBar sb) {}

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                if (store.getSettings().presetLocked) {
                    cancelPendingDrags();
                    host.clearDragSnapshot();
                    return;
                }
                flushDragApply();
                host.commitDragSnapshot();
                host.resetMorphPadBase();
                EqStore.EqPreset p = store.getActivePreset();
                if (p != null) {
                    store.addOrUpdatePreset(p);
                    EqService.startOrRefresh(ctx);
                }
                host.refreshUndoRedoPills();
                host.refreshTelemetry();
            }
        });
        crossoverBox.addView(crossoverSeek, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        card.addView(crossoverBox, cbLp);

        // Headphone Crossfeed & 3D Stereo Stage Sliders
        spatialBox = new LinearLayout(ctx);
        spatialBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        spLp.topMargin = UiStyle.dp(ctx, 8);

        xfeedValLbl = makeSpatialLabel(ctx.getString(R.string.spatial_crossfeed_off));
        spatialBox.addView(xfeedValLbl);
        xfeedSeek = makeSpatialSeek(100, xfeedValLbl, ctx.getString(R.string.spatial_crossfeed_off), progress -> {
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            p.crossfeedAmount = progress;
            p.crossfeed = progress > 0;
            String lbl = progress > 0 ? ctx.getString(R.string.spatial_crossfeed_pct, progress) : ctx.getString(R.string.spatial_crossfeed_off);
            xfeedValLbl.setText(lbl);
            xfeedSeek.setContentDescription(lbl);
        }, () -> {
            EqStore.EqPreset p = store.getActivePreset();
            return p != null ? Math.round(p.crossfeedAmount) : 0;
        });
        spatialBox.addView(xfeedSeek);

        widthValLbl = makeSpatialLabel(ctx.getString(R.string.spatial_width_natural));
        spatialBox.addView(widthValLbl);
        widthSeek = makeSpatialSeek(100, widthValLbl, ctx.getString(R.string.spatial_width_natural), progress -> {
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            p.stereoWidth = progress;
            String lbl = formatWidthLabel(progress);
            widthValLbl.setText(lbl);
            widthSeek.setContentDescription(lbl);
        }, () -> {
            EqStore.EqPreset p = store.getActivePreset();
            return p != null ? Math.round(p.stereoWidth) : 50;
        });
        spatialBox.addView(widthSeek);

        vocalValLbl = makeSpatialLabel(ctx.getString(R.string.spatial_vocal_zero));
        spatialBox.addView(vocalValLbl);
        vocalSeek = makeSpatialSeek(100, vocalValLbl, ctx.getString(R.string.spatial_vocal_zero), progress -> {
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            int vf = progress - 50;
            p.vocalFocus = vf;
            String lbl = ctx.getString(R.string.spatial_vocal_pct, vf);
            vocalValLbl.setText(lbl);
            vocalSeek.setContentDescription(lbl);
        }, () -> {
            EqStore.EqPreset p = store.getActivePreset();
            return p != null ? Math.round(p.vocalFocus + 50f) : 50;
        });
        spatialBox.addView(vocalSeek);
        card.addView(spatialBox, spLp);

        // Selectable Limiter Ceiling Row (-0.1 dB Loud / -1.0 dB Safe / -3.0 dB Studio)
        LinearLayout limRow = new LinearLayout(ctx);
        limRow.setOrientation(LinearLayout.HORIZONTAL);
        limRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lmrLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lmrLp.topMargin = UiStyle.dp(ctx, 8);
        ceilingLbl = new TextView(ctx);
        ceilingLbl.setText("Ceiling:");
        ceilingLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        ceilingLbl.setTextSize(11.5f);
        LinearLayout.LayoutParams lclLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lclLp.setMarginEnd(UiStyle.dp(ctx, 6));
        limRow.addView(ceilingLbl, lclLp);

        String[] lcNames = new String[]{"-0.1 Loud", "-1.0 Safe", "-3.0 Studio"};
        for (int i = 0; i < 3; i++) {
            final int cm = i;
            limCeilingBtns[i] = UiStyle.makePill(ctx, lcNames[i], i == 1, EqStore.DEFAULT_ACCENT);
            limCeilingBtns[i].setTextSize(10f);
            limCeilingBtns[i].setPaddingRelative(UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 4));
            limCeilingBtns[i].setOnClickListener(v -> {
                if (store.getSettings().presetLocked) { host.showLockedToast(); return; }
                UiStyle.hapticTick(v, ctx);
                EqStore.EqPreset p = store.getActivePreset();
                if (p == null) return;
                exitSlotBIfComparing();
                host.pushUndo(p);
                p.limiterCeilingMode = cm;
                store.addOrUpdatePreset(p);
                EqService.startOrRefresh(ctx);
                host.refreshAllUi(false);
            });
            limRow.addView(limCeilingBtns[i], UiStyle.rowLp(1f, i < 2 ? UiStyle.dp(ctx, 5) : 0));
        }
        card.addView(limRow, lmrLp);

        LinearLayout bassRow = new LinearLayout(ctx);
        bassRow.setOrientation(LinearLayout.HORIZONTAL);
        bassRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = UiStyle.dp(ctx, 10);
        brLp.bottomMargin = UiStyle.dp(ctx, 8);

        bassStyleLbl = new TextView(ctx);
        bassStyleLbl.setText("Bass Style:");
        bassStyleLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        bassStyleLbl.setTextSize(12f);
        LinearLayout.LayoutParams blLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blLp.setMarginEnd(UiStyle.dp(ctx, 8));
        bassRow.addView(bassStyleLbl, blLp);

        String[] styles = new String[]{"Tight", "Deep", "Boomy"};
        for (int i = 0; i < 3; i++) {
            final int st = i;
            bassStyleBtns[i] = UiStyle.makePill(ctx, styles[i], false, UiStyle.ACCENT_GREEN);
            bassStyleBtns[i].setTextSize(11f);
            bassStyleBtns[i].setOnClickListener(v -> {
                if (store.getSettings().presetLocked) { host.showLockedToast(); return; }
                UiStyle.hapticTick(v, ctx);
                EqStore.EqPreset p = store.getActivePreset();
                if (p == null) return;
                exitSlotBIfComparing();
                host.pushUndo(p);
                p.bassStyle = st;
                store.addOrUpdatePreset(p);
                EqService.startOrRefresh(ctx);
                host.refreshAllUi(false);
            });
            bassRow.addView(bassStyleBtns[i], UiStyle.rowLp(1f, i < 2 ? UiStyle.dp(ctx, 6) : 0));
        }
        card.addView(bassRow, brLp);

        // Acoustic Space Reverb Row
        LinearLayout revRow = new LinearLayout(ctx);
        revRow.setOrientation(LinearLayout.HORIZONTAL);
        revRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rrLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rrLp.bottomMargin = UiStyle.dp(ctx, 8);

        spaceLbl = new TextView(ctx);
        spaceLbl.setText("Space:");
        spaceLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        spaceLbl.setTextSize(11.5f);
        LinearLayout.LayoutParams rlLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlLp.setMarginEnd(UiStyle.dp(ctx, 6));
        revRow.addView(spaceLbl, rlLp);

        String[] revLabels = new String[]{"Off", "Studio", "Club", "Hall", "Cabin"};
        for (int i = 0; i < 5; i++) {
            final int rm = i;
            reverbBtns[i] = UiStyle.makePill(ctx, revLabels[i], i == 0, EqStore.DEFAULT_ACCENT);
            reverbBtns[i].setTextSize(10f);
            reverbBtns[i].setPaddingRelative(UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 4));
            reverbBtns[i].setOnClickListener(v -> {
                if (store.getSettings().presetLocked) { host.showLockedToast(); return; }
                UiStyle.hapticTick(v, ctx);
                EqStore.EqPreset p = store.getActivePreset();
                if (p == null) return;
                exitSlotBIfComparing();
                host.pushUndo(p);
                p.reverbMode = rm;
                store.addOrUpdatePreset(p);
                EqService.startOrRefresh(ctx);
                host.refreshAllUi(false);
            });
            revRow.addView(reverbBtns[i], UiStyle.rowLp(1f, i < 4 ? UiStyle.dp(ctx, 4) : 0));
        }
        card.addView(revRow, rrLp);

        // Symmetrical 2x3 Hi-Fi Knob Grid (6 Big Knobs)
        GridLayout grid = new GridLayout(ctx);
        grid.setColumnCount(2);
        int knobH = UiStyle.dp(ctx, 140);

        knobBass = makeKnob("BASS BOOST", 0f, 100f, 0f, false, v -> Math.round(v) + "%",
                v -> { EqStore.EqPreset p = store.getActivePreset(); if (p != null) p.bassBoost = v; });
        knobPunch = makeKnob("PUNCH (3-BAND MBC)", 0f, 100f, 25f, false, v -> v < 3f ? "OFF" : (Math.round(v) + "%"),
                v -> { EqStore.EqPreset p = store.getActivePreset(); if (p != null) p.punchMbc = v; });
        knobPreamp = makeKnob("PREAMP", -12f, 12f, 0f, true, v -> String.format(Locale.US, "%+.1f dB", v),
                v -> { EqStore.EqPreset p = store.getActivePreset(); if (p != null) p.preampDb = v; });
        knobLimiter = makeKnob("LIMITER", 0f, 100f, 65f, false, v -> v < 5f ? "OFF" : (v > 75f ? "HARD " + Math.round(v) + "%" : "SOFT " + Math.round(v) + "%"),
                v -> { EqStore.EqPreset p = store.getActivePreset(); if (p != null) p.limiter = v; });
        knobVirt = makeKnob("3D VIRTUALIZER", 0f, 100f, 0f, false, v -> Math.round(v) + "%",
                v -> { EqStore.EqPreset p = store.getActivePreset(); if (p != null) p.virtualizer = v; });
        knobBalance = makeKnob("L / R BALANCE", -100f, 100f, 0f, true, v -> {
            int r = Math.round(v);
            if (Math.abs(r) <= 1) return "CENTER";
            return r < 0 ? ("L " + (-r) + "%") : ("R " + r + "%");
        }, v -> { EqStore.EqPreset p = store.getActivePreset(); if (p != null) p.balance = v; });

        addKnobToGrid(grid, knobBass, knobH);
        addKnobToGrid(grid, knobPunch, knobH);
        addKnobToGrid(grid, knobPreamp, knobH);
        addKnobToGrid(grid, knobLimiter, knobH);
        addKnobToGrid(grid, knobVirt, knobH);
        addKnobToGrid(grid, knobBalance, knobH);

        card.addView(grid);
        return card;
    }

    void setVisible(boolean visible) {
        if (knobRackCard != null) {
            knobRackCard.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    void setBassAndPunchValues(float bass, float punch) {
        if (knobBass != null) knobBass.setValue(bass, false);
        if (knobPunch != null) knobPunch.setValue(punch, false);
    }

    void syncUi(EqStore.EqPreset p, EqStore.Settings s, int accent, boolean active, boolean animate) {
        if (knobRackCard != null) {
            knobRackCard.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE, UiStyle.dp(ctx, 1), UiStyle.dp(ctx, 22)));
        }
        if (rackTitle != null) rackTitle.setTextColor(UiStyle.TEXT_MUTED);
        if (ceilingLbl != null) ceilingLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        if (bassStyleLbl != null) bassStyleLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        if (spaceLbl != null) spaceLbl.setTextColor(UiStyle.TEXT_SECONDARY);

        int resolvedAccent = UiStyle.resolveAccent(s, p);
        UiStyle.stylePill(ctx, loudnessPill, s.autoLoudness, resolvedAccent);
        UiStyle.stylePill(ctx, monoPill, s.monoAudio, 0xFFFFB300);
        UiStyle.stylePill(ctx, autoGainPill, s.autoGain, resolvedAccent);
        UiStyle.stylePill(ctx, subCutPill, p.subSonicFilter, resolvedAccent);
        UiStyle.stylePill(ctx, warmthPill, p.analogWarmth, 0xFFFF6D00);
        UiStyle.stylePill(ctx, xfeedPill, p.crossfeed || p.crossfeedAmount > 0.5f, 0xFF00E5FF);
        UiStyle.stylePill(ctx, nightPill, p.nightWhisper, 0xFFB388FF);
        if (crossoverBox != null) {
            crossoverBox.setVisibility(s.showCrossoverControls ? View.VISIBLE : View.GONE);
            crossoverLbl.setTextColor(UiStyle.TEXT_SECONDARY);
            String xoTxt = p.crossoverHz >= 30
                    ? ("Door HPF Crossover: " + p.crossoverHz + " Hz")
                    : "Door HPF Crossover: Off";
            crossoverLbl.setText(xoTxt);
            crossoverSeek.setContentDescription(xoTxt);
            UiStyle.stylePill(ctx, exciterPill, p.subExciter, 0xFFFF6D00);
            syncingCrossover = true;
            crossoverSeek.setProgress(p.crossoverHz >= 30 ? Math.min(91, p.crossoverHz - 29) : 0);
            UiStyle.tintSeekBar(crossoverSeek, p.crossoverHz >= 30 ? resolvedAccent : UiStyle.TEXT_MUTED);
            syncingCrossover = false;
        }
        if (spatialBox != null) {
            spatialBox.setVisibility(s.showSpatialControls ? View.VISIBLE : View.GONE);
            int cfPct = Math.round(p.crossfeedAmount > 0.5f ? p.crossfeedAmount : (p.crossfeed ? 50f : 0f));
            int wdPct = Math.round(EqStore.clamp(p.stereoWidth, 0f, 100f));
            int vfPct = Math.round(EqStore.clamp(p.vocalFocus, -50f, 50f));
            xfeedValLbl.setTextColor(UiStyle.TEXT_SECONDARY);
            widthValLbl.setTextColor(UiStyle.TEXT_SECONDARY);
            vocalValLbl.setTextColor(UiStyle.TEXT_SECONDARY);
            String cfTxt = cfPct > 0 ? ctx.getString(R.string.spatial_crossfeed_pct, cfPct) : ctx.getString(R.string.spatial_crossfeed_off);
            String wdTxt = formatWidthLabel(wdPct);
            String vfTxt = ctx.getString(R.string.spatial_vocal_pct, vfPct);
            xfeedValLbl.setText(cfTxt);
            widthValLbl.setText(wdTxt);
            vocalValLbl.setText(vfTxt);
            xfeedSeek.setContentDescription(cfTxt);
            widthSeek.setContentDescription(wdTxt);
            vocalSeek.setContentDescription(vfTxt);
            syncingSpatial = true;
            xfeedSeek.setProgress(cfPct);
            widthSeek.setProgress(wdPct);
            vocalSeek.setProgress(vfPct + 50);
            UiStyle.tintSeekBar(xfeedSeek, cfPct > 0 ? 0xFF00E5FF : UiStyle.TEXT_MUTED);
            UiStyle.tintSeekBar(widthSeek, wdPct != 50 ? resolvedAccent : UiStyle.TEXT_MUTED);
            UiStyle.tintSeekBar(vocalSeek, vfPct != 0 ? resolvedAccent : UiStyle.TEXT_MUTED);
            syncingSpatial = false;
        }
        for (int i = 0; i < 3; i++) {
            UiStyle.stylePill(ctx, limCeilingBtns[i], p.limiterCeilingMode == i, resolvedAccent);
        }
        for (int i = 0; i < 3; i++) {
            UiStyle.stylePill(ctx, bassStyleBtns[i], p.bassStyle == i, resolvedAccent);
        }
        for (int i = 0; i < 5; i++) {
            UiStyle.stylePill(ctx, reverbBtns[i], p.reverbMode == i, resolvedAccent);
        }

        knobBass.setValue(p.bassBoost, animate);
        knobBass.setStyle(resolvedAccent, active, s.presetLocked);
        knobPunch.setValue(p.punchMbc, animate);
        knobPunch.setStyle(resolvedAccent, active, s.presetLocked);
        knobPreamp.setValue(p.preampDb, animate);
        knobPreamp.setStyle(resolvedAccent, active, s.presetLocked);
        knobLimiter.setValue(p.limiter, animate);
        knobLimiter.setStyle(resolvedAccent, active, s.presetLocked);
        knobVirt.setValue(p.virtualizer, animate);
        knobVirt.setStyle(resolvedAccent, active, s.presetLocked);
        knobBalance.setValue(p.balance, animate);
        knobBalance.setStyle(resolvedAccent, active, s.presetLocked);
    }

    private RotaryKnobView makeKnob(String title, float min, float max, float def,
                                    boolean bipolar, RotaryKnobView.Formatter fmt, KnobSetter setter) {
        RotaryKnobView k = new RotaryKnobView(ctx);
        k.configure(title, min, max, def, bipolar, fmt, new RotaryKnobView.Listener() {
            @Override public void onValueChanging(float value) {
                exitSlotBIfComparing();
                host.ensureDragSnapshot();
                setter.set(value);
                applyDragThrottled();
            }
            @Override public void onValueFinished(float value) {
                flushDragApply();
                host.commitDragSnapshot();
                host.resetMorphPadBase();
                EqStore.EqPreset p = store.getActivePreset();
                if (p != null) {
                    store.addOrUpdatePreset(p);
                    EqService.startOrRefresh(ctx);
                }
                host.refreshUndoRedoPills();
                host.refreshTelemetry();
            }
            @Override public void onLockedTouch() { host.showLockedToast(); }
        });
        return k;
    }

    private void addKnobToGrid(GridLayout grid, View knob, int h) {
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = 0;
        lp.height = h;
        lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
        lp.setMargins(UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 4));
        grid.addView(knob, lp);
    }

    private interface IntSetter { void set(int v); }
    private interface IntGetter { int get(); }

    private TextView makeSpatialLabel(String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(UiStyle.TEXT_SECONDARY);
        tv.setTextSize(11f);
        tv.setPadding(0, UiStyle.dp(ctx, 4), 0, 0);
        return tv;
    }

    private String formatWidthLabel(int pct) {
        if (pct == 50) return ctx.getString(R.string.spatial_width_natural);
        if (pct < 50) return ctx.getString(R.string.spatial_width_focused, pct);
        return ctx.getString(R.string.spatial_width_wide, pct);
    }

    private SeekBar makeSpatialSeek(int max, TextView labelView, String initialDesc,
                                    IntSetter setter, IntGetter revertGetter) {
        SeekBar sb = new SeekBar(ctx);
        sb.setId(View.generateViewId());
        sb.setMax(max);
        sb.setContentDescription(initialDesc);
        if (labelView != null) labelView.setLabelFor(sb.getId());
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || syncingSpatial) return;
                if (store.getSettings().presetLocked) {
                    cancelPendingDrags();
                    host.clearDragSnapshot();
                    host.showLockedToast();
                    syncingSpatial = true;
                    seekBar.setProgress(revertGetter.get());
                    syncingSpatial = false;
                    return;
                }
                exitSlotBIfComparing();
                host.ensureDragSnapshot();
                setter.set(progress);
                applyDragThrottled();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (store.getSettings().presetLocked) {
                    cancelPendingDrags();
                    host.clearDragSnapshot();
                    return;
                }
                flushDragApply();
                host.commitDragSnapshot();
                host.resetMorphPadBase();
                EqStore.EqPreset p = store.getActivePreset();
                if (p != null) {
                    store.addOrUpdatePreset(p);
                    EqService.startOrRefresh(ctx);
                }
                host.refreshUndoRedoPills();
                host.refreshTelemetry();
            }
        });
        return sb;
    }
}
