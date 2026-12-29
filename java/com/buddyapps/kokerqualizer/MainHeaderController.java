package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Owns the top header (audit P5-7): the drawer button, the wordmark, the orb pill, the DSP status
 * pill and the shutdown pill.
 *
 * <p>The status pill doubles as the app's passive error surface, so it is the one part of this region
 * that is updated from every state broadcast; the activity just hands it text, an active flag and the
 * active preset's accent.
 */
class MainHeaderController {
    interface Host {
        void openDrawer();

        void toggleBubble();

        void openHealthPanel();

        void shutdownApp();

        /** Mirrors {@code BubbleOverlayManager.canDraw(activity)} for the orb pill's on/off state. */
        boolean canShowBubble();
    }

    private final Context ctx;
    private final Host host;

    private LinearLayout header;
    private TextView menuBtn;
    private TextView titleTv;
    private TextView bubblePill;
    private TextView statusPill;
    private TextView shutdownPill;

    MainHeaderController(Context ctx, Host host) {
        this.ctx = ctx;
        this.host = host;
    }

    View build() {
        header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(UiStyle.BG_AMOLED);
        header.setPaddingRelative(UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 10),
                UiStyle.dp(ctx, 14), UiStyle.dp(ctx, 10));

        menuBtn = new TextView(ctx);
        menuBtn.setText("≡");
        menuBtn.setContentDescription("Open navigation menu");
        menuBtn.setTextColor(UiStyle.TEXT_PRIMARY);
        menuBtn.setTextSize(26f);
        menuBtn.setGravity(Gravity.CENTER);
        menuBtn.setPaddingRelative(UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 2),
                UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 2));
        menuBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            host.openDrawer();
        });
        header.addView(menuBtn);

        titleTv = new TextView(ctx);
        titleTv.setText("KOKERQUALIZER");
        titleTv.setTextColor(UiStyle.TEXT_PRIMARY);
        titleTv.setTextSize(14.5f);
        titleTv.setTypeface(null, android.graphics.Typeface.BOLD);
        titleTv.setLetterSpacing(0.05f);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(titleTv, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        bubblePill = UiStyle.makePill(ctx, "🫧", false, UiStyle.ACCENT_GREEN);
        bubblePill.setContentDescription("Toggle floating bubble");
        bubblePill.setTextSize(12f);
        bubblePill.setPadding(UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 4),
                UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 4));
        bubblePill.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            host.toggleBubble();
        });
        LinearLayout.LayoutParams bpLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bpLp.setMarginEnd(UiStyle.dp(ctx, 5));
        header.addView(bubblePill, bpLp);

        statusPill = new TextView(ctx);
        statusPill.setText("● DSP+MBC");
        statusPill.setContentDescription("DSP status. Tap to open System Health");
        statusPill.setTextSize(10f);
        statusPill.setTypeface(null, android.graphics.Typeface.BOLD);
        statusPill.setSingleLine(true);
        statusPill.setPadding(UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 5),
                UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 5));
        statusPill.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            host.openHealthPanel();
        });
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        spLp.setMarginEnd(UiStyle.dp(ctx, 5));
        header.addView(statusPill, spLp);

        shutdownPill = UiStyle.makePill(ctx, "OFF", true, 0xFFFF5252);
        shutdownPill.setContentDescription("Shut down equalizer and stop playback");
        shutdownPill.setTextSize(13f);
        shutdownPill.setTypeface(null, android.graphics.Typeface.BOLD);
        shutdownPill.setPadding(UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 4),
                UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 4));
        shutdownPill.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            host.shutdownApp();
        });
        header.addView(shutdownPill);

        return header;
    }

    View getView() {
        return header;
    }

    /** Tint the wordmark with the active preset's accent and refresh live theme colors. */
    void setAccent(int accent) {
        if (header != null) header.setBackgroundColor(UiStyle.BG_AMOLED);
        if (menuBtn != null) menuBtn.setTextColor(UiStyle.TEXT_PRIMARY);
        if (shutdownPill != null) UiStyle.stylePill(ctx, shutdownPill, true, 0xFFFF5252);
        titleTv.setTextColor(accent);
    }

    void setBubble(boolean enabled) {
        boolean on = enabled && host.canShowBubble();
        bubblePill.setText(on ? "🫧 ON" : "🫧");
        bubblePill.setContentDescription(on
                ? "Floating bubble on, tap to turn off"
                : "Floating bubble off, tap to turn on");
        UiStyle.stylePill(ctx, bubblePill, on, UiStyle.ACCENT_GREEN);
    }

    void setStatus(String text, boolean isActive, int accent) {
        int col = isActive ? accent : UiStyle.TEXT_MUTED;
        statusPill.setText((isActive ? "● " : "○ ") + text);
        statusPill.setContentDescription("DSP status: " + text + ". Tap to open System Health");
        statusPill.setTextColor(col);
        statusPill.setBackground(UiStyle.roundRect(
                EqStore.withAlpha(col, 30), EqStore.withAlpha(col, 140),
                UiStyle.dp(ctx, 1), UiStyle.dp(ctx, 14)));
    }
}
