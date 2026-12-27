package com.buddyapps.kokerqualizer;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
import android.view.animation.DecelerateInterpolator;

import java.util.Arrays;
import java.util.Locale;

public class EqDeckView extends View {
    public interface Listener {
        void onBandChanging(int bandIndex, float gainDb);
        void onBandChangeFinished();
        void onBandLongPress(int bandIndex, String freqLabel, float currentDb);
        void onLockedTouch();
    }

    private float[] gains = new float[10];
    private float[] animStart = new float[15];
    private float[] animTarget = new float[15];
    private ValueAnimator morphAnim;
    private int bandMode = EqStore.BANDS_10;
    private int bandCount = 10;
    private boolean carSubMode = false;
    private boolean curveMode = false;
    private boolean brushMode = false;
    private boolean locked = false;
    private boolean eqActive = true;
    private int accentColor = EqStore.DEFAULT_ACCENT;
    private Listener listener;

    private int draggingBand = -1;
    private boolean bandMutatedInDrag = false;
    private int lastBrushBand = -1;
    private float lastBrushDb = 0f;
    private int lastTappedBand = -1;
    private long lastTapMs = 0;
    private int lastHapticStep = Integer.MIN_VALUE;

    /** Virtual view id currently under accessibility focus, or -1 (audit P3-1). */
    private int a11yFocusedBand = -1;
    private int hoveredBand = -1;
    private AccessibilityNodeProvider a11yProvider;

    // Long-press 0.1 dB precision fine-tune detector
    private final Handler lpHandler = new Handler(Looper.getMainLooper());
    private float downX, downY;
    private int pendingLpBand = -1;
    private float preLpDb = 0f;
    private boolean lpTriggered = false;
    private final Runnable lpRunnable = () -> {
        if (pendingLpBand >= 0 && pendingLpBand < bandCount && !locked) {
            lpTriggered = true;
            // Restore value prior to accidental down-jump before opening precision dialog
            gains[pendingLpBand] = preLpDb;
            if (listener != null) {
                listener.onBandChanging(pendingLpBand, preLpDb);
                String[] labels = activeLabels();
                String fLbl = labels[pendingLpBand];
                fLbl = fLbl.endsWith("k") ? (fLbl + "Hz") : (fLbl + " Hz");
                UiStyle.hapticTick(this, getContext());
                listener.onBandLongPress(pendingLpBand, fLbl, preLpDb);
            }
            draggingBand = -1;
            invalidate();
        }
    };

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint zeroPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hudBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hudTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curveLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curveGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curveFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path curvePath = new Path();
    private final Path fillPath = new Path();
    private final RectF rectF = new RectF();
    private static final float[] DB_MARKS = {18f, 9f, 0f, -9f, -18f};
    private final float[] curveXs = new float[15];
    private final float[] curveYs = new float[15];
    private int cachedCurveH = -1;
    private int cachedCurveCol = 0;

    public EqDeckView(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        gridPaint.setColor(0x16FFFFFF);
        gridPaint.setStrokeWidth(UiStyle.dpf(context, 1f));

        zeroPaint.setColor(0x38FFFFFF);
        zeroPaint.setStrokeWidth(UiStyle.dpf(context, 1.4f));

        trackPaint.setColor(0xFF1A202E);
        trackPaint.setStyle(Paint.Style.FILL);

        fillPaint.setStyle(Paint.Style.FILL);
        glowPaint.setStyle(Paint.Style.FILL);

        thumbPaint.setStyle(Paint.Style.FILL);
        thumbBorderPaint.setStyle(Paint.Style.STROKE);
        thumbBorderPaint.setStrokeWidth(UiStyle.dpf(context, 1.4f));

        labelPaint.setColor(UiStyle.TEXT_SECONDARY);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setFakeBoldText(true);

        valPaint.setColor(UiStyle.TEXT_PRIMARY);
        valPaint.setTextAlign(Paint.Align.CENTER);

        hudBgPaint.setStyle(Paint.Style.FILL);
        hudTextPaint.setTextSize(UiStyle.dpf(context, 11.5f));
        hudTextPaint.setTextAlign(Paint.Align.CENTER);
        hudTextPaint.setFakeBoldText(true);

        curveLinePaint.setStyle(Paint.Style.STROKE);
        curveLinePaint.setStrokeWidth(UiStyle.dpf(context, 2.8f));
        curveLinePaint.setStrokeCap(Paint.Cap.ROUND);
        curveLinePaint.setStrokeJoin(Paint.Join.ROUND);

        curveGlowPaint.setStyle(Paint.Style.STROKE);
        curveGlowPaint.setStrokeWidth(UiStyle.dpf(context, 9f));
        curveGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        curveGlowPaint.setStrokeJoin(Paint.Join.ROUND);

        curveFillPaint.setStyle(Paint.Style.FILL);
    }

    public void setListener(Listener l) { this.listener = l; }

    public void setState(float[] bands10, float[] bands15, int mode, boolean carSub,
                         boolean curve, boolean brush, boolean locked,
                         boolean eqActive, int accentColor, boolean animate) {
        int newCount = (mode == EqStore.BANDS_15) ? 15 : (mode == EqStore.BANDS_10 ? 10 : 5);
        float[] nextTarget;
        if (mode == EqStore.BANDS_15) nextTarget = Arrays.copyOf(bands15, 15);
        else if (mode == EqStore.BANDS_10) nextTarget = Arrays.copyOf(bands10, 10);
        else nextTarget = EqStore.to5Bands(bands10);

        boolean sameCount = (this.bandCount == newCount) && (this.gains.length == newCount);

        this.bandMode = mode;
        this.bandCount = newCount;
        this.carSubMode = carSub;
        this.curveMode = curve;
        this.brushMode = brush;
        this.locked = locked;
        this.eqActive = eqActive;
        this.accentColor = accentColor;

        if (morphAnim != null) {
            morphAnim.cancel();
            morphAnim = null;
        }

        if (animate && sameCount && draggingBand < 0) {
            animStart = Arrays.copyOf(this.gains, newCount);
            animTarget = Arrays.copyOf(nextTarget, newCount);
            boolean diff = false;
            for (int i = 0; i < newCount; i++) {
                if (Math.abs(animStart[i] - animTarget[i]) > 0.08f) { diff = true; break; }
            }
            if (diff) {
                morphAnim = ValueAnimator.ofFloat(0f, 1f);
                morphAnim.setDuration(240);
                morphAnim.setInterpolator(new DecelerateInterpolator(2.0f));
                morphAnim.addUpdateListener(a -> {
                    float t = (float) a.getAnimatedValue();
                    for (int i = 0; i < newCount; i++) {
                        gains[i] = animStart[i] + (animTarget[i] - animStart[i]) * t;
                    }
                    updateA11y();
                    invalidate();
                });
                morphAnim.start();
                updateA11y();
                return;
            }
        }
        this.gains = nextTarget;
        updateA11y();
        invalidate();
    }

    /**
     * TalkBack summary of the deck (audit P3-1). Each band is also exposed as its own virtual
     * node by {@link BandNodeProvider}; this description stays as the host summary for switch
     * access and for services that do not explore virtual children.
     */
    private void updateA11y() {
        if (bandCount <= 0 || gains.length == 0) {
            setContentDescription(eqActive ? "Equalizer deck" : "Equalizer deck, engine off");
            return;
        }
        int peak = 0;
        for (int i = 0; i < bandCount && i < gains.length; i++) {
            if (Math.abs(gains[i]) > Math.abs(gains[peak])) peak = i;
        }
        if (peak >= gains.length) peak = 0;
        String[] labels = activeLabels();
        String band = peak < labels.length ? labels[peak] : "1k";
        float db = gains[peak];
        String dir = db > 0.05f ? "boosted" : (db < -0.05f ? "cut" : "flat");
        setContentDescription(eqActive
                ? ("Equalizer deck, " + bandCount + " bands, " + band + " " + dir + " "
                        + String.format(Locale.US, "%.1f", Math.abs(db)) + " decibels")
                : ("Equalizer deck, " + bandCount + " bands, engine off"));
    }

    private float topY() { return UiStyle.dpf(getContext(), 32f); }
    private float bottomY() { return getHeight() - UiStyle.dpf(getContext(), 30f); }
    private float leftX() { return UiStyle.dpf(getContext(), 28f); }
    private float rightX() { return getWidth() - UiStyle.dpf(getContext(), 10f); }

    private float bandX(int idx) {
        float lx = leftX();
        float rx = rightX();
        float step = (rx - lx) / bandCount;
        return lx + step * (idx + 0.5f);
    }

    private float dbToY(float db) {
        float t = topY();
        float b = bottomY();
        float norm = (EqStore.MAX_GAIN_DB - db) / (2f * EqStore.MAX_GAIN_DB);
        return t + norm * (b - t);
    }

    private float yToDb(float y) {
        float t = topY();
        float b = bottomY();
        float norm = EqStore.clamp((y - t) / Math.max(1f, b - t), 0f, 1f);
        float db = EqStore.MAX_GAIN_DB - norm * (2f * EqStore.MAX_GAIN_DB);
        if (Math.abs(db) < 0.45f) db = 0f;
        return Math.round(db * 2f) / 2f;
    }

    private int xToBand(float x) {
        float lx = leftX();
        float rx = rightX();
        float step = (rx - lx) / bandCount;
        int idx = (int) ((x - lx) / Math.max(1f, step));
        return Math.max(0, Math.min(bandCount - 1, idx));
    }

    private String[] activeLabels() {
        if (bandCount == 15) return EqStore.PRO15_LABELS;
        if (bandCount == 10) return carSubMode ? EqStore.SUB_LABELS_10 : EqStore.ISO_LABELS_10;
        return carSubMode ? EqStore.SUB_LABELS_5 : EqStore.ISO_LABELS_5;
    }

    // ---------------------------------------------------------------------
    // Per-band virtual nodes (audit P3-1)
    // ---------------------------------------------------------------------

    @Override
    public AccessibilityNodeProvider getAccessibilityNodeProvider() {
        if (a11yProvider == null) a11yProvider = new BandNodeProvider();
        return a11yProvider;
    }

    @Override
    protected boolean dispatchHoverEvent(MotionEvent event) {
        AccessibilityManager am = (AccessibilityManager) getContext()
                .getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (am == null || !am.isEnabled() || !am.isTouchExplorationEnabled()) {
            return super.dispatchHoverEvent(event);
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_HOVER_ENTER || action == MotionEvent.ACTION_HOVER_MOVE) {
            int band = hitTestBand(event.getX(), event.getY());
            if (band != hoveredBand) {
                int prev = hoveredBand;
                hoveredBand = band;
                if (band >= 0) {
                    sendBandEvent(band, AccessibilityEvent.TYPE_VIEW_HOVER_ENTER);
                }
                if (prev >= 0) {
                    sendBandEvent(prev, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT);
                }
            }
            return band >= 0 || super.dispatchHoverEvent(event);
        } else if (action == MotionEvent.ACTION_HOVER_EXIT) {
            if (hoveredBand >= 0) {
                int prev = hoveredBand;
                hoveredBand = -1;
                sendBandEvent(prev, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT);
                return true;
            }
        }
        return super.dispatchHoverEvent(event);
    }

    private int hitTestBand(float x, float y) {
        if (bandCount <= 0 || getWidth() <= 0 || getHeight() <= 0) return -1;
        if (x < leftX() || x > rightX() || y < 0f || y > getHeight()) return -1;
        return xToBand(x);
    }

    @SuppressWarnings("deprecation")
    private AccessibilityNodeInfo obtainNode(int virtualViewId) {
        if (Build.VERSION.SDK_INT >= 30) {
            return virtualViewId == AccessibilityNodeProvider.HOST_VIEW_ID
                    ? new AccessibilityNodeInfo(EqDeckView.this)
                    : new AccessibilityNodeInfo(EqDeckView.this, virtualViewId);
        }
        return virtualViewId == AccessibilityNodeProvider.HOST_VIEW_ID
                ? AccessibilityNodeInfo.obtain(EqDeckView.this)
                : AccessibilityNodeInfo.obtain(EqDeckView.this, virtualViewId);
    }

    @SuppressWarnings("deprecation")
    private static AccessibilityNodeInfo.RangeInfo makeBandRange(float current) {
        if (Build.VERSION.SDK_INT >= 30) {
            return new AccessibilityNodeInfo.RangeInfo(
                    AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT,
                    -EqStore.MAX_GAIN_DB, EqStore.MAX_GAIN_DB, current);
        }
        return AccessibilityNodeInfo.RangeInfo.obtain(
                AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT,
                -EqStore.MAX_GAIN_DB, EqStore.MAX_GAIN_DB, current);
    }

    /**
     * Exposes each canvas-drawn band as its own node so TalkBack can focus and change it. The
     * provider reports {@code SeekBar} semantics with a -18..+18 dB float range, one scroll step
     * per 0.5 dB, and applies each change through the same listener a drag uses (so undo, preset
     * dirty state and the DSP all behave identically).
     */
    private final class BandNodeProvider extends AccessibilityNodeProvider {
        @Override
        @SuppressWarnings("deprecation")
        public AccessibilityNodeInfo createAccessibilityNodeInfo(int virtualViewId) {
            if (virtualViewId == HOST_VIEW_ID) {
                AccessibilityNodeInfo host = obtainNode(HOST_VIEW_ID);
                onInitializeAccessibilityNodeInfo(host);
                for (int i = 0; i < bandCount; i++) {
                    host.addChild(EqDeckView.this, i);
                }
                return host;
            }
            if (virtualViewId < 0 || virtualViewId >= bandCount) return null;

            AccessibilityNodeInfo info = obtainNode(virtualViewId);
            info.setPackageName(getContext().getPackageName());
            info.setClassName("android.widget.SeekBar");
            info.setSource(EqDeckView.this, virtualViewId);
            info.setParent(EqDeckView.this);
            info.setText(bandLabel(virtualViewId));
            info.setContentDescription(bandA11yText(virtualViewId));
            info.setEnabled(!locked);
            info.setFocusable(true);
            info.setVisibleToUser(true);
            info.setScrollable(!locked);
            boolean focused = (a11yFocusedBand == virtualViewId);
            info.setAccessibilityFocused(focused);
            info.addAction(focused
                    ? AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS
                    : AccessibilityNodeInfo.AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS);
            float gain = virtualViewId < gains.length ? gains[virtualViewId] : 0f;
            info.setRangeInfo(makeBandRange(gain));
            if (Build.VERSION.SDK_INT >= 30) {
                info.setStateDescription(bandGainText(gain));
            }
            Rect bounds = bandBounds(virtualViewId);
            info.setBoundsInParent(bounds);
            Rect screen = new Rect(bounds);
            int[] location = new int[2];
            getLocationOnScreen(location);
            screen.offset(location[0], location[1]);
            info.setBoundsInScreen(screen);
            if (!locked) {
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS);
            }
            return info;
        }

        @Override
        public boolean performAction(int virtualViewId, int action, Bundle arguments) {
            if (virtualViewId == HOST_VIEW_ID) {
                return performAccessibilityAction(action, arguments);
            }
            if (virtualViewId < 0 || virtualViewId >= bandCount) return false;

            if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) {
                if (a11yFocusedBand != virtualViewId) {
                    int previous = a11yFocusedBand;
                    a11yFocusedBand = virtualViewId;
                    if (previous >= 0) {
                        sendBandEvent(previous, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED);
                    }
                    sendBandEvent(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED);
                    invalidate();
                }
                return true;
            }
            if (action == AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS) {
                if (a11yFocusedBand == virtualViewId) {
                    a11yFocusedBand = -1;
                    sendBandEvent(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED);
                    invalidate();
                }
                return true;
            }
            if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) {
                return nudgeBand(virtualViewId, 0.5f);
            }
            if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
                return nudgeBand(virtualViewId, -0.5f);
            }
            if (action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId()
                    && !locked && arguments != null
                    && arguments.containsKey(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)) {
                float target = arguments.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE);
                return setBandViaA11y(virtualViewId, target);
            }
            return false;
        }
    }

    private Rect bandBounds(int idx) {
        Rect r = new Rect();
        if (getWidth() <= 0 || getHeight() <= 0 || bandCount <= 0) return r;
        float x = bandX(idx);
        float half = Math.max(UiStyle.dpf(getContext(), 14f),
                (rightX() - leftX()) / bandCount * 0.5f);
        r.set((int) Math.max(0f, x - half), (int) topY(),
                (int) Math.min((float) getWidth(), x + half), (int) bottomY());
        return r;
    }

    private String bandLabel(int idx) {
        String[] labels = activeLabels();
        if (idx < 0 || idx >= labels.length) return "Band";
        String label = labels[idx];
        return label.endsWith("k") ? (label + "Hz") : (label + " Hz");
    }

    private static String bandGainText(float db) {
        return Math.abs(db) < 0.05f
                ? "flat"
                : String.format(Locale.US, "%+.1f decibels", db);
    }

    private String bandA11yText(int idx) {
        float db = (idx >= 0 && idx < gains.length) ? gains[idx] : 0f;
        return bandLabel(idx) + ", " + bandGainText(db) + (locked ? ", locked" : ", adjustable");
    }

    private boolean nudgeBand(int idx, float delta) {
        if (locked || idx < 0 || idx >= bandCount || idx >= gains.length) return false;
        return setBandViaA11y(idx, gains[idx] + delta);
    }

    private boolean setBandViaA11y(int idx, float targetDb) {
        if (locked || idx < 0 || idx >= bandCount || idx >= gains.length) return false;
        float next = EqStore.clamp(Math.round(targetDb * 2f) / 2f,
                -EqStore.MAX_GAIN_DB, EqStore.MAX_GAIN_DB);
        if (Math.abs(next - gains[idx]) < 0.01f) return false;
        gains[idx] = next;
        if (listener != null) {
            listener.onBandChanging(idx, next);
            listener.onBandChangeFinished();
        }
        updateA11y();
        invalidate();
        sendBandEvent(idx, AccessibilityEvent.TYPE_VIEW_SCROLLED);
        sendBandEvent(idx, AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
        return true;
    }

    @SuppressWarnings("deprecation")
    private void sendBandEvent(int idx, int eventType) {
        AccessibilityManager am = (AccessibilityManager) getContext()
                .getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (am == null || !am.isEnabled() || idx < 0 || idx >= bandCount) return;
        AccessibilityEvent event = Build.VERSION.SDK_INT >= 30
                ? new AccessibilityEvent(eventType)
                : AccessibilityEvent.obtain(eventType);
        event.setPackageName(getContext().getPackageName());
        event.setClassName("android.widget.SeekBar");
        event.setSource(this, idx);
        event.setContentDescription(bandA11yText(idx));
        event.getText().add(bandA11yText(idx));
        ViewParent parent = getParent();
        if (parent != null) parent.requestSendAccessibilityEvent(this, event);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getWidth() <= 0 || getHeight() <= 0) return;

        float t = topY();
        float b = bottomY();
        float lx = leftX();
        float rx = rightX();
        int col = eqActive ? accentColor : 0xFF475569;

        labelPaint.setTextSize(UiStyle.dpf(getContext(), bandCount == 15 ? 9.4f : 10.2f));
        valPaint.setTextSize(UiStyle.dpf(getContext(), bandCount == 15 ? 8.8f : 9.4f));

        valPaint.setTextAlign(Paint.Align.RIGHT);
        valPaint.setColor(UiStyle.TEXT_MUTED);
        for (float m : DB_MARKS) {
            float y = dbToY(m);
            canvas.drawLine(lx, y, rx, y, m == 0f ? zeroPaint : gridPaint);
            String txt = (m > 0 ? "+" : "") + (int) m;
            canvas.drawText(txt, lx - UiStyle.dpf(getContext(), 4f), y + UiStyle.dpf(getContext(), 3f), valPaint);
        }
        valPaint.setTextAlign(Paint.Align.CENTER);

        if (curveMode) drawCurve(canvas, t, b, col);
        else drawSliders(canvas, t, b, col);

        String[] labels = activeLabels();
        for (int i = 0; i < bandCount; i++) {
            float x = bandX(i);
            labelPaint.setColor(i == draggingBand ? col : UiStyle.TEXT_SECONDARY);
            float labelY = bandCount == 15
                    ? (getHeight() - UiStyle.dpf(getContext(), (i & 1) == 0 ? 15f : 4.5f))
                    : (getHeight() - UiStyle.dpf(getContext(), 8f));
            canvas.drawText(labels[i], x, labelY, labelPaint);
        }

        if (draggingBand >= 0 && draggingBand < bandCount) {
            String fLabel = labels[draggingBand];
            fLabel = fLabel.endsWith("k") ? (fLabel + "Hz") : (fLabel + " Hz");
            String hudTxt = String.format(Locale.US, "%s  •  %+.1f dB", fLabel, gains[draggingBand]);
            float tw = hudTextPaint.measureText(hudTxt) + UiStyle.dpf(getContext(), 22f);
            float th = UiStyle.dpf(getContext(), 22f);
            float cx = Math.max(lx + tw * 0.5f, Math.min(rx - tw * 0.5f, bandX(draggingBand)));
            float top = UiStyle.dpf(getContext(), 2f);
            rectF.set(cx - tw * 0.5f, top, cx + tw * 0.5f, top + th);
            hudBgPaint.setColor(0xEE0B0E16);
            canvas.drawRoundRect(rectF, th * 0.5f, th * 0.5f, hudBgPaint);
            thumbBorderPaint.setColor(col);
            canvas.drawRoundRect(rectF, th * 0.5f, th * 0.5f, thumbBorderPaint);
            hudTextPaint.setColor(col);
            canvas.drawText(hudTxt, cx, top + th * 0.70f, hudTextPaint);
        }
    }

    private void drawSliders(Canvas canvas, float t, float b, int col) {
        float zeroY = dbToY(0f);
        float trackW = UiStyle.dpf(getContext(), bandCount == 15 ? 4.0f : (bandCount == 10 ? 5.5f : 8f));
        float thumbW = UiStyle.dpf(getContext(), bandCount == 15 ? 13f : (bandCount == 10 ? 18f : 28f));
        float thumbH = UiStyle.dpf(getContext(), bandCount == 15 ? 10.5f : 12f);
        float r = trackW * 0.5f;

        for (int i = 0; i < bandCount; i++) {
            float x = bandX(i);
            float y = dbToY(gains[i]);
            boolean active = (i == draggingBand);

            rectF.set(x - trackW * 0.5f, t, x + trackW * 0.5f, b);
            canvas.drawRoundRect(rectF, r, r, trackPaint);

            float fy1 = Math.min(zeroY, y);
            float fy2 = Math.max(zeroY, y);
            if (fy2 - fy1 > 1f) {
                glowPaint.setColor(EqStore.withAlpha(col, active ? 75 : 42));
                rectF.set(x - trackW, fy1, x + trackW, fy2);
                canvas.drawRoundRect(rectF, trackW, trackW, glowPaint);

                fillPaint.setColor(col);
                rectF.set(x - trackW * 0.5f, fy1, x + trackW * 0.5f, fy2);
                canvas.drawRoundRect(rectF, r, r, fillPaint);
            }

            thumbPaint.setColor(active ? 0xFF283144 : 0xFF1B2230);
            thumbBorderPaint.setColor(active ? 0xFFFFFFFF : EqStore.withAlpha(col, 220));
            rectF.set(x - thumbW * 0.5f, y - thumbH * 0.5f, x + thumbW * 0.5f, y + thumbH * 0.5f);
            canvas.drawRoundRect(rectF, UiStyle.dpf(getContext(), 3.5f), UiStyle.dpf(getContext(), 3.5f), thumbPaint);
            canvas.drawRoundRect(rectF, UiStyle.dpf(getContext(), 3.5f), UiStyle.dpf(getContext(), 3.5f), thumbBorderPaint);

            canvas.drawLine(x - thumbW * 0.25f, y, x + thumbW * 0.25f, y, thumbBorderPaint);

            if (draggingBand < 0) {
                valPaint.setColor(Math.abs(gains[i]) > 0.05f ? UiStyle.TEXT_PRIMARY : UiStyle.TEXT_MUTED);
                float vy = bandCount == 15
                        ? UiStyle.dpf(getContext(), (i & 1) == 0 ? 13f : 23f)
                        : UiStyle.dpf(getContext(), 17f);
                canvas.drawText(formatCompactDb(gains[i]), x, vy, valPaint);
            }
        }
    }

    private void drawCurve(Canvas canvas, float t, float b, int col) {
        float zeroY = dbToY(0f);
        for (int i = 0; i < bandCount; i++) {
            curveXs[i] = bandX(i);
            curveYs[i] = dbToY(gains[i]);
        }

        for (int i = 0; i < bandCount; i++) canvas.drawLine(curveXs[i], t, curveXs[i], b, gridPaint);

        curvePath.reset();
        curvePath.moveTo(curveXs[0], curveYs[0]);
        for (int i = 0; i < bandCount - 1; i++) {
            float x0 = curveXs[Math.max(0, i - 1)], y0 = curveYs[Math.max(0, i - 1)];
            float x1 = curveXs[i], y1 = curveYs[i];
            float x2 = curveXs[i + 1], y2 = curveYs[i + 1];
            float x3 = curveXs[Math.min(bandCount - 1, i + 2)], y3 = curveYs[Math.min(bandCount - 1, i + 2)];
            float cp1x = x1 + (x2 - x0) / 6f;
            float cp1y = EqStore.clamp(y1 + (y2 - y0) / 6f, t, b);
            float cp2x = x2 - (x3 - x1) / 6f;
            float cp2y = EqStore.clamp(y2 - (y3 - y1) / 6f, t, b);
            curvePath.cubicTo(cp1x, cp1y, cp2x, cp2y, x2, y2);
        }

        fillPath.set(curvePath);
        fillPath.lineTo(curveXs[bandCount - 1], zeroY);
        fillPath.lineTo(curveXs[0], zeroY);
        fillPath.close();
        if (cachedCurveH != getHeight() || cachedCurveCol != col) {
            cachedCurveH = getHeight();
            cachedCurveCol = col;
            curveFillPaint.setShader(new LinearGradient(
                    0, t, 0, b,
                    EqStore.withAlpha(col, 90),
                    EqStore.withAlpha(col, 18),
                    Shader.TileMode.CLAMP));
        }
        canvas.drawPath(fillPath, curveFillPaint);

        curveGlowPaint.setColor(EqStore.withAlpha(col, 72));
        canvas.drawPath(curvePath, curveGlowPaint);
        curveLinePaint.setColor(col);
        canvas.drawPath(curvePath, curveLinePaint);

        float nodeR = UiStyle.dpf(getContext(), bandCount == 15 ? 4.8f : (bandCount == 10 ? 6f : 8f));
        for (int i = 0; i < bandCount; i++) {
            boolean active = (i == draggingBand);
            glowPaint.setColor(EqStore.withAlpha(col, active ? 130 : 60));
            canvas.drawCircle(curveXs[i], curveYs[i], nodeR * (active ? 2.1f : 1.55f), glowPaint);

            thumbPaint.setColor(active ? 0xFFFFFFFF : 0xFF0A0D14);
            canvas.drawCircle(curveXs[i], curveYs[i], nodeR, thumbPaint);
            thumbBorderPaint.setColor(col);
            canvas.drawCircle(curveXs[i], curveYs[i], nodeR, thumbBorderPaint);

            if (draggingBand < 0) {
                valPaint.setColor(Math.abs(gains[i]) > 0.05f ? UiStyle.TEXT_PRIMARY : UiStyle.TEXT_MUTED);
                float vy = bandCount == 15
                        ? UiStyle.dpf(getContext(), (i & 1) == 0 ? 13f : 23f)
                        : UiStyle.dpf(getContext(), 17f);
                canvas.drawText(formatCompactDb(gains[i]), curveXs[i], vy, valPaint);
            }
        }
    }

    private String formatCompactDb(float g) {
        float abs = Math.abs(g);
        if (abs < 0.05f) return "0";
        String sign = g > 0f ? "+" : "";
        // Cheaper than String.format: this runs for up to 15 labels on every draw frame.
        if (abs < 0.95f) return sign + (Math.round(g * 10f) / 10f);
        return sign + Math.round(g);
    }

    @Override
    protected void onDetachedFromWindow() {
        lpHandler.removeCallbacks(lpRunnable);
        if (morphAnim != null) { morphAnim.cancel(); morphAnim = null; }
        super.onDetachedFromWindow();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (locked) return false;
        int action = e.getActionMasked();
        float slop = UiStyle.dpf(getContext(), 8f);

        if (action == MotionEvent.ACTION_DOWN) {
            if (morphAnim != null) { morphAnim.cancel(); morphAnim = null; }
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            lpHandler.removeCallbacks(lpRunnable);
            lpTriggered = false;
            downX = e.getX();
            downY = e.getY();

            int idx = xToBand(e.getX());
            long now = System.currentTimeMillis();
            if (idx == lastTappedBand && (now - lastTapMs) < 320) {
                lastTappedBand = -1;
                draggingBand = -1;
                pendingLpBand = -1;
                if (Math.abs(gains[idx]) < 0.01f) {
                    return true;
                }
                gains[idx] = 0f;
                updateA11y();
                UiStyle.hapticTick(this, getContext());
                if (listener != null) {
                    listener.onBandChanging(idx, 0f);
                    listener.onBandChangeFinished();
                }
                invalidate();
                return true;
            }
            lastTappedBand = idx;
            lastTapMs = now;
            draggingBand = idx;
            bandMutatedInDrag = false;
            pendingLpBand = idx;
            preLpDb = gains[idx];
            lastBrushBand = idx;
            lastBrushDb = yToDb(e.getY());
            lastHapticStep = Math.round(gains[idx]);
            lpHandler.postDelayed(lpRunnable, 480);
            // If user taps directly on the existing thumb/node (e.g. to long-press for 0.1dB fine tune),
            // avoid jumping audio until they actually drag past touch slop!
            if (Math.abs(e.getY() - dbToY(gains[idx])) > UiStyle.dpf(getContext(), 22f)) {
                applyDrag(idx, lastBrushDb);
            } else {
                invalidate();
            }
            return true;
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (lpTriggered) return true;
            if (pendingLpBand >= 0) {
                if (Math.hypot(e.getX() - downX, e.getY() - downY) <= slop) {
                    return true; // Keep holding steady for 0.1 dB long-press without jitter-jumping!
                }
                lpHandler.removeCallbacks(lpRunnable);
                pendingLpBand = -1;
            }
            float newDb = yToDb(e.getY());
            if (brushMode) {
                int idx = xToBand(e.getX());
                if (lastBrushBand >= 0 && Math.abs(idx - lastBrushBand) > 1) {
                    int step = idx > lastBrushBand ? 1 : -1;
                    int span = Math.abs(idx - lastBrushBand);
                    for (int k = 1; k <= span; k++) {
                        int bIdx = lastBrushBand + k * step;
                        float frac = (float) k / span;
                        float interp = Math.round((lastBrushDb + (newDb - lastBrushDb) * frac) * 2f) / 2f;
                        applyDrag(bIdx, interp);
                    }
                } else {
                    applyDrag(idx, newDb);
                }
                draggingBand = idx;
                lastBrushBand = idx;
                lastBrushDb = newDb;
            } else if (draggingBand >= 0 && draggingBand < bandCount) {
                applyDrag(draggingBand, newDb);
            }
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            lpHandler.removeCallbacks(lpRunnable);
            pendingLpBand = -1;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            if (!lpTriggered && bandMutatedInDrag && draggingBand >= 0 && listener != null) {
                listener.onBandChangeFinished();
            }
            bandMutatedInDrag = false;
            draggingBand = -1;
            lastBrushBand = -1;
            invalidate();
            return true;
        }
        return super.onTouchEvent(e);
    }

    private void applyDrag(int idx, float newDb) {
        if (idx < 0 || idx >= bandCount) return;
        if (Math.abs(gains[idx] - newDb) < 0.01f) {
            invalidate();
            return;
        }
        bandMutatedInDrag = true;
        boolean crossedZero = (gains[idx] != 0f && newDb == 0f);
        gains[idx] = newDb;
        int step = Math.round(newDb / 3f);
        if (crossedZero || step != lastHapticStep) {
            lastHapticStep = step;
            UiStyle.hapticTick(this, getContext());
        }
        if (listener != null) listener.onBandChanging(idx, newDb);
        updateA11y();
        invalidate();
    }
}
