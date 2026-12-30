package com.buddyapps.kokerqualizer;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Sound & Subwoofer Test Suite and Guided 7-Step Speaker/Car Calibration Wizard.
 */
class AudioToolsPanels {

    private static final float[] CAL_FREQS = new float[]{35f, 70f, 160f, 500f, 2000f, 6000f, 14000f};
    private static final String[] CAL_NAMES = new String[]{
            "35 Hz • Deep Sub-Bass",
            "70 Hz • Kick & Bass Punch",
            "160 Hz • Upper Bass / Warmth",
            "500 Hz • Lower Mid / Body",
            "2.0 kHz • Vocal Presence",
            "6.0 kHz • Treble Clarity",
            "14 kHz • Air & Sparkle"
    };

    private static MeasurementAnalyzer.Result cachedResult = null;
    private static boolean cachedCutOnly = true;
    private static boolean cachedFlatten = true;
    private static int inProgressStage = MicMeasurementSession.STAGE_PLAYING;
    private static int inProgressPct = 0;
    private static MicMeasurementSession.Listener activeMeasureUi = null;

    private static final MicMeasurementSession.Listener MEASURE_DISPATCHER =
            new MicMeasurementSession.Listener() {
                @Override public void onProgress(int percent, int stage) {
                    inProgressPct = percent;
                    inProgressStage = stage;
                    MicMeasurementSession.Listener ui = activeMeasureUi;
                    if (ui != null) ui.onProgress(percent, stage);
                }

                @Override public void onResult(MeasurementAnalyzer.Result result) {
                    cachedResult = result;
                    inProgressPct = 0;
                    MicMeasurementSession.Listener ui = activeMeasureUi;
                    if (ui != null) ui.onResult(result);
                }

                @Override public void onError(int code) {
                    inProgressPct = 0;
                    MicMeasurementSession.Listener ui = activeMeasureUi;
                    if (ui != null) ui.onError(code);
                }
            };

    static View buildSoundTestPanel(Context ctx, DrawerPanels.Host host) {
        EqStore store = EqStore.get(ctx);
        EqStore.Settings s = store.getSettingsSnapshot();
        EqStore.EqPreset active = store.getActivePreset();
        int accent = UiStyle.resolveAccent(s, active);
        SoundTestEngine ste = host.getSoundTestEngine();

        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout mainCard = DrawerPanels.makeCard(ctx, accent);

        int initMode = ste.getMode();
        float initHz = ste.getTargetFreqHz();
        String initFmt = initMode == SoundTestEngine.MODE_PINK_NOISE
                ? "Pink Noise"
                : (initHz >= 1000f ? String.format(Locale.US, "%.2f kHz", initHz / 1000f) : String.format(Locale.US, "%.0f Hz", initHz));

        TextView freqReadout = new TextView(ctx);
        freqReadout.setText(initFmt + (ste.isPlaying() ? "  •  PLAYING" : "  •  Ready"));
        freqReadout.setTextColor(accent);
        freqReadout.setTextSize(22f);
        freqReadout.setTypeface(null, android.graphics.Typeface.BOLD);
        freqReadout.setGravity(Gravity.CENTER);
        mainCard.addView(freqReadout);

        TextView routeReadout = new TextView(ctx);
        routeReadout.setText("Actual output: waiting for playback");
        routeReadout.setTextColor(UiStyle.TEXT_SECONDARY);
        routeReadout.setTextSize(12f);
        routeReadout.setGravity(Gravity.CENTER);
        routeReadout.setPadding(0, UiStyle.dp(ctx, 4), 0, UiStyle.dp(ctx, 4));
        mainCard.addView(routeReadout);
        ste.setRouteCallback(route -> routeReadout.setText("Actual output: " + route));

        ste.setFreqCallback(hz -> {
            if (ste.getMode() == SoundTestEngine.MODE_PINK_NOISE) {
                freqReadout.setText(ste.isPlaying() ? "Pink Noise  •  PLAYING" : "Pink Noise  •  Stopped");
                return;
            }
            String fmt = hz >= 1000f
                    ? String.format(Locale.US, "%.2f kHz", hz / 1000f)
                    : String.format(Locale.US, "%.0f Hz", hz);
            freqReadout.setText(ste.isPlaying() ? (fmt + "  •  PLAYING") : (fmt + "  •  Stopped"));
        });

        LinearLayout modeRow = new LinearLayout(ctx);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams mrLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mrLp.topMargin = UiStyle.dp(ctx, 12);

        String[] modeNames = new String[]{"Sine", "Sub Sweep", "Full Sweep", "Pink Noise"};
        TextView[] modeBtns = new TextView[4];
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            modeBtns[i] = UiStyle.makePill(ctx, modeNames[i], i == initMode, accent);
            modeBtns[i].setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                ste.setMode(idx);
                for (int j = 0; j < 4; j++) UiStyle.stylePill(ctx, modeBtns[j], j == idx, accent);
                if (idx == SoundTestEngine.MODE_PINK_NOISE) {
                    freqReadout.setText(ste.isPlaying() ? "Pink Noise  •  PLAYING" : "Pink Noise");
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 3) lp.rightMargin = UiStyle.dp(ctx, 5);
            modeRow.addView(modeBtns[i], lp);
        }
        mainCard.addView(modeRow, mrLp);

        TextView fLbl = new TextView(ctx);
        fLbl.setText("Manual Frequency (20 Hz – 20 kHz):");
        fLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        fLbl.setTextSize(12f);
        fLbl.setPadding(0, UiStyle.dp(ctx, 14), 0, UiStyle.dp(ctx, 4));
        mainCard.addView(fLbl);

        SeekBar freqSeek = new SeekBar(ctx);
        freqSeek.setContentDescription("Test tone frequency");
        freqSeek.setMax(1000);
        int initProg = (int) Math.round(1000.0 * Math.log(Math.max(20f, initHz) / 20.0) / Math.log(1000.0));
        freqSeek.setProgress(Math.max(0, Math.min(1000, initProg)));
        UiStyle.tintSeekBar(freqSeek, accent);
        freqSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) return;
                float hz = (float) (20.0 * Math.pow(1000.0, p / 1000.0));
                ste.setTargetFreqHz(hz);
                if (ste.getMode() == SoundTestEngine.MODE_SINE) {
                    String fmt = hz >= 1000f ? String.format(Locale.US, "%.2f kHz", hz / 1000f) : String.format(Locale.US, "%.0f Hz", hz);
                    freqReadout.setText(fmt + (ste.isPlaying() ? "  •  PLAYING" : ""));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        mainCard.addView(freqSeek);

        HorizontalScrollView subScroll = new HorizontalScrollView(ctx);
        subScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout subRow = new LinearLayout(ctx);
        subRow.setOrientation(LinearLayout.HORIZONTAL);
        float[] quickHz = new float[]{25f, 30f, 40f, 50f, 60f, 80f, 120f, 1000f};
        for (float q : quickHz) {
            String lbl = q >= 1000f ? "1 kHz" : ((int) q + " Hz");
            TextView qb = UiStyle.makePill(ctx, lbl, false, accent);
            qb.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                ste.setMode(SoundTestEngine.MODE_SINE);
                for (int j = 0; j < 4; j++) UiStyle.stylePill(ctx, modeBtns[j], j == 0, accent);
                ste.setTargetFreqHz(q);
                int prog = (int) Math.round(1000.0 * Math.log(q / 20.0) / Math.log(1000.0));
                freqSeek.setProgress(Math.max(0, Math.min(1000, prog)));
                freqReadout.setText(lbl + (ste.isPlaying() ? "  •  PLAYING" : ""));
            });
            LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            qlp.rightMargin = UiStyle.dp(ctx, 6);
            subRow.addView(qb, qlp);
        }
        subScroll.addView(subRow);
        LinearLayout.LayoutParams ssLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ssLp.topMargin = UiStyle.dp(ctx, 10);
        mainCard.addView(subScroll, ssLp);

        TextView vLbl = new TextView(ctx);
        int initVolPct = Math.round(ste.getVolume() * 100f);
        vLbl.setText(String.format(Locale.US, "Test Signal Level: %d%% (start low for subs!)", initVolPct));
        vLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        vLbl.setTextSize(12f);
        vLbl.setPadding(0, UiStyle.dp(ctx, 14), 0, UiStyle.dp(ctx, 4));
        mainCard.addView(vLbl);

        SeekBar volSeek = new SeekBar(ctx);
        volSeek.setContentDescription("Test tone volume");
        volSeek.setMax(95);
        volSeek.setProgress(initVolPct);
        UiStyle.tintSeekBar(volSeek, accent);
        volSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                int clamped = Math.max(5, p);
                ste.setVolume(clamped / 100f);
                vLbl.setText(String.format(Locale.US, "Test Signal Level: %d%%", clamped));
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        mainCard.addView(volSeek);

        TextView cLbl = new TextView(ctx);
        cLbl.setText("Speaker Channel Check:");
        cLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        cLbl.setTextSize(12f);
        cLbl.setPadding(0, UiStyle.dp(ctx, 14), 0, UiStyle.dp(ctx, 6));
        mainCard.addView(cLbl);

        LinearLayout chRow = new LinearLayout(ctx);
        chRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] chLabels = new String[]{"LEFT ONLY", "BOTH (STEREO)", "RIGHT ONLY"};
        int[] chVals = new int[]{SoundTestEngine.CH_LEFT, SoundTestEngine.CH_BOTH, SoundTestEngine.CH_RIGHT};
        int curCh = ste.getChannelMode();
        TextView[] chBtns = new TextView[3];
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            chBtns[i] = UiStyle.makePill(ctx, chLabels[i], chVals[i] == curCh, accent);
            chBtns[i].setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                ste.setChannelMode(chVals[idx]);
                for (int j = 0; j < 3; j++) UiStyle.stylePill(ctx, chBtns[j], j == idx, accent);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 2) lp.rightMargin = UiStyle.dp(ctx, 6);
            chRow.addView(chBtns[i], lp);
        }
        mainCard.addView(chRow);

        TextView playBtn = new TextView(ctx);
        DrawerPanels.stylePlayBtn(ctx, playBtn, ste.isPlaying(), accent);
        Runnable syncStoppedUi = () -> {
            DrawerPanels.stylePlayBtn(ctx, playBtn, false, accent);
            if (ste.getMode() == SoundTestEngine.MODE_PINK_NOISE) {
                freqReadout.setText("Pink Noise  •  Stopped");
            } else {
                float hz = ste.getTargetFreqHz();
                String fmt = hz >= 1000f
                        ? String.format(Locale.US, "%.2f kHz", hz / 1000f)
                        : String.format(Locale.US, "%.0f Hz", hz);
                freqReadout.setText(fmt + "  •  Stopped");
            }
        };
        ste.setStopCallback(syncStoppedUi::run);
        ste.setErrorCallback(message -> {
            freqReadout.setText("Audio output failed");
            DrawerPanels.stylePlayBtn(ctx, playBtn, false, accent);
            KokerStatus.showLong(ctx, message);
        });
        playBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            if (ste.isPlaying()) {
                ste.stop();
                syncStoppedUi.run();
            } else {
                YouTubePlayerView.RemoteBridge yt = YouTubePlayerView.getActiveRemoteBridge();
                if (yt != null && yt.isPlaying()) yt.togglePlayPause();
                if (LocalMusicPlayer.get(ctx).isPlaying()) LocalMusicPlayer.get(ctx).pause();
                if (ste.start()) {
                    DrawerPanels.stylePlayBtn(ctx, playBtn, true, accent);
                }
            }
        });
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pbLp.topMargin = UiStyle.dp(ctx, 16);
        mainCard.addView(playBtn, pbLp);

        wrap.addView(mainCard);
        return wrap;
    }

    /**
     * Microphone measurement assistant (post-audit feature; see docs/ARCHITECTURE.md).
     *
     * <p>Plays pink noise, records it, and turns the difference between what went out and what came
     * back into a conservative correction curve. The result is applied as a new preset, never over
     * the current one, so the user can A/B it. The panel owns no audio objects: the session does,
     * and it is stopped by the navigation controller when the panel closes.
     */
    static View buildMeasurementPanel(Context ctx, DrawerPanels.Host host) {
        EqStore store = EqStore.get(ctx);
        EqStore.Settings s = store.getSettingsSnapshot();
        EqStore.EqPreset active = store.getActivePreset();
        int accent = UiStyle.resolveAccent(s, active);

        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout card = DrawerPanels.makeCard(ctx, accent);

        TextView title = new TextView(ctx);
        title.setText(R.string.measure_title);
        title.setTextColor(accent);
        title.setTextSize(19f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(title);

        card.addView(bodyText(ctx, ctx.getString(R.string.measure_intro)));

        TextView checklist = bodyText(ctx, ctx.getString(R.string.measure_checklist));
        checklist.setPadding(0, UiStyle.dp(ctx, 10), 0, UiStyle.dp(ctx, 8));
        card.addView(checklist);

        TextView privacy = bodyText(ctx, ctx.getString(R.string.measure_nothing_saved));
        privacy.setTextColor(UiStyle.TEXT_MUTED);
        card.addView(privacy);

        final LinearLayout resultCard = new LinearLayout(ctx);
        resultCard.setOrientation(LinearLayout.VERTICAL);
        resultCard.setVisibility(View.GONE);
        resultCard.setPadding(0, UiStyle.dp(ctx, 14), 0, 0);

        DrawerPanels.addSettingSwitch(ctx, card, ctx.getString(R.string.measure_cut_only), cachedCutOnly,
                v -> {
                    cachedCutOnly = v;
                    if (cachedResult != null) {
                        renderMeasurementResult(ctx, host, store, resultCard, cachedResult, v, accent);
                    }
                });
        DrawerPanels.addSettingSwitch(ctx, card, ctx.getString(R.string.measure_flatten), cachedFlatten,
                v -> cachedFlatten = v);

        final ProgressBar progress = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgress(0);
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams progLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiStyle.dp(ctx, 6));
        progLp.topMargin = UiStyle.dp(ctx, 12);
        card.addView(progress, progLp);

        final TextView status = new TextView(ctx);
        status.setText(R.string.measure_ready);
        status.setTextColor(UiStyle.TEXT_SECONDARY);
        status.setTextSize(13f);
        status.setPadding(0, UiStyle.dp(ctx, 12), 0, UiStyle.dp(ctx, 4));
        card.addView(status);

        final TextView action = new TextView(ctx);
        action.setTextSize(15f);
        action.setTypeface(null, android.graphics.Typeface.BOLD);
        action.setGravity(Gravity.CENTER);
        action.setPadding(0, UiStyle.dp(ctx, 14), 0, UiStyle.dp(ctx, 14));
        LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actLp.topMargin = UiStyle.dp(ctx, 10);
        card.addView(action, actLp);

        card.addView(resultCard);

        final boolean[] running = new boolean[]{host.isMicMeasurementRunning()};
        final Runnable[] render = new Runnable[1];
        render[0] = () -> {
            action.setText(running[0] ? R.string.measure_stop : R.string.measure_start);
            action.setTextColor(running[0] ? 0xFFFF5252 : accent);
            action.setBackground(UiStyle.roundRect(
                    running[0] ? 0x33FF1744 : EqStore.withAlpha(accent, 38),
                    running[0] ? 0xFFFF5252 : accent,
                    UiStyle.dp(ctx, 1.5f), UiStyle.dp(ctx, 16)));
        };
        render[0].run();

        final MicMeasurementSession.Listener uiListener = new MicMeasurementSession.Listener() {
            @Override public void onProgress(int percent, int stage) {
                running[0] = true;
                progress.setVisibility(View.VISIBLE);
                progress.setProgress(percent);
                status.setText(stage == MicMeasurementSession.STAGE_ANALYZING
                        ? R.string.measure_analyzing : R.string.measure_measuring);
                render[0].run();
            }

            @Override public void onResult(MeasurementAnalyzer.Result result) {
                running[0] = false;
                progress.setVisibility(View.GONE);
                status.setText(qualityText(ctx, result));
                render[0].run();
                renderMeasurementResult(ctx, host, store, resultCard, result, cachedCutOnly, accent);
            }

            @Override public void onError(int code) {
                running[0] = false;
                progress.setVisibility(View.GONE);
                status.setText(errorText(ctx, code));
                render[0].run();
            }
        };
        activeMeasureUi = uiListener;
        wrap.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { activeMeasureUi = uiListener; }
            @Override public void onViewDetachedFromWindow(View v) {
                if (activeMeasureUi == uiListener) activeMeasureUi = null;
            }
        });

        if (running[0]) {
            progress.setVisibility(View.VISIBLE);
            progress.setProgress(inProgressPct);
            status.setText(inProgressStage == MicMeasurementSession.STAGE_ANALYZING
                    ? R.string.measure_analyzing : R.string.measure_measuring);
        } else if (cachedResult != null) {
            status.setText(qualityText(ctx, cachedResult));
            renderMeasurementResult(ctx, host, store, resultCard, cachedResult, cachedCutOnly, accent);
        }

        action.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            if (host.isMicMeasurementRunning()) {
                host.stopMicMeasurement();
                running[0] = false;
                inProgressPct = 0;
                progress.setVisibility(View.GONE);
                status.setText(R.string.measure_ready);
                render[0].run();
                return;
            }
            if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                status.setText(R.string.measure_permission_needed);
                host.requestAudioPermission();
                return;
            }
            cachedResult = null;
            inProgressPct = 0;
            inProgressStage = MicMeasurementSession.STAGE_PLAYING;
            resultCard.removeAllViews();
            resultCard.setVisibility(View.GONE);
            progress.setProgress(0);
            progress.setVisibility(View.VISIBLE);
            status.setText(R.string.measure_measuring);
            running[0] = true;
            render[0].run();
            if (!host.startMicMeasurement(MEASURE_DISPATCHER, cachedFlatten)) {
                running[0] = false;
                progress.setVisibility(View.GONE);
                if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {
                    status.setText(R.string.measure_permission_needed);
                } else {
                    status.setText("Previous measurement is still stopping — tap Start again");
                }
                render[0].run();
            }
        });

        wrap.addView(card);

        final LinearLayout historyCard = new LinearLayout(ctx);
        historyCard.setOrientation(LinearLayout.VERTICAL);
        final Runnable[] rebuildHistory = new Runnable[1];
        rebuildHistory[0] = () -> rebuildMeasurementHistory(
                ctx, host, store, historyCard, accent, () -> rebuildHistory[0].run());
        rebuildHistory[0].run();
        LinearLayout.LayoutParams historyLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        historyLp.topMargin = UiStyle.dp(ctx, 12);
        wrap.addView(historyCard, historyLp);
        return wrap;
    }

    private static void renderMeasurementResult(Context ctx, DrawerPanels.Host host, EqStore store,
                                                LinearLayout resultCard, MeasurementAnalyzer.Result result,
                                                boolean cutOnly, int accent) {
        resultCard.removeAllViews();
        resultCard.setVisibility(View.VISIBLE);

        if (!result.usable) {
            resultCard.addView(bodyText(ctx, ctx.getString(R.string.measure_quality_retry)));
            return;
        }

        final boolean isClipped = result.quality() == MeasurementAnalyzer.QUALITY_CLIPPED;
        if (isClipped) {
            TextView clipWarn = bodyText(ctx,
                    "⚠ Microphone clipped during capture — lower speaker volume and re-measure for accurate results.");
            clipWarn.setTextColor(0xFFFFB300);
            clipWarn.setTypeface(null, android.graphics.Typeface.BOLD);
            clipWarn.setPadding(0, 0, 0, UiStyle.dp(ctx, 8));
            resultCard.addView(clipWarn);
        }

        TextView head = new TextView(ctx);
        head.setText(R.string.measure_suggestion_title);
        head.setTextColor(accent);
        head.setTextSize(14.5f);
        head.setTypeface(null, android.graphics.Typeface.BOLD);
        resultCard.addView(head);

        TextView rowHeader = new TextView(ctx);
        rowHeader.setText(R.string.measure_row_header);
        rowHeader.setTextColor(UiStyle.TEXT_MUTED);
        rowHeader.setTextSize(11.5f);
        rowHeader.setPadding(0, UiStyle.dp(ctx, 4), 0, UiStyle.dp(ctx, 2));
        resultCard.addView(rowHeader);

        final float[] gains = MeasurementAnalyzer.safeCorrection(
                result.measuredDb, result.centersHz, cutOnly,
                MeasurementAnalyzer.MAX_BAND_DB, MeasurementAnalyzer.MAX_TOTAL_BOOST_DB);

        int count = Math.min(result.centersHz.length, EqStore.ISO_LABELS_10.length);
        for (int i = 0; i < count; i++) {
            TextView row = new TextView(ctx);
            row.setText(String.format(Locale.US, "%s Hz   %+.1f → %+.1f dB",
                    EqStore.ISO_LABELS_10[i], result.measuredDb[i], gains[i]));
            row.setTextColor(gains[i] < 0f ? 0xFFFF8A80 : (gains[i] > 0f ? accent : UiStyle.TEXT_SECONDARY));
            row.setTextSize(13.5f);
            row.setPadding(0, UiStyle.dp(ctx, 4), 0, UiStyle.dp(ctx, 4));
            resultCard.addView(row);
        }

        TextView note = bodyText(ctx, ctx.getString(R.string.measure_suggestion_note));
        note.setTextColor(UiStyle.TEXT_MUTED);
        note.setPadding(0, UiStyle.dp(ctx, 8), 0, UiStyle.dp(ctx, 4));
        resultCard.addView(note);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = UiStyle.dp(ctx, 10);

        final Runnable applyMeasuredPreset = () -> {
            String stamp = new SimpleDateFormat("HH:mm", Locale.US).format(new Date());
            EqStore.EqPreset preset = new EqStore.EqPreset();
            preset.id = "meas_" + UUID.randomUUID().toString().substring(0, 8);
            preset.name = ctx.getString(R.string.measure_preset_name) + " " + stamp;
            preset.accentColor = accent;
            preset.builtIn = false;
            preset.favorite = false;
            preset.pinnedCar = false;
            preset.punchMbc = 0f;
            preset.limiter = 65f;
            preset.tags = "#Measured";
            preset.notes = ctx.getString(R.string.measure_preset_note);
            for (int i = 0; i < 10; i++) {
                preset.bands10[i] = roundHalf(MeasurementAnalyzer.gainsAt(
                        result.centersHz, gains, EqStore.ISO_CENTERS[i]));
            }
            for (int i = 0; i < 15; i++) {
                preset.bands15[i] = roundHalf(MeasurementAnalyzer.gainsAt(
                        result.centersHz, gains, EqStore.PRO15_CENTERS[i]));
            }
            float appliedPeakCut = 0f;
            float appliedPeakBoost = 0f;
            for (float g : gains) {
                if (g < appliedPeakCut) appliedPeakCut = g;
                if (g > appliedPeakBoost) appliedPeakBoost = g;
            }
            EqStore.EqPreset before = store.getActivePreset();
            store.addOrUpdatePreset(preset);
            store.setActivePreset(preset.id);
            MeasurementHistory.record(ctx, preset.id, preset.name,
                    before != null ? before.id : null, cutOnly,
                    appliedPeakCut, appliedPeakBoost);
            cachedResult = null;
            EqEngine.get(ctx).setAbFlatCompare(false);
            EqService.startOrRefresh(ctx);
            KokerStatus.showLong(ctx, ctx.getString(R.string.measure_preset_created, preset.name));
            host.closePanel();
        };

        TextView apply = UiStyle.makePill(ctx, ctx.getString(R.string.measure_apply), true, accent);
        apply.setTextSize(13.5f);
        apply.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            if (isClipped) {
                new AlertDialog.Builder(ctx)
                        .setTitle("Clipped Measurement")
                        .setMessage("The microphone clipped during this capture, which can skew upper frequencies. Apply this curve anyway?")
                        .setPositiveButton(R.string.measure_apply, (d, w) -> applyMeasuredPreset.run())
                        .setNegativeButton(R.string.dialog_cancel, null)
                        .show();
            } else {
                applyMeasuredPreset.run();
            }
        });
        row.addView(apply);

        row.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        TextView discard = UiStyle.makePill(ctx, ctx.getString(R.string.measure_discard), false, accent);
        discard.setTextSize(13.5f);
        discard.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            cachedResult = null;
            resultCard.removeAllViews();
            resultCard.setVisibility(View.GONE);
            KokerStatus.show(ctx, R.string.measure_not_applied);
        });
        row.addView(discard);
        resultCard.addView(row, rowLp);
    }

    /**
     * Recent measurements, newest first. Each row can reload the preset or arm an A/B comparison
     * against the preset that was active before the measurement. Rows are reconciled with the live
     * library first, so a rename shows the new name and a deleted preset drops its row instead of
     * leaving a dead entry behind.
     */
    private static void rebuildMeasurementHistory(Context ctx, DrawerPanels.Host host, EqStore store,
                                                  LinearLayout card, int accent, Runnable rebuild) {
        card.removeAllViews();
        // Renames and deletions happen in the preset library, so resolve identity here rather than
        // trusting the names and ids copied when the measurement was recorded.
        List<MeasurementHistory.Entry> entries = MeasurementHistory.sync(ctx, store);
        if (entries.isEmpty()) {
            card.setVisibility(View.GONE);
            return;
        }
        card.setVisibility(View.VISIBLE);

        LinearLayout inner = DrawerPanels.makeCard(ctx, accent);
        TextView title = new TextView(ctx);
        title.setText(R.string.measure_history_title);
        title.setTextColor(accent);
        title.setTextSize(14.5f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        inner.addView(title);

        for (final MeasurementHistory.Entry e : entries) {
            String when = new SimpleDateFormat("MMM d • HH:mm", Locale.getDefault())
                    .format(new Date(e.atMs));

            TextView head = new TextView(ctx);
            head.setText(e.presetName + "  •  " + when);
            head.setTextColor(UiStyle.TEXT_PRIMARY);
            head.setTextSize(14f);
            head.setTypeface(null, android.graphics.Typeface.BOLD);
            head.setPadding(0, UiStyle.dp(ctx, 12), 0, 0);
            inner.addView(head);

            String detail = ctx.getString(R.string.measure_history_detail,
                    String.format(Locale.US, "%+.1f", e.peakCutDb),
                    String.format(Locale.US, "%+.1f", e.peakBoostDb));
            if (e.cutOnly) detail += "  •  " + ctx.getString(R.string.measure_history_cut_only);
            TextView meta = new TextView(ctx);
            meta.setText(detail);
            meta.setTextColor(UiStyle.TEXT_MUTED);
            meta.setTextSize(12f);
            inner.addView(meta);

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = UiStyle.dp(ctx, 6);

            TextView load = UiStyle.makePill(ctx, ctx.getString(R.string.measure_history_load), false, accent);
            load.setTextSize(12f);
            load.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                if (store.findPreset(e.presetId) == null) {
                    KokerStatus.show(ctx, R.string.measure_history_missing);
                    return;
                }
                store.setActivePreset(e.presetId);
                EqEngine.get(ctx).setAbFlatCompare(false);
                EqService.startOrRefresh(ctx);
                KokerStatus.showLong(ctx, ctx.getString(R.string.measure_history_loaded, e.presetName));
                host.closePanel();
            });
            row.addView(load, UiStyle.wrapLp(0, UiStyle.dp(ctx, 6)));

            TextView compare = UiStyle.makePill(ctx, ctx.getString(R.string.measure_history_compare), false, accent);
            compare.setTextSize(12f);
            compare.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                if (store.findPreset(e.presetId) == null) {
                    KokerStatus.show(ctx, R.string.measure_history_missing);
                    return;
                }
                EqStore.EqPreset before = e.beforePresetId != null
                        ? store.findPreset(e.beforePresetId) : null;
                store.setActivePreset(e.presetId);
                store.updateSettings(s -> s.comparePresetId = before != null ? before.id : null);
                EqEngine.get(ctx).setAbFlatCompare(false);
                EqService.startOrRefresh(ctx);
                KokerStatus.showLong(ctx, before != null
                        ? ctx.getString(R.string.measure_history_compare_status, e.presetName, before.name)
                        : ctx.getString(R.string.measure_history_compare_flat, e.presetName));
                host.closePanel();
            });
            row.addView(compare, UiStyle.wrapLp(0, UiStyle.dp(ctx, 6)));

            row.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

            TextView remove = UiStyle.makePill(ctx, ctx.getString(R.string.measure_history_delete), false, 0xFFFF5252);
            remove.setTextSize(12f);
            remove.setContentDescription(ctx.getString(R.string.measure_history_delete_desc));
            remove.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                new AlertDialog.Builder(ctx)
                        .setTitle(R.string.measure_history_delete_title)
                        .setMessage(ctx.getString(R.string.measure_history_delete_msg, e.presetName))
                        .setPositiveButton(R.string.measure_history_delete_confirm, (d, w) -> {
                            MeasurementHistory.remove(ctx, e.id);
                            rebuild.run();
                            KokerStatus.show(ctx, R.string.measure_history_deleted);
                        })
                        .setNegativeButton(R.string.dialog_cancel, null)
                        .show();
            });
            row.addView(remove);

            inner.addView(row, rowLp);
        }
        card.addView(inner);
    }

    private static float roundHalf(float v) {
        return Math.round(v * 2f) / 2f;
    }

    private static TextView bodyText(Context ctx, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(UiStyle.TEXT_SECONDARY);
        tv.setTextSize(12.5f);
        tv.setLineSpacing(0f, 1.12f);
        tv.setPadding(0, UiStyle.dp(ctx, 8), 0, 0);
        return tv;
    }

    private static String qualityText(Context ctx, MeasurementAnalyzer.Result result) {
        switch (result.quality()) {
            case MeasurementAnalyzer.QUALITY_TOO_QUIET:
                return ctx.getString(R.string.measure_quality_quiet);
            case MeasurementAnalyzer.QUALITY_CLIPPED:
                return ctx.getString(R.string.measure_quality_clipped);
            case MeasurementAnalyzer.QUALITY_SHORT:
                return ctx.getString(R.string.measure_quality_short);
            default:
                return ctx.getString(R.string.measure_quality_good);
        }
    }

    private static String errorText(Context ctx, int code) {
        switch (code) {
            case MicMeasurementSession.ERROR_PERMISSION:
                return ctx.getString(R.string.measure_permission_needed);
            case MicMeasurementSession.ERROR_RECORDER:
                return ctx.getString(R.string.measure_err_recorder);
            case MicMeasurementSession.ERROR_TRACK:
                return ctx.getString(R.string.measure_err_track);
            case MicMeasurementSession.ERROR_FOCUS:
                return "Audio focus was interrupted — tap Start to measure again";
            default:
                return ctx.getString(R.string.measure_err_unknown);
        }
    }

    static View buildCalibrationPanel(Context ctx, DrawerPanels.Host host, int[] stepRef, float[] offsetsRef) {
        EqStore store = EqStore.get(ctx);
        EqStore.Settings s = store.getSettingsSnapshot();
        EqStore.EqPreset active = store.getActivePreset();
        int accent = UiStyle.resolveAccent(s, active);
        SoundTestEngine ste = host.getSoundTestEngine();

        int step = Math.max(0, Math.min(CAL_FREQS.length - 1, stepRef[0]));
        float hz = CAL_FREQS[step];

        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout card = DrawerPanels.makeCard(ctx, accent);

        TextView progressTv = new TextView(ctx);
        progressTv.setText(String.format(Locale.US, "STEP %d OF %d  •  SPEAKER CALIBRATION", step + 1, CAL_FREQS.length));
        progressTv.setTextColor(UiStyle.TEXT_MUTED);
        progressTv.setTextSize(11.5f);
        progressTv.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(progressTv);

        TextView freqTv = new TextView(ctx);
        freqTv.setText(CAL_NAMES[step]);
        freqTv.setTextColor(accent);
        freqTv.setTextSize(20f);
        freqTv.setTypeface(null, android.graphics.Typeface.BOLD);
        freqTv.setPadding(0, UiStyle.dp(ctx, 6), 0, UiStyle.dp(ctx, 6));
        card.addView(freqTv);

        TextView guideTv = new TextView(ctx);
        guideTv.setText(R.string.calibration_guide);
        guideTv.setTextColor(UiStyle.TEXT_SECONDARY);
        guideTv.setTextSize(12.5f);
        card.addView(guideTv);

        TextView toneBtn = new TextView(ctx);
        boolean playingThis = ste.isPlaying();
        DrawerPanels.stylePlayBtn(ctx, toneBtn, playingThis, accent);
        toneBtn.setText(playingThis ? ("■  STOP " + (int) hz + " Hz TONE") : ("▶  PLAY " + (int) hz + " Hz TONE"));
        ste.setStopCallback(() -> {
            DrawerPanels.stylePlayBtn(ctx, toneBtn, false, accent);
            toneBtn.setText("▶  PLAY " + (int) hz + " Hz TONE");
        });
        ste.setErrorCallback(message -> {
            DrawerPanels.stylePlayBtn(ctx, toneBtn, false, accent);
            toneBtn.setText("▶  PLAY " + (int) hz + " Hz TONE");
            KokerStatus.showLong(ctx, message);
        });
        toneBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            if (ste.isPlaying()) {
                ste.stop();
                DrawerPanels.stylePlayBtn(ctx, toneBtn, false, accent);
                toneBtn.setText("▶  PLAY " + (int) hz + " Hz TONE");
            } else {
                YouTubePlayerView.RemoteBridge yt = YouTubePlayerView.getActiveRemoteBridge();
                if (yt != null && yt.isPlaying()) yt.togglePlayPause();
                if (LocalMusicPlayer.get(ctx).isPlaying()) LocalMusicPlayer.get(ctx).pause();
                ste.setMode(SoundTestEngine.MODE_SINE);
                ste.setChannelMode(SoundTestEngine.CH_BOTH);
                ste.setTargetFreqHz(hz);
                if (ste.start()) {
                    DrawerPanels.stylePlayBtn(ctx, toneBtn, true, accent);
                    toneBtn.setText("■  STOP " + (int) hz + " Hz TONE");
                }
            }
        });
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tbLp.topMargin = UiStyle.dp(ctx, 12);
        card.addView(toneBtn, tbLp);

        TextView vLbl = new TextView(ctx);
        int volPct = Math.round(ste.getVolume() * 100f);
        vLbl.setText(String.format(Locale.US, "Reference Level: %d%%", volPct));
        vLbl.setTextColor(UiStyle.TEXT_MUTED);
        vLbl.setTextSize(11.5f);
        vLbl.setPadding(0, UiStyle.dp(ctx, 10), 0, UiStyle.dp(ctx, 2));
        card.addView(vLbl);

        SeekBar volSeek = new SeekBar(ctx);
        volSeek.setContentDescription("Test tone volume");
        volSeek.setMax(90);
        volSeek.setProgress(volPct);
        UiStyle.tintSeekBar(volSeek, accent);
        volSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                int c = Math.max(5, p);
                ste.setVolume(c / 100f);
                vLbl.setText(String.format(Locale.US, "Reference Level: %d%%", c));
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        card.addView(volSeek);

        TextView qLbl = new TextView(ctx);
        qLbl.setText(R.string.calibration_question);
        qLbl.setTextColor(UiStyle.TEXT_PRIMARY);
        qLbl.setTextSize(13.5f);
        qLbl.setTypeface(null, android.graphics.Typeface.BOLD);
        qLbl.setPadding(0, UiStyle.dp(ctx, 14), 0, UiStyle.dp(ctx, 8));
        card.addView(qLbl);

        String[] optLabels = new String[]{
                "Way Too Quiet  →  Boost +6 dB",
                "Slightly Quiet  →  Boost +3 dB",
                "Balanced / Clear  →  0 dB",
                "Slightly Loud  →  Cut -3 dB",
                "Too Harsh / Boomy  →  Cut -6 dB"
        };
        float[] optVals = new float[]{6f, 3f, 0f, -3f, -6f};
        for (int i = 0; i < optLabels.length; i++) {
            final float dbVal = optVals[i];
            boolean picked = Math.abs(offsetsRef[step] - dbVal) < 0.1f;
            TextView opt = UiStyle.makePill(ctx, optLabels[i], picked, accent);
            opt.setTextSize(13f);
            opt.setPadding(UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 11), UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 11));
            opt.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                offsetsRef[step] = dbVal;
                if (step < CAL_FREQS.length - 1) {
                    stepRef[0] = step + 1;
                    if (ste.isPlaying()) ste.setTargetFreqHz(CAL_FREQS[step + 1]);
                    host.onStateMutated();
                } else {
                    ste.stop();
                    finalizeCalibrationPreset(ctx, store, offsetsRef, stepRef, host);
                }
            });
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            olp.bottomMargin = UiStyle.dp(ctx, 7);
            card.addView(opt, olp);
        }

        LinearLayout navRow = new LinearLayout(ctx);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nLp.topMargin = UiStyle.dp(ctx, 6);

        if (step > 0) {
            TextView prev = UiStyle.makePill(ctx, "◀ Previous Band", false, accent);
            prev.setOnClickListener(v -> {
                stepRef[0] = step - 1;
                if (ste.isPlaying()) ste.setTargetFreqHz(CAL_FREQS[step - 1]);
                host.onStateMutated();
            });
            navRow.addView(prev);
        }
        navRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        TextView restart = UiStyle.makePill(ctx, "↺ Restart", false, UiStyle.TEXT_MUTED);
        restart.setOnClickListener(v -> {
            ste.stop();
            stepRef[0] = 0;
            for (int k = 0; k < offsetsRef.length; k++) offsetsRef[k] = 0f;
            host.onStateMutated();
        });
        navRow.addView(restart);
        card.addView(navRow, nLp);

        wrap.addView(card);
        return wrap;
    }

    private static void finalizeCalibrationPreset(Context ctx, EqStore store, float[] offsets,
                                                  int[] stepRef, DrawerPanels.Host host) {
        EditText et = new EditText(ctx);
        et.setText(R.string.dialog_calibration_default_name);
        et.setHint(R.string.dialog_calibration_hint);
        et.setTextColor(UiStyle.TEXT_PRIMARY);
        et.setHintTextColor(UiStyle.TEXT_MUTED);
        int pad = UiStyle.dp(ctx, 16);
        et.setPadding(pad, pad, pad, pad);

        new AlertDialog.Builder(ctx)
                .setTitle(R.string.dialog_calibration_title)
                .setView(et)
                .setPositiveButton(R.string.dialog_calibration_apply, (d, w) -> {
                    String name = et.getText().toString().trim();
                    if (name.isEmpty()) name = ctx.getString(R.string.dialog_calibration_default_name);
                    EqStore.EqPreset p = new EqStore.EqPreset();
                    p.id = "cal_" + UUID.randomUUID().toString().substring(0, 8);
                    p.name = name;
                    p.accentColor = EqStore.DEFAULT_ACCENT;
                    p.builtIn = false;
                    p.favorite = true;
                    p.pinnedCar = true;
                    p.punchMbc = 35f;
                    p.limiter = 72f;
                    for (int i = 0; i < 10; i++) {
                        p.bands10[i] = interpolateCal(EqStore.ISO_CENTERS[i], offsets);
                    }
                    for (int i = 0; i < 15; i++) {
                        p.bands15[i] = interpolateCal(EqStore.PRO15_CENTERS[i], offsets);
                    }
                    store.addOrUpdatePreset(p);
                    store.setActivePreset(p.id);
                    EqEngine.get(ctx).setAbFlatCompare(false);
                    EqService.startOrRefresh(ctx);
                    stepRef[0] = 0;
                    for (int k = 0; k < offsets.length; k++) offsets[k] = 0f;
                    KokerStatus.showLong(ctx, ctx.getString(R.string.status_calibrated_applied, name));
                    host.closePanel();
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    static float interpolateCal(float targetHz, float[] offsets) {
        if (targetHz <= CAL_FREQS[0]) return offsets[0];
        if (targetHz >= CAL_FREQS[CAL_FREQS.length - 1]) return offsets[offsets.length - 1];
        double logT = Math.log(targetHz);
        for (int i = 0; i < CAL_FREQS.length - 1; i++) {
            if (targetHz >= CAL_FREQS[i] && targetHz <= CAL_FREQS[i + 1]) {
                double logA = Math.log(CAL_FREQS[i]);
                double logB = Math.log(CAL_FREQS[i + 1]);
                float frac = (float) ((logT - logA) / Math.max(0.0001, logB - logA));
                return Math.round((offsets[i] + (offsets[i + 1] - offsets[i]) * frac) * 2f) / 2f;
            }
        }
        return 0f;
    }
}
