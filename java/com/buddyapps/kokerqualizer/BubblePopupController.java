package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.util.List;
import java.util.Locale;

/**
 * Builds and populates the expandable floating mini-mixer card shown when the
 * user taps the 3D Crystal Orb.
 */
class BubblePopupController {
    private static final String TAG = "BubblePopup";

    interface Host {
        void onCollapseRequested();
        void onPopupContentPopulated(boolean eqActive);
    }

    private final Context ctx;
    private final Handler handler;
    private final Host host;

    private LinearLayout popupCard;
    private boolean userDraggingSlider = false;
    private boolean dragApplyScheduled = false;
    private boolean shutdownArmed = false;

    private TextView popBrandTv, popPresetTv, popNowPlayingTv, popPlayBtn, popKillBtn;
    private TextView popPowerBtn, popAbBtn, popHwyBtn;
    private TextView popBassLbl, popMbcLbl, popPreampLbl, popVolLbl;
    private SeekBar popBassSeek, popMbcSeek, popPreampSeek, popVolSeek;
    private LinearLayout popChipRow;

    private final Runnable dragApplyTask = new Runnable() {
        @Override
        public void run() {
            dragApplyScheduled = false;
            EqEngine.get(ctx).applyCurrent();
        }
    };

    private final Runnable refreshNowPlayingTask = new Runnable() {
        @Override
        public void run() {
            refreshNowPlaying();
        }
    };

    private final Runnable disarmShutdownTask = new Runnable() {
        @Override
        public void run() {
            shutdownArmed = false;
            if (popKillBtn != null) {
                popKillBtn.setText("Stop All Music & Exit");
                UiStyle.stylePill(ctx, popKillBtn, false, 0xFFFF5252);
            }
        }
    };

    BubblePopupController(Context ctx, Handler handler, Host host) {
        this.ctx = ctx;
        this.handler = handler;
        this.host = host;
    }

    boolean isDraggingSlider() {
        return userDraggingSlider;
    }

    LinearLayout getCard() {
        return popupCard;
    }

    void cancelPendingTasks() {
        handler.removeCallbacks(dragApplyTask);
        handler.removeCallbacks(refreshNowPlayingTask);
        handler.removeCallbacks(disarmShutdownTask);
        dragApplyScheduled = false;
        shutdownArmed = false;
    }

    private void applyDragThrottled() {
        if (dragApplyScheduled) return;
        dragApplyScheduled = true;
        handler.postDelayed(dragApplyTask, 32L);
    }

    private void flushDragApply() {
        handler.removeCallbacks(dragApplyTask);
        dragApplyScheduled = false;
        EqEngine.get(ctx).applyCurrent();
    }

    void reset() {
        cancelPendingTasks();
        userDraggingSlider = false;
        popupCard = null;
        popBrandTv = null;
        popPresetTv = null;
        popNowPlayingTv = null;
        popPlayBtn = null;
        popKillBtn = null;
        popPowerBtn = null;
        popAbBtn = null;
        popHwyBtn = null;
        popBassLbl = null;
        popMbcLbl = null;
        popPreampLbl = null;
        popVolLbl = null;
        popBassSeek = null;
        popMbcSeek = null;
        popPreampSeek = null;
        popVolSeek = null;
        popChipRow = null;
    }

    LinearLayout buildPopupCard(int maxHeightPx) {
        EqStore.Settings initSettings = EqStore.get(ctx).getSettings();
        UiStyle.applyTheme(initSettings.appTheme);

        // Intercept Back key (API 28-32) and Predictive Back (API 33+/36) to collapse cleanly.
        LinearLayout outer = new LinearLayout(ctx) {
            private OnBackInvokedCallback backCallback;

            @Override
            protected void onAttachedToWindow() {
                super.onAttachedToWindow();
                if (Build.VERSION.SDK_INT >= 33) {
                    OnBackInvokedDispatcher disp = findOnBackInvokedDispatcher();
                    if (disp != null && backCallback == null) {
                        backCallback = host::onCollapseRequested;
                        disp.registerOnBackInvokedCallback(
                                OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
                    }
                }
            }

            @Override
            protected void onDetachedFromWindow() {
                if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
                    try {
                        OnBackInvokedDispatcher disp = findOnBackInvokedDispatcher();
                        if (disp != null) disp.unregisterOnBackInvokedCallback(backCallback);
                    } catch (Throwable ignored) {}
                    backCallback = null;
                }
                cancelPendingTasks();
                super.onDetachedFromWindow();
            }

            @Override
            public boolean dispatchKeyEvent(KeyEvent event) {
                if (event.getKeyCode() == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                    host.onCollapseRequested();
                    return true;
                }
                return super.dispatchKeyEvent(event);
            }

            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int cappedH = MeasureSpec.makeMeasureSpec(maxHeightPx, MeasureSpec.AT_MOST);
                super.onMeasure(widthMeasureSpec, cappedH);
            }
        };
        outer.setOrientation(LinearLayout.VERTICAL);
        int pad = UiStyle.dp(ctx, 14);
        outer.setPadding(pad, UiStyle.dp(ctx, 12), pad, UiStyle.dp(ctx, 12));

        // Scrollable inner body so popup never clips in landscape
        ScrollView sv = new ScrollView(ctx);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);

        // 1. Header: Brand + Open Full App + Car Mode + Close (shutdown moved safely to footer)
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        popBrandTv = new TextView(ctx);
        popBrandTv.setText("KOKERQUALIZER");
        popBrandTv.setTextColor(UiStyle.ACCENT_GREEN);
        popBrandTv.setTextSize(13f);
        popBrandTv.setTypeface(null, android.graphics.Typeface.BOLD);
        popBrandTv.setLetterSpacing(0.08f);
        popBrandTv.setSingleLine(true);
        popBrandTv.setEllipsize(TextUtils.TruncateAt.END);
        hdr.addView(popBrandTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        int gapPx = UiStyle.dp(ctx, 6);
        TextView fullBtn = UiStyle.makePill(ctx, "Deck", false, UiStyle.ACCENT_GREEN);
        fullBtn.setContentDescription("Open main equalizer deck");
        fullBtn.setTextSize(11f);
        fullBtn.setPaddingRelative(UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 6));
        fullBtn.setOnClickListener(v -> {
            host.onCollapseRequested();
            try {
                Intent i = new Intent(ctx, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                ctx.startActivity(i);
            } catch (Throwable t) {
                KokerLog.w(TAG, "could not open MainActivity from orb popup", t);
            }
        });
        hdr.addView(fullBtn, UiStyle.wrapLp(gapPx, 0));

        TextView carBtn = UiStyle.makePill(ctx, "🚗 Car", false, UiStyle.ACCENT_GREEN);
        carBtn.setContentDescription("Open Car Mode");
        carBtn.setTextSize(11f);
        carBtn.setPaddingRelative(UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 6));
        carBtn.setOnClickListener(v -> {
            host.onCollapseRequested();
            try {
                Intent i = new Intent(ctx, CarModeActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                ctx.startActivity(i);
            } catch (Throwable t) {
                KokerLog.w(TAG, "could not open CarModeActivity from orb popup", t);
            }
        });
        hdr.addView(carBtn, UiStyle.wrapLp(gapPx, 0));

        TextView closeBtn = UiStyle.makePill(ctx, "✕", false, UiStyle.TEXT_SECONDARY);
        closeBtn.setContentDescription("Close floating panel");
        closeBtn.setTextSize(12f);
        closeBtn.setMinWidth(UiStyle.dp(ctx, 40));
        closeBtn.setMinHeight(UiStyle.dp(ctx, 40));
        closeBtn.setPaddingRelative(UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 6));
        closeBtn.setOnClickListener(v -> host.onCollapseRequested());
        hdr.addView(closeBtn, UiStyle.wrapLp(gapPx, 0));
        card.addView(hdr);

        // 2. Active Preset Switcher Row
        LinearLayout pRow = new LinearLayout(ctx);
        pRow.setOrientation(LinearLayout.HORIZONTAL);
        pRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        prLp.topMargin = UiStyle.dp(ctx, 10);

        TextView prevP = UiStyle.makePill(ctx, "◀", false, UiStyle.ACCENT_GREEN);
        prevP.setContentDescription("Previous preset");
        prevP.setMinWidth(UiStyle.dp(ctx, 40));
        prevP.setMinHeight(UiStyle.dp(ctx, 40));
        prevP.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            EqStore.get(ctx).cyclePreset(-1);
            EqEngine.get(ctx).setAbFlatCompare(false);
            EqService.startOrRefresh(ctx);
            populatePopupContent();
        });
        pRow.addView(prevP);

        popPresetTv = new TextView(ctx);
        popPresetTv.setTextSize(16f);
        popPresetTv.setTypeface(null, android.graphics.Typeface.BOLD);
        popPresetTv.setGravity(Gravity.CENTER);
        popPresetTv.setSingleLine(true);
        popPresetTv.setEllipsize(TextUtils.TruncateAt.END);
        pRow.addView(popPresetTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView nextP = UiStyle.makePill(ctx, "▶", false, UiStyle.ACCENT_GREEN);
        nextP.setContentDescription("Next preset");
        nextP.setMinWidth(UiStyle.dp(ctx, 40));
        nextP.setMinHeight(UiStyle.dp(ctx, 40));
        nextP.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            EqStore.get(ctx).cyclePreset(1);
            EqEngine.get(ctx).setAbFlatCompare(false);
            EqService.startOrRefresh(ctx);
            populatePopupContent();
        });
        pRow.addView(nextP);
        card.addView(pRow, prLp);

        // 3. Scrollable Quick Preset Chips
        HorizontalScrollView hsv = new HorizontalScrollView(ctx);
        hsv.setHorizontalScrollBarEnabled(false);
        popChipRow = new LinearLayout(ctx);
        popChipRow.setOrientation(LinearLayout.HORIZONTAL);
        hsv.addView(popChipRow);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hLp.topMargin = UiStyle.dp(ctx, 8);
        card.addView(hsv, hLp);

        // 4. Quick Toggles: Power | A/B | HWY
        LinearLayout tRow = new LinearLayout(ctx);
        tRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = UiStyle.dp(ctx, 10);

        popPowerBtn = UiStyle.makePill(ctx, "● ON", true, UiStyle.ACCENT_GREEN);
        popPowerBtn.setMinHeight(UiStyle.dp(ctx, 40));
        popPowerBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            EqStore.get(ctx).updateSettings(st -> st.eqEnabled = !st.eqEnabled);
            EqService.startOrRefresh(ctx);
            populatePopupContent();
        });

        popAbBtn = UiStyle.makePill(ctx, "A/B", false, 0xFFFFB300);
        popAbBtn.setMinHeight(UiStyle.dp(ctx, 40));
        popAbBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            EqEngine.get(ctx).setAbFlatCompare(!EqEngine.get(ctx).isAbFlatCompare());
            EqService.startOrRefresh(ctx);
            populatePopupContent();
        });

        popHwyBtn = UiStyle.makePill(ctx, "🛣 HWY", false, 0xFF00E676);
        popHwyBtn.setMinHeight(UiStyle.dp(ctx, 40));
        popHwyBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            EqStore.get(ctx).updateSettings(st -> st.highwayBoost = !st.highwayBoost);
            EqService.startOrRefresh(ctx);
            populatePopupContent();
        });

        int wGap = UiStyle.dp(ctx, 6);
        tRow.addView(popPowerBtn, UiStyle.rowLp(1f, wGap));
        tRow.addView(popAbBtn, UiStyle.rowLp(1f, wGap));
        tRow.addView(popHwyBtn, UiStyle.rowLp(1f, 0));
        card.addView(tRow, tLp);

        // 5. Quick Sliders: Bass Boost, Punch (MBC), Preamp, Media Volume (32ms throttled)
        popBassLbl = makeSliderLabel("Bass Boost", R.id.koker_popup_bass_seek);
        card.addView(popBassLbl);
        popBassSeek = makePopupSeek(R.id.koker_popup_bass_seek, 100, "Bass boost", progress -> {
            EqStore store = EqStore.get(ctx);
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            if (store.getSettings().presetLocked) {
                popBassSeek.setProgress(Math.round(p.bassBoost));
                return;
            }
            p.bassBoost = progress;
            String lbl = String.format(Locale.US, "Bass Boost (%s): %d%%", EqStore.bassStyleName(p.bassStyle), progress);
            popBassLbl.setText(lbl);
            popBassSeek.setContentDescription(lbl);
            applyDragThrottled();
        });
        card.addView(popBassSeek);

        popMbcLbl = makeSliderLabel("Punch (3-Band MBC)", R.id.koker_popup_mbc_seek);
        card.addView(popMbcLbl);
        popMbcSeek = makePopupSeek(R.id.koker_popup_mbc_seek, 100, "Punch multiband compression", progress -> {
            EqStore store = EqStore.get(ctx);
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            if (store.getSettings().presetLocked) {
                popMbcSeek.setProgress(Math.round(p.punchMbc));
                return;
            }
            p.punchMbc = progress;
            String lbl = String.format(Locale.US, "Punch (MBC): %d%%", progress);
            popMbcLbl.setText(lbl);
            popMbcSeek.setContentDescription(lbl);
            applyDragThrottled();
        });
        card.addView(popMbcSeek);

        popPreampLbl = makeSliderLabel("Preamp", R.id.koker_popup_preamp_seek);
        card.addView(popPreampLbl);
        popPreampSeek = makePopupSeek(R.id.koker_popup_preamp_seek, 240, "Preamp", progress -> {
            EqStore store = EqStore.get(ctx);
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            if (store.getSettings().presetLocked) {
                popPreampSeek.setProgress(Math.round(p.preampDb * 10f) + 120);
                return;
            }
            float db = (progress - 120) / 10f;
            p.preampDb = db;
            String lbl = String.format(Locale.US, "Preamp: %+.1f dB", db);
            popPreampLbl.setText(lbl);
            popPreampSeek.setContentDescription(lbl);
            applyDragThrottled();
        });
        card.addView(popPreampSeek);

        popVolLbl = makeSliderLabel("Media Volume", R.id.koker_popup_vol_seek);
        card.addView(popVolLbl);
        popVolSeek = new SeekBar(ctx);
        popVolSeek.setId(R.id.koker_popup_vol_seek);
        popVolSeek.setMax(100);
        popVolSeek.setContentDescription("Media Volume");
        popVolSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser) return;
                try {
                    AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                    if (am != null) {
                        int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                        int target = Math.round((progress / 100f) * max);
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
                        String lbl = String.format(Locale.US, "Media Volume: %d%%", progress);
                        popVolLbl.setText(lbl);
                        popVolSeek.setContentDescription(lbl);
                    }
                } catch (Throwable t) {
                    KokerLog.w(TAG, "could not set media volume from orb popup", t);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { userDraggingSlider = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) { userDraggingSlider = false; }
        });
        card.addView(popVolSeek);

        // 6. Now Playing + Media Transport Controls
        popNowPlayingTv = new TextView(ctx);
        popNowPlayingTv.setTextSize(11.5f);
        popNowPlayingTv.setTextColor(UiStyle.TEXT_SECONDARY);
        popNowPlayingTv.setSingleLine(true);
        popNowPlayingTv.setEllipsize(TextUtils.TruncateAt.END);
        popNowPlayingTv.setGravity(Gravity.CENTER);
        popNowPlayingTv.setPadding(0, UiStyle.dp(ctx, 8), 0, UiStyle.dp(ctx, 6));
        card.addView(popNowPlayingTv);

        LinearLayout mRow = new LinearLayout(ctx);
        mRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView mPrev = UiStyle.makePill(ctx, "⏮ Prev", false, UiStyle.ACCENT_GREEN);
        mPrev.setContentDescription("Previous track");
        mPrev.setMinHeight(UiStyle.dp(ctx, 40));
        mPrev.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            dispatchMediaControl(-1);
        });

        popPlayBtn = UiStyle.makePill(ctx, "⏯ Play", true, UiStyle.ACCENT_GREEN);
        popPlayBtn.setContentDescription("Play or pause");
        popPlayBtn.setMinHeight(UiStyle.dp(ctx, 40));
        popPlayBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            dispatchMediaControl(0);
        });

        TextView mNext = UiStyle.makePill(ctx, "Next ⏭", false, UiStyle.ACCENT_GREEN);
        mNext.setContentDescription("Next track");
        mNext.setMinHeight(UiStyle.dp(ctx, 40));
        mNext.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            dispatchMediaControl(1);
        });

        mRow.addView(mPrev, UiStyle.rowLp(1f, wGap));
        mRow.addView(popPlayBtn, UiStyle.rowLp(1f, wGap));
        mRow.addView(mNext, UiStyle.rowLp(1f, 0));
        card.addView(mRow);

        // 7. Separated 2-step Stop All Music & Exit footer button (safely away from Close ✕)
        popKillBtn = UiStyle.makePill(ctx, "Stop All Music & Exit", false, 0xFFFF5252);
        popKillBtn.setContentDescription("Stop all music and shut down Kokerqualizer");
        popKillBtn.setTextSize(11f);
        popKillBtn.setMinHeight(UiStyle.dp(ctx, 40));
        popKillBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            if (!shutdownArmed) {
                shutdownArmed = true;
                popKillBtn.setText("⚠ Tap Again to Stop All & Exit");
                UiStyle.stylePill(ctx, popKillBtn, true, 0xFFFF5252);
                handler.removeCallbacks(disarmShutdownTask);
                handler.postDelayed(disarmShutdownTask, 3500L);
                return;
            }
            handler.removeCallbacks(disarmShutdownTask);
            shutdownArmed = false;
            host.onCollapseRequested();
            EqService.shutdownAppAndMusic(ctx);
        });
        LinearLayout.LayoutParams killLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        killLp.topMargin = UiStyle.dp(ctx, 10);
        card.addView(popKillBtn, killLp);

        sv.addView(card);
        outer.addView(sv);
        this.popupCard = outer;
        return outer;
    }

    private TextView makeSliderLabel(String txt, int seekId) {
        TextView tv = new TextView(ctx);
        tv.setText(txt);
        tv.setTextColor(UiStyle.TEXT_SECONDARY);
        tv.setTextSize(11.5f);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setPaddingRelative(UiStyle.dp(ctx, 2), UiStyle.dp(ctx, 8), 0, 0);
        tv.setLabelFor(seekId);
        return tv;
    }

    private interface IntCb { void onChange(int val); }

    private SeekBar makePopupSeek(int seekId, int max, String description, IntCb cb) {
        SeekBar sb = new SeekBar(ctx);
        sb.setId(seekId);
        sb.setMax(max);
        sb.setContentDescription(description);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                cb.onChange(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {
                userDraggingSlider = true;
                if (EqStore.get(ctx).getSettings().presetLocked) {
                    KokerStatus.show(ctx, R.string.status_preset_locked);
                }
            }
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                userDraggingSlider = false;
                EqStore store = EqStore.get(ctx);
                if (store.getSettings().presetLocked) {
                    handler.removeCallbacks(dragApplyTask);
                    dragApplyScheduled = false;
                    return;
                }
                flushDragApply();
                EqStore.EqPreset p = store.getActivePreset();
                if (p != null) {
                    store.addOrUpdatePreset(p);
                    EqService.startOrRefresh(ctx);
                }
            }
        });
        return sb;
    }

    void populatePopupContent() {
        if (popupCard == null) return;
        EqStore store = EqStore.get(ctx);
        EqStore.Settings s = store.getSettings();
        UiStyle.applyTheme(s.appTheme);
        EqStore.EqPreset p = store.getActivePreset();
        if (p == null) return;
        int accent = UiStyle.resolveAccent(s, p);
        boolean ab = EqEngine.get(ctx).isAbFlatCompare();

        host.onPopupContentPopulated(s.eqEnabled && !ab);

        popupCard.setBackground(UiStyle.roundRect(
                EqStore.withAlpha(UiStyle.SURFACE_CARD, 244),
                EqStore.withAlpha(accent, 195),
                UiStyle.dp(ctx, 1.5f),
                UiStyle.dp(ctx, 22)));
        if (popBrandTv != null) popBrandTv.setTextColor(accent);
        popPresetTv.setText(p.name);
        popPresetTv.setTextColor(accent);

        popPowerBtn.setText(s.eqEnabled ? "● EQ ON" : "○ EQ OFF");
        popPowerBtn.setContentDescription(s.eqEnabled ? "Equalizer on. Tap to turn off" : "Equalizer off. Tap to turn on");
        UiStyle.stylePill(ctx, popPowerBtn, s.eqEnabled, accent);

        popAbBtn.setText(ab ? "A/B FLAT" : "A/B");
        popAbBtn.setContentDescription(ab ? "Flat bypass compare on. Tap to restore preset" : "A/B flat bypass compare");
        UiStyle.stylePill(ctx, popAbBtn, ab, 0xFFFFB300);

        popHwyBtn.setText(s.highwayBoost ? "🛣 HWY ON" : "🛣 HWY");
        popHwyBtn.setContentDescription(s.highwayBoost ? "Highway boost on" : "Highway boost off");
        UiStyle.stylePill(ctx, popHwyBtn, s.highwayBoost, 0xFF00E676);

        popBassLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        String bassTxt = String.format(Locale.US, "Bass Boost (%s): %d%%", EqStore.bassStyleName(p.bassStyle), Math.round(p.bassBoost));
        popBassLbl.setText(bassTxt);
        popBassSeek.setProgress(Math.round(p.bassBoost));
        popBassSeek.setContentDescription(bassTxt);
        UiStyle.tintSeekBar(popBassSeek, accent);

        popMbcLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        String mbcTxt = String.format(Locale.US, "Punch (MBC): %d%%", Math.round(p.punchMbc));
        popMbcLbl.setText(mbcTxt);
        popMbcSeek.setProgress(Math.round(p.punchMbc));
        popMbcSeek.setContentDescription(mbcTxt);
        UiStyle.tintSeekBar(popMbcSeek, accent);

        popPreampLbl.setTextColor(UiStyle.TEXT_SECONDARY);
        String preTxt = String.format(Locale.US, "Preamp: %+.1f dB", p.preampDb);
        popPreampLbl.setText(preTxt);
        popPreampSeek.setProgress(Math.round((p.preampDb + 12f) * 10f));
        popPreampSeek.setContentDescription(preTxt);
        UiStyle.tintSeekBar(popPreampSeek, accent);

        if (popVolSeek != null && popVolLbl != null) {
            popVolLbl.setTextColor(UiStyle.TEXT_SECONDARY);
            try {
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                    int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                    int pct = Math.round((cur * 100f) / max);
                    String volTxt = String.format(Locale.US, "Media Volume: %d%%", pct);
                    popVolLbl.setText(volTxt);
                    popVolSeek.setProgress(pct);
                    popVolSeek.setContentDescription(volTxt);
                    UiStyle.tintSeekBar(popVolSeek, accent);
                }
            } catch (Throwable t) {
                KokerLog.w(TAG, "could not read media volume in orb popup", t);
            }
        }

        popChipRow.removeAllViews();
        List<EqStore.EqPreset> list = store.getPresets();
        for (EqStore.EqPreset item : list) {
            boolean sel = item.id.equals(p.id);
            int chipAccent = UiStyle.resolveAccent(s, item);
            TextView c = UiStyle.makePill(ctx, item.name, sel, chipAccent);
            c.setTextSize(10.5f);
            c.setPaddingRelative(UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 6));
            c.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                store.setActivePreset(item.id);
                EqEngine.get(ctx).setAbFlatCompare(false);
                EqService.startOrRefresh(ctx);
                populatePopupContent();
            });
            popChipRow.addView(c, UiStyle.wrapLp(0, UiStyle.dp(ctx, 5)));
        }

        if (popKillBtn != null && !shutdownArmed) {
            UiStyle.stylePill(ctx, popKillBtn, false, 0xFFFF5252);
        }

        refreshNowPlaying();
    }

    private boolean preferLocalPlayer() {
        LocalMusicPlayer local = LocalMusicPlayer.get(ctx);
        if (!local.hasActiveTrack()) return false;
        if (local.isPlaying()) return true;
        YouTubePlayerView.RemoteBridge inApp = YouTubePlayerView.getActiveRemoteBridge();
        if (inApp != null && inApp.isPlaying()) return false;
        return !KokerMediaListenerService.isPlayingNow(ctx);
    }

    /** Resolve the bridge once: the app can clear it (shutdown) between two reads. */
    private YouTubePlayerView.RemoteBridge preferredBridge() {
        YouTubePlayerView.RemoteBridge inApp = YouTubePlayerView.getActiveRemoteBridge();
        if (inApp == null || inApp.getNowPlayingLabel() == null) return null;
        if (inApp.isPlaying()) return inApp;
        return KokerMediaListenerService.isPlayingNow(ctx) ? null : inApp;
    }

    void dispatchMediaControl(int dir) {
        if (preferLocalPlayer()) {
            LocalMusicPlayer local = LocalMusicPlayer.get(ctx);
            if (dir < 0) local.skipPrev();
            else if (dir > 0) local.skipNext();
            else local.togglePlayPause();
            handler.removeCallbacks(refreshNowPlayingTask);
            handler.postDelayed(refreshNowPlayingTask, 250L);
            return;
        }
        YouTubePlayerView.RemoteBridge inApp = preferredBridge();
        if (inApp != null) {
            if (dir < 0) inApp.playPrev();
            else if (dir > 0) inApp.playNext();
            else inApp.togglePlayPause();
        } else {
            if (dir < 0) KokerMediaListenerService.skipPrev(ctx);
            else if (dir > 0) KokerMediaListenerService.skipNext(ctx);
            else KokerMediaListenerService.playPause(ctx);
        }
        handler.removeCallbacks(refreshNowPlayingTask);
        handler.postDelayed(refreshNowPlayingTask, 300L);
    }

    void refreshNowPlaying() {
        if (popNowPlayingTv == null || popPlayBtn == null) return;
        EqStore store = EqStore.get(ctx);
        EqStore.Settings s = store.getSettings();
        EqStore.EqPreset p = store.getActivePreset();
        int accent = UiStyle.resolveAccent(s, p);
        if (preferLocalPlayer()) {
            LocalMusicPlayer local = LocalMusicPlayer.get(ctx);
            String lbl = local.getNowPlayingLabel();
            boolean playing = local.isPlaying();
            popNowPlayingTv.setText(lbl != null ? lbl : "📂 Offline Music");
            popNowPlayingTv.setTextColor(accent);
            popPlayBtn.setText(playing ? "⏸ Pause" : "▶ Play");
            popPlayBtn.setContentDescription(playing ? "Pause" : "Play");
            UiStyle.stylePill(ctx, popPlayBtn, playing, accent);
            return;
        }
        YouTubePlayerView.RemoteBridge inApp = preferredBridge();
        if (inApp != null) {
            boolean playing = inApp.isPlaying();
            popNowPlayingTv.setText(inApp.getNowPlayingLabel());
            popNowPlayingTv.setTextColor(accent);
            popPlayBtn.setText(playing ? "⏸ Pause" : "▶ Play");
            popPlayBtn.setContentDescription(playing ? "Pause" : "Play");
            UiStyle.stylePill(ctx, popPlayBtn, playing, accent);
        } else {
            String np = KokerMediaListenerService.getNowPlayingLabel(ctx);
            boolean playing = KokerMediaListenerService.isPlayingNow(ctx);
            popNowPlayingTv.setText(np != null ? np : "♪  Ready — Media Controls");
            popNowPlayingTv.setTextColor(np != null ? accent : UiStyle.TEXT_MUTED);
            popPlayBtn.setText(playing ? "⏸ Pause" : "▶ Play");
            popPlayBtn.setContentDescription(playing ? "Pause" : "Play");
            UiStyle.stylePill(ctx, popPlayBtn, playing, accent);
        }
    }
}
