package com.buddyapps.kokerqualizer;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

/**
 * Modal dialogs launched from the main equalizer deck:
 * 0.1 dB Band Fine-Tune (+ Per-Band Solo Audition), A/B/C Slot B picker,
 * and Sleep Timer selector.
 */
class MainDialogsHelper {
    private static AlertDialog activeDialog;

    static void dismissActive() {
        AlertDialog dlg = activeDialog;
        activeDialog = null;
        if (dlg != null) {
            try {
                if (dlg.isShowing()) dlg.dismiss();
            } catch (Throwable ignored) {}
        }
    }

    private static void trackAndShow(AlertDialog dlg, Runnable onDismissExtra) {
        dismissActive();
        activeDialog = dlg;
        dlg.setOnDismissListener(d -> {
            if (activeDialog == dlg) activeDialog = null;
            if (onDismissExtra != null) onDismissExtra.run();
        });
        dlg.show();
    }

    static void showPrecisionFineTuneDialog(Context ctx, EqStore store, EqEngine engine,
                                            int bandIndex, String freqLabel, float currentDb,
                                            Runnable pushUndoAndResetMorph, Runnable onApplied) {
        EqStore.EqPreset p = store.getActivePreset();
        if (p == null) return;
        final String targetPresetId = p.id;
        EqStore.Settings initSettings = store.getSettings();
        int accent = UiStyle.resolveAccent(initSettings, p);
        final float[] val = new float[]{Math.round(currentDb * 10f) / 10f};

        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = UiStyle.dp(ctx, 16);
        box.setPadding(pad, pad, pad, pad);

        EditText et = new EditText(ctx);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        et.setText(String.format(Locale.US, "%.1f", val[0]));
        et.setTextColor(accent);
        et.setTextSize(22f);
        et.setGravity(Gravity.CENTER);
        box.addView(et);

        LinearLayout nudgeRow = new LinearLayout(ctx);
        nudgeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams nrLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nrLp.topMargin = UiStyle.dp(ctx, 10);

        String[] labels = new String[]{"-1.0", "-0.1", "0.0", "+0.1", "+1.0"};
        float[] deltas = new float[]{-1.0f, -0.1f, 0f, 0.1f, 1.0f};
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            TextView btn = UiStyle.makePill(ctx, labels[i], i == 2, accent);
            btn.setTextSize(12f);
            btn.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                try { val[0] = Float.parseFloat(et.getText().toString().trim()); }
                catch (Throwable ignored) {}
                if (idx == 2) val[0] = 0f;
                else val[0] = EqStore.clamp(Math.round((val[0] + deltas[idx]) * 10f) / 10f, -EqStore.MAX_GAIN_DB, EqStore.MAX_GAIN_DB);
                et.setText(String.format(Locale.US, "%.1f", val[0]));
            });
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 4) blp.setMarginEnd(UiStyle.dp(ctx, 5));
            nudgeRow.addView(btn, blp);
        }
        box.addView(nudgeRow, nrLp);

        boolean fiveBand = initSettings.bandMode == EqStore.BANDS_5;
        final int soloIdx = fiveBand ? (bandIndex * 2) : bandIndex;
        final int soloSpan = fiveBand ? 2 : 1;
        TextView soloBtn = UiStyle.makePill(ctx, ctx.getString(R.string.dialog_solo_band, freqLabel), false, accent);
        Runnable syncSoloUi = () -> {
            boolean on = engine.getSoloBandIndex() == soloIdx;
            soloBtn.setText(on
                    ? ctx.getString(R.string.dialog_soloing_band, freqLabel)
                    : ctx.getString(R.string.dialog_solo_band, freqLabel));
            UiStyle.stylePill(ctx, soloBtn, on, on ? 0xFFFFB300 : accent);
        };
        syncSoloUi.run();
        soloBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            boolean nextOn = engine.getSoloBandIndex() != soloIdx;
            engine.setSoloBandIndex(nextOn ? soloIdx : -1, nextOn ? soloSpan : 1);
            syncSoloUi.run();
        });
        box.getViewTreeObserver().addOnWindowFocusChangeListener(hasFocus -> {
            if (hasFocus) syncSoloUi.run();
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = UiStyle.dp(ctx, 10);
        box.addView(soloBtn, slp);

        AlertDialog dlg = new AlertDialog.Builder(ctx)
                .setTitle(ctx.getString(R.string.dialog_fine_tune_title, freqLabel))
                .setView(box)
                .setPositiveButton(R.string.dialog_apply, (d, w) -> {
                    engine.setSoloBandIndex(-1);
                    EqStore.Settings latestSettings = store.getSettings();
                    if (latestSettings.presetLocked) {
                        KokerStatus.show(ctx, R.string.status_preset_locked);
                        return;
                    }
                    EqStore.EqPreset latestPreset = store.getActivePreset();
                    if (latestPreset == null || latestPreset.id == null
                            || !latestPreset.id.equals(targetPresetId)) {
                        KokerStatus.show(ctx, "Active preset changed — fine tune cancelled");
                        return;
                    }
                    float parsed = val[0];
                    try { parsed = Float.parseFloat(et.getText().toString().trim()); }
                    catch (Throwable ignored) {}
                    parsed = EqStore.clamp(Math.round(parsed * 10f) / 10f, -EqStore.MAX_GAIN_DB, EqStore.MAX_GAIN_DB);
                    if (engine.getCompareMode() == 2) {
                        engine.setAbFlatCompare(false);
                    }
                    pushUndoAndResetMorph.run();
                    int bm = latestSettings.bandMode;
                    if (bm == EqStore.BANDS_15 && bandIndex >= 0 && bandIndex < 15) {
                        latestPreset.bands15[bandIndex] = parsed;
                        latestPreset.bands10 = EqStore.resample15To10(latestPreset.bands15);
                    } else if (bm == EqStore.BANDS_10 && bandIndex >= 0 && bandIndex < 10) {
                        latestPreset.bands10[bandIndex] = parsed;
                        latestPreset.bands15 = EqStore.resample10To15(latestPreset.bands10);
                    } else if (bandIndex >= 0 && bandIndex < 5) {
                        EqStore.apply5BandChange(latestPreset, bandIndex, parsed);
                    }
                    store.addOrUpdatePreset(latestPreset);
                    EqService.startOrRefresh(ctx);
                    onApplied.run();
                })
                .setNegativeButton(R.string.dialog_cancel, (d, w) -> engine.setSoloBandIndex(-1))
                .create();
        trackAndShow(dlg, () -> engine.setSoloBandIndex(-1));
    }

    static void showPickCompareSlotBDialog(Context ctx, EqStore store, EqEngine engine, Runnable onPicked) {
        List<EqStore.EqPreset> list = store.getPresets();
        String[] names = new String[list.size() + 1];
        names[0] = ctx.getString(R.string.dialog_slot_b_none);
        for (int i = 0; i < list.size(); i++) names[i + 1] = list.get(i).name;
        AlertDialog dlg = new AlertDialog.Builder(ctx)
                .setTitle(R.string.dialog_slot_b_title)
                .setItems(names, (d, which) -> {
                    store.updateSettings(s -> s.comparePresetId = which == 0 ? null : list.get(which - 1).id);
                    engine.setAbFlatCompare(false);
                    EqService.startOrRefresh(ctx);
                    onPicked.run();
                    KokerStatus.show(ctx, which == 0
                            ? ctx.getString(R.string.dialog_slot_b_cleared)
                            : ctx.getString(R.string.dialog_slot_b_set, names[which]));
                })
                .create();
        trackAndShow(dlg, null);
    }

    static void showSleepTimerDialog(Context ctx, Runnable onChanged) {
        SleepTimerManager stm = SleepTimerManager.get(ctx);
        String[] opts = new String[]{
                ctx.getString(R.string.dialog_sleep_15),
                ctx.getString(R.string.dialog_sleep_30),
                ctx.getString(R.string.dialog_sleep_60),
                ctx.getString(R.string.dialog_sleep_after_track),
                ctx.getString(R.string.dialog_sleep_cancel)
        };
        AlertDialog dlg = new AlertDialog.Builder(ctx)
                .setTitle(ctx.getString(R.string.dialog_sleep_title,
                        stm.isActive() ? stm.getStatusLabel() : ctx.getString(R.string.dialog_sleep_off)))
                .setItems(opts, (d, which) -> {
                    if (which == 0) { stm.startMinutes(15); KokerStatus.show(ctx, R.string.status_sleep_15); }
                    else if (which == 1) { stm.startMinutes(30); KokerStatus.show(ctx, R.string.status_sleep_30); }
                    else if (which == 2) { stm.startMinutes(60); KokerStatus.show(ctx, R.string.status_sleep_60); }
                    else if (which == 3) { stm.setStopAfterCurrentTrack(); KokerStatus.show(ctx, R.string.status_sleep_after_track); }
                    else { stm.cancel(); KokerStatus.show(ctx, R.string.status_sleep_cancelled); }
                    onChanged.run();
                })
                .create();
        trackAndShow(dlg, null);
    }
}
