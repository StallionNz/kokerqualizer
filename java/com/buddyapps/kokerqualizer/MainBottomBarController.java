package com.buddyapps.kokerqualizer;

import android.app.Activity;
import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Owns the sticky bottom bar: Power, A/B, Presets and Car Mode thumbs, plus the 2 dp pulse line that
 * sits above it and reacts to bass energy.
 */
class MainBottomBarController {
    interface Host {
        void refreshDeck(boolean animate);
        void openPresetPanel();
    }

    private final Activity activity;
    private final EqStore store;
    private final EqEngine engine;
    private final Host host;

    private View pulseLine;
    private LinearLayout bar;
    private TextView thumbPower, thumbAb, thumbPreset, thumbCar;

    MainBottomBarController(Activity activity, EqStore store, EqEngine engine, Host host) {
        this.activity = activity;
        this.store = store;
        this.engine = engine;
        this.host = host;
    }

    View getBar() {
        return bar;
    }

    /** The reactive-glow strip that sits directly above the bar; null until {@link #buildPulseLine()}. */
    View buildPulseLine() {
        pulseLine = new View(activity);
        pulseLine.setBackgroundColor(EqStore.withAlpha(EqStore.DEFAULT_ACCENT, 80));
        return pulseLine;
    }

    View buildBar() {
        bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(0xFF0A0D14);
        bar.setPadding(UiStyle.dp(activity, 10), UiStyle.dp(activity, 10),
                UiStyle.dp(activity, 10), UiStyle.dp(activity, 10));

        thumbPower = makeThumbBtn("● ON");
        thumbPower.setOnClickListener(v -> {
            UiStyle.hapticTick(v, activity);
            store.updateSettings(s -> s.eqEnabled = !s.eqEnabled);
            engine.triggerSmoothRamp();
            EqService.startOrRefresh(activity);
            host.refreshDeck(false);
        });

        thumbAb = makeThumbBtn("A/B");
        thumbAb.setOnClickListener(v -> {
            UiStyle.hapticTick(v, activity);
            engine.cycleCompareMode();
            EqService.startOrRefresh(activity);
            host.refreshDeck(false);
        });
        thumbAb.setOnLongClickListener(v -> {
            UiStyle.hapticTick(v, activity);
            MainDialogsHelper.showPickCompareSlotBDialog(activity, store, engine,
                    () -> host.refreshDeck(false));
            return true;
        });

        thumbPreset = makeThumbBtn("PRESETS");
        thumbPreset.setOnClickListener(v -> {
            UiStyle.hapticTick(v, activity);
            host.openPresetPanel();
        });

        thumbCar = makeThumbBtn("🚗 CAR");
        thumbCar.setOnClickListener(v -> {
            UiStyle.hapticTick(v, activity);
            activity.startActivity(new Intent(activity, CarModeActivity.class));
        });

        int gap = UiStyle.dp(activity, 7);
        addThumbToBar(thumbPower, 1.1f, gap);
        addThumbToBar(thumbAb, 0.9f, gap);
        addThumbToBar(thumbPreset, 1.15f, gap);
        addThumbToBar(thumbCar, 1.0f, 0);
        return bar;
    }

    /** Paint one frame of the bass-energy pulse; no-op when the strip is hidden or not built. */
    void pulse(int alpha) {
        if (pulseLine == null) return;
        pulseLine.setBackgroundColor(EqStore.withAlpha(EqStore.DEFAULT_ACCENT, alpha));
    }

    void setPulseVisible(boolean visible, boolean active) {
        if (pulseLine == null) return;
        pulseLine.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!active) pulseLine.setBackgroundColor(0xFF1F2937);
    }

    void syncUi(EqStore.Settings s, EqStore.EqPreset p, int accent) {
        thumbPower.setText(s.eqEnabled ? "● POWER ON" : "○ POWER OFF");
        thumbPower.setTextColor(s.eqEnabled ? accent : UiStyle.TEXT_SECONDARY);
        thumbPower.setBackground(UiStyle.roundRect(
                s.eqEnabled ? EqStore.withAlpha(accent, 42) : UiStyle.SURFACE_ELEV,
                s.eqEnabled ? accent : UiStyle.BORDER_SUBTLE,
                UiStyle.dp(activity, 1.5f), UiStyle.dp(activity, 14)));

        int cmpMode = engine.getCompareMode();
        boolean cmpOn = cmpMode != 0;
        if (cmpMode == 1) {
            thumbAb.setText("FLAT");
        } else if (cmpMode == 2) {
            EqStore.EqPreset bSlot = store.findPreset(s.comparePresetId);
            thumbAb.setText(bSlot != null ? ("B: " + bSlot.name) : "SLOT B");
        } else {
            thumbAb.setText(s.comparePresetId != null ? "A/B/C" : "A/B");
        }
        thumbAb.setTextColor(cmpOn ? 0xFFFFB300 : UiStyle.TEXT_PRIMARY);
        thumbAb.setBackground(UiStyle.roundRect(
                cmpOn ? 0x33FFB300 : UiStyle.SURFACE_ELEV,
                cmpOn ? 0xFFFFB300 : UiStyle.BORDER_SUBTLE,
                UiStyle.dp(activity, 1.3f), UiStyle.dp(activity, 14)));

        thumbPreset.setText(p.name);
        thumbPreset.setTextColor(UiStyle.TEXT_PRIMARY);
        thumbPreset.setBackground(UiStyle.roundRect(
                UiStyle.SURFACE_ELEV, EqStore.withAlpha(accent, 120),
                UiStyle.dp(activity, 1.2f), UiStyle.dp(activity, 14)));

        thumbCar.setTextColor(accent);
        thumbCar.setBackground(UiStyle.roundRect(
                EqStore.withAlpha(accent, 28), EqStore.withAlpha(accent, 170),
                UiStyle.dp(activity, 1.3f), UiStyle.dp(activity, 14)));
    }

    private TextView makeThumbBtn(String label) {
        TextView tv = new TextView(activity);
        tv.setText(label);
        tv.setTextSize(12.5f);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        return tv;
    }

    private void addThumbToBar(TextView tv, float weight, int rightMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, UiStyle.dp(activity, 46), weight);
        lp.rightMargin = rightMargin;
        bar.addView(tv, lp);
    }
}
