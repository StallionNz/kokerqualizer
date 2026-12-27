package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Owns the active-preset banner (colour dot, name with swipe-to-cycle, favourite, Save As) and the
 * horizontal chip strip that follows the selection (audit P5-7, one controller per deck region).
 *
 * <p>Both views edit the same thing — which preset is active — so they live together; everything
 * else is a callback: a switch asks the host to refresh the deck, and the preset dialogs are opened
 * through the {@link DrawerPanels.Host} the activity already implements.
 */
class MainPresetBarController {
    interface Host {
        void refreshDeck(boolean animate);

        /** Clear the morph pad's base snapshot when the preset under it changes. */
        void resetMorphPadBase();

        DrawerPanels.Host drawerHost();
    }

    private final Context ctx;
    private final EqStore store;
    private final EqEngine engine;
    private final MainUndoController undo;
    private final Host host;

    private View colorDot;
    private TextView nameTv;
    private TextView favBtn;
    private TextView saveBtn;
    private HorizontalScrollView chipScroll;
    private LinearLayout chipRow;

    MainPresetBarController(Context ctx, EqStore store, EqEngine engine,
                            MainUndoController undo, Host host) {
        this.ctx = ctx;
        this.store = store;
        this.engine = engine;
        this.undo = undo;
        this.host = host;
    }

    View buildBanner() {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiStyle.dp(ctx, 7);
        row.setLayoutParams(lp);

        colorDot = new View(ctx);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                UiStyle.dp(ctx, 20), UiStyle.dp(ctx, 20));
        dLp.rightMargin = UiStyle.dp(ctx, 8);
        colorDot.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            if (activePresetLocked(p)) {
                KokerStatus.show(ctx, R.string.status_preset_locked);
                return;
            }
            DrawerPanels.showColorPicker(ctx, store, p, host.drawerHost());
        });
        row.addView(colorDot, dLp);

        nameTv = new TextView(ctx);
        nameTv.setTextColor(UiStyle.TEXT_PRIMARY);
        nameTv.setTextSize(15f);
        nameTv.setTypeface(null, android.graphics.Typeface.BOLD);
        nameTv.setSingleLine(true);
        nameTv.setEllipsize(TextUtils.TruncateAt.END);
        final float[] downX = new float[1];
        nameTv.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX[0] = ev.getRawX();
                return false;
            } else if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                float dx = ev.getRawX() - downX[0];
                if (Math.abs(dx) > UiStyle.dpf(ctx, 42f)) {
                    UiStyle.hapticTick(v, ctx);
                    onBannerSwipe(dx < 0 ? 1 : -1);
                    return true;
                }
            }
            return false;
        });
        nameTv.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            if (activePresetLocked(p)) {
                KokerStatus.show(ctx, R.string.status_preset_locked);
                return;
            }
            DrawerPanels.showRenameDialog(ctx, store, p, host.drawerHost());
        });
        row.addView(nameTv, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        favBtn = UiStyle.makePill(ctx, "★", false, UiStyle.ACCENT_GREEN);
        favBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            EqStore.EqPreset p = store.getActivePreset();
            if (p == null) return;
            if (activePresetLocked(p)) {
                KokerStatus.show(ctx, R.string.status_preset_locked);
                return;
            }
            p.favorite = !p.favorite;
            if (!store.addOrUpdatePreset(p)) {
                KokerStatus.show(ctx, R.string.status_preset_locked);
                return;
            }
            host.refreshDeck(false);
        });
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fLp.rightMargin = UiStyle.dp(ctx, 6);
        row.addView(favBtn, fLp);

        saveBtn = UiStyle.makePill(ctx, "+ Save As", false, UiStyle.ACCENT_GREEN);
        saveBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            DrawerPanels.showSaveAsDialog(ctx, store, store.getActivePreset(), host.drawerHost());
        });
        row.addView(saveBtn);
        return row;
    }

    /** Swipe-to-cycle matches a chip tap: drop undo history and the morph-pad base first. */
    private void onBannerSwipe(int delta) {
        undo.clear();
        host.resetMorphPadBase();
        store.cyclePreset(delta);
        engine.setAbFlatCompare(false);
        engine.triggerSmoothRamp();
        EqService.startOrRefresh(ctx);
        host.refreshDeck(true);
    }

    private boolean activePresetLocked(EqStore.EqPreset p) {
        if (p == null || p.id == null) return false;
        EqStore.Settings s = store.getSettings();
        return s.presetLocked && p.id.equals(s.activePresetId);
    }

    View buildStrip() {
        chipScroll = new HorizontalScrollView(ctx);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipRow = new LinearLayout(ctx);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipScroll.addView(chipRow);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiStyle.dp(ctx, 10);
        chipScroll.setLayoutParams(lp);
        return chipScroll;
    }

    /** Redraw both views for the given active preset and accent. */
    void sync(EqStore.EqPreset p, int accent) {
        colorDot.setBackground(UiStyle.roundRect(
                accent, 0xCCFFFFFF, UiStyle.dp(ctx, 1.5f), UiStyle.dp(ctx, 10)));
        nameTv.setText(p.name);
        favBtn.setText(p.favorite ? "★" : "☆");
        UiStyle.stylePill(ctx, favBtn, p.favorite, accent);
        UiStyle.stylePill(ctx, saveBtn, false, accent);

        chipRow.removeAllViews();
        List<EqStore.EqPreset> allPresets = store.getPresets();
        View[] selectedChipRef = new View[1];
        for (EqStore.EqPreset item : allPresets) {
            boolean sel = item.id.equals(p.id);
            TextView chip = UiStyle.makePill(ctx,
                    (item.favorite ? "★ " : "") + item.name, sel, item.accentColor);
            chip.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                undo.clear();
                host.resetMorphPadBase();
                store.setActivePreset(item.id);
                engine.setAbFlatCompare(false);
                engine.triggerSmoothRamp();
                EqService.startOrRefresh(ctx);
                host.refreshDeck(true);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = UiStyle.dp(ctx, 7);
            chipRow.addView(chip, lp);
            if (sel) selectedChipRef[0] = chip;
        }
        if (selectedChipRef[0] != null) {
            chipScroll.post(() -> {
                int x = Math.max(0, selectedChipRef[0].getLeft() - UiStyle.dp(ctx, 24));
                chipScroll.smoothScrollTo(x, 0);
            });
        }
    }
}
