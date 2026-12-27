package com.buddyapps.kokerqualizer;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Manages the system-wide floating 3D Crystal Orb overlay window, drag/snap/dismiss
 * physics, landscape auto-tuck, idle fade, and coordinates the expandable mini-mixer popup.
 */
public class BubbleOverlayManager {
    private static final String TAG = "BubbleOverlay";

    private final Context ctx;
    private final WindowManager wm;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final BubblePopupController popupCtrl;

    private BubbleOrbView orbView;
    private WindowManager.LayoutParams orbParams;
    private ValueAnimator orbSnapAnim;

    private View dismissZoneView;
    private WindowManager.LayoutParams dismissParams;

    private WindowManager.LayoutParams popupParams;

    private volatile boolean shown = false;
    private boolean expanded = false;
    private long lastCollapseMs = 0L;
    private long lastOrbTapMs = 0L;
    private int currentOrbPx = 0;
    private boolean currentTucked = false;

    private Runnable activeLongPressTask;
    private final Runnable showDismissTask = this::showDismissZone;

    private final Rect screenBounds = new Rect();
    private final Rect screenInsets = new Rect();

    private final Runnable idleFadeTask = new Runnable() {
        @Override
        public void run() {
            if (orbView != null && shown && !expanded && EqStore.get(ctx).getSettings().orbAutoFade) {
                orbView.animate().alpha(0.46f).setDuration(350).start();
            }
        }
    };

    private final Runnable singleTapOpenTask = new Runnable() {
        @Override
        public void run() {
            togglePopup();
        }
    };

    private final Runnable nowPlayingTick = new Runnable() {
        @Override
        public void run() {
            if (expanded && popupCtrl.getCard() != null) {
                popupCtrl.refreshNowPlaying();
                handler.postDelayed(this, 1800);
            }
        }
    };

    public BubbleOverlayManager(Context context) {
        this.ctx = context.getApplicationContext();
        this.wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        this.popupCtrl = new BubblePopupController(this.ctx, this.handler, new BubblePopupController.Host() {
            @Override
            public void onCollapseRequested() {
                collapsePopup();
            }

            @Override
            public void onPopupContentPopulated(boolean eqActive) {
                if (orbView != null) {
                    updateOrbVisual(eqActive);
                    orbView.setAlpha(1.0f);
                    handler.removeCallbacks(idleFadeTask);
                }
            }
        });
    }

    private void readScreenMetrics(Rect outBounds, Rect outInsets) {
        if (Build.VERSION.SDK_INT >= 30 && wm != null) {
            WindowMetrics metrics = wm.getCurrentWindowMetrics();
            outBounds.set(metrics.getBounds());
            android.graphics.Insets sys = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            outInsets.set(sys.left, sys.top, sys.right, sys.bottom);
        } else {
            DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
            outBounds.set(0, 0, dm.widthPixels, dm.heightPixels);
            outInsets.set(0, UiStyle.dp(ctx, 36), 0, UiStyle.dp(ctx, 48));
        }
    }

    private void updateOrbVisual(boolean eqActive) {
        if (orbView == null) return;
        EqStore store = EqStore.get(ctx);
        EqStore.Settings s = store.getSettings();
        UiStyle.applyTheme(s.appTheme);
        EqStore.EqPreset activePreset = store.getActivePreset();
        int resolvedAccent = UiStyle.resolveAccent(s, activePreset);
        orbView.setDoubleTapAction(s.orbDoubleTapAction);
        orbView.updateVisual(resolvedAccent, eqActive, expanded, s.orbLetter, s.orbBeatReactive, s.orbTheme);
    }

    public boolean isShown() { return shown; }

    public static boolean canDraw(Context ctx) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx);
    }

    private void runOnMain(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) r.run();
        else handler.post(r);
    }

    public void syncVisibility() {
        runOnMain(() -> {
            EqStore.Settings s = EqStore.get(ctx).getSettings();
            if (s.bubbleEnabled && canDraw(ctx)) {
                if (!shown) show();
                else refreshUi();
            } else {
                if (s.bubbleEnabled) {
                    // Audit P2-1: the orb used to vanish with no trace when the system
                    // permission was missing, which reads as "the bubble is broken".
                    KokerLog.w(TAG, "floating bubble is on but 'Appear on top' is not granted");
                }
                if (shown) hide();
            }
        });
    }

    private int computeOrbSizePx(EqStore.Settings s) {
        int dpVal = s.orbSizeMode == 0 ? 60 : (s.orbSizeMode == 2 ? 88 : 74);
        return UiStyle.dp(ctx, dpVal);
    }

    private boolean isTuckedLandscape(EqStore.Settings s) {
        return s.orbAutoTuckLandscape && !expanded
                && ctx.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private int restingEdgeX(boolean rightEdge, int orbSize, boolean tucked, Rect bounds, Rect insets) {
        int tuckShift = tucked ? Math.round(orbSize * 0.42f) : -UiStyle.dp(ctx, 2);
        if (rightEdge) {
            int usableRight = tucked ? bounds.width() : (bounds.width() - insets.right);
            return usableRight - orbSize + tuckShift;
        }
        int usableLeft = tucked ? 0 : insets.left;
        return usableLeft - tuckShift;
    }

    private int clampOrbY(int y, int orbSize, Rect bounds, Rect insets) {
        int minY = Math.max(UiStyle.dp(ctx, 36), insets.top + UiStyle.dp(ctx, 8));
        int maxY = Math.max(minY, bounds.height() - orbSize - Math.max(UiStyle.dp(ctx, 24), insets.bottom + UiStyle.dp(ctx, 8)));
        return Math.max(minY, Math.min(maxY, y));
    }

    private void bumpOrbActivity() {
        handler.removeCallbacks(idleFadeTask);
        if (orbView != null) {
            orbView.animate().cancel();
            orbView.setAlpha(1.0f);
        }
        if (shown && !expanded && EqStore.get(ctx).getSettings().orbAutoFade) {
            handler.postDelayed(idleFadeTask, 5000L);
        }
    }

    public void onScreenConfigChanged() {
        runOnMain(() -> {
            if (!shown || orbView == null || orbParams == null || wm == null) return;
            if (orbSnapAnim != null) { orbSnapAnim.cancel(); orbSnapAnim = null; }
            handler.removeCallbacks(singleTapOpenTask);
            handler.removeCallbacks(showDismissTask);
            if (activeLongPressTask != null) handler.removeCallbacks(activeLongPressTask);
            hideDismissZone();
            if (expanded) collapsePopup();
            readScreenMetrics(screenBounds, screenInsets);
            EqStore.Settings s = EqStore.get(ctx).getSettings();
            int orbSize = computeOrbSizePx(s);
            currentOrbPx = orbSize;
            currentTucked = isTuckedLandscape(s);
            orbParams.width = orbSize;
            orbParams.height = orbSize;
            orbParams.x = restingEdgeX(s.bubbleRightEdge, orbSize, currentTucked, screenBounds, screenInsets);
            orbParams.y = clampOrbY(orbParams.y, orbSize, screenBounds, screenInsets);
            try {
                wm.updateViewLayout(orbView, orbParams);
            } catch (Throwable t) {
                KokerLog.w(TAG, "could not reposition orb on config change", t);
            }
            refreshUi();
        });
    }

    public void show() {
        runOnMain(() -> {
            if (shown || wm == null || !canDraw(ctx)) return;
            readScreenMetrics(screenBounds, screenInsets);
            EqStore.Settings s = EqStore.get(ctx).getSettings();
            int orbSize = computeOrbSizePx(s);
            currentOrbPx = orbSize;
            currentTucked = isTuckedLandscape(s);

            orbView = new BubbleOrbView(ctx);
            orbView.setOnClickListener(view -> togglePopup());
            orbParams = new WindowManager.LayoutParams(
                    orbSize, orbSize,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            orbParams.gravity = Gravity.TOP | Gravity.START;
            orbParams.x = restingEdgeX(s.bubbleRightEdge, orbSize, currentTucked, screenBounds, screenInsets);
            orbParams.y = clampOrbY(s.bubbleY, orbSize, screenBounds, screenInsets);

            attachOrbTouch(orbView);
            try {
                wm.addView(orbView, orbParams);
                shown = true;
                refreshUi();
                bumpOrbActivity();
            } catch (Throwable t) {
                shown = false;
                orbView = null;
                KokerLog.w(TAG, "overlay window could not be added", t);
            }
        });
    }

    public void hide() {
        runOnMain(() -> {
            boolean wasShown = shown;
            shown = false;
            if (orbSnapAnim != null) { orbSnapAnim.cancel(); orbSnapAnim = null; }
            // Cancel only orb/popup delayed tasks so queued runOnMain() commands (e.g. a subsequent show()) stay intact.
            handler.removeCallbacks(idleFadeTask);
            handler.removeCallbacks(singleTapOpenTask);
            handler.removeCallbacks(nowPlayingTick);
            handler.removeCallbacks(showDismissTask);
            if (activeLongPressTask != null) {
                handler.removeCallbacks(activeLongPressTask);
                activeLongPressTask = null;
            }
            popupCtrl.cancelPendingTasks();
            collapsePopup();
            hideDismissZone();
            if (wasShown && orbView != null && wm != null) {
                try { wm.removeView(orbView); } catch (Throwable ignored) {}
            }
            orbView = null;
            EqEngine.get(ctx).setOrbBeatCaptureWanted(false);
        });
    }

    public void refreshUi() {
        runOnMain(() -> {
            if (!shown) {
                EqEngine.get(ctx).setOrbBeatCaptureWanted(false);
                return;
            }
            EqStore store = EqStore.get(ctx);
            EqStore.Settings s = store.getSettings();
            boolean active = s.eqEnabled && !EqEngine.get(ctx).isAbFlatCompare();
            EqEngine.get(ctx).setOrbBeatCaptureWanted(active && s.orbBeatReactive);
            int desiredSize = computeOrbSizePx(s);
            boolean desiredTucked = isTuckedLandscape(s);
            if (orbView != null && orbParams != null && wm != null && (desiredSize != currentOrbPx || desiredTucked != currentTucked)) {
                currentOrbPx = desiredSize;
                currentTucked = desiredTucked;
                readScreenMetrics(screenBounds, screenInsets);
                orbParams.width = desiredSize;
                orbParams.height = desiredSize;
                orbParams.x = restingEdgeX(s.bubbleRightEdge, desiredSize, desiredTucked, screenBounds, screenInsets);
                orbParams.y = clampOrbY(orbParams.y, desiredSize, screenBounds, screenInsets);
                try { wm.updateViewLayout(orbView, orbParams); } catch (Throwable ignored) {}
            }

            if (orbView != null) {
                updateOrbVisual(active);
                orbView.wakeAnimationIfInteractive();
                if (!s.orbAutoFade) {
                    handler.removeCallbacks(idleFadeTask);
                    orbView.animate().cancel();
                    orbView.setAlpha(1.0f);
                }
            }
            if (expanded && popupCtrl.getCard() != null && !popupCtrl.isDraggingSlider()) {
                popupCtrl.populatePopupContent();
            }
        });
    }

    private void attachOrbTouch(View v) {
        final float[] downRawX = new float[1];
        final float[] downRawY = new float[1];
        final int[] startX = new int[1];
        final int[] startY = new int[1];
        final long[] downAtMs = new long[1];
        final boolean[] moved = new boolean[1];
        final boolean[] longPressFired = new boolean[1];
        final int slop = UiStyle.dp(ctx, 8);
        final float flickMinPx = UiStyle.dpf(ctx, 52f);

        final Runnable longPressTask = () -> {
            if (!shown || moved[0] || expanded) return;
            EqStore.Settings st = EqStore.get(ctx).getSettingsSnapshot();
            if (!st.orbLongPressEnabled) return;
            longPressFired[0] = true;
            handler.removeCallbacks(singleTapOpenTask);
            if (orbView != null) UiStyle.hapticTick(orbView, ctx);
            runOrbLongPressShortcut(st.orbLongPressAction);
        };
        activeLongPressTask = longPressTask;

        v.setOnTouchListener((view, e) -> {
            if (!shown || orbView == null || orbParams == null || wm == null) return false;
            readScreenMetrics(screenBounds, screenInsets);
            int screenW = screenBounds.width();
            int screenH = screenBounds.height();
            int orbSize = currentOrbPx > 0 ? currentOrbPx : UiStyle.dp(ctx, 74);
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                bumpOrbActivity();
                if (orbSnapAnim != null) { orbSnapAnim.cancel(); orbSnapAnim = null; }
                downRawX[0] = e.getRawX();
                downRawY[0] = e.getRawY();
                startX[0] = orbParams.x;
                startY[0] = orbParams.y;
                downAtMs[0] = SystemClock.uptimeMillis();
                moved[0] = false;
                longPressFired[0] = false;
                handler.removeCallbacks(longPressTask);
                handler.removeCallbacks(showDismissTask);
                if (!expanded && EqStore.get(ctx).getSettingsSnapshot().orbLongPressEnabled) {
                    handler.postDelayed(longPressTask, 600L);
                }
                return true;
            } else if (action == MotionEvent.ACTION_MOVE) {
                if (longPressFired[0]) {
                    return true; // Never drag or strand the orb mid-screen after a long-press shortcut fired
                }
                float dx = e.getRawX() - downRawX[0];
                float dy = e.getRawY() - downRawY[0];
                if (!moved[0] && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                    moved[0] = true;
                    handler.removeCallbacks(longPressTask);
                    handler.removeCallbacks(singleTapOpenTask);
                    if (expanded) collapsePopup();
                    EqStore.Settings st = EqStore.get(ctx).getSettingsSnapshot();
                    if (st.orbFlickEnabled) {
                        long remaining = 260L - (SystemClock.uptimeMillis() - downAtMs[0]);
                        if (remaining > 0L) {
                            handler.removeCallbacks(showDismissTask);
                            handler.postDelayed(showDismissTask, remaining);
                        } else {
                            showDismissZone();
                        }
                    } else {
                        showDismissZone();
                    }
                }
                if (moved[0]) {
                    orbParams.x = Math.round(startX[0] + dx);
                    orbParams.y = clampOrbY(Math.round(startY[0] + dy), orbSize, screenBounds, screenInsets);
                    try { wm.updateViewLayout(orbView, orbParams); } catch (Throwable ignored) {}
                }
                return true;
            } else if (action == MotionEvent.ACTION_CANCEL) {
                handler.removeCallbacks(longPressTask);
                handler.removeCallbacks(showDismissTask);
                hideDismissZone();
                bumpOrbActivity();
                longPressFired[0] = false;
                if (moved[0]) {
                    orbParams.y = startY[0];
                    try { wm.updateViewLayout(orbView, orbParams); } catch (Throwable ignored) {}
                    animateOrbX(orbParams.x, startX[0]);
                }
                moved[0] = false;
                return true;
            } else if (action == MotionEvent.ACTION_UP) {
                handler.removeCallbacks(longPressTask);
                handler.removeCallbacks(showDismissTask);
                hideDismissZone();
                bumpOrbActivity();
                if (longPressFired[0]) {
                    longPressFired[0] = false;
                    return true;
                }
                if (!moved[0]) {
                    UiStyle.hapticTick(view, ctx);
                    int dtAction = EqStore.get(ctx).getSettings().orbDoubleTapAction;
                    if (dtAction == EqStore.ORB_DT_POPUP || expanded) {
                        view.performClick();
                    } else {
                        long now = SystemClock.uptimeMillis();
                        if (now - lastOrbTapMs < 290L) {
                            lastOrbTapMs = 0L;
                            handler.removeCallbacks(singleTapOpenTask);
                            runOrbDoubleTapShortcut(dtAction);
                        } else {
                            lastOrbTapMs = now;
                            handler.removeCallbacks(singleTapOpenTask);
                            handler.postDelayed(singleTapOpenTask, 250L);
                        }
                    }
                } else {
                    EqStore.Settings s = EqStore.get(ctx).getSettings();
                    long elapsed = SystemClock.uptimeMillis() - downAtMs[0];
                    // Evaluate flick gestures BEFORE dismiss zone so quick downward flicks never disable the orb.
                    int flickDir = s.orbFlickEnabled
                            ? EqStore.classifyOrbFlick(e.getRawX() - downRawX[0], e.getRawY() - downRawY[0], elapsed, flickMinPx)
                            : EqStore.ORB_FLICK_NONE;
                    if (flickDir != EqStore.ORB_FLICK_NONE) {
                        UiStyle.hapticTick(view, ctx);
                        orbParams.y = startY[0];
                        try { wm.updateViewLayout(orbView, orbParams); } catch (Throwable ignored) {}
                        animateOrbX(orbParams.x, startX[0]);
                        runOrbFlickShortcut(flickDir, s);
                        return true;
                    }
                    int dismissTop = screenH - Math.max(UiStyle.dp(ctx, 145), screenInsets.bottom + UiStyle.dp(ctx, 110));
                    boolean inDismissZone = (orbParams.y > dismissTop)
                            && Math.abs((orbParams.x + orbSize * 0.5f) - screenW * 0.5f) < UiStyle.dp(ctx, 85);
                    if (inDismissZone) {
                        UiStyle.hapticTick(view, ctx);
                        EqStore.get(ctx).updateSettings(st -> st.bubbleEnabled = false);
                        hide();
                        Intent b = new Intent(EqService.ACTION_STATE_BROADCAST);
                        b.setPackage(ctx.getPackageName());
                        ctx.sendBroadcast(b);
                        return true;
                    }
                    boolean snapRight = (orbParams.x + orbSize * 0.5f) >= screenW * 0.5f;
                    int targetX = restingEdgeX(snapRight, orbSize, isTuckedLandscape(s), screenBounds, screenInsets);
                    animateOrbX(orbParams.x, targetX);
                    final boolean snapRightEdge = snapRight;
                    final int restY = orbParams.y;
                    EqStore.get(ctx).updateSettings(st -> {
                        st.bubbleRightEdge = snapRightEdge;
                        st.bubbleY = restY;
                    });
                }
                return true;
            }
            return false;
        });
    }

    private void runOrbFlickShortcut(int flickDir, EqStore.Settings s) {
        if (flickDir == EqStore.ORB_FLICK_RIGHT || flickDir == EqStore.ORB_FLICK_LEFT) {
            int dir = (flickDir == EqStore.ORB_FLICK_RIGHT) ? 1 : -1;
            if (s.orbFlickHorizMode == 1) {
                stepPreset(dir);
            } else if (s.orbFlickHorizMode == 2) {
                adjustMediaVolume(dir);
            } else {
                popupCtrl.dispatchMediaControl(dir);
            }
        } else if (flickDir == EqStore.ORB_FLICK_UP || flickDir == EqStore.ORB_FLICK_DOWN) {
            boolean up = (flickDir == EqStore.ORB_FLICK_UP);
            if (s.orbFlickVertMode == 1) {
                if (up) toggleBassBoost();
                else toggleHighwayBoost();
            } else if (s.orbFlickVertMode == 2) {
                if (up) launchActivity(CarModeActivity.class);
                else launchActivity(MainActivity.class);
            } else {
                if (up) popupCtrl.dispatchMediaControl(0);
                else toggleEqEnabled();
            }
        }
    }

    private void runOrbLongPressShortcut(int lpAction) {
        switch (lpAction) {
            case EqStore.ORB_LP_TOGGLE_EQ:
                toggleEqEnabled();
                break;
            case EqStore.ORB_LP_CYCLE_PRESET:
                stepPreset(1);
                break;
            case EqStore.ORB_LP_CAR_MODE:
                launchActivity(CarModeActivity.class);
                break;
            case EqStore.ORB_LP_BASS_BOOST:
                toggleBassBoost();
                break;
            case EqStore.ORB_LP_PLAY_PAUSE:
            default:
                popupCtrl.dispatchMediaControl(0);
                break;
        }
    }

    private void toggleEqEnabled() {
        EqStore store = EqStore.get(ctx);
        store.updateSettings(s -> s.eqEnabled = !s.eqEnabled);
        EqEngine.get(ctx).triggerSmoothRamp();
        EqService.startOrRefresh(ctx);
    }

    private void toggleHighwayBoost() {
        EqStore store = EqStore.get(ctx);
        store.updateSettings(s -> s.highwayBoost = !s.highwayBoost);
        EqService.startOrRefresh(ctx);
    }

    private void toggleBassBoost() {
        EqStore store = EqStore.get(ctx);
        if (store.getSettingsSnapshot().presetLocked) {
            KokerStatus.show(ctx, R.string.status_preset_locked);
            return;
        }
        EqStore.EqPreset p = store.getActivePreset();
        if (p == null) return;
        p.bassBoost = p.bassBoost > 10f ? 0f : 60f;
        store.addOrUpdatePreset(p);
        EqService.startOrRefresh(ctx);
    }

    private void stepPreset(int delta) {
        EqStore store = EqStore.get(ctx);
        List<EqStore.EqPreset> list = store.getPresets();
        if (list == null || list.size() <= 1) return;
        String activeId = store.getSettingsSnapshot().activePresetId;
        int cur = 0;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(activeId)) { cur = i; break; }
        }
        int next = ((cur + delta) % list.size() + list.size()) % list.size();
        store.setActivePreset(list.get(next).id);
        EqEngine.get(ctx).setAbFlatCompare(false);
        EqEngine.get(ctx).triggerSmoothRamp();
        EqService.startOrRefresh(ctx);
    }

    private void adjustMediaVolume(int dir) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                        dir > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER,
                        AudioManager.FLAG_SHOW_UI);
            }
        } catch (Throwable t) {
            KokerLog.w(TAG, "could not adjust media volume from orb", t);
        }
    }

    private void launchActivity(Class<?> cls) {
        try {
            Intent i = new Intent(ctx, cls);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            ctx.startActivity(i);
        } catch (Throwable t) {
            KokerLog.w(TAG, "could not launch " + cls.getSimpleName() + " from orb", t);
        }
    }

    private void runOrbDoubleTapShortcut(int dtAction) {
        if (dtAction == EqStore.ORB_DT_NEXT) {
            popupCtrl.dispatchMediaControl(1);
        } else if (dtAction == EqStore.ORB_DT_TOGGLE_EQ) {
            toggleEqEnabled();
        } else if (dtAction == EqStore.ORB_DT_CAR) {
            launchActivity(CarModeActivity.class);
        }
    }

    private void animateOrbX(int fromX, int toX) {
        if (orbSnapAnim != null) orbSnapAnim.cancel();
        orbSnapAnim = ValueAnimator.ofInt(fromX, toX);
        orbSnapAnim.setDuration(190);
        orbSnapAnim.setInterpolator(new DecelerateInterpolator(2.0f));
        orbSnapAnim.addUpdateListener(a -> {
            if (orbView == null || orbParams == null || !shown) return;
            orbParams.x = (int) a.getAnimatedValue();
            try { wm.updateViewLayout(orbView, orbParams); } catch (Throwable ignored) {}
        });
        orbSnapAnim.start();
    }

    private void showDismissZone() {
        if (dismissZoneView != null || wm == null || !shown) return;
        readScreenMetrics(screenBounds, screenInsets);
        TextView tv = new TextView(ctx);
        tv.setText("✕  Drop to Hide Bubble");
        tv.setTextColor(0xFFFF5252);
        tv.setTextSize(13f);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(UiStyle.dp(ctx, 18), UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 18), UiStyle.dp(ctx, 10));
        tv.setBackground(UiStyle.roundRect(0xEE180A10, 0xFFFF5252, UiStyle.dp(ctx, 1.5f), UiStyle.dp(ctx, 22)));
        dismissZoneView = tv;

        dismissParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        dismissParams.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        dismissParams.y = Math.max(UiStyle.dp(ctx, 56), screenInsets.bottom + UiStyle.dp(ctx, 24));
        try {
            wm.addView(dismissZoneView, dismissParams);
        } catch (Throwable t) {
            dismissZoneView = null;
            KokerLog.w(TAG, "dismiss zone overlay could not be added", t);
        }
    }

    private void hideDismissZone() {
        if (dismissZoneView != null && wm != null) {
            try { wm.removeView(dismissZoneView); } catch (Throwable ignored) {}
        }
        dismissZoneView = null;
    }

    private void togglePopup() {
        if (expanded) {
            collapsePopup();
        } else {
            // Prevent ACTION_OUTSIDE + orb ACTION_UP bounce when tapping the orb to close
            if (SystemClock.uptimeMillis() - lastCollapseMs < 350L) return;
            expandPopup();
        }
    }

    private void expandPopup() {
        if (expanded || wm == null || !shown) return;
        readScreenMetrics(screenBounds, screenInsets);
        int usableW = Math.max(UiStyle.dp(ctx, 240), screenBounds.width() - screenInsets.left - screenInsets.right);
        int usableH = Math.max(UiStyle.dp(ctx, 240), screenBounds.height() - screenInsets.top - screenInsets.bottom);
        int cardW = Math.min(usableW - UiStyle.dp(ctx, 24), UiStyle.dp(ctx, 340));
        int maxH = Math.max(UiStyle.dp(ctx, 200), usableH - UiStyle.dp(ctx, 40));

        LinearLayout card = popupCtrl.buildPopupCard(maxH);
        popupParams = new WindowManager.LayoutParams(
                cardW,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        popupParams.gravity = Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL;

        card.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_OUTSIDE) {
                collapsePopup();
                return true;
            }
            return false;
        });

        try {
            wm.addView(card, popupParams);
            expanded = true;
            popupCtrl.populatePopupContent();
            handler.removeCallbacks(nowPlayingTick);
            handler.postDelayed(nowPlayingTick, 250);
        } catch (Throwable t) {
            expanded = false;
            popupCtrl.reset();
            KokerLog.w(TAG, "orb popup window could not be added", t);
        }
    }

    private void collapsePopup() {
        handler.removeCallbacks(nowPlayingTick);
        LinearLayout card = popupCtrl.getCard();
        if (card != null && wm != null) {
            try { wm.removeView(card); } catch (Throwable ignored) {}
        }
        if (expanded) lastCollapseMs = SystemClock.uptimeMillis();
        popupCtrl.reset();
        expanded = false;
        if (orbView != null && shown) {
            EqStore.Settings s = EqStore.get(ctx).getSettings();
            boolean active = s.eqEnabled && !EqEngine.get(ctx).isAbFlatCompare();
            updateOrbVisual(active);
            bumpOrbActivity();
        }
    }
}
