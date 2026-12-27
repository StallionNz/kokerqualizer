package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import java.util.Arrays;

public class VisualizerView extends View {
    private static final int PARTICLE_COUNT = 64;
    private static final int SHOCK_COUNT = 5;
    private static final float[] BAR_GRAD_STOPS = {0f, 0.35f, 0.70f, 1f};
    private static final float[] RIBBON_SPEEDS = {1.5f, 1.0f, 0.65f};

    // 8 curated 4-color neon palettes for ∞ Infinite procedural visuals
    private static final int[][] PALETTES = {
            {0xFF00E676, 0xFF00E5FF, 0xFFB388FF, 0xFFFF2E93}, // Neon
            {0xFFFF007F, 0xFF00F0FF, 0xFF7B2FFF, 0xFFFFE600}, // Cyber
            {0xFF00FFA3, 0xFF00D4FF, 0xFF70FF00, 0xFF9D4EDD}, // Aurora
            {0xFFFF6D00, 0xFFFFD600, 0xFFFF1744, 0xFFFFAB40}, // Solar
            {0xFF00B0FF, 0xFF1DE9B6, 0xFF40C4FF, 0xFF536DFE}, // Ocean
            {0xFFFF1744, 0xFFFF9100, 0xFFFFEA00, 0xFFFF4081}, // Ember
            {0xFF00E5FF, 0xFF76FF03, 0xFFFFEA00, 0xFFD500F9}, // Prism
            {0xFFFFD54F, 0xFFFFB300, 0xFFFFF176, 0xFFFF6E40}  // Gold
    };

    private volatile int mode = EqStore.VIZ_BARS;
    private int accentColor = UiStyle.ACCENT_GREEN;
    private boolean eqActive = true;
    private volatile int decaySpeed = 1;           // #13 0=Slow, 1=Med, 2=Fast
    private boolean gradientBars = false;          // #14 multi-color neon gradient
    private boolean showEqOverlay = true;          // #11 FabFilter-style EQ curve overlay
    private float[] eqOverlayGains = null;
    private int vizSeed = 1337;
    private int vizPalette = EqStore.VIZ_PAL_ACCENT;
    private int glowIntensity = 1;                 // 0=Subtle, 1=Normal, 2=Hyper
    private volatile int particleDensity = 1;      // 0=Light (18), 1=Normal (36), 2=Dense (64)

    // Cached 4-color palette refreshed only when palette/accent changes (zero per-frame allocations)
    private int[] activePal = EqStore.vizPaletteColors(EqStore.VIZ_PAL_ACCENT, UiStyle.ACCENT_GREEN);
    private final int[] barGradColors = new int[4];
    private final int[] ribbonCols = new int[3];
    private final float[] ribbonEnergies = new float[3];

    // Capture-thread audio buffers guarded by audioLock, copied into UI draw buffers at onDraw start
    private final Object audioLock = new Object();
    private final float[] bars = new float[24];
    private final float[] peaks = new float[24];
    private final float[] wave = new float[64];
    private float vuL = 0f;
    private float vuR = 0f;
    private float peakVuL = 0f;
    private float peakVuR = 0f;
    private float smoothBass = 0f;
    private float smoothMid = 0f;
    private float smoothHigh = 0f;
    private float animPhase = 0f;
    private volatile long lastClipMs = 0L;

    // Pre-allocated particle & shockwave state (capture-thread side)
    private final float[] ptX = new float[PARTICLE_COUNT];
    private final float[] ptY = new float[PARTICLE_COUNT];
    private final float[] ptVx = new float[PARTICLE_COUNT];
    private final float[] ptVy = new float[PARTICLE_COUNT];
    private final float[] ptLife = new float[PARTICLE_COUNT];
    private final float[] ptSize = new float[PARTICLE_COUNT];
    private final int[] ptColorIdx = new int[PARTICLE_COUNT];
    private final float[] shockRad = new float[SHOCK_COUNT];
    private final float[] shockAlpha = new float[SHOCK_COUNT];
    private int shockCursor = 0;
    private float prevBassForHit = 0f;
    private int prngState = 0x51A7F3C1;

    // UI-thread snapshot buffers (eliminates cross-thread tearing without holding audioLock during draw)
    private final float[] drawBars = new float[24];
    private final float[] drawPeaks = new float[24];
    private final float[] drawWave = new float[64];
    private final float[] drawPtX = new float[PARTICLE_COUNT];
    private final float[] drawPtY = new float[PARTICLE_COUNT];
    private final float[] drawPtLife = new float[PARTICLE_COUNT];
    private final float[] drawPtSize = new float[PARTICLE_COUNT];
    private final int[] drawPtColorIdx = new int[PARTICLE_COUNT];
    private final float[] drawShockRad = new float[SHOCK_COUNT];
    private final float[] drawShockAlpha = new float[SHOCK_COUNT];
    private float drawVuL = 0f;
    private float drawVuR = 0f;
    private float drawPeakVuL = 0f;
    private float drawPeakVuR = 0f;
    private float drawBass = 0f;
    private float drawMid = 0f;
    private float drawHigh = 0f;
    private float drawPhase = 0f;

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint peakPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waveGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint overlayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint overlayGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ledPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shapePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path wavePath = new Path();
    private final Path overlayPath = new Path();
    private final Path auxPath = new Path();
    private final RectF rectF = new RectF();
    private int cachedBarH = -1;
    private int cachedBarW = -1;
    private int cachedBarCol = 0;
    private boolean cachedGrad = false;
    private int cachedPal = -1;
    private boolean cachedEqActive = true;
    private int cachedThemeGreen = 0;

    public VisualizerView(Context context) {
        super(context);
        // Decorative by default; interactive screens opt in via setInteractiveAccessibility().
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        gridPaint.setColor(0x18FFFFFF);
        gridPaint.setStrokeWidth(UiStyle.dpf(context, 0.8f));

        barPaint.setStyle(Paint.Style.FILL);
        glowPaint.setStyle(Paint.Style.FILL);
        peakPaint.setStyle(Paint.Style.FILL);

        wavePaint.setStyle(Paint.Style.STROKE);
        wavePaint.setStrokeWidth(UiStyle.dpf(context, 2.2f));
        wavePaint.setStrokeCap(Paint.Cap.ROUND);
        wavePaint.setStrokeJoin(Paint.Join.ROUND);

        waveGlowPaint.setStyle(Paint.Style.STROKE);
        waveGlowPaint.setStrokeWidth(UiStyle.dpf(context, 6.5f));
        waveGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        waveGlowPaint.setStrokeJoin(Paint.Join.ROUND);

        overlayPaint.setStyle(Paint.Style.STROKE);
        overlayPaint.setStrokeWidth(UiStyle.dpf(context, 1.8f));
        overlayPaint.setStrokeCap(Paint.Cap.ROUND);
        overlayPaint.setStrokeJoin(Paint.Join.ROUND);

        overlayGlowPaint.setStyle(Paint.Style.STROKE);
        overlayGlowPaint.setStrokeWidth(UiStyle.dpf(context, 5.2f));
        overlayGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        overlayGlowPaint.setStrokeJoin(Paint.Join.ROUND);

        shapePaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);

        textPaint.setTextSize(UiStyle.dpf(context, 10f));
        textPaint.setColor(UiStyle.TEXT_MUTED);
        textPaint.setFakeBoldText(true);

        initParticles();
    }

    /**
     * Opt this visualizer canvas into accessibility when tapping it performs a real action
     * (e.g. toggling HUD in Full-Screen Visualizer or tap-to-switch/remix on the Deck).
     */
    public void setInteractiveAccessibility(boolean interactive, CharSequence description) {
        if (interactive) {
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setFocusable(true);
            setClickable(true);
            setContentDescription(description);
        } else {
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setFocusable(false);
            setContentDescription(null);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private void refreshCachedPalette() {
        activePal = EqStore.vizPaletteColors(vizPalette, accentColor);
        cachedPal = -1;
    }

    private void initParticles() {
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            respawnParticle(i, true);
        }
    }

    private float nextRand01() {
        int x = prngState;
        x ^= (x << 13);
        x ^= (x >>> 17);
        x ^= (x << 5);
        prngState = x;
        return ((x & 0x7FFFFFFF) % 10000) / 10000f;
    }

    private void respawnParticle(int i, boolean randomY) {
        ptX[i] = 0.04f + nextRand01() * 0.92f;
        ptY[i] = randomY ? nextRand01() : (0.85f + nextRand01() * 0.18f);
        ptVx[i] = (nextRand01() - 0.5f) * 0.008f;
        ptVy[i] = -(0.006f + nextRand01() * 0.018f);
        ptLife[i] = randomY ? nextRand01() : 1.0f;
        ptSize[i] = 1.6f + nextRand01() * 3.6f;
        ptColorIdx[i] = i & 3;
    }

    public void setMode(int mode) {
        this.mode = Math.max(0, Math.min(EqStore.VIZ_MODE_COUNT - 1, mode));
        invalidate();
    }

    public void setVizSeed(int seed) {
        if (this.vizSeed != seed) {
            this.vizSeed = seed;
            invalidate();
        }
    }

    public void setPalette(int palette) {
        int clamped = Math.max(0, Math.min(EqStore.VIZ_PALETTE_COUNT - 1, palette));
        if (this.vizPalette != clamped) {
            this.vizPalette = clamped;
            refreshCachedPalette();
            invalidate();
        }
    }

    public void setGlowIntensity(int intensity) {
        int clamped = Math.max(0, Math.min(2, intensity));
        if (this.glowIntensity != clamped) {
            this.glowIntensity = clamped;
            float mul = glowScale();
            waveGlowPaint.setStrokeWidth(UiStyle.dpf(getContext(), 6.5f * mul));
            overlayGlowPaint.setStrokeWidth(UiStyle.dpf(getContext(), 5.2f * mul));
            invalidate();
        }
    }

    public void setParticleDensity(int density) {
        int clamped = Math.max(0, Math.min(2, density));
        if (this.particleDensity != clamped) {
            this.particleDensity = clamped;
            invalidate();
        }
    }

    private float glowScale() {
        return glowIntensity == 0 ? 0.55f : (glowIntensity == 2 ? 1.55f : 1.0f);
    }

    private int glowAlpha(int baseAlpha) {
        return Math.min(255, Math.max(8, Math.round(baseAlpha * glowScale())));
    }

    private int activeParticleCount() {
        int d = particleDensity;
        return d == 0 ? 18 : (d == 2 ? PARTICLE_COUNT : 36);
    }

    public void setAccentColor(int color) {
        if (this.accentColor != color) {
            this.accentColor = color;
            refreshCachedPalette();
            invalidate();
        }
    }

    public void setEqActive(boolean active) {
        if (this.eqActive != active) {
            this.eqActive = active;
            invalidate();
        }
    }

    public void setDecaySpeed(int speed) {
        this.decaySpeed = Math.max(0, Math.min(2, speed));
    }

    public void setGradientBars(boolean grad) {
        if (this.gradientBars != grad) {
            this.gradientBars = grad;
            cachedBarCol = 0;
            invalidate();
        }
    }

    public void setEqOverlayCurve(float[] gains, boolean show) {
        this.eqOverlayGains = gains != null ? Arrays.copyOf(gains, gains.length) : null;
        this.showEqOverlay = show;
        invalidate();
    }

    public void updateAudio(float[] newBars, float[] newWave, float l, float r, boolean clip) {
        int dec = decaySpeed;
        float peakStep = dec == 0 ? 0.007f : (dec == 2 ? 0.030f : 0.015f);
        float barFall = dec == 0 ? 0.88f : (dec == 2 ? 0.52f : 0.72f);
        int curMode = mode;
        boolean stepParticles = (curMode == EqStore.VIZ_PARTICLES || curMode == EqStore.VIZ_INFINITE);
        int pCount = activeParticleCount();

        synchronized (audioLock) {
            if (newBars != null) {
                int n = Math.min(bars.length, newBars.length);
                for (int i = 0; i < n; i++) {
                    float nb = newBars[i];
                    bars[i] = nb >= bars[i] ? nb : (bars[i] * barFall + nb * (1f - barFall));
                    if (bars[i] > peaks[i]) {
                        peaks[i] = bars[i];
                    } else {
                        peaks[i] = Math.max(0f, peaks[i] - peakStep);
                    }
                }
            }
            if (newWave != null) {
                System.arraycopy(newWave, 0, wave, 0, Math.min(wave.length, newWave.length));
            }

            float bSum = 0f, mSum = 0f, hSum = 0f;
            for (int i = 0; i < 5; i++) bSum += bars[i];
            for (int i = 5; i < 14; i++) mSum += bars[i];
            for (int i = 14; i < 24; i++) hSum += bars[i];
            float b = bSum / 5f;
            float m = mSum / 9f;
            float hi = hSum / 10f;
            smoothBass = smoothBass * 0.65f + b * 0.35f;
            smoothMid = smoothMid * 0.70f + m * 0.30f;
            smoothHigh = smoothHigh * 0.70f + hi * 0.30f;

            animPhase += 0.045f + smoothBass * 0.14f + smoothMid * 0.05f;
            if (animPhase > 6283f) animPhase -= 6283f;

            if (b > 0.38f && (b - prevBassForHit) > 0.10f) {
                shockRad[shockCursor] = 0.08f;
                shockAlpha[shockCursor] = Math.min(1f, 0.55f + b * 0.6f);
                shockCursor = (shockCursor + 1) % SHOCK_COUNT;
            }
            prevBassForHit = b;

            for (int i = 0; i < SHOCK_COUNT; i++) {
                if (shockAlpha[i] > 0.01f) {
                    shockRad[i] += 0.032f + smoothBass * 0.04f;
                    shockAlpha[i] *= 0.90f;
                    if (shockRad[i] > 1.35f) shockAlpha[i] = 0f;
                }
            }

            if (stepParticles) {
                float boost = 1f + smoothBass * 3.2f;
                for (int i = 0; i < pCount; i++) {
                    ptX[i] += ptVx[i] * boost;
                    ptY[i] += ptVy[i] * boost;
                    ptLife[i] -= 0.014f + smoothHigh * 0.012f;
                    if (ptLife[i] <= 0f || ptY[i] < -0.05f || ptX[i] < -0.05f || ptX[i] > 1.05f) {
                        respawnParticle(i, false);
                    }
                }
            }

            vuL = vuL * 0.45f + l * 0.55f;
            vuR = vuR * 0.45f + r * 0.55f;
            peakVuL = l > peakVuL ? l : Math.max(0f, peakVuL - peakStep * 0.85f);
            peakVuR = r > peakVuR ? r : Math.max(0f, peakVuR - peakStep * 0.85f);
        }
        if (clip) lastClipMs = SystemClock.uptimeMillis();
        postInvalidateOnAnimation();
    }

    public void clearData() {
        synchronized (audioLock) {
            Arrays.fill(bars, 0f);
            Arrays.fill(peaks, 0f);
            Arrays.fill(wave, 0f);
            Arrays.fill(shockAlpha, 0f);
            vuL = vuR = peakVuL = peakVuR = 0f;
            smoothBass = smoothMid = smoothHigh = 0f;
        }
        lastClipMs = 0L;
        postInvalidate();
    }

    private void snapshotAudioForDraw(int curMode) {
        boolean needParticles = (curMode == EqStore.VIZ_PARTICLES || curMode == EqStore.VIZ_INFINITE);
        int pCount = activeParticleCount();
        synchronized (audioLock) {
            System.arraycopy(bars, 0, drawBars, 0, bars.length);
            System.arraycopy(peaks, 0, drawPeaks, 0, peaks.length);
            System.arraycopy(wave, 0, drawWave, 0, wave.length);
            System.arraycopy(shockRad, 0, drawShockRad, 0, SHOCK_COUNT);
            System.arraycopy(shockAlpha, 0, drawShockAlpha, 0, SHOCK_COUNT);
            if (needParticles) {
                System.arraycopy(ptX, 0, drawPtX, 0, pCount);
                System.arraycopy(ptY, 0, drawPtY, 0, pCount);
                System.arraycopy(ptLife, 0, drawPtLife, 0, pCount);
                System.arraycopy(ptSize, 0, drawPtSize, 0, pCount);
                System.arraycopy(ptColorIdx, 0, drawPtColorIdx, 0, pCount);
            }
            drawVuL = vuL;
            drawVuR = vuR;
            drawPeakVuL = peakVuL;
            drawPeakVuR = peakVuR;
            drawBass = smoothBass;
            drawMid = smoothMid;
            drawHigh = smoothHigh;
            drawPhase = animPhase;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        int curMode = mode;
        snapshotAudioForDraw(curMode);

        float pad = UiStyle.dpf(getContext(), 8);
        int col = eqActive ? (vizPalette == EqStore.VIZ_PAL_ACCENT ? accentColor : activePal[0]) : 0xFF475569;

        // Subtle horizontal scope grid for classic linear modes
        if (curMode <= EqStore.VIZ_MIRROR || curMode == EqStore.VIZ_LED_MATRIX) {
            for (int i = 1; i <= 3; i++) {
                float y = pad + (h - pad * 2) * (i / 4f);
                canvas.drawLine(pad, y, w - pad, y, gridPaint);
            }
        }

        switch (curMode) {
            case EqStore.VIZ_BARS:
                drawBars(canvas, w, h, pad, col);
                if (showEqOverlay) drawEqOverlay(canvas, w, h, pad, col);
                break;
            case EqStore.VIZ_WAVE:
                drawWave(canvas, w, h, pad, col);
                break;
            case EqStore.VIZ_VU:
                drawVu(canvas, w, h, pad, col);
                break;
            case EqStore.VIZ_MIRROR:
                drawMirrorBars(canvas, w, h, pad, col);
                if (showEqOverlay) drawEqOverlay(canvas, w, h, pad, col);
                break;
            case EqStore.VIZ_ANALOG_VU:
                drawAnalogVu(canvas, w, h, pad, col);
                break;
            case EqStore.VIZ_BASS_RING:
                drawBassRing(canvas, w, h, pad, col);
                break;
            case EqStore.VIZ_LED_MATRIX:
                drawLedMatrix(canvas, w, h, pad, col);
                break;
            case EqStore.VIZ_RIBBON:
                drawRibbons(canvas, w, h, pad, col);
                break;
            case EqStore.VIZ_STARBURST:
                drawStarburst(canvas, w, h, pad, col);
                break;
            case EqStore.VIZ_PARTICLES:
                drawParticles(canvas, w, h, pad, col);
                break;
            case EqStore.VIZ_RADAR:
                drawRadar(canvas, w, h, pad, col);
                break;
            case EqStore.VIZ_PLASMA:
                drawPlasma(canvas, w, h, pad, col);
                break;
            case EqStore.VIZ_DNA:
                drawDnaHelix(canvas, w, h, pad, col);
                break;
            case EqStore.VIZ_INFINITE:
            default:
                drawInfinite(canvas, w, h, pad, col);
                break;
        }
    }

    private int bandColor(int idx, int total, int fallbackCol) {
        if (!eqActive) return 0xFF475569;
        if (!gradientBars && vizPalette == EqStore.VIZ_PAL_ACCENT) return fallbackCol;
        int[] p = (vizPalette != EqStore.VIZ_PAL_ACCENT) ? activePal : PALETTES[0];
        float f = total > 1 ? (float) idx / (total - 1) : 0f;
        if (f < 0.33f) return lerpColor(p[0], p[1], f / 0.33f);
        if (f < 0.67f) return lerpColor(p[1], p[2], (f - 0.33f) / 0.34f);
        return lerpColor(p[2], p[3], (f - 0.67f) / 0.33f);
    }

    private static int lerpColor(int c1, int c2, float t) {
        float f = Math.max(0f, Math.min(1f, t));
        int r = (int) (((c1 >> 16) & 0xFF) + (((c2 >> 16) & 0xFF) - ((c1 >> 16) & 0xFF)) * f);
        int g = (int) (((c1 >> 8) & 0xFF) + (((c2 >> 8) & 0xFF) - ((c1 >> 8) & 0xFF)) * f);
        int b = (int) ((c1 & 0xFF) + ((c2 & 0xFF) - (c1 & 0xFF)) * f);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private void ensureBarShader(float w, float bottom, float pad, int col) {
        int themeGreen = UiStyle.ACCENT_GREEN;
        if (cachedBarH == (int) bottom && cachedBarW == (int) w && cachedBarCol == col
                && cachedGrad == gradientBars && cachedPal == vizPalette
                && cachedEqActive == eqActive && cachedThemeGreen == themeGreen) return;
        cachedBarH = (int) bottom;
        cachedBarW = (int) w;
        cachedBarCol = col;
        cachedGrad = gradientBars;
        cachedPal = vizPalette;
        cachedEqActive = eqActive;
        cachedThemeGreen = themeGreen;
        if ((gradientBars || vizPalette != EqStore.VIZ_PAL_ACCENT) && eqActive) {
            if (vizPalette != EqStore.VIZ_PAL_ACCENT) {
                System.arraycopy(activePal, 0, barGradColors, 0, 4);
            } else {
                barGradColors[0] = themeGreen;
                barGradColors[1] = 0xFF00E5FF;
                barGradColors[2] = 0xFFB388FF;
                barGradColors[3] = 0xFFFF2E93;
            }
            barPaint.setShader(new LinearGradient(
                    pad, 0, Math.max(pad + 1f, w - pad), 0,
                    barGradColors,
                    BAR_GRAD_STOPS,
                    Shader.TileMode.CLAMP));
        } else {
            barPaint.setShader(new LinearGradient(
                    0, Math.max(pad + 1f, bottom), 0, pad,
                    EqStore.withAlpha(col, 95),
                    col,
                    Shader.TileMode.CLAMP));
        }
    }

    private void drawBars(Canvas canvas, float w, float h, float pad, int col) {
        int n = drawBars.length;
        float availW = Math.max(1f, w - pad * 2);
        float gap = UiStyle.dpf(getContext(), 3f);
        float bw = Math.max(2f, (availW - gap * (n - 1)) / n);
        float bottom = h - pad;
        float maxH = Math.max(1f, h - pad * 2.2f);
        float rad = UiStyle.dpf(getContext(), 2.5f);

        ensureBarShader(w, bottom, pad, col);
        glowPaint.setColor(EqStore.withAlpha(col, glowAlpha(42)));
        peakPaint.setColor(0xEEFFFFFF);

        for (int i = 0; i < n; i++) {
            float x = pad + i * (bw + gap);
            float bh = Math.max(UiStyle.dpf(getContext(), 2.5f), drawBars[i] * maxH);
            float top = bottom - bh;

            rectF.set(x - 1.5f, top - 2f, x + bw + 1.5f, bottom);
            canvas.drawRoundRect(rectF, rad, rad, glowPaint);

            rectF.set(x, top, x + bw, bottom);
            canvas.drawRoundRect(rectF, rad, rad, barPaint);

            if (drawPeaks[i] > 0.03f) {
                float py = bottom - drawPeaks[i] * maxH;
                rectF.set(x, py - UiStyle.dpf(getContext(), 2.4f), x + bw, py);
                canvas.drawRoundRect(rectF, 1.5f, 1.5f, peakPaint);
            }
        }
    }

    // #12 Symmetrical Mirror Spectrum Visualizer
    private void drawMirrorBars(Canvas canvas, float w, float h, float pad, int col) {
        int n = drawBars.length;
        float availW = Math.max(1f, w - pad * 2);
        float gap = UiStyle.dpf(getContext(), 3f);
        float bw = Math.max(2f, (availW - gap * (n - 1)) / n);
        float midY = h * 0.5f;
        float halfMax = Math.max(1f, (h - pad * 2.2f) * 0.5f);
        float rad = UiStyle.dpf(getContext(), 2.5f);

        ensureBarShader(w, h - pad, pad, col);
        glowPaint.setColor(EqStore.withAlpha(col, glowAlpha(44)));
        peakPaint.setColor(0xCCFFFFFF);

        for (int i = 0; i < n; i++) {
            float x = pad + i * (bw + gap);
            float halfH = Math.max(UiStyle.dpf(getContext(), 2.0f), drawBars[i] * halfMax);
            rectF.set(x - 1.2f, midY - halfH - 1.5f, x + bw + 1.2f, midY + halfH + 1.5f);
            canvas.drawRoundRect(rectF, rad, rad, glowPaint);

            rectF.set(x, midY - halfH, x + bw, midY + halfH);
            canvas.drawRoundRect(rectF, rad, rad, barPaint);

            if (drawPeaks[i] > 0.04f) {
                float py = drawPeaks[i] * halfMax;
                rectF.set(x, midY - py - 2f, x + bw, midY - py);
                canvas.drawRoundRect(rectF, 1f, 1f, peakPaint);
                rectF.set(x, midY + py, x + bw, midY + py + 2f);
                canvas.drawRoundRect(rectF, 1f, 1f, peakPaint);
            }
        }
    }

    // #11 FabFilter-Style Live EQ Response Curve Overlay
    private void drawEqOverlay(Canvas canvas, float w, float h, float pad, int col) {
        float[] g = eqOverlayGains;
        if (g == null || g.length < 2) return;
        int n = g.length;
        float availW = Math.max(1f, w - pad * 2);
        float midY = h * 0.5f;
        float halfH = Math.max(1f, (h - pad * 2.2f) * 0.45f);

        overlayPath.reset();
        for (int i = 0; i < n; i++) {
            float x = pad + (availW * i) / (n - 1);
            float norm = EqStore.clamp(g[i] / EqStore.MAX_GAIN_DB, -1f, 1f);
            float y = midY - norm * halfH;
            if (i == 0) {
                overlayPath.moveTo(x, y);
            } else {
                float px = pad + (availW * (i - 1)) / (n - 1);
                float pn = EqStore.clamp(g[i - 1] / EqStore.MAX_GAIN_DB, -1f, 1f);
                float py = midY - pn * halfH;
                overlayPath.quadTo(px, py, (px + x) * 0.5f, (py + y) * 0.5f);
            }
        }
        float lastX = pad + availW;
        float lastY = midY - EqStore.clamp(g[n - 1] / EqStore.MAX_GAIN_DB, -1f, 1f) * halfH;
        overlayPath.lineTo(lastX, lastY);

        overlayGlowPaint.setColor(EqStore.withAlpha(0xFFFFFFFF, glowAlpha(eqActive ? 55 : 22)));
        canvas.drawPath(overlayPath, overlayGlowPaint);
        overlayPaint.setColor(EqStore.withAlpha(0xFFFFFFFF, eqActive ? 195 : 85));
        canvas.drawPath(overlayPath, overlayPaint);
    }

    private void drawWave(Canvas canvas, float w, float h, float pad, int col) {
        float midY = h * 0.5f;
        float amp = Math.max(1f, (h - pad * 2.4f) * 0.48f);
        float availW = Math.max(1f, w - pad * 2);
        int n = drawWave.length;

        wavePath.reset();
        for (int i = 0; i < n; i++) {
            float x = pad + (availW * i) / (n - 1);
            float y = midY - drawWave[i] * amp;
            if (i == 0) {
                wavePath.moveTo(x, y);
            } else {
                float prevX = pad + (availW * (i - 1)) / (n - 1);
                float prevY = midY - drawWave[i - 1] * amp;
                float cx = (prevX + x) * 0.5f;
                wavePath.quadTo(prevX, prevY, cx, (prevY + y) * 0.5f);
            }
        }
        wavePath.lineTo(pad + availW, midY - drawWave[n - 1] * amp);

        waveGlowPaint.setColor(EqStore.withAlpha(col, glowAlpha(68)));
        canvas.drawPath(wavePath, waveGlowPaint);

        wavePaint.setColor(col);
        canvas.drawPath(wavePath, wavePaint);
    }

    private void drawVu(Canvas canvas, float w, float h, float pad, int col) {
        float labelW = UiStyle.dpf(getContext(), 20f);
        float clipW = UiStyle.dpf(getContext(), 44f);
        float meterLeft = pad + labelW;
        float meterRight = w - pad - clipW;
        float meterW = Math.max(40f, meterRight - meterLeft);
        int segs = 24;
        float gap = UiStyle.dpf(getContext(), 2.5f);
        float segW = Math.max(1f, (meterW - gap * (segs - 1)) / segs);
        float rowH = Math.max(2f, Math.min(UiStyle.dpf(getContext(), 16f), (h - pad * 3.2f) * 0.42f));

        float topL = h * 0.34f - rowH * 0.5f;
        float topR = h * 0.68f - rowH * 0.5f;

        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setColor(UiStyle.TEXT_SECONDARY);
        canvas.drawText("L", pad + UiStyle.dpf(getContext(), 3), topL + rowH * 0.78f, textPaint);
        canvas.drawText("R", pad + UiStyle.dpf(getContext(), 3), topR + rowH * 0.78f, textPaint);

        drawVuRow(canvas, meterLeft, topL, rowH, segs, segW, gap, drawVuL, drawPeakVuL, col);
        drawVuRow(canvas, meterLeft, topR, rowH, segs, segW, gap, drawVuR, drawPeakVuR, col);

        long clipTs = lastClipMs;
        boolean clipping = clipTs > 0L && (SystemClock.uptimeMillis() - clipTs) < 900L;
        if (clipping) postInvalidateDelayed(140);
        float cx = w - pad - clipW * 0.45f;
        float cy = h * 0.45f;
        float r = UiStyle.dpf(getContext(), 6.5f);
        if (clipping) {
            ledPaint.setColor(EqStore.withAlpha(0xFFFF1744, glowAlpha(85)));
            canvas.drawCircle(cx, cy, r * 1.8f, ledPaint);
            ledPaint.setColor(0xFFFF1744);
        } else {
            ledPaint.setColor(0xFF28171D);
        }
        canvas.drawCircle(cx, cy, r, ledPaint);

        textPaint.setColor(clipping ? 0xFFFF5252 : UiStyle.TEXT_MUTED);
        textPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("CLIP", cx, cy + UiStyle.dpf(getContext(), 18f), textPaint);
        textPaint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawVuRow(Canvas canvas, float left, float top, float rowH,
                           int segs, float segW, float gap, float level, float peak, int col) {
        int litCount = Math.round(level * segs);
        int peakIdx = Math.min(segs - 1, Math.round(peak * segs) - 1);
        float rad = UiStyle.dpf(getContext(), 2f);

        for (int i = 0; i < segs; i++) {
            float x = left + i * (segW + gap);
            boolean lit = i < litCount || (i == peakIdx && peak > 0.05f);
            int segCol;
            float frac = (float) i / segs;
            if (frac > 0.85f) segCol = 0xFFFF1744;
            else if (frac > 0.65f) segCol = 0xFFFFB300;
            else segCol = col;
            ledPaint.setColor(lit ? segCol : 0xFF1A202E);
            rectF.set(x, top, x + segW, top + rowH);
            canvas.drawRoundRect(rectF, rad, rad, ledPaint);
        }
    }

    // Mode 4: Dual Vintage Studio Analog VU Needle Meters
    private void drawAnalogVu(Canvas canvas, float w, float h, float pad, int col) {
        float gap = UiStyle.dpf(getContext(), 8f);
        float dialW = Math.max(4f, (w - pad * 2 - gap) * 0.5f);
        float dialH = Math.max(4f, h - pad * 2);
        drawSingleAnalogDial(canvas, pad, pad, dialW, dialH, drawVuL, drawPeakVuL, "VU L", col);
        drawSingleAnalogDial(canvas, pad + dialW + gap, pad, dialW, dialH, drawVuR, drawPeakVuR, "VU R", col);
    }

    private void drawSingleAnalogDial(Canvas canvas, float x, float y, float dw, float dh,
                                      float level, float peak, String label, int col) {
        float rCorner = UiStyle.dpf(getContext(), 10f);
        int warmGlow = eqActive ? (vizPalette == EqStore.VIZ_PAL_MONO ? 0xFFE2E8F0 : 0xFFFFB74D) : 0xFF64748B;
        int faceAlpha = 26 + Math.round(level * 44);
        shapePaint.setColor(EqStore.withAlpha(warmGlow, faceAlpha));
        rectF.set(x, y, x + dw, y + dh);
        canvas.drawRoundRect(rectF, rCorner, rCorner, shapePaint);

        strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 1.1f));
        strokePaint.setColor(EqStore.withAlpha(warmGlow, 95));
        canvas.drawRoundRect(rectF, rCorner, rCorner, strokePaint);

        float cx = x + dw * 0.5f;
        float pivotY = y + dh * 0.94f;
        float radius = Math.max(1f, Math.min(dw * 0.44f, dh * 0.78f));

        // Scale arc (-52 deg to +52 deg around vertical up = -90 deg)
        rectF.set(cx - radius, pivotY - radius, cx + radius, pivotY + radius);
        strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 2.2f));
        strokePaint.setColor(EqStore.withAlpha(warmGlow, 170));
        canvas.drawArc(rectF, -142f, 76f, false, strokePaint);
        strokePaint.setColor(0xEEFF1744);
        canvas.drawArc(rectF, -66f, 28f, false, strokePaint);

        // Tick marks
        strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 1.1f));
        for (int t = 0; t <= 10; t++) {
            double ang = Math.toRadians(-142.0 + t * 10.4);
            float inner = radius * (t % 2 == 0 ? 0.84f : 0.90f);
            strokePaint.setColor(t >= 8 ? 0xEEFF5252 : EqStore.withAlpha(warmGlow, 180));
            canvas.drawLine(
                    cx + (float) Math.cos(ang) * inner, pivotY + (float) Math.sin(ang) * inner,
                    cx + (float) Math.cos(ang) * radius, pivotY + (float) Math.sin(ang) * radius,
                    strokePaint);
        }

        // Peak marker tick
        if (peak > 0.04f) {
            double pAng = Math.toRadians(-142.0 + EqStore.clamp(peak, 0f, 1f) * 104.0);
            shapePaint.setColor(col);
            canvas.drawCircle(
                    cx + (float) Math.cos(pAng) * (radius * 0.92f),
                    pivotY + (float) Math.sin(pAng) * (radius * 0.92f),
                    UiStyle.dpf(getContext(), 2.4f), shapePaint);
        }

        // Needle + soft shadow glow
        double nAng = Math.toRadians(-142.0 + EqStore.clamp(level, 0f, 1f) * 104.0);
        float nx = cx + (float) Math.cos(nAng) * (radius * 0.95f);
        float ny = pivotY + (float) Math.sin(nAng) * (radius * 0.95f);
        strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 4.2f * glowScale()));
        strokePaint.setColor(EqStore.withAlpha(level > 0.78f ? 0xFFFF1744 : col, glowAlpha(75)));
        canvas.drawLine(cx, pivotY, nx, ny, strokePaint);

        strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 1.9f));
        strokePaint.setColor(level > 0.78f ? 0xFFFF5252 : 0xFFF8FAFC);
        canvas.drawLine(cx, pivotY, nx, ny, strokePaint);

        // Brass pivot cap & label
        shapePaint.setColor(warmGlow);
        canvas.drawCircle(cx, pivotY, UiStyle.dpf(getContext(), 4f), shapePaint);

        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(EqStore.withAlpha(warmGlow, 210));
        canvas.drawText(label, cx, y + dh * 0.72f, textPaint);
        textPaint.setTextAlign(Paint.Align.LEFT);
    }

    // Mode 5: Circular Radial Bass Ring
    private void drawBassRing(Canvas canvas, float w, float h, float pad, int col) {
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float maxR = Math.max(1f, Math.min(w, h) * 0.5f - pad);
        float baseR = maxR * (0.34f + drawBass * 0.14f);
        float barSpan = Math.max(1f, maxR - baseR);

        // Pulsing core aura
        shapePaint.setColor(EqStore.withAlpha(col, glowAlpha(32 + Math.round(drawBass * 75))));
        canvas.drawCircle(cx, cy, baseR * 1.12f, shapePaint);
        strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 2f));
        strokePaint.setColor(EqStore.withAlpha(col, 175));
        canvas.drawCircle(cx, cy, baseR, strokePaint);

        // 48 radial rays (24 mirrored symmetrically)
        int half = drawBars.length;
        int rays = half * 2;
        strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 2.4f));
        for (int i = 0; i < rays; i++) {
            int bi = i < half ? i : (rays - 1 - i);
            double ang = (Math.PI * 2.0 * i) / rays - Math.PI * 0.5 + drawPhase * 0.12;
            float cos = (float) Math.cos(ang);
            float sin = (float) Math.sin(ang);
            float len = Math.max(UiStyle.dpf(getContext(), 3f), drawBars[bi] * barSpan);
            int c = bandColor(bi, half, col);
            strokePaint.setColor(c);
            canvas.drawLine(
                    cx + cos * (baseR + 2f), cy + sin * (baseR + 2f),
                    cx + cos * (baseR + len), cy + sin * (baseR + len),
                    strokePaint);
            if (drawPeaks[bi] > 0.06f) {
                float pr = baseR + drawPeaks[bi] * barSpan + UiStyle.dpf(getContext(), 2.5f);
                shapePaint.setColor(0xDDFFFFFF);
                canvas.drawCircle(cx + cos * pr, cy + sin * pr, UiStyle.dpf(getContext(), 1.4f), shapePaint);
            }
        }
    }

    // Mode 6: Retro Segmented LED Matrix Analyzer
    private void drawLedMatrix(Canvas canvas, float w, float h, float pad, int col) {
        int cols = drawBars.length;
        int rows = 8;
        float gapX = UiStyle.dpf(getContext(), 2.6f);
        float gapY = UiStyle.dpf(getContext(), 2.2f);
        float cellW = Math.max(2f, (w - pad * 2 - gapX * (cols - 1)) / cols);
        float cellH = Math.max(2f, (h - pad * 2 - gapY * (rows - 1)) / rows);
        float rad = UiStyle.dpf(getContext(), 1.6f);

        for (int c = 0; c < cols; c++) {
            int litRows = Math.round(drawBars[c] * rows);
            int peakRow = Math.min(rows - 1, Math.round(drawPeaks[c] * rows) - 1);
            float x = pad + c * (cellW + gapX);
            int bandCol = bandColor(c, cols, col);
            for (int r = 0; r < rows; r++) {
                float y = h - pad - (r + 1) * cellH - r * gapY;
                boolean isPeak = (r == peakRow && drawPeaks[c] > 0.06f);
                boolean lit = r < litRows;
                if (isPeak) {
                    ledPaint.setColor(0xF0FFFFFF);
                } else if (lit) {
                    if (r >= rows - 1) ledPaint.setColor(0xFFFF1744);
                    else if (r >= rows - 3) ledPaint.setColor(0xFFFFB300);
                    else ledPaint.setColor(bandCol);
                } else {
                    ledPaint.setColor(0xFF161C28);
                }
                rectF.set(x, y, x + cellW, y + cellH);
                canvas.drawRoundRect(rectF, rad, rad, ledPaint);
            }
        }
    }

    // Mode 7: Layered 3-Phase Neon Silk Ribbons
    private void drawRibbons(Canvas canvas, float w, float h, float pad, int col) {
        float availW = Math.max(1f, w - pad * 2);
        float baseY = h - pad;
        float maxAmp = Math.max(1f, (h - pad * 2) * 0.80f);
        boolean customPal = (vizPalette != EqStore.VIZ_PAL_ACCENT);
        int c1 = col;
        int c2 = eqActive ? (customPal ? activePal[1] : 0xFF00E5FF) : 0xFF64748B;
        int c3 = eqActive ? (customPal ? activePal[2] : 0xFFFF2E93) : 0xFF94A3B8;
        ribbonCols[0] = c3;
        ribbonCols[1] = c2;
        ribbonCols[2] = c1;
        ribbonEnergies[0] = drawHigh;
        ribbonEnergies[1] = drawMid;
        ribbonEnergies[2] = drawBass;
        int steps = 36;

        for (int layer = 0; layer < 3; layer++) {
            auxPath.reset();
            auxPath.moveTo(pad, baseY);
            float e = ribbonEnergies[layer];
            float ph = drawPhase * RIBBON_SPEEDS[layer] + layer * 1.9f;
            for (int i = 0; i <= steps; i++) {
                float frac = (float) i / steps;
                float x = pad + frac * availW;
                int bi = Math.min(drawBars.length - 1, Math.round(frac * (drawBars.length - 1)));
                float sWave = (float) Math.sin(frac * Math.PI * (2.5 + layer * 1.1) + ph);
                float env = (float) Math.sin(frac * Math.PI);
                float amp = (0.14f + e * 0.55f + drawBars[bi] * 0.35f) * maxAmp * (0.35f + 0.65f * env);
                float y = baseY - Math.max(UiStyle.dpf(getContext(), 4f), amp * (0.65f + 0.35f * sWave));
                auxPath.lineTo(x, y);
            }
            auxPath.lineTo(w - pad, baseY);
            auxPath.close();

            shapePaint.setColor(EqStore.withAlpha(ribbonCols[layer], glowAlpha(48 + layer * 18)));
            canvas.drawPath(auxPath, shapePaint);

            strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 2.0f));
            strokePaint.setColor(EqStore.withAlpha(ribbonCols[layer], 220));
            canvas.drawPath(auxPath, strokePaint);
        }
    }

    // Mode 8: Radial Laser Starburst + Bass Shockwaves
    private void drawStarburst(Canvas canvas, float w, float h, float pad, int col) {
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float maxR = Math.max(1f, (float) Math.hypot(w * 0.5f, h * 0.5f));

        // Expanding shockwaves on bass transients
        strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 2.2f));
        for (int i = 0; i < SHOCK_COUNT; i++) {
            if (drawShockAlpha[i] > 0.02f) {
                strokePaint.setColor(EqStore.withAlpha(col, glowAlpha(Math.round(drawShockAlpha[i] * 170))));
                canvas.drawCircle(cx, cy, drawShockRad[i] * Math.min(w, h) * 0.55f, strokePaint);
            }
        }

        // 24 rotating laser beams
        int n = drawBars.length;
        for (int i = 0; i < n; i++) {
            double ang = (Math.PI * 2.0 * i) / n + drawPhase * 0.25;
            float len = Math.min(w, h) * 0.14f + drawBars[i] * (maxR * 0.65f);
            int c = bandColor(i, n, col);
            float ex = cx + (float) Math.cos(ang) * len;
            float ey = cy + (float) Math.sin(ang) * len;

            strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 4.5f * glowScale()));
            strokePaint.setColor(EqStore.withAlpha(c, glowAlpha(55)));
            canvas.drawLine(cx, cy, ex, ey, strokePaint);

            strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 1.8f));
            strokePaint.setColor(c);
            canvas.drawLine(cx, cy, ex, ey, strokePaint);
        }

        // Core flash
        shapePaint.setColor(EqStore.withAlpha(col, glowAlpha(80 + Math.round(drawBass * 140))));
        canvas.drawCircle(cx, cy, UiStyle.dpf(getContext(), 6f) + drawBass * UiStyle.dpf(getContext(), 12f), shapePaint);
        shapePaint.setColor(0xEEFFFFFF);
        canvas.drawCircle(cx, cy, UiStyle.dpf(getContext(), 3f) + drawBass * UiStyle.dpf(getContext(), 4f), shapePaint);
    }

    // Mode 9: Beat-Reactive Floating Energy Particles
    private void drawParticles(Canvas canvas, float w, float h, float pad, int col) {
        int[] pal = (vizPalette != EqStore.VIZ_PAL_ACCENT)
                ? activePal
                : PALETTES[(vizSeed & 0x7FFFFFFF) % PALETTES.length];
        float availW = Math.max(1f, w - pad * 2);
        float availH = Math.max(1f, h - pad * 2);

        // Subtle baseline frequency horizon
        strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 1.6f));
        wavePath.reset();
        for (int i = 0; i < drawBars.length; i++) {
            float x = pad + (availW * i) / (drawBars.length - 1);
            float y = h - pad - drawBars[i] * availH * 0.45f;
            if (i == 0) wavePath.moveTo(x, y);
            else wavePath.lineTo(x, y);
        }
        strokePaint.setColor(EqStore.withAlpha(col, glowAlpha(95)));
        canvas.drawPath(wavePath, strokePaint);

        // Glowing orbs + motion trails (scaled by particleDensity)
        int count = activeParticleCount();
        for (int i = 0; i < count; i++) {
            float x = pad + drawPtX[i] * availW;
            float y = pad + drawPtY[i] * availH;
            int c = eqActive ? ((gradientBars || vizPalette != EqStore.VIZ_PAL_ACCENT) ? pal[drawPtColorIdx[i]] : col) : 0xFF475569;
            float life = Math.max(0f, Math.min(1f, drawPtLife[i]));
            float r = UiStyle.dpf(getContext(), drawPtSize[i]) * (0.75f + drawBass * 0.9f);

            shapePaint.setColor(EqStore.withAlpha(c, glowAlpha(Math.round(life * 55))));
            canvas.drawCircle(x, y, r * (2.1f + glowScale() * 0.35f), shapePaint);

            shapePaint.setColor(EqStore.withAlpha(c, Math.round(life * 225)));
            canvas.drawCircle(x, y, r, shapePaint);

            shapePaint.setColor(EqStore.withAlpha(0xFFFFFFFF, Math.round(life * 170)));
            canvas.drawCircle(x, y, r * 0.4f, shapePaint);
        }
    }

    // Mode 10: Audio Sonar Radar
    private void drawRadar(Canvas canvas, float w, float h, float pad, int col) {
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float maxR = Math.max(1f, Math.min(w, h) * 0.5f - pad);

        strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 1.0f));
        strokePaint.setColor(EqStore.withAlpha(col, glowAlpha(55)));
        for (int ring = 1; ring <= 3; ring++) {
            canvas.drawCircle(cx, cy, maxR * (ring / 3f), strokePaint);
        }
        canvas.drawLine(cx - maxR, cy, cx + maxR, cy, strokePaint);
        canvas.drawLine(cx, cy - maxR, cx, cy + maxR, strokePaint);

        // Sweeping radar wedge
        float sweepDeg = (float) Math.toDegrees(drawPhase * 0.9) % 360f;
        rectF.set(cx - maxR, cy - maxR, cx + maxR, cy + maxR);
        shapePaint.setColor(EqStore.withAlpha(col, glowAlpha(42)));
        canvas.drawArc(rectF, sweepDeg - 42f, 42f, true, shapePaint);

        double armRad = Math.toRadians(sweepDeg);
        strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 2.0f));
        strokePaint.setColor(col);
        canvas.drawLine(cx, cy, cx + (float) Math.cos(armRad) * maxR, cy + (float) Math.sin(armRad) * maxR, strokePaint);

        // Frequency blips
        for (int i = 0; i < drawBars.length; i++) {
            if (drawBars[i] < 0.05f) continue;
            double ang = (Math.PI * 2.0 * i) / drawBars.length;
            float dist = (0.18f + drawBars[i] * 0.78f) * maxR;
            float bx = cx + (float) Math.cos(ang) * dist;
            float by = cy + (float) Math.sin(ang) * dist;
            int c = bandColor(i, drawBars.length, col);
            shapePaint.setColor(EqStore.withAlpha(c, glowAlpha(75)));
            canvas.drawCircle(bx, by, UiStyle.dpf(getContext(), 5.5f) * drawBars[i] + 2f, shapePaint);
            shapePaint.setColor(0xEEFFFFFF);
            canvas.drawCircle(bx, by, UiStyle.dpf(getContext(), 2.0f), shapePaint);
        }
    }

    // Mode 11: Synthwave Cyberpunk Plasma + Horizon Grid
    private void drawPlasma(Canvas canvas, float w, float h, float pad, int col) {
        float horizonY = h * 0.56f;
        boolean customPal = (vizPalette != EqStore.VIZ_PAL_ACCENT);
        int sunCol = eqActive ? (customPal ? activePal[1] : 0xFFFF2E93) : 0xFF64748B;
        int gridCol = eqActive ? (customPal ? activePal[2] : 0xFF00E5FF) : 0xFF475569;

        // Rising synthwave sun behind horizon
        float sunR = Math.max(1f, Math.min(w, h) * (0.24f + drawBass * 0.10f));
        shapePaint.setColor(EqStore.withAlpha(sunCol, glowAlpha(65)));
        canvas.drawCircle(w * 0.5f, horizonY - sunR * 0.25f, sunR * 1.25f, shapePaint);
        shapePaint.setColor(EqStore.withAlpha(col, 130));
        canvas.drawCircle(w * 0.5f, horizonY - sunR * 0.25f, sunR, shapePaint);

        // Perspective retro floor grid scrolling toward viewer
        strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 1.1f));
        strokePaint.setColor(EqStore.withAlpha(gridCol, 95));
        canvas.drawLine(pad, horizonY, w - pad, horizonY, strokePaint);

        float scroll = (drawPhase * 0.25f) % 1f;
        for (int r = 0; r < 5; r++) {
            float t = (r + scroll) / 5f;
            float y = horizonY + (h - pad - horizonY) * (t * t);
            strokePaint.setColor(EqStore.withAlpha(gridCol, Math.round(40 + t * 120)));
            canvas.drawLine(pad, y, w - pad, y, strokePaint);
        }
        int vLines = 9;
        for (int i = -vLines / 2; i <= vLines / 2; i++) {
            float topX = w * 0.5f + i * (w * 0.06f);
            float botX = w * 0.5f + i * (w * 0.22f);
            strokePaint.setColor(EqStore.withAlpha(gridCol, 70));
            canvas.drawLine(topX, horizonY, botX, h - pad, strokePaint);
        }

        // Interfering dual plasma sky waves
        float availW = Math.max(1f, w - pad * 2);
        for (int k = 0; k < 2; k++) {
            wavePath.reset();
            for (int i = 0; i <= 40; i++) {
                float f = i / 40f;
                float x = pad + f * availW;
                int bi = Math.min(drawBars.length - 1, Math.round(f * (drawBars.length - 1)));
                float y = horizonY * 0.55f
                        + (float) Math.sin(f * Math.PI * (3 + k * 2) + drawPhase * (k == 0 ? 1.1f : -1.4f))
                        * (h * 0.14f + drawBars[bi] * h * 0.28f);
                if (i == 0) wavePath.moveTo(x, y);
                else wavePath.lineTo(x, y);
            }
            int wc = k == 0 ? col : sunCol;
            waveGlowPaint.setColor(EqStore.withAlpha(wc, glowAlpha(65)));
            canvas.drawPath(wavePath, waveGlowPaint);
            wavePaint.setColor(wc);
            canvas.drawPath(wavePath, wavePaint);
        }
    }

    // Mode 12: Double-Helix Neon DNA
    private void drawDnaHelix(Canvas canvas, float w, float h, float pad, int col) {
        float availW = Math.max(1f, w - pad * 2);
        float midY = h * 0.5f;
        float amp = Math.max(1f, (h - pad * 2) * (0.28f + drawBass * 0.18f));
        boolean customPal = (vizPalette != EqStore.VIZ_PAL_ACCENT);
        int cA = col;
        int cB = eqActive ? (customPal ? activePal[1] : 0xFF00E5FF) : 0xFF94A3B8;
        int nodes = drawBars.length;

        // Rungs first so strands sit cleanly on top
        strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 1.6f));
        for (int i = 0; i < nodes; i++) {
            float f = (float) i / (nodes - 1);
            float x = pad + f * availW;
            double ang = f * Math.PI * 3.2 + drawPhase * 0.7;
            float spread = amp * (0.55f + drawBars[i] * 0.75f);
            float y1 = midY + (float) Math.sin(ang) * spread;
            float y2 = midY - (float) Math.sin(ang) * spread;
            int rc = bandColor(i, nodes, col);
            strokePaint.setColor(EqStore.withAlpha(rc, 115 + Math.round(drawBars[i] * 120)));
            canvas.drawLine(x, y1, x, y2, strokePaint);
        }

        // Two intertwined strands
        wavePath.reset();
        auxPath.reset();
        for (int i = 0; i < nodes; i++) {
            float f = (float) i / (nodes - 1);
            float x = pad + f * availW;
            double ang = f * Math.PI * 3.2 + drawPhase * 0.7;
            float spread = amp * (0.55f + drawBars[i] * 0.75f);
            float y1 = midY + (float) Math.sin(ang) * spread;
            float y2 = midY - (float) Math.sin(ang) * spread;
            if (i == 0) {
                wavePath.moveTo(x, y1);
                auxPath.moveTo(x, y2);
            } else {
                wavePath.lineTo(x, y1);
                auxPath.lineTo(x, y2);
            }
            float nr = UiStyle.dpf(getContext(), 2.2f) + drawBars[i] * UiStyle.dpf(getContext(), 2.6f);
            shapePaint.setColor(cA);
            canvas.drawCircle(x, y1, nr, shapePaint);
            shapePaint.setColor(cB);
            canvas.drawCircle(x, y2, nr, shapePaint);
        }
        waveGlowPaint.setColor(EqStore.withAlpha(cA, glowAlpha(55)));
        canvas.drawPath(wavePath, waveGlowPaint);
        wavePaint.setColor(cA);
        canvas.drawPath(wavePath, wavePaint);

        waveGlowPaint.setColor(EqStore.withAlpha(cB, glowAlpha(55)));
        canvas.drawPath(auxPath, waveGlowPaint);
        wavePaint.setColor(cB);
        canvas.drawPath(auxPath, wavePaint);
    }

    // Mode 13: ∞ Infinite Procedural Generative Visual Engine (seed-driven unlimited variations)
    private void drawInfinite(Canvas canvas, float w, float h, float pad, int col) {
        int hash = EqStore.mixVizSeed(vizSeed);
        int geom = hash & 7;
        int[] pal = (vizPalette != EqStore.VIZ_PAL_ACCENT)
                ? activePal
                : PALETTES[(hash >>> 4) & 7];
        int sym = 4 + (((hash >>> 8) & 3) * 2);      // 4, 6, 8, or 10 fold symmetry
        int harmA = 2 + ((hash >>> 10) & 3);          // 2..5
        int harmB = 3 + ((hash >>> 12) & 3);          // 3..6
        float spinDir = ((hash >>> 14) & 1) == 0 ? 1f : -1f;
        int overlayType = (hash >>> 15) & 3;          // 0=none, 1=shock rings, 2=star dust, 3=mirror horizon

        int c0 = eqActive ? pal[0] : 0xFF475569;
        int c1 = eqActive ? pal[1] : 0xFF64748B;
        int c2 = eqActive ? pal[2] : 0xFF94A3B8;
        int c3 = eqActive ? pal[3] : 0xFFCBD5E1;

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float minR = Math.max(1f, Math.min(w, h) * 0.5f - pad);

        switch (geom) {
            case 0: // Kaleidoscope
                for (int s = 0; s < sym; s++) {
                    double baseAng = (Math.PI * 2.0 * s) / sym + drawPhase * 0.22 * spinDir;
                    wavePath.reset();
                    for (int i = 0; i < 12; i++) {
                        float frac = (i + 1) / 12f;
                        float r = frac * minR * (0.75f + drawBars[i * 2] * 0.45f);
                        double bend = baseAng + Math.sin(frac * harmA + drawPhase * 0.4) * (0.28 + drawMid * 0.35);
                        float px = cx + (float) Math.cos(bend) * r;
                        float py = cy + (float) Math.sin(bend) * r;
                        if (i == 0) wavePath.moveTo(cx, cy);
                        wavePath.lineTo(px, py);
                    }
                    int sc = eqActive ? pal[s & 3] : 0xFF475569;
                    strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 3.8f * glowScale()));
                    strokePaint.setColor(EqStore.withAlpha(sc, glowAlpha(52)));
                    canvas.drawPath(wavePath, strokePaint);
                    strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 1.7f));
                    strokePaint.setColor(sc);
                    canvas.drawPath(wavePath, strokePaint);
                }
                break;

            case 1: // Vortex Spiral
                for (int arm = 0; arm < Math.max(3, sym / 2); arm++) {
                    wavePath.reset();
                    double armOff = (Math.PI * 2.0 * arm) / Math.max(3, sym / 2);
                    for (int i = 0; i < 24; i++) {
                        float f = i / 23f;
                        double ang = armOff + f * Math.PI * harmA * 0.85 + drawPhase * 0.45 * spinDir;
                        float r = f * minR * (0.72f + drawBars[i] * 0.42f);
                        float px = cx + (float) Math.cos(ang) * r;
                        float py = cy + (float) Math.sin(ang) * r;
                        if (i == 0) wavePath.moveTo(px, py);
                        else wavePath.lineTo(px, py);
                        if (i % 4 == 0) {
                            shapePaint.setColor(eqActive ? pal[(arm + i) & 3] : 0xFF64748B);
                            canvas.drawCircle(px, py, UiStyle.dpf(getContext(), 1.6f) + drawBars[i] * 4f, shapePaint);
                        }
                    }
                    int ac = eqActive ? pal[arm & 3] : 0xFF475569;
                    waveGlowPaint.setColor(EqStore.withAlpha(ac, glowAlpha(55)));
                    canvas.drawPath(wavePath, waveGlowPaint);
                    wavePaint.setColor(ac);
                    canvas.drawPath(wavePath, wavePaint);
                }
                break;

            case 2: // Harmonic Lissajous
                wavePath.reset();
                float rx = Math.max(1f, (w * 0.5f - pad) * (0.68f + drawBass * 0.25f));
                float ry = Math.max(1f, (h * 0.5f - pad) * (0.68f + drawMid * 0.25f));
                int steps = 72;
                for (int i = 0; i <= steps; i++) {
                    double t = (Math.PI * 2.0 * i) / steps;
                    int bi = i % drawBars.length;
                    float mod = 0.82f + drawBars[bi] * 0.35f;
                    float px = cx + (float) Math.sin(harmA * t + drawPhase * 0.45 * spinDir) * rx * mod;
                    float py = cy + (float) Math.cos(harmB * t + drawPhase * 0.25) * ry * mod;
                    if (i == 0) wavePath.moveTo(px, py);
                    else wavePath.lineTo(px, py);
                }
                waveGlowPaint.setColor(EqStore.withAlpha(c1, glowAlpha(75)));
                canvas.drawPath(wavePath, waveGlowPaint);
                wavePaint.setColor(c0);
                canvas.drawPath(wavePath, wavePaint);
                break;

            case 3: // Orbital Rings & Satellites
                for (int r = 1; r <= 4; r++) {
                    float rad = minR * (r * 0.24f) * (0.9f + drawBass * 0.2f);
                    int rc = eqActive ? pal[r & 3] : 0xFF475569;
                    strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 1.3f));
                    strokePaint.setColor(EqStore.withAlpha(rc, 95));
                    canvas.drawCircle(cx, cy, rad, strokePaint);
                    int sats = 4;
                    for (int s = 0; s < sats; s++) {
                        int bi = ((r - 1) * sats + s) % drawBars.length;
                        double ang = drawPhase * (0.25 + r * 0.14) * (r % 2 == 0 ? spinDir : -spinDir)
                                + (Math.PI * 2.0 * s) / sats;
                        float sx = cx + (float) Math.cos(ang) * rad;
                        float sy = cy + (float) Math.sin(ang) * rad;
                        float sr = UiStyle.dpf(getContext(), 2.5f) + drawBars[bi] * UiStyle.dpf(getContext(), 5.5f);
                        shapePaint.setColor(EqStore.withAlpha(rc, glowAlpha(65)));
                        canvas.drawCircle(sx, sy, sr * 2.0f, shapePaint);
                        shapePaint.setColor(rc);
                        canvas.drawCircle(sx, sy, sr, shapePaint);
                    }
                }
                break;

            case 4: // Prism Burst (Nested Rotating Polygons)
                int sides = 3 + ((hash >>> 17) & 3); // 3..6 sides
                for (int p = 0; p < 5; p++) {
                    int bi = p * 4;
                    float rad = minR * (0.22f + p * 0.18f) * (0.85f + drawBars[bi] * 0.45f);
                    double rot = drawPhase * (0.22 + p * 0.08) * (p % 2 == 0 ? spinDir : -spinDir);
                    auxPath.reset();
                    for (int s = 0; s <= sides; s++) {
                        double a = rot + (Math.PI * 2.0 * s) / sides;
                        float px = cx + (float) Math.cos(a) * rad;
                        float py = cy + (float) Math.sin(a) * rad;
                        if (s == 0) auxPath.moveTo(px, py);
                        else auxPath.lineTo(px, py);
                    }
                    int pc = eqActive ? pal[p & 3] : 0xFF475569;
                    strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 4.2f * glowScale()));
                    strokePaint.setColor(EqStore.withAlpha(pc, glowAlpha(48)));
                    canvas.drawPath(auxPath, strokePaint);
                    strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 1.8f));
                    strokePaint.setColor(pc);
                    canvas.drawPath(auxPath, strokePaint);
                }
                break;

            case 5: // Hex / Diamond Wave Field
                int cols = 12;
                int rows = 4;
                float cw = Math.max(1f, (w - pad * 2) / cols);
                float ch = Math.max(1f, (h - pad * 2) / rows);
                for (int r = 0; r < rows; r++) {
                    for (int c = 0; c < cols; c++) {
                        int bi = (c * 2 + r) % drawBars.length;
                        float bx = pad + (c + 0.5f) * cw + (r % 2 == 1 ? cw * 0.25f : 0f);
                        float by = pad + (r + 0.5f) * ch;
                        float wavePulse = 0.5f + 0.5f * (float) Math.sin(c * 0.6 + r * 0.8 + drawPhase * 0.8);
                        float rad = Math.min(cw, ch) * (0.14f + (drawBars[bi] * 0.34f + wavePulse * 0.12f));
                        int hc = eqActive ? pal[(c + r) & 3] : 0xFF475569;
                        shapePaint.setColor(EqStore.withAlpha(hc, glowAlpha(60 + Math.round(drawBars[bi] * 175))));
                        auxPath.reset();
                        auxPath.moveTo(bx, by - rad);
                        auxPath.lineTo(bx + rad, by);
                        auxPath.lineTo(bx, by + rad);
                        auxPath.lineTo(bx - rad, by);
                        auxPath.close();
                        canvas.drawPath(auxPath, shapePaint);
                    }
                }
                break;

            case 6: // Laser Harp Lattice
                float availW = Math.max(1f, w - pad * 2);
                int strings = 6;
                for (int s = 0; s < strings; s++) {
                    wavePath.reset();
                    float baseY = pad + (h - pad * 2) * ((s + 0.5f) / strings);
                    for (int i = 0; i <= 24; i++) {
                        float f = i / 24f;
                        int bi = Math.min(drawBars.length - 1, (i + s * 3) % drawBars.length);
                        float env = (float) Math.sin(f * Math.PI);
                        float disp = (float) Math.sin(f * Math.PI * harmA + drawPhase * (0.7f + s * 0.18f) * spinDir)
                                * env * (h * 0.08f + drawBars[bi] * h * 0.26f);
                        float px = pad + f * availW;
                        float py = baseY + disp;
                        if (i == 0) wavePath.moveTo(px, py);
                        else wavePath.lineTo(px, py);
                    }
                    int lc = eqActive ? pal[s & 3] : 0xFF475569;
                    strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 3.6f * glowScale()));
                    strokePaint.setColor(EqStore.withAlpha(lc, glowAlpha(45)));
                    canvas.drawPath(wavePath, strokePaint);
                    strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 1.5f));
                    strokePaint.setColor(lc);
                    canvas.drawPath(wavePath, strokePaint);
                }
                break;

            case 7: // Cosmic Nebula + Aurora Clouds
            default:
                for (int i = 0; i < 6; i++) {
                    double ang = drawPhase * (0.18 + i * 0.06) * spinDir + i * 1.1;
                    float ox = cx + (float) Math.cos(ang) * (w * 0.28f);
                    float oy = cy + (float) Math.sin(ang * 1.3) * (h * 0.24f);
                    float orad = minR * (0.28f + drawBars[i * 4] * 0.45f);
                    int nc = eqActive ? pal[i & 3] : 0xFF475569;
                    shapePaint.setColor(EqStore.withAlpha(nc, glowAlpha(45 + Math.round(drawBars[i * 4] * 70))));
                    canvas.drawCircle(ox, oy, orad, shapePaint);
                }
                // Crisp mirrored frequency filament across center
                wavePath.reset();
                float aw = Math.max(1f, w - pad * 2);
                for (int i = 0; i < drawBars.length; i++) {
                    float px = pad + (aw * i) / (drawBars.length - 1);
                    float py = cy - drawBars[i] * (h * 0.38f) * (i % 2 == 0 ? 1f : -1f);
                    if (i == 0) wavePath.moveTo(px, py);
                    else wavePath.lineTo(px, py);
                }
                waveGlowPaint.setColor(EqStore.withAlpha(c2, glowAlpha(70)));
                canvas.drawPath(wavePath, waveGlowPaint);
                wavePaint.setColor(c3);
                canvas.drawPath(wavePath, wavePaint);
                break;
        }

        // Seeded secondary overlay for even more variety
        if (overlayType == 1) {
            strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 1.6f));
            for (int i = 0; i < SHOCK_COUNT; i++) {
                if (drawShockAlpha[i] > 0.02f) {
                    strokePaint.setColor(EqStore.withAlpha(c3, glowAlpha(Math.round(drawShockAlpha[i] * 140))));
                    canvas.drawCircle(cx, cy, drawShockRad[i] * minR * 1.1f, strokePaint);
                }
            }
        } else if (overlayType == 2) {
            int dustCount = Math.min(activeParticleCount(), particleDensity == 0 ? 12 : (particleDensity == 2 ? 32 : 20));
            for (int i = 0; i < dustCount; i++) {
                float sx = pad + drawPtX[i] * (w - pad * 2);
                float sy = pad + drawPtY[i] * (h - pad * 2);
                shapePaint.setColor(EqStore.withAlpha(0xFFFFFFFF, glowAlpha(Math.round(drawPtLife[i] * 150))));
                canvas.drawCircle(sx, sy, UiStyle.dpf(getContext(), 1.4f), shapePaint);
            }
        } else if (overlayType == 3) {
            strokePaint.setStrokeWidth(UiStyle.dpf(getContext(), 1.3f));
            strokePaint.setColor(EqStore.withAlpha(c0, glowAlpha(85)));
            canvas.drawLine(pad, cy, w - pad, cy, strokePaint);
        }
    }
}
