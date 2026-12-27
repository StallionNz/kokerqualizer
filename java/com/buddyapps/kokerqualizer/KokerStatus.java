package com.buddyapps.kokerqualizer;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * One transient status line for the whole app (audit P5-6).
 *
 * <p>Forty-odd call sites used to pop a system {@code Toast} for every small confirmation: copied,
 * saved, queued, skipped, timer set. Toasts are outside the app's window, they cannot be styled,
 * they stack, and on some OEM builds they are suppressed entirely for background apps. This class
 * replaces them with a single banner inside the current activity's content view.
 *
 * <p>Behaviour: one banner per activity (found by tag, so no static map leaks the activity), polite
 * accessibility live region so TalkBack reads it, tap to dismiss, auto-hide after a short delay, and
 * a new message replaces the current one immediately. If no activity is available — a receiver or
 * application context — it falls back to a Toast rather than dropping the message silently.
 */
public final class KokerStatus {
    private static final int SHORT_MS = 2800;
    private static final int LONG_MS = 4800;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final int KEY_MARK = R.id.koker_status_banner;
    private static final int KEY_HIDE = R.id.koker_status_hide;

    private KokerStatus() {}

    public static void show(Context ctx, CharSequence message) {
        present(ctx, message, SHORT_MS);
    }

    public static void showLong(Context ctx, CharSequence message) {
        present(ctx, message, LONG_MS);
    }

    public static void show(Context ctx, int resId) {
        if (ctx != null) present(ctx, ctx.getString(resId), SHORT_MS);
    }

    public static void showLong(Context ctx, int resId) {
        if (ctx != null) present(ctx, ctx.getString(resId), LONG_MS);
    }

    /** Dismiss the banner for this activity immediately. */
    public static void hide(Context ctx) {
        final Activity activity = findActivity(ctx);
        if (activity == null) return;
        runOnMain(() -> {
            TextView banner = findBanner(activity);
            if (banner == null) return;
            Runnable pending = (Runnable) banner.getTag(KEY_HIDE);
            if (pending != null) MAIN.removeCallbacks(pending);
            banner.animate().cancel();
            banner.setAlpha(0f);
            banner.setVisibility(View.GONE);
        });
    }

    private static void present(final Context ctx, final CharSequence message, final int durationMs) {
        if (ctx == null || message == null || message.length() == 0) return;
        runOnMain(() -> presentOnMain(ctx, message, durationMs));
    }

    private static void presentOnMain(Context ctx, CharSequence message, int durationMs) {
        Activity activity = findActivity(ctx);
        if (activity == null) {
            toastFallback(ctx, message, durationMs);
            return;
        }
        if (activity.isFinishing() || activity.isDestroyed()) return;

        TextView banner = findBanner(activity);
        if (banner == null) {
            banner = createBanner(activity);
            if (banner == null) {
                toastFallback(activity, message, durationMs);
                return;
            }
        }

        Runnable pending = (Runnable) banner.getTag(KEY_HIDE);
        if (pending != null) MAIN.removeCallbacks(pending);
        // Cancel any in-flight fade before showing the new message. On some API levels a
        // cancelled animator still runs its withEndAction; doing this while the old hideTask
        // is still the current tag means that stale end action can only hide the old message.
        banner.animate().cancel();

        final TextView target = banner;
        final Runnable[] hideTaskHolder = new Runnable[1];
        hideTaskHolder[0] = () -> target.animate().alpha(0f).setDuration(160)
                .withEndAction(() -> {
                    // A newer message replaces the tag; only hide if we are still current.
                    if (target.getTag(KEY_HIDE) == hideTaskHolder[0]) {
                        target.setVisibility(View.GONE);
                    }
                }).start();
        final Runnable hideTask = hideTaskHolder[0];
        banner.setTag(KEY_HIDE, hideTask);

        banner.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.ACCENT_GREEN,
                UiStyle.dp(activity, 1.2f), UiStyle.dp(activity, 16)));
        banner.setText(message);
        banner.setVisibility(View.VISIBLE);
        banner.setAlpha(0f);
        banner.animate().alpha(1f).setDuration(140).start();
        MAIN.postDelayed(hideTask, durationMs);
    }

    private static TextView createBanner(final Activity activity) {
        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) return null;
        ViewGroup parent = (ViewGroup) content;

        TextView view = new TextView(activity);
        view.setTextColor(UiStyle.TEXT_PRIMARY);
        view.setTextSize(13.5f);
        view.setGravity(Gravity.CENTER);
        view.setMaxLines(3);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        int padH = UiStyle.dp(activity, 16);
        int padV = UiStyle.dp(activity, 11);
        view.setPadding(padH, padV, padH, padV);
        view.setBackground(UiStyle.roundRect(0xF20B0E16, UiStyle.ACCENT_GREEN,
                UiStyle.dp(activity, 1.2f), UiStyle.dp(activity, 16)));
        view.setElevation(UiStyle.dpf(activity, 8f));
        view.setVisibility(View.GONE);
        view.setAlpha(0f);
        view.setClickable(true);
        view.setFocusable(false);
        view.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        view.setTag(KEY_MARK, Boolean.TRUE);
        view.setOnClickListener(v -> hide(activity));

        if (parent instanceof FrameLayout) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.BOTTOM;
            int margin = UiStyle.dp(activity, 16);
            lp.setMargins(margin, margin, margin, UiStyle.dp(activity, 96));
            parent.addView(view, lp);
        } else {
            parent.addView(view, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        return view;
    }

    private static TextView findBanner(Activity activity) {
        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) return null;
        ViewGroup parent = (ViewGroup) content;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child.getTag(KEY_MARK) != null) {
                return (TextView) child;
            }
        }
        return null;
    }

    private static void toastFallback(Context ctx, CharSequence message, int durationMs) {
        try {
            Toast.makeText(ctx, message,
                    durationMs > SHORT_MS ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            KokerLog.w("KokerStatus", "status could not be shown", t);
        }
    }

    private static Activity findActivity(Context ctx) {
        Context c = ctx;
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) return (Activity) c;
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    private static void runOnMain(Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run();
        } else {
            MAIN.post(action);
        }
    }
}
