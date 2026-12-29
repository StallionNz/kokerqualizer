package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Owns two slim, toggleable quick-action strips on the Main Deck:
 * 1. Per-Output Smart Bind Bar ("🔊 Phone Speaker" / "🔌 USB-C DAC" / "🎧 Wired" / "📡 BT" + one-tap "Bind to Output")
 * 2. One-Tap Use-Case DSP Mode Strip (Normal / Podcast / Movie / Gaming / Whisper)
 */
final class DeckQuickBarsController {
    interface Host {
        void onStateChanged();
    }

    private final Context ctx;
    private final EqStore store;
    private final EqEngine engine;
    private final Host host;

    private LinearLayout outputBar;
    private TextView outputLbl;
    private TextView bindBtn;

    private HorizontalScrollView useCaseScroll;
    private final TextView[] modePills = new TextView[EqStore.USE_MODE_COUNT];

    DeckQuickBarsController(Context ctx, EqStore store, EqEngine engine, Host host) {
        this.ctx = ctx;
        this.store = store;
        this.engine = engine;
        this.host = host;
    }

    View buildOutputBindBar() {
        outputBar = new LinearLayout(ctx);
        outputBar.setOrientation(LinearLayout.HORIZONTAL);
        outputBar.setGravity(Gravity.CENTER_VERTICAL);
        outputBar.setPaddingRelative(UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 7), UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 7));
        outputBar.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE, UiStyle.dp(ctx, 1), UiStyle.dp(ctx, 14)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiStyle.dp(ctx, 8);
        outputBar.setLayoutParams(lp);

        outputLbl = new TextView(ctx);
        outputLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        outputLbl.setTextSize(11.5f);
        outputLbl.setTypeface(null, android.graphics.Typeface.BOLD);
        outputLbl.setSingleLine(true);
        outputLbl.setEllipsize(TextUtils.TruncateAt.END);
        outputBar.addView(outputLbl, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        bindBtn = UiStyle.makePill(ctx, "📌 Bind to Output", false, UiStyle.ACCENT_GREEN);
        bindBtn.setTextSize(10.5f);
        bindBtn.setPadding(UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 5), UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 5));
        bindBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            EqStore.EqPreset active = store.getActivePreset();
            if (active == null) return;
            int outType = engine.getActiveOutputType();
            String routeLabel = engine.getActiveOutputRouteLabel();
            final String presetId = active.id;
            if (outType == EqStore.OUTPUT_BT) {
                EqStore.BtDeviceRule btRule = findConnectedBtRule(routeLabel);
                if (btRule != null && btRule.autoStart) {
                    EqStore.BtDeviceRule updated = copyBtRule(btRule);
                    updated.presetId = presetId;
                    store.putBtRule(updated);
                }
            }
            store.updateSettings(st -> {
                st.outputProfilesEnabled = true;
                if (outType == EqStore.OUTPUT_BT) {
                    st.btAutoSwitch = true;
                    st.btDefaultPresetId = presetId;
                } else if (outType == EqStore.OUTPUT_USB) {
                    st.wiredAutoSwitch = true;
                    st.usbPresetId = presetId;
                } else if (outType == EqStore.OUTPUT_WIRED) {
                    st.wiredAutoSwitch = true;
                    st.wiredPresetId = presetId;
                } else {
                    st.phonePresetId = presetId;
                }
            });
            EqService.startOrRefresh(ctx);
            KokerStatus.show(ctx, "Bound \"" + active.name + "\" to " + EqStore.OUTPUT_LABELS[outType]);
            if (host != null) host.onStateChanged();
        });
        outputBar.addView(bindBtn, UiStyle.wrapLp(UiStyle.dp(ctx, 8), 0));
        return outputBar;
    }

    View buildUseCaseBar() {
        useCaseScroll = new HorizontalScrollView(ctx);
        useCaseScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sLp.bottomMargin = UiStyle.dp(ctx, 8);
        useCaseScroll.setLayoutParams(sLp);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < EqStore.USE_MODE_COUNT; i++) {
            final int mode = i;
            modePills[i] = UiStyle.makePill(ctx, EqStore.USE_MODE_LABELS[i], i == EqStore.USE_MODE_NONE, UiStyle.ACCENT_GREEN);
            modePills[i].setTextSize(11f);
            modePills[i].setPadding(UiStyle.dp(ctx, 11), UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 11), UiStyle.dp(ctx, 6));
            modePills[i].setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                int cur = store.getSettings().useCaseMode;
                final int next = (cur == mode && mode != EqStore.USE_MODE_NONE) ? EqStore.USE_MODE_NONE : mode;
                store.updateSettings(st -> st.useCaseMode = next);
                engine.triggerSmoothRamp();
                EqService.startOrRefresh(ctx);
                if (next != EqStore.USE_MODE_NONE) {
                    KokerStatus.show(ctx, "DSP Mode: " + EqStore.USE_MODE_LABELS[next]);
                } else {
                    KokerStatus.show(ctx, "DSP Mode: Normal");
                }
                if (host != null) host.onStateChanged();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.setMarginStart(UiStyle.dp(ctx, 6));
            row.addView(modePills[i], lp);
        }
        useCaseScroll.addView(row);
        return useCaseScroll;
    }

    void sync(EqStore.Settings s, EqStore.EqPreset active, int accent) {
        if (s == null || active == null) return;
        if (outputBar != null) {
            boolean showOut = !s.compactDeckMode && s.showOutputBindBar;
            outputBar.setVisibility(showOut ? View.VISIBLE : View.GONE);
            if (showOut) {
                outputBar.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE, UiStyle.dp(ctx, 1), UiStyle.dp(ctx, 14)));
                int outType = engine.getActiveOutputType();
                String routeLabel = engine.getActiveOutputRouteLabel();
                String icon = outType == EqStore.OUTPUT_BT ? "📡 "
                        : (outType == EqStore.OUTPUT_USB ? "🔌 "
                        : (outType == EqStore.OUTPUT_WIRED ? "🎧 " : "🔊 "));
                outputLbl.setText(icon + routeLabel);
                outputLbl.setTextColor(UiStyle.TEXT_PRIMARY);
                String boundId;
                boolean autoActive;
                if (outType == EqStore.OUTPUT_BT) {
                    EqStore.BtDeviceRule btRule = findConnectedBtRule(routeLabel);
                    if (btRule != null && btRule.autoStart) {
                        boundId = EqStore.resolveOutputPresetId(s, outType, btRule.presetId);
                        autoActive = true;
                    } else {
                        boundId = EqStore.resolveOutputPresetId(s, outType, null);
                        autoActive = s.outputProfilesEnabled || s.btAutoSwitch;
                    }
                } else if (outType == EqStore.OUTPUT_USB || outType == EqStore.OUTPUT_WIRED) {
                    boundId = EqStore.resolveOutputPresetId(s, outType, null);
                    autoActive = s.outputProfilesEnabled || s.wiredAutoSwitch;
                } else {
                    boundId = EqStore.resolveOutputPresetId(s, outType, null);
                    autoActive = s.outputProfilesEnabled;
                }
                boolean isBound = autoActive && active.id != null && active.id.equals(boundId);
                bindBtn.setText(isBound ? "✓ Bound" : "📌 Bind Preset");
                UiStyle.stylePill(ctx, bindBtn, isBound, accent);
            }
        }
        if (useCaseScroll != null) {
            boolean showMode = !s.compactDeckMode && s.showUseCaseBar;
            useCaseScroll.setVisibility(showMode ? View.VISIBLE : View.GONE);
            if (showMode) {
                for (int i = 0; i < EqStore.USE_MODE_COUNT; i++) {
                    boolean sel = (s.useCaseMode == i);
                    int col = (i == EqStore.USE_MODE_NONE) ? UiStyle.TEXT_SECONDARY : accent;
                    UiStyle.stylePill(ctx, modePills[i], sel, col);
                }
            }
        }
    }

    private EqStore.BtDeviceRule findConnectedBtRule(String routeLabel) {
        List<EqStore.BtDeviceRule> rules = store.getBtRules();
        if (rules == null || rules.isEmpty()) return null;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                AudioDeviceInfo[] outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
                if (outs != null) {
                    for (AudioDeviceInfo d : outs) {
                        if (d == null) continue;
                        int t = d.getType();
                        if (t != AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                                && t != AudioDeviceInfo.TYPE_BLE_HEADSET
                                && t != AudioDeviceInfo.TYPE_BLE_SPEAKER) {
                            continue;
                        }
                        String addr = d.getAddress();
                        if (addr != null && !addr.isEmpty()) {
                            EqStore.BtDeviceRule byAddr = store.findBtRule(addr);
                            if (byAddr != null) return byAddr;
                        }
                        CharSequence pn = d.getProductName();
                        if (pn != null && pn.length() > 0) {
                            String name = pn.toString().trim();
                            for (EqStore.BtDeviceRule r : rules) {
                                if (r != null && r.name != null && r.name.equalsIgnoreCase(name)) {
                                    return r;
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}

        if (routeLabel != null && routeLabel.startsWith("BT: ")) {
            String devName = routeLabel.substring(4).trim();
            if (!devName.isEmpty()) {
                for (EqStore.BtDeviceRule r : rules) {
                    if (r != null && r.name != null && r.name.equalsIgnoreCase(devName)) {
                        return r;
                    }
                }
            }
        }
        return null;
    }

    private static EqStore.BtDeviceRule copyBtRule(EqStore.BtDeviceRule src) {
        EqStore.BtDeviceRule r = new EqStore.BtDeviceRule();
        r.address = src.address;
        r.name = src.name;
        r.autoStart = src.autoStart;
        r.presetId = src.presetId;
        r.setVolume = src.setVolume;
        r.volumePercent = src.volumePercent;
        r.autoCarMode = src.autoCarMode;
        return r;
    }
}
