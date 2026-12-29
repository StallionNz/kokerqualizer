package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class EqStore {
    private static final String PREFS = "kokerqualizer_prefs";
    private static final String KEY_PRESETS = "presets_json";
    private static final String KEY_BT_RULES = "bt_rules_json";
    private static final String KEY_APP_RULES = "app_rules_json";
    private static final String KEY_SETTINGS = "settings_json";
    private static final String KEY_NEON_GREEN_MIGRATED = "neon_green_v1";

    public static final int DEFAULT_ACCENT = 0xFF39FF14; // Neon Shocking Green!

    public static final int BASS_TIGHT = 0;
    public static final int BASS_DEEP = 1;
    public static final int BASS_BOOMY = 2;

    public static final int REVERB_OFF = 0;
    public static final int REVERB_STUDIO = 1;
    public static final int REVERB_CLUB = 2;
    public static final int REVERB_HALL = 3;
    public static final int REVERB_CAR = 4;

    public static final int BANDS_5 = 0;
    public static final int BANDS_10 = 1;
    public static final int BANDS_15 = 2;

    public static final int VIZ_BARS = 0;
    public static final int VIZ_WAVE = 1;
    public static final int VIZ_VU = 2;
    public static final int VIZ_MIRROR = 3;
    public static final int VIZ_ANALOG_VU = 4;
    public static final int VIZ_BASS_RING = 5;
    public static final int VIZ_LED_MATRIX = 6;
    public static final int VIZ_RIBBON = 7;
    public static final int VIZ_STARBURST = 8;
    public static final int VIZ_PARTICLES = 9;
    public static final int VIZ_RADAR = 10;
    public static final int VIZ_PLASMA = 11;
    public static final int VIZ_DNA = 12;
    public static final int VIZ_INFINITE = 13;
    public static final int VIZ_MODE_COUNT = 14;

    public static final int VIZ_PAL_ACCENT = 0;
    public static final int VIZ_PAL_NEON = 1;
    public static final int VIZ_PAL_CYBER = 2;
    public static final int VIZ_PAL_AURORA = 3;
    public static final int VIZ_PAL_SOLAR = 4;
    public static final int VIZ_PAL_OCEAN = 5;
    public static final int VIZ_PAL_EMBER = 6;
    public static final int VIZ_PAL_PRISM = 7;
    public static final int VIZ_PAL_MONO = 8;
    public static final int VIZ_PALETTE_COUNT = 9;

    public static final String[] VIZ_PALETTE_LABELS = {
            "Accent", "Neon", "Cyber", "Aurora", "Solar", "Ocean", "Ember", "Prism", "Mono"
    };

    /** Returns a 4-color ARGB palette for any visualizer mode; Accent blends around activeAccent. */
    public static int[] vizPaletteColors(int palette, int activeAccent) {
        int acc = activeAccent != 0 ? activeAccent : DEFAULT_ACCENT;
        switch (palette) {
            case VIZ_PAL_NEON:   return new int[]{0xFF00E676, 0xFF00E5FF, 0xFFB388FF, 0xFFFF2E93};
            case VIZ_PAL_CYBER:  return new int[]{0xFFFF007F, 0xFF00F0FF, 0xFF7B2FFF, 0xFFFFE600};
            case VIZ_PAL_AURORA: return new int[]{0xFF00FFA3, 0xFF00D4FF, 0xFF70FF00, 0xFF9D4EDD};
            case VIZ_PAL_SOLAR:  return new int[]{0xFFFF6D00, 0xFFFFD600, 0xFFFF1744, 0xFFFFAB40};
            case VIZ_PAL_OCEAN:  return new int[]{0xFF00B0FF, 0xFF1DE9B6, 0xFF40C4FF, 0xFF536DFE};
            case VIZ_PAL_EMBER:  return new int[]{0xFFFF1744, 0xFFFF9100, 0xFFFFEA00, 0xFFFF4081};
            case VIZ_PAL_PRISM:  return new int[]{0xFF00E5FF, 0xFF76FF03, 0xFFFFEA00, 0xFFD500F9};
            case VIZ_PAL_MONO:   return new int[]{0xFFFFFFFF, 0xFFE2E8F0, 0xFFCBD5E1, 0xFF94A3B8};
            case VIZ_PAL_ACCENT:
            default:             return new int[]{acc, acc, 0xFF00E5FF, acc};
        }
    }

    public static final String[] VIZ_MODE_LABELS = {
            "Bars", "Wave", "VU", "Mirror",
            "Analog VU", "Bass Ring", "LED Matrix", "Ribbon",
            "Starburst", "Particles", "Radar", "Plasma",
            "DNA", "∞ Infinite"
    };

    private static final String[] INFINITE_PALETTES = {
            "Neon", "Cyber", "Aurora", "Solar", "Ocean", "Ember", "Prism", "Gold"
    };
    private static final String[] INFINITE_GEOMETRIES = {
            "Kaleidoscope", "Vortex", "Lissajous", "Orbital",
            "Prism Burst", "Hex Wave", "Laser Lattice", "Nebula"
    };

    public static String vizModeLabel(int mode) {
        int idx = Math.max(0, Math.min(VIZ_MODE_COUNT - 1, mode));
        return VIZ_MODE_LABELS[idx];
    }

    /** Deterministic bit-mix for procedural infinite visualizer seeds. */
    public static int mixVizSeed(int seed) {
        int h = seed ^ 0x9E3779B9;
        h = (h ^ (h >>> 16)) * 0x85EBCA6B;
        h = (h ^ (h >>> 13)) * 0xC2B2AE35;
        return h ^ (h >>> 16);
    }

    /** Human-readable name for a procedural ∞ Infinite visual seed. */
    public static String describeInfiniteVisual(int seed) {
        int h = mixVizSeed(seed);
        String pal = INFINITE_PALETTES[(h >>> 4) & 7];
        String geo = INFINITE_GEOMETRIES[h & 7];
        int tag = Math.abs(seed % 10000);
        return "∞ " + pal + " " + geo + " #" + tag;
    }

    public static final int LIM_LOUD = 0;   // -0.1 dB
    public static final int LIM_SAFE = 1;   // -1.0 dB
    public static final int LIM_STUDIO = 2; // -3.0 dB

    public static final int ORB_DT_POPUP = 0;
    public static final int ORB_DT_NEXT = 1;
    public static final int ORB_DT_TOGGLE_EQ = 2;
    public static final int ORB_DT_CAR = 3;

    public static final int ORB_THEME_EMERALD = 0;
    public static final int ORB_THEME_PRESET = 1;
    public static final int ORB_THEME_CYBER = 2;
    public static final int ORB_THEME_PLASMA = 3;
    public static final int ORB_THEME_SOLAR = 4;
    public static final int ORB_THEME_VIOLET = 5;
    public static final int ORB_THEME_CRIMSON = 6;
    public static final int ORB_THEME_AURORA = 7;
    public static final int ORB_THEME_COUNT = 8;

    public static final String[] ORB_THEME_LABELS = {
            "Emerald", "Preset", "Cyber", "Plasma", "Solar", "Violet", "Crimson", "Aurora"
    };

    public static final int ORB_LP_PLAY_PAUSE = 0;
    public static final int ORB_LP_TOGGLE_EQ = 1;
    public static final int ORB_LP_CYCLE_PRESET = 2;
    public static final int ORB_LP_CAR_MODE = 3;
    public static final int ORB_LP_BASS_BOOST = 4;

    public static final int ORB_FLICK_NONE = 0;
    public static final int ORB_FLICK_RIGHT = 1;
    public static final int ORB_FLICK_LEFT = 2;
    public static final int ORB_FLICK_UP = 3;
    public static final int ORB_FLICK_DOWN = 4;

    public static final int THEME_AMOLED_NEON = 0;
    public static final int THEME_PURE_OLED = 1;
    public static final int THEME_CAR_RED = 2;
    public static final int THEME_STUDIO_AMBER = 3;
    public static final int THEME_CYBER_CYAN = 4;
    public static final int THEME_PURE_MONO = 5;
    public static final int THEME_COUNT = 6;

    public static final String[] THEME_LABELS = {
            "AMOLED Neon", "Pure OLED", "Night Red", "Studio Amber", "Cyber Cyan", "Pure Mono"
    };

    // Parametric EQ (5 movable Freq/Gain/Q bell bands)
    public static final int PEQ_BANDS = 5;
    public static final float[] DEFAULT_PEQ_FREQS = {55f, 180f, 650f, 2600f, 9500f};
    public static final float[] DEFAULT_PEQ_Q = {1.4f, 1.4f, 1.4f, 1.4f, 1.4f};

    // Per-Output Smart Profiles
    public static final int OUTPUT_SPEAKER = 0;
    public static final int OUTPUT_WIRED = 1;
    public static final int OUTPUT_USB = 2;
    public static final int OUTPUT_BT = 3;
    public static final String[] OUTPUT_LABELS = {
            "Phone Speaker", "Wired 3.5mm", "USB-C DAC", "Bluetooth"
    };

    // One-Tap Use-Case DSP Modes
    public static final int USE_MODE_NONE = 0;
    public static final int USE_MODE_PODCAST = 1;
    public static final int USE_MODE_MOVIE = 2;
    public static final int USE_MODE_GAMING = 3;
    public static final int USE_MODE_LATE_NIGHT = 4;
    public static final int USE_MODE_COUNT = 5;
    public static final String[] USE_MODE_LABELS = {
            "Normal", "🎙 Podcast", "🎬 Movie", "🎮 Gaming", "🌙 Whisper"
    };

    // Preset Library Sort Modes
    public static final int SORT_DEFAULT = 0;
    public static final int SORT_FAVORITES = 1;
    public static final int SORT_MOST_USED = 2;
    public static final int SORT_RECENT = 3;
    public static final int SORT_NAME = 4;
    public static final String[] SORT_LABELS = {
            "Default", "★ Favs", "🔥 Most Used", "🕒 Recent", "A–Z"
    };

    /**
     * Pure OLED theme palette: [bg, surfaceCard, surfaceElev, borderSubtle,
     * textPrimary, textSecondary, textMuted, signatureAccent].
     */
    public static int[] themePalette(int theme) {
        switch (theme) {
            case THEME_PURE_OLED:
                return new int[]{0xFF000000, 0xFF07090E, 0xFF10141D, 0xFF1D2433,
                        0xFFF8FAFC, 0xFF94A3B8, 0xFF94A3B8, 0xFF39FF14};
            case THEME_CAR_RED:
                return new int[]{0xFF050102, 0xFF140608, 0xFF210B10, 0xFF421720,
                        0xFFFFE4E6, 0xFFFDA4AF, 0xFFD48C98, 0xFFFF2A4B};
            case THEME_STUDIO_AMBER:
                return new int[]{0xFF070503, 0xFF140F0A, 0xFF211810, 0xFF3E2D1C,
                        0xFFFEF3C7, 0xFFD6B98A, 0xFFC4A47C, 0xFFFFB300};
            case THEME_CYBER_CYAN:
                return new int[]{0xFF03060C, 0xFF091322, 0xFF112238, 0xFF1D3B5C,
                        0xFFE0F2FE, 0xFF7DD3FC, 0xFF7FB3DC, 0xFF00E5FF};
            case THEME_PURE_MONO:
                return new int[]{0xFF000000, 0xFF0E0E10, 0xFF1A1A1E, 0xFF2E2E36,
                        0xFFFFFFFF, 0xFFB8B8C2, 0xFFA1A1B0, 0xFFE2E8F0};
            case THEME_AMOLED_NEON:
            default:
                return new int[]{0xFF05060A, 0xFF0E1118, 0xFF161B26, 0xFF232B3D,
                        0xFFF1F5F9, 0xFF94A3B8, 0xFF94A3B8, 0xFF39FF14};
        }
    }

    /** Resolve live accent: theme override wins when enabled, otherwise preset accent. */
    public static int resolveThemeAccent(Settings s, EqPreset p) {
        int theme = s != null ? s.appTheme : THEME_AMOLED_NEON;
        int[] pal = themePalette(theme);
        if (s != null && s.themeOverrideAccent) return pal[7];
        return (p != null && p.accentColor != 0) ? p.accentColor : pal[7];
    }

    /** Resolve static glow color for an orb theme (Aurora animates live in BubbleOrbView). */
    public static int orbThemeColor(int theme, int presetAccent) {
        switch (theme) {
            case ORB_THEME_PRESET:  return presetAccent != 0 ? presetAccent : DEFAULT_ACCENT;
            case ORB_THEME_CYBER:   return 0xFF00E5FF;
            case ORB_THEME_PLASMA:  return 0xFFFF2E93;
            case ORB_THEME_SOLAR:   return 0xFFFFB300;
            case ORB_THEME_VIOLET:  return 0xFFB388FF;
            case ORB_THEME_CRIMSON: return 0xFFFF1744;
            case ORB_THEME_AURORA:  return 0xFF00FFA3;
            case ORB_THEME_EMERALD:
            default:                return DEFAULT_ACCENT;
        }
    }

    /**
     * Pure flick classifier for the floating orb. Only quick swipes (&lt; 260ms and &gt;= minDistPx)
     * count as flicks; slower drags still reposition or dismiss the orb normally.
     */
    public static int classifyOrbFlick(float dx, float dy, long durationMs, float minDistPx) {
        if (durationMs <= 0L || durationMs >= 260L) return ORB_FLICK_NONE;
        if (!Float.isFinite(dx) || !Float.isFinite(dy) || minDistPx <= 0f) return ORB_FLICK_NONE;
        float absX = Math.abs(dx);
        float absY = Math.abs(dy);
        if (Math.max(absX, absY) < minDistPx) return ORB_FLICK_NONE;
        if (absX >= absY) {
            return dx > 0f ? ORB_FLICK_RIGHT : ORB_FLICK_LEFT;
        }
        return dy < 0f ? ORB_FLICK_UP : ORB_FLICK_DOWN;
    }

    public static final int HOOK_DUAL = 0;
    public static final int HOOK_GLOBAL = 1;
    public static final int HOOK_SESSION = 2;

    public static final float MAX_GAIN_DB = 18.0f;
    public static final int CURRENT_BACKUP_FORMAT_VERSION = 4;
    public static final int MAX_BACKUP_BYTES = 2 * 1024 * 1024;
    public static final int MAX_IMPORT_PRESETS = 500;
    public static final int MAX_IMPORT_BT_RULES = 200;
    public static final int MAX_IMPORT_APP_RULES = 500;

    public static final int[] ACCENT_PALETTE = new int[] {
            0xFF39FF14, // Neon Shocking Green (Main!)
            0xFF00E5FF, // Cyan
            0xFFFF2E93, // Neon Magenta
            0xFFFF3D00, // Fire Red
            0xFF00E676, // Emerald
            0xFFB388FF, // Electric Purple
            0xFFFFB300, // Hi-Fi Amber
            0xFF40C4FF, // Ice Blue
            0xFFFF6D00, // Sunset Orange
            0xFFC6FF00  // Acid Lime
    };

    public static final float[] ISO_CENTERS = new float[] {
            31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f
    };
    public static final String[] ISO_LABELS_10 = new String[] {
            "31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k"
    };
    public static final String[] ISO_LABELS_5 = new String[] {
            "45", "180", "750", "3k", "12k"
    };

    public static final float[] SUB_CENTERS = new float[] {
            25f, 45f, 80f, 160f, 320f, 640f, 1250f, 2500f, 6000f, 14000f
    };
    public static final String[] SUB_LABELS_10 = new String[] {
            "25", "45", "80", "160", "320", "640", "1.2k", "2.5k", "6k", "14k"
    };
    public static final String[] SUB_LABELS_5 = new String[] {
            "35", "110", "450", "1.8k", "9k"
    };

    // Classic 15-Band Pro 2/3-Octave Studio EQ
    public static final float[] PRO15_CENTERS = new float[] {
            25f, 40f, 63f, 100f, 160f, 250f, 400f, 630f, 1000f, 1600f, 2500f, 4000f, 6300f, 10000f, 16000f
    };
    public static final String[] PRO15_LABELS = new String[] {
            "25", "40", "63", "100", "160", "250", "400", "630", "1k", "1.6k", "2.5k", "4k", "6.3k", "10k", "16k"
    };

    public static class EqPreset {
        public String id;
        public String name;
        public int accentColor = DEFAULT_ACCENT;
        public boolean builtIn = false;
        public boolean favorite = false;
        public boolean pinnedCar = false;
        public float[] bands10 = new float[10];
        public float[] bands15 = new float[15];
        public float bassBoost = 0f;       // 0..100
        public int bassStyle = BASS_TIGHT; // 0..2
        public float punchMbc = 25f;       // 0..100
        public float preampDb = 0f;        // -12..+12
        public float limiter = 65f;        // 0..100
        public float virtualizer = 0f;     // 0..100
        public float balance = 0f;         // -100..+100
        public int reverbMode = REVERB_OFF;// 0..4
        public boolean carSubMode = false;
        public boolean subSonicFilter = false; // #1 20-30Hz rumble cut
        public int crossoverHz = 0;            // 0=Off, or 30..120 Hz high-pass door-rattle crossover
        public boolean subExciter = false;     // tight upper-bass harmonic punch exciter
        public boolean analogWarmth = false;   // #2 harmonic warmth exciter
        public boolean crossfeed = false;      // #5 legacy headphone crossfeed toggle
        public float crossfeedAmount = 0f;     // 0..100% adjustable headphone crossfeed
        public float stereoWidth = 50f;        // 0..100% (50=neutral, <50 focused, >50 wide 3D stage)
        public float vocalFocus = 0f;          // -50..+50% center vocal presence sculpt
        public boolean parametricEnabled = false;
        public float[] peqFreqs = Arrays.copyOf(DEFAULT_PEQ_FREQS, PEQ_BANDS);
        public float[] peqGains = new float[PEQ_BANDS];
        public float[] peqQ = Arrays.copyOf(DEFAULT_PEQ_Q, PEQ_BANDS);
        public boolean nightWhisper = false;   // #6 late-night dialogue compressor
        public int limiterCeilingMode = LIM_SAFE; // #8 0=-0.1dB, 1=-1.0dB, 2=-3.0dB
        public float bassTiltDb = 0f;          // #9 -6..+6 dB quick bass tilt
        public float trebleTiltDb = 0f;        // #9 -6..+6 dB quick treble tilt
        public String tags = "";               // #17 e.g. "#Car #Bass"
        public String notes = "";              // #17 custom preset note
        public long lastUsedAt = 0L;           // timestamp of last selection
        public int useCount = 0;               // number of times selected

        public EqPreset copy(String newId, String newName, boolean isBuiltIn) {
            float[] b10 = normalized10(this);
            float[] b15 = normalized15(this);
            EqPreset p = new EqPreset();
            p.id = newId;
            p.name = newName;
            p.accentColor = accentColor;
            p.builtIn = isBuiltIn;
            p.favorite = favorite;
            p.pinnedCar = pinnedCar;
            p.bands10 = b10;
            p.bands15 = b15;
            p.bassBoost = bassBoost;
            p.bassStyle = bassStyle;
            p.punchMbc = punchMbc;
            p.preampDb = preampDb;
            p.limiter = limiter;
            p.virtualizer = virtualizer;
            p.balance = balance;
            p.reverbMode = reverbMode;
            p.carSubMode = carSubMode;
            p.subSonicFilter = subSonicFilter;
            p.crossoverHz = crossoverHz;
            p.subExciter = subExciter;
            p.analogWarmth = analogWarmth;
            p.crossfeed = crossfeed;
            p.crossfeedAmount = crossfeedAmount;
            p.stereoWidth = stereoWidth;
            p.vocalFocus = vocalFocus;
            p.parametricEnabled = parametricEnabled;
            p.peqFreqs = normalizePeqFreqs(peqFreqs);
            p.peqGains = normalizePeqGains(peqGains);
            p.peqQ = normalizePeqQ(peqQ);
            p.nightWhisper = nightWhisper;
            p.limiterCeilingMode = limiterCeilingMode;
            p.bassTiltDb = bassTiltDb;
            p.trebleTiltDb = trebleTiltDb;
            p.tags = tags != null ? tags : "";
            p.notes = notes != null ? notes : "";
            p.lastUsedAt = lastUsedAt;
            p.useCount = useCount;
            return p;
        }

        /** Put {@code src}'s DSP fields back onto this preset. Band arrays are not shared. */
        void restoreFrom(EqPreset src) {
            if (src == null) return;
            EqPreset c = src.copy(id, src.name, src.builtIn);
            name = c.name;
            accentColor = c.accentColor;
            builtIn = c.builtIn;
            favorite = c.favorite;
            pinnedCar = c.pinnedCar;
            bands10 = c.bands10;
            bands15 = c.bands15;
            bassBoost = c.bassBoost;
            bassStyle = c.bassStyle;
            punchMbc = c.punchMbc;
            preampDb = c.preampDb;
            limiter = c.limiter;
            virtualizer = c.virtualizer;
            balance = c.balance;
            reverbMode = c.reverbMode;
            carSubMode = c.carSubMode;
            subSonicFilter = c.subSonicFilter;
            crossoverHz = c.crossoverHz;
            subExciter = c.subExciter;
            analogWarmth = c.analogWarmth;
            crossfeed = c.crossfeed;
            crossfeedAmount = c.crossfeedAmount;
            stereoWidth = c.stereoWidth;
            vocalFocus = c.vocalFocus;
            parametricEnabled = c.parametricEnabled;
            peqFreqs = c.peqFreqs;
            peqGains = c.peqGains;
            peqQ = c.peqQ;
            nightWhisper = c.nightWhisper;
            limiterCeilingMode = c.limiterCeilingMode;
            bassTiltDb = c.bassTiltDb;
            trebleTiltDb = c.trebleTiltDb;
            tags = c.tags;
            notes = c.notes;
            lastUsedAt = c.lastUsedAt;
            useCount = c.useCount;
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("name", name);
                o.put("accentColor", accentColor);
                o.put("builtIn", builtIn);
                o.put("favorite", favorite);
                o.put("pinnedCar", pinnedCar);
                float[] b10 = normalized10(this);
                float[] b15 = normalized15(this);
                JSONArray arr10 = new JSONArray();
                for (int i = 0; i < 10; i++) arr10.put((double) b10[i]);
                o.put("bands10", arr10);
                JSONArray arr15 = new JSONArray();
                for (int i = 0; i < 15; i++) arr15.put((double) b15[i]);
                o.put("bands15", arr15);
                o.put("bassBoost", (double) bassBoost);
                o.put("bassStyle", bassStyle);
                o.put("punchMbc", (double) punchMbc);
                o.put("preampDb", (double) preampDb);
                o.put("limiter", (double) limiter);
                o.put("virtualizer", (double) virtualizer);
                o.put("balance", (double) balance);
                o.put("reverbMode", reverbMode);
                o.put("carSubMode", carSubMode);
                o.put("subSonicFilter", subSonicFilter);
                o.put("crossoverHz", crossoverHz);
                o.put("subExciter", subExciter);
                o.put("analogWarmth", analogWarmth);
                o.put("crossfeed", crossfeed || crossfeedAmount > 0.5f);
                o.put("crossfeedAmount", (double) clamp(crossfeedAmount, 0f, 100f));
                o.put("stereoWidth", (double) clamp(stereoWidth, 0f, 100f));
                o.put("vocalFocus", (double) clamp(vocalFocus, -50f, 50f));
                o.put("parametricEnabled", parametricEnabled);
                float[] pf = normalizePeqFreqs(peqFreqs);
                float[] pg = normalizePeqGains(peqGains);
                float[] pq = normalizePeqQ(peqQ);
                JSONArray pfa = new JSONArray();
                JSONArray pga = new JSONArray();
                JSONArray pqa = new JSONArray();
                for (int i = 0; i < PEQ_BANDS; i++) {
                    pfa.put((double) pf[i]);
                    pga.put((double) pg[i]);
                    pqa.put((double) pq[i]);
                }
                o.put("peqFreqs", pfa);
                o.put("peqGains", pga);
                o.put("peqQ", pqa);
                o.put("nightWhisper", nightWhisper);
                o.put("limiterCeilingMode", limiterCeilingMode);
                o.put("bassTiltDb", (double) bassTiltDb);
                o.put("trebleTiltDb", (double) trebleTiltDb);
                o.put("tags", tags != null ? tags : "");
                o.put("notes", notes != null ? notes : "");
                o.put("lastUsedAt", lastUsedAt);
                o.put("useCount", useCount);
            } catch (Exception ignored) {}
            return o;
        }

        public static EqPreset fromJson(JSONObject o) {
            EqPreset p = new EqPreset();
            p.id = optStr(o, "id", "");
            if (p.id.isEmpty()) p.id = "usr_" + UUID.randomUUID().toString().substring(0, 8);
            p.name = optStr(o, "name", "");
            if (p.name.isEmpty()) p.name = "Custom";
            p.accentColor = o.optInt("accentColor", DEFAULT_ACCENT);
            p.builtIn = o.optBoolean("builtIn", false);
            p.favorite = o.optBoolean("favorite", false);
            p.pinnedCar = o.optBoolean("pinnedCar", false);
            JSONArray arr10 = o.optJSONArray("bands10");
            if (arr10 != null) {
                for (int i = 0; i < Math.min(10, arr10.length()); i++) {
                    p.bands10[i] = clamp((float) arr10.optDouble(i, 0.0), -MAX_GAIN_DB, MAX_GAIN_DB);
                }
            }
            JSONArray arr15 = o.optJSONArray("bands15");
            if (arr15 != null && arr15.length() >= 15) {
                for (int i = 0; i < 15; i++) {
                    p.bands15[i] = clamp((float) arr15.optDouble(i, 0.0), -MAX_GAIN_DB, MAX_GAIN_DB);
                }
            } else {
                p.bands15 = resample10To15(p.bands10);
            }
            p.bassBoost = clamp((float) o.optDouble("bassBoost", 0.0), 0f, 100f);
            p.bassStyle = Math.max(0, Math.min(2, o.optInt("bassStyle", BASS_TIGHT)));
            p.punchMbc = clamp((float) o.optDouble("punchMbc", 25.0), 0f, 100f);
            p.preampDb = clamp((float) o.optDouble("preampDb", 0.0), -12f, 12f);
            p.limiter = clamp((float) o.optDouble("limiter", 65.0), 0f, 100f);
            p.virtualizer = clamp((float) o.optDouble("virtualizer", 0.0), 0f, 100f);
            p.balance = clamp((float) o.optDouble("balance", 0.0), -100f, 100f);
            p.reverbMode = Math.max(0, Math.min(4, o.optInt("reverbMode", REVERB_OFF)));
            p.carSubMode = o.optBoolean("carSubMode", false);
            p.subSonicFilter = o.optBoolean("subSonicFilter", false);
            int rawXo = o.optInt("crossoverHz", 0);
            p.crossoverHz = rawXo <= 0 ? 0 : Math.max(30, Math.min(120, rawXo));
            p.subExciter = o.optBoolean("subExciter", false);
            p.analogWarmth = o.optBoolean("analogWarmth", false);
            p.crossfeed = o.optBoolean("crossfeed", false);
            if (o.has("crossfeedAmount")) {
                p.crossfeedAmount = clamp((float) o.optDouble("crossfeedAmount", 0.0), 0f, 100f);
                p.crossfeed = p.crossfeedAmount > 0.5f;
            } else {
                p.crossfeedAmount = p.crossfeed ? 50f : 0f;
            }
            p.stereoWidth = clamp((float) o.optDouble("stereoWidth", 50.0), 0f, 100f);
            p.vocalFocus = clamp((float) o.optDouble("vocalFocus", 0.0), -50f, 50f);
            p.parametricEnabled = o.optBoolean("parametricEnabled", false);
            JSONArray pfa = o.optJSONArray("peqFreqs");
            if (pfa != null) {
                for (int i = 0; i < Math.min(PEQ_BANDS, pfa.length()); i++) {
                    p.peqFreqs[i] = clamp((float) pfa.optDouble(i, DEFAULT_PEQ_FREQS[i]), 20f, 18000f);
                }
            }
            JSONArray pga = o.optJSONArray("peqGains");
            if (pga != null) {
                for (int i = 0; i < Math.min(PEQ_BANDS, pga.length()); i++) {
                    p.peqGains[i] = clamp((float) pga.optDouble(i, 0.0), -15f, 15f);
                }
            }
            JSONArray pqa = o.optJSONArray("peqQ");
            if (pqa != null) {
                for (int i = 0; i < Math.min(PEQ_BANDS, pqa.length()); i++) {
                    p.peqQ[i] = clamp((float) pqa.optDouble(i, DEFAULT_PEQ_Q[i]), 0.4f, 8.0f);
                }
            }
            p.nightWhisper = o.optBoolean("nightWhisper", false);
            p.limiterCeilingMode = Math.max(0, Math.min(2, o.optInt("limiterCeilingMode", LIM_SAFE)));
            p.bassTiltDb = clamp((float) o.optDouble("bassTiltDb", 0.0), -6f, 6f);
            p.trebleTiltDb = clamp((float) o.optDouble("trebleTiltDb", 0.0), -6f, 6f);
            p.tags = optStr(o, "tags", "");
            p.notes = optStr(o, "notes", "");
            p.lastUsedAt = Math.max(0L, o.optLong("lastUsedAt", 0L));
            p.useCount = Math.max(0, o.optInt("useCount", 0));
            return p;
        }
    }

    public static class AppPresetRule {
        public String packageName;
        public String appLabel;
        public String presetId;
        public boolean enabled = true;

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("packageName", packageName);
                o.put("appLabel", appLabel);
                o.put("presetId", presetId);
                o.put("enabled", enabled);
            } catch (Exception ignored) {}
            return o;
        }

        public static AppPresetRule fromJson(JSONObject o) {
            AppPresetRule r = new AppPresetRule();
            r.packageName = o.optString("packageName", "");
            r.appLabel = o.optString("appLabel", "Music App");
            r.presetId = o.optString("presetId", "car_bass");
            r.enabled = o.optBoolean("enabled", true);
            return r;
        }
    }

    public static class BtDeviceRule {
        public String address;
        public String name;
        public boolean autoStart = false;
        public String presetId = "car_bass";
        public boolean setVolume = false;
        public int volumePercent = 90;
        public boolean autoCarMode = false;

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("address", address);
                o.put("name", name);
                o.put("autoStart", autoStart);
                o.put("presetId", presetId);
                o.put("setVolume", setVolume);
                o.put("volumePercent", volumePercent);
                o.put("autoCarMode", autoCarMode);
            } catch (Exception ignored) {}
            return o;
        }

        public static BtDeviceRule fromJson(JSONObject o) {
            BtDeviceRule r = new BtDeviceRule();
            r.address = o.optString("address", "");
            r.name = o.optString("name", "Bluetooth Device");
            r.autoStart = o.optBoolean("autoStart", false);
            r.presetId = o.optString("presetId", "car_bass");
            r.setVolume = o.optBoolean("setVolume", false);
            r.volumePercent = Math.max(0, Math.min(100, o.optInt("volumePercent", 90)));
            r.autoCarMode = o.optBoolean("autoCarMode", false);
            return r;
        }
    }

    public static class Settings {
        public boolean eqEnabled = true;
        public int bandMode = BANDS_10; // 0=5B, 1=10B, 2=15B Pro
        public boolean curveViewMode = false;
        public boolean brushMode = false;
        public boolean presetLocked = false;
        public boolean autoGain = true;
        public boolean autoLoudness = false;
        public boolean monoAudio = false;
        public boolean hapticsEnabled = true;
        public boolean reactiveGlow = true;
        public boolean highwayBoost = false;
        public boolean carVizBackdrop = true;
        public boolean wiredAutoSwitch = true;
        public String wiredPresetId = "headphones";
        public int visualizerMode = VIZ_BARS;
        public int hookMode = HOOK_DUAL;
        public boolean startOnBoot = true;
        public boolean carKeepScreenOn = true;
        public boolean bubbleEnabled = false;
        public boolean bubbleAutoOnBt = false;
        public int bubbleY = 380;
        public boolean bubbleRightEdge = true;
        public boolean morphPadVisible = false;
        public boolean tiltBarVisible = false;    // #9 quick Bass/Treble tilt macro sliders
        public boolean smoothGainRamp = true;     // #7 clickless 250ms fade on switch
        public boolean vizEqOverlay = true;       // #11 FabFilter-style EQ curve on live spectrum
        public int vizDecaySpeed = 1;             // #13 0=Slow, 1=Med, 2=Fast
        public boolean vizGradientBars = false;   // #14 multi-color cyberpunk gradient spectrum
        public int vizSeed = 1337;                // procedural seed for ∞ Infinite visuals
        public boolean vizAutoCycle = false;      // auto-rotate / remix visuals every 20s
        public boolean vizTapToSwitch = true;     // tap visualizer canvas to switch / remix
        public boolean vizTallCanvas = false;     // expanded tall visualizer height on deck
        public int vizPalette = VIZ_PAL_ACCENT;   // 0..8 custom visualizer color palette
        public int vizGlowIntensity = 1;          // 0=Subtle, 1=Normal, 2=Hyper
        public int vizParticleDensity = 1;        // 0=Light, 1=Normal, 2=Dense
        public boolean vizFullscreenKeepScreenOn = true; // keep screen awake in Full-Screen Visualizer
        public boolean showCrossoverControls = true;     // show HPF Crossover & Sub Exciter in Knob Rack
        public boolean localPlayerEnabled = false;       // show Local Offline Music player card on Deck
        public boolean showParametricEq = true;          // show 5-band Parametric EQ card on Deck
        public boolean outputProfilesEnabled = true;     // auto-switch presets across Speaker / Wired / USB DAC / BT
        public boolean showOutputBindBar = true;         // show quick "Bind to Output" bar on Deck
        public String usbPresetId = "headphones";        // auto preset for USB-C DAC audio
        public int useCaseMode = USE_MODE_NONE;          // 0=Off, 1=Podcast, 2=Movie, 3=Gaming, 4=Whisper
        public boolean showUseCaseBar = true;            // show One-Tap Use-Case DSP mode strip on Deck
        public boolean showSpatialControls = true;       // show Crossfeed & 3D Stereo Stage sliders in Knob Rack
        public int presetSortMode = SORT_DEFAULT;        // 0..4 Preset Library sort order
        public boolean showPresetPowerTools = true;      // show sort/tag filter, blend & duplicate tools in Presets
        public boolean compactDeckMode = false;   // #15 Zen mode (collapse viz/knobs)
        public String comparePresetId = null;     // #16 A/B/C comparison B-slot preset
        public boolean bottomBarPulse = true;     // #20 bass-reactive bottom bar glow
        public boolean orbBeatReactive = true;    // #21 audio-reactive 3D orb
        public int orbSizeMode = 1;               // #22 0=Small(60), 1=Med(74), 2=Large(88)
        public boolean orbAutoFade = true;        // #22 fade idle orb to 45% opacity
        public int orbDoubleTapAction = ORB_DT_POPUP; // #23 double-tap shortcut
        public String orbLetter = "K";            // #24 custom monogram inside orb
        public boolean orbAutoTuckLandscape = false; // #25 slim edge tab in landscape
        public int orbTheme = ORB_THEME_EMERALD;     // 0..7 3D orb glow theme
        public boolean orbFlickEnabled = false;      // quick flick gestures on floating orb
        public int orbFlickHorizMode = 0;            // 0=Next/Prev Track, 1=Next/Prev Preset, 2=Vol Up/Down
        public int orbFlickVertMode = 0;             // 0=PlayPause/ToggleEQ, 1=BassBoost/Highway, 2=Car/App
        public boolean orbLongPressEnabled = false;  // 0.6s hold shortcut on floating orb
        public int orbLongPressAction = ORB_LP_PLAY_PAUSE; // 0..4 long-press action
        public int appTheme = THEME_AMOLED_NEON;     // 0..5 OLED theme palette
        public boolean themeOverrideAccent = false;  // lock theme accent over preset accent colors
        public boolean deckShowYouTube = true;       // show YouTube player card on Deck
        public boolean deckShowPresetStrip = true;   // show quick preset strip on Deck
        public boolean deckShowKnobRack = true;      // show Bass/DSP knob rack on Deck
        public boolean deckEqOnTop = false;          // place EQ Deck above YouTube player card
        public boolean carVoiceAnnounce = false;  // #28 TTS preset announcement
        public boolean carNightDim = false;       // #30 low-glare night dash
        public boolean carGpsHighway = false;     // #31 GPS speed-linked HWY boost
        public boolean perAppAutoSwitch = false;  // #37 per-app auto-preset profiles
        public boolean lowPowerVisuals = false;   // PR3 reduce viz/orb capture while screen off/hidden
        public boolean waveGestureEnabled = false; // Hand-wave-over-proximity-sensor track skip
        public boolean waveHoldPlayPause = false;  // Cover & hold proximity sensor (1s) for play/pause
        public boolean shakeSkipEnabled = false;   // Shake phone (accelerometer) to skip to next track
        public boolean carSpeedSensitiveEq = false; // Smooth GPS speed-proportional road-noise EQ & gain boost
        public boolean btAutoSwitch = false;          // apply default preset on any BT connect
        public String btDefaultPresetId = "car_bass";  // default preset for BT when no per-device rule matches
        public String activePresetId = "car_bass";
        public String phonePresetId = "phone_speaker";

        /**
         * Field-for-field snapshot (audit P2-3). The engine applies one of these per pass, so a
         * toggle landing mid-apply cannot produce a curve assembled from two different states.
         * Keep this in sync with the fields above and with {@link #toJson()}; a field missing here
         * is a field the engine silently reads as a default.
         */
        public Settings copy() {
            Settings c = new Settings();
            c.eqEnabled = eqEnabled;
            c.bandMode = bandMode;
            c.curveViewMode = curveViewMode;
            c.brushMode = brushMode;
            c.presetLocked = presetLocked;
            c.autoGain = autoGain;
            c.autoLoudness = autoLoudness;
            c.monoAudio = monoAudio;
            c.hapticsEnabled = hapticsEnabled;
            c.reactiveGlow = reactiveGlow;
            c.highwayBoost = highwayBoost;
            c.carVizBackdrop = carVizBackdrop;
            c.wiredAutoSwitch = wiredAutoSwitch;
            c.wiredPresetId = wiredPresetId;
            c.visualizerMode = visualizerMode;
            c.hookMode = hookMode;
            c.startOnBoot = startOnBoot;
            c.carKeepScreenOn = carKeepScreenOn;
            c.bubbleEnabled = bubbleEnabled;
            c.bubbleAutoOnBt = bubbleAutoOnBt;
            c.bubbleY = bubbleY;
            c.bubbleRightEdge = bubbleRightEdge;
            c.morphPadVisible = morphPadVisible;
            c.tiltBarVisible = tiltBarVisible;
            c.smoothGainRamp = smoothGainRamp;
            c.vizEqOverlay = vizEqOverlay;
            c.vizDecaySpeed = vizDecaySpeed;
            c.vizGradientBars = vizGradientBars;
            c.vizSeed = vizSeed;
            c.vizAutoCycle = vizAutoCycle;
            c.vizTapToSwitch = vizTapToSwitch;
            c.vizTallCanvas = vizTallCanvas;
            c.vizPalette = vizPalette;
            c.vizGlowIntensity = vizGlowIntensity;
            c.vizParticleDensity = vizParticleDensity;
            c.vizFullscreenKeepScreenOn = vizFullscreenKeepScreenOn;
            c.showCrossoverControls = showCrossoverControls;
            c.localPlayerEnabled = localPlayerEnabled;
            c.showParametricEq = showParametricEq;
            c.outputProfilesEnabled = outputProfilesEnabled;
            c.showOutputBindBar = showOutputBindBar;
            c.usbPresetId = usbPresetId;
            c.useCaseMode = useCaseMode;
            c.showUseCaseBar = showUseCaseBar;
            c.showSpatialControls = showSpatialControls;
            c.presetSortMode = presetSortMode;
            c.showPresetPowerTools = showPresetPowerTools;
            c.compactDeckMode = compactDeckMode;
            c.comparePresetId = comparePresetId;
            c.bottomBarPulse = bottomBarPulse;
            c.orbBeatReactive = orbBeatReactive;
            c.orbSizeMode = orbSizeMode;
            c.orbAutoFade = orbAutoFade;
            c.orbDoubleTapAction = orbDoubleTapAction;
            c.orbLetter = orbLetter;
            c.orbAutoTuckLandscape = orbAutoTuckLandscape;
            c.orbTheme = orbTheme;
            c.orbFlickEnabled = orbFlickEnabled;
            c.orbFlickHorizMode = orbFlickHorizMode;
            c.orbFlickVertMode = orbFlickVertMode;
            c.orbLongPressEnabled = orbLongPressEnabled;
            c.orbLongPressAction = orbLongPressAction;
            c.appTheme = appTheme;
            c.themeOverrideAccent = themeOverrideAccent;
            c.deckShowYouTube = deckShowYouTube;
            c.deckShowPresetStrip = deckShowPresetStrip;
            c.deckShowKnobRack = deckShowKnobRack;
            c.deckEqOnTop = deckEqOnTop;
            c.carVoiceAnnounce = carVoiceAnnounce;
            c.carNightDim = carNightDim;
            c.carGpsHighway = carGpsHighway;
            c.perAppAutoSwitch = perAppAutoSwitch;
            c.lowPowerVisuals = lowPowerVisuals;
            c.waveGestureEnabled = waveGestureEnabled;
            c.waveHoldPlayPause = waveHoldPlayPause;
            c.shakeSkipEnabled = shakeSkipEnabled;
            c.carSpeedSensitiveEq = carSpeedSensitiveEq;
            c.btAutoSwitch = btAutoSwitch;
            c.btDefaultPresetId = btDefaultPresetId;
            c.activePresetId = activePresetId;
            c.phonePresetId = phonePresetId;
            return c;
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("eqEnabled", eqEnabled);
                o.put("bandMode", bandMode);
                o.put("tenBandMode", bandMode >= BANDS_10);
                o.put("curveViewMode", curveViewMode);
                o.put("brushMode", brushMode);
                o.put("presetLocked", presetLocked);
                o.put("autoGain", autoGain);
                o.put("autoLoudness", autoLoudness);
                o.put("monoAudio", monoAudio);
                o.put("hapticsEnabled", hapticsEnabled);
                o.put("reactiveGlow", reactiveGlow);
                o.put("highwayBoost", highwayBoost);
                o.put("carVizBackdrop", carVizBackdrop);
                o.put("wiredAutoSwitch", wiredAutoSwitch);
                o.put("wiredPresetId", wiredPresetId);
                o.put("visualizerMode", visualizerMode);
                o.put("hookMode", hookMode);
                o.put("startOnBoot", startOnBoot);
                o.put("carKeepScreenOn", carKeepScreenOn);
                o.put("bubbleEnabled", bubbleEnabled);
                o.put("bubbleAutoOnBt", bubbleAutoOnBt);
                o.put("bubbleY", bubbleY);
                o.put("bubbleRightEdge", bubbleRightEdge);
                o.put("morphPadVisible", morphPadVisible);
                o.put("tiltBarVisible", tiltBarVisible);
                o.put("smoothGainRamp", smoothGainRamp);
                o.put("vizEqOverlay", vizEqOverlay);
                o.put("vizDecaySpeed", vizDecaySpeed);
                o.put("vizGradientBars", vizGradientBars);
                o.put("vizSeed", vizSeed);
                o.put("vizAutoCycle", vizAutoCycle);
                o.put("vizTapToSwitch", vizTapToSwitch);
                o.put("vizTallCanvas", vizTallCanvas);
                o.put("vizPalette", vizPalette);
                o.put("vizGlowIntensity", vizGlowIntensity);
                o.put("vizParticleDensity", vizParticleDensity);
                o.put("vizFullscreenKeepScreenOn", vizFullscreenKeepScreenOn);
                o.put("showCrossoverControls", showCrossoverControls);
                o.put("localPlayerEnabled", localPlayerEnabled);
                o.put("showParametricEq", showParametricEq);
                o.put("outputProfilesEnabled", outputProfilesEnabled);
                o.put("showOutputBindBar", showOutputBindBar);
                if (usbPresetId != null) o.put("usbPresetId", usbPresetId);
                o.put("useCaseMode", useCaseMode);
                o.put("showUseCaseBar", showUseCaseBar);
                o.put("showSpatialControls", showSpatialControls);
                o.put("presetSortMode", presetSortMode);
                o.put("showPresetPowerTools", showPresetPowerTools);
                o.put("compactDeckMode", compactDeckMode);
                if (comparePresetId != null) o.put("comparePresetId", comparePresetId);
                o.put("bottomBarPulse", bottomBarPulse);
                o.put("orbBeatReactive", orbBeatReactive);
                o.put("orbSizeMode", orbSizeMode);
                o.put("orbAutoFade", orbAutoFade);
                o.put("orbDoubleTapAction", orbDoubleTapAction);
                o.put("orbLetter", orbLetter != null ? orbLetter : "K");
                o.put("orbAutoTuckLandscape", orbAutoTuckLandscape);
                o.put("orbTheme", orbTheme);
                o.put("orbFlickEnabled", orbFlickEnabled);
                o.put("orbFlickHorizMode", orbFlickHorizMode);
                o.put("orbFlickVertMode", orbFlickVertMode);
                o.put("orbLongPressEnabled", orbLongPressEnabled);
                o.put("orbLongPressAction", orbLongPressAction);
                o.put("appTheme", appTheme);
                o.put("themeOverrideAccent", themeOverrideAccent);
                o.put("deckShowYouTube", deckShowYouTube);
                o.put("deckShowPresetStrip", deckShowPresetStrip);
                o.put("deckShowKnobRack", deckShowKnobRack);
                o.put("deckEqOnTop", deckEqOnTop);
                o.put("carVoiceAnnounce", carVoiceAnnounce);
                o.put("carNightDim", carNightDim);
                o.put("carGpsHighway", carGpsHighway);
                o.put("perAppAutoSwitch", perAppAutoSwitch);
                o.put("lowPowerVisuals", lowPowerVisuals);
                o.put("waveGestureEnabled", waveGestureEnabled);
                o.put("waveHoldPlayPause", waveHoldPlayPause);
                o.put("shakeSkipEnabled", shakeSkipEnabled);
                o.put("carSpeedSensitiveEq", carSpeedSensitiveEq);
                o.put("btAutoSwitch", btAutoSwitch);
                o.put("btDefaultPresetId", btDefaultPresetId);
                o.put("activePresetId", activePresetId);
                o.put("phonePresetId", phonePresetId);
            } catch (Exception ignored) {}
            return o;
        }

        /**
         * Apply only the keys the incoming document actually carries, keeping the current
         * value for anything absent (audit P2-2: an import used to reset missing settings).
         */
        static Settings mergeFrom(Settings base, JSONObject incoming) {
            if (incoming == null) return base;
            JSONObject merged = base != null ? base.toJson() : new JSONObject();
            Iterator<String> keys = incoming.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                try {
                    merged.put(key, incoming.get(key));
                } catch (Exception ignored) {}
            }
            return fromJson(merged);
        }

        public static Settings fromJson(JSONObject o) {
            Settings s = new Settings();
            if (o == null) return s;
            s.eqEnabled = o.optBoolean("eqEnabled", true);
            if (o.has("bandMode")) {
                s.bandMode = Math.max(0, Math.min(2, o.optInt("bandMode", BANDS_10)));
            } else {
                s.bandMode = o.optBoolean("tenBandMode", true) ? BANDS_10 : BANDS_5;
            }
            s.curveViewMode = o.optBoolean("curveViewMode", false);
            s.brushMode = o.optBoolean("brushMode", false);
            s.presetLocked = o.optBoolean("presetLocked", false);
            s.autoGain = o.optBoolean("autoGain", true);
            s.autoLoudness = o.optBoolean("autoLoudness", false);
            s.monoAudio = o.optBoolean("monoAudio", false);
            s.hapticsEnabled = o.optBoolean("hapticsEnabled", true);
            s.reactiveGlow = o.optBoolean("reactiveGlow", true);
            s.highwayBoost = o.optBoolean("highwayBoost", false);
            s.carVizBackdrop = o.optBoolean("carVizBackdrop", true);
            s.wiredAutoSwitch = o.optBoolean("wiredAutoSwitch", true);
            s.wiredPresetId = optStr(o, "wiredPresetId", "headphones");
            s.visualizerMode = Math.max(0, Math.min(VIZ_MODE_COUNT - 1, o.optInt("visualizerMode", VIZ_BARS)));
            s.hookMode = Math.max(0, Math.min(2, o.optInt("hookMode", HOOK_DUAL)));
            s.startOnBoot = o.optBoolean("startOnBoot", true);
            s.carKeepScreenOn = o.optBoolean("carKeepScreenOn", true);
            s.bubbleEnabled = o.optBoolean("bubbleEnabled", false);
            s.bubbleAutoOnBt = o.optBoolean("bubbleAutoOnBt", false);
            s.bubbleY = o.optInt("bubbleY", 380);
            s.bubbleRightEdge = o.optBoolean("bubbleRightEdge", true);
            s.morphPadVisible = o.optBoolean("morphPadVisible", false);
            s.tiltBarVisible = o.optBoolean("tiltBarVisible", false);
            s.smoothGainRamp = o.optBoolean("smoothGainRamp", true);
            s.vizEqOverlay = o.optBoolean("vizEqOverlay", true);
            s.vizDecaySpeed = Math.max(0, Math.min(2, o.optInt("vizDecaySpeed", 1)));
            s.vizGradientBars = o.optBoolean("vizGradientBars", false);
            s.vizSeed = o.optInt("vizSeed", 1337);
            s.vizAutoCycle = o.optBoolean("vizAutoCycle", false);
            s.vizTapToSwitch = o.optBoolean("vizTapToSwitch", true);
            s.vizTallCanvas = o.optBoolean("vizTallCanvas", false);
            s.vizPalette = Math.max(0, Math.min(VIZ_PALETTE_COUNT - 1, o.optInt("vizPalette", VIZ_PAL_ACCENT)));
            s.vizGlowIntensity = Math.max(0, Math.min(2, o.optInt("vizGlowIntensity", 1)));
            s.vizParticleDensity = Math.max(0, Math.min(2, o.optInt("vizParticleDensity", 1)));
            s.vizFullscreenKeepScreenOn = o.optBoolean("vizFullscreenKeepScreenOn", true);
            s.showCrossoverControls = o.optBoolean("showCrossoverControls", true);
            s.localPlayerEnabled = o.optBoolean("localPlayerEnabled", false);
            s.showParametricEq = o.optBoolean("showParametricEq", true);
            s.outputProfilesEnabled = o.optBoolean("outputProfilesEnabled", true);
            s.showOutputBindBar = o.optBoolean("showOutputBindBar", true);
            s.usbPresetId = optStr(o, "usbPresetId", "headphones");
            s.useCaseMode = Math.max(0, Math.min(USE_MODE_COUNT - 1, o.optInt("useCaseMode", USE_MODE_NONE)));
            s.showUseCaseBar = o.optBoolean("showUseCaseBar", true);
            s.showSpatialControls = o.optBoolean("showSpatialControls", true);
            s.presetSortMode = Math.max(0, Math.min(SORT_NAME, o.optInt("presetSortMode", SORT_DEFAULT)));
            s.showPresetPowerTools = o.optBoolean("showPresetPowerTools", true);
            s.compactDeckMode = o.optBoolean("compactDeckMode", false);
            s.comparePresetId = o.has("comparePresetId") ? optStr(o, "comparePresetId", null) : null;
            s.bottomBarPulse = o.optBoolean("bottomBarPulse", true);
            s.orbBeatReactive = o.optBoolean("orbBeatReactive", true);
            s.orbSizeMode = Math.max(0, Math.min(2, o.optInt("orbSizeMode", 1)));
            s.orbAutoFade = o.optBoolean("orbAutoFade", true);
            s.orbDoubleTapAction = Math.max(0, Math.min(3, o.optInt("orbDoubleTapAction", ORB_DT_POPUP)));
            String ol = optStr(o, "orbLetter", "K");
            s.orbLetter = firstCodePoint(ol, "K");
            s.orbAutoTuckLandscape = o.optBoolean("orbAutoTuckLandscape", false);
            s.orbTheme = Math.max(0, Math.min(ORB_THEME_COUNT - 1, o.optInt("orbTheme", ORB_THEME_EMERALD)));
            s.orbFlickEnabled = o.optBoolean("orbFlickEnabled", false);
            s.orbFlickHorizMode = Math.max(0, Math.min(2, o.optInt("orbFlickHorizMode", 0)));
            s.orbFlickVertMode = Math.max(0, Math.min(2, o.optInt("orbFlickVertMode", 0)));
            s.orbLongPressEnabled = o.optBoolean("orbLongPressEnabled", false);
            s.orbLongPressAction = Math.max(0, Math.min(4, o.optInt("orbLongPressAction", ORB_LP_PLAY_PAUSE)));
            s.appTheme = Math.max(0, Math.min(THEME_COUNT - 1, o.optInt("appTheme", THEME_AMOLED_NEON)));
            s.themeOverrideAccent = o.optBoolean("themeOverrideAccent", false);
            s.deckShowYouTube = o.optBoolean("deckShowYouTube", true);
            s.deckShowPresetStrip = o.optBoolean("deckShowPresetStrip", true);
            s.deckShowKnobRack = o.optBoolean("deckShowKnobRack", true);
            s.deckEqOnTop = o.optBoolean("deckEqOnTop", false);
            s.carVoiceAnnounce = o.optBoolean("carVoiceAnnounce", false);
            s.carNightDim = o.optBoolean("carNightDim", false);
            s.carGpsHighway = o.optBoolean("carGpsHighway", false);
            s.perAppAutoSwitch = o.optBoolean("perAppAutoSwitch", false);
            s.lowPowerVisuals = o.optBoolean("lowPowerVisuals", false);
            s.waveGestureEnabled = o.optBoolean("waveGestureEnabled", false);
            s.waveHoldPlayPause = o.optBoolean("waveHoldPlayPause", false);
            s.shakeSkipEnabled = o.optBoolean("shakeSkipEnabled", false);
            s.carSpeedSensitiveEq = o.optBoolean("carSpeedSensitiveEq", false);
            s.btAutoSwitch = o.optBoolean("btAutoSwitch", false);
            s.btDefaultPresetId = optStr(o, "btDefaultPresetId", "car_bass");
            s.activePresetId = optStr(o, "activePresetId", "car_bass");
            s.phonePresetId = optStr(o, "phonePresetId", "phone_speaker");
            return s;
        }
    }

    private static EqStore instance;

    /**
     * One background writer for every persisted change (audit P0-5). Encoding every preset
     * on the caller's thread was the most expensive thing the UI did per interaction.
     */
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "koker-store-writer");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    private boolean dirty = false;
    private boolean flushQueued = false;
    /** Orders disk writes so an older snapshot cannot clobber a newer one. Never take {@code this} while holding it. */
    private final Object WRITE_LOCK = new Object();
    private int snapGen;
    private int writtenGen;

    private final SharedPreferences prefs;
    private final List<EqPreset> presets = new ArrayList<>();
    private final List<BtDeviceRule> btRules = new ArrayList<>();
    private final List<AppPresetRule> appRules = new ArrayList<>();
    private volatile Settings settings = new Settings();
    /** DSP snapshot of the active preset taken when the lock turned on. Not persisted. */
    private EqPreset lockedSnapshot;

    public static synchronized EqStore get(Context ctx) {
        if (instance == null) {
            instance = new EqStore(ctx.getApplicationContext());
        }
        return instance;
    }

    private EqStore(Context ctx) {
        prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        load();
    }

    private void load() {
        presets.clear();
        btRules.clear();
        appRules.clear();
        String pJson = prefs.getString(KEY_PRESETS, null);
        if (pJson != null) {
            try {
                JSONArray arr = new JSONArray(pJson);
                for (int i = 0; i < arr.length(); i++) {
                    presets.add(EqPreset.fromJson(arr.getJSONObject(i)));
                }
            } catch (Exception e) {
                KokerLog.w("EqStore", "preset blob partially unreadable", e);
            }
        }
        if (presets.isEmpty()) {
            presets.addAll(createDefaultPresets());
        }

        String bJson = prefs.getString(KEY_BT_RULES, null);
        if (bJson != null) {
            try {
                JSONArray arr = new JSONArray(bJson);
                for (int i = 0; i < arr.length(); i++) {
                    btRules.add(BtDeviceRule.fromJson(arr.getJSONObject(i)));
                }
            } catch (Exception e) {
                KokerLog.w("EqStore", "Bluetooth rule blob partially unreadable", e);
            }
        }

        String aJson = prefs.getString(KEY_APP_RULES, null);
        if (aJson != null) {
            try {
                JSONArray arr = new JSONArray(aJson);
                for (int i = 0; i < arr.length(); i++) {
                    appRules.add(AppPresetRule.fromJson(arr.getJSONObject(i)));
                }
            } catch (Exception e) {
                KokerLog.w("EqStore", "per-app rule blob partially unreadable", e);
            }
        }
        if (appRules.isEmpty()) {
            appRules.addAll(createDefaultAppRules());
        }

        String sJson = prefs.getString(KEY_SETTINGS, null);
        if (sJson != null) {
            try {
                settings = Settings.fromJson(new JSONObject(sJson));
            } catch (Exception e) {
                settings = new Settings();
                KokerLog.w("EqStore", "settings blob unreadable; defaults restored", e);
            }
        }
        if (findPreset(settings.activePresetId) == null && !presets.isEmpty()) {
            settings.activePresetId = presets.get(0).id;
        }
        if (findPreset(settings.phonePresetId) == null && !presets.isEmpty()) {
            settings.phonePresetId = presets.get(0).id;
        }
        if (findPreset(settings.wiredPresetId) == null && !presets.isEmpty()) {
            settings.wiredPresetId = presets.get(0).id;
        }
        if (!prefs.getBoolean(KEY_NEON_GREEN_MIGRATED, false)) {
            for (EqPreset p : presets) {
                if (p.builtIn || p.id.equals(settings.activePresetId)) {
                    p.accentColor = DEFAULT_ACCENT;
                }
            }
            prefs.edit().putBoolean(KEY_NEON_GREEN_MIGRATED, true).apply();
            save();
        }
        if (settings.presetLocked) captureLockedSnapshot();
    }

    /** Caller holds the store lock, or this is {@link #load()} on the constructing thread. */
    private void captureLockedSnapshot() {
        EqPreset p = findPreset(settings.activePresetId);
        lockedSnapshot = p == null ? null : p.copy(p.id, p.name, p.builtIn);
    }

    private void revertLockedPreset(EqPreset mutated) {
        if (lockedSnapshot == null || mutated == null || mutated.id == null) return;
        if (!mutated.id.equals(lockedSnapshot.id)) return;
        mutated.restoreFrom(lockedSnapshot);
        EqPreset listed = findPreset(mutated.id);
        if (listed != null && listed != mutated) listed.restoreFrom(lockedSnapshot);
    }

    /**
     * Queue a write on the background writer. Repeated calls in quick succession collapse
     * into a single flush, so a drag that touches the store fifty times still encodes once.
     * The dirty/queued handshake is what guarantees no save is ever dropped between a
     * mutation and the writer picking it up.
     */
    public void save() {
        synchronized (this) {
            dirty = true;
            if (flushQueued) return;
            flushQueued = true;
        }
        try {
            WRITER.execute(this::drainWrites);
        } catch (Throwable t) {
            synchronized (this) { flushQueued = false; }
            saveNow();
        }
    }

    private void drainWrites() {
        while (true) {
            saveNow();
            synchronized (this) {
                if (!dirty) {
                    flushQueued = false;
                    return;
                }
            }
        }
    }

    /** Serialise and commit on the calling thread. Encodes copies taken at the start. */
    public void saveNow() {
        PersistSnap snap;
        synchronized (this) {
            dirty = false;
            snap = snapshotLocked(++snapGen);
        }
        writeSnap(snap, false);
    }

    /**
     * Synchronously persist when a write is pending. Lifecycle teardown calls this so an
     * in-flight {@link #save()} cannot be dropped when the process is going away.
     */
    public void flushSync() {
        PersistSnap snap;
        synchronized (this) {
            if (!dirty) return;
            dirty = false;
            snap = snapshotLocked(++snapGen);
        }
        writeSnap(snap, true);
    }

    /** Caller holds the store lock. Does not clear {@link #dirty} and does not bump {@link #snapGen}. */
    private PersistSnap snapshotLocked(int gen) {
        EqPreset[] presetSnap = new EqPreset[presets.size()];
        for (int i = 0; i < presets.size(); i++) {
            EqPreset p = presets.get(i);
            presetSnap[i] = p.copy(p.id, p.name, p.builtIn);
        }
        BtDeviceRule[] btSnap = new BtDeviceRule[btRules.size()];
        for (int i = 0; i < btRules.size(); i++) btSnap[i] = copyBtRule(btRules.get(i));
        AppPresetRule[] appSnap = new AppPresetRule[appRules.size()];
        for (int i = 0; i < appRules.size(); i++) appSnap[i] = copyAppRule(appRules.get(i));
        return new PersistSnap(gen, presetSnap, btSnap, appSnap, settings.copy());
    }

    private void writeSnap(PersistSnap snap, boolean syncCommit) {
        JSONArray pArr = new JSONArray();
        for (EqPreset p : snap.presets) pArr.put(p.toJson());
        JSONArray bArr = new JSONArray();
        for (BtDeviceRule r : snap.btRules) bArr.put(r.toJson());
        JSONArray aArr = new JSONArray();
        for (AppPresetRule r : snap.appRules) aArr.put(r.toJson());
        String settingsJson = snap.settings.toJson().toString();
        synchronized (WRITE_LOCK) {
            if (snap.gen < writtenGen) return;
            SharedPreferences.Editor ed = prefs.edit()
                    .putString(KEY_PRESETS, pArr.toString())
                    .putString(KEY_BT_RULES, bArr.toString())
                    .putString(KEY_APP_RULES, aArr.toString())
                    .putString(KEY_SETTINGS, settingsJson);
            if (syncCommit) {
                if (!ed.commit()) {
                    KokerLog.w("EqStore", "flushSync commit returned false");
                }
            } else {
                ed.apply();
            }
            writtenGen = snap.gen;
        }
    }

    private static BtDeviceRule copyBtRule(BtDeviceRule src) {
        BtDeviceRule r = new BtDeviceRule();
        if (src == null) return r;
        r.address = src.address;
        r.name = src.name;
        r.autoStart = src.autoStart;
        r.presetId = src.presetId;
        r.setVolume = src.setVolume;
        r.volumePercent = src.volumePercent;
        r.autoCarMode = src.autoCarMode;
        return r;
    }

    private static AppPresetRule copyAppRule(AppPresetRule src) {
        AppPresetRule r = new AppPresetRule();
        if (src == null) return r;
        r.packageName = src.packageName;
        r.appLabel = src.appLabel;
        r.presetId = src.presetId;
        r.enabled = src.enabled;
        return r;
    }

    private static final class PersistSnap {
        final int gen;
        final EqPreset[] presets;
        final BtDeviceRule[] btRules;
        final AppPresetRule[] appRules;
        final Settings settings;

        PersistSnap(int gen, EqPreset[] presets, BtDeviceRule[] btRules,
                    AppPresetRule[] appRules, Settings settings) {
            this.gen = gen;
            this.presets = presets;
            this.btRules = btRules;
            this.appRules = appRules;
            this.settings = settings;
        }
    }

    public synchronized List<AppPresetRule> getAppRules() { return new ArrayList<>(appRules); }

    public synchronized AppPresetRule findAppRule(String pkg) {
        if (pkg == null) return null;
        for (AppPresetRule r : appRules) {
            if (pkg.equalsIgnoreCase(r.packageName)) return r;
        }
        return null;
    }

    public synchronized void putAppRule(AppPresetRule rule) {
        for (int i = 0; i < appRules.size(); i++) {
            if (appRules.get(i).packageName.equalsIgnoreCase(rule.packageName)) {
                appRules.set(i, rule);
                save();
                return;
            }
        }
        appRules.add(rule);
        save();
    }

    private static List<AppPresetRule> createDefaultAppRules() {
        List<AppPresetRule> list = new ArrayList<>();
        list.add(makeAppRule("com.spotify.music", "Spotify", "car_bass", false));
        list.add(makeAppRule("com.google.android.apps.youtube.music", "YouTube Music", "edm_club", false));
        list.add(makeAppRule("com.google.android.youtube", "YouTube", "vocal_podcast", false));
        list.add(makeAppRule("com.audible.application", "Audible / Podcasts", "vocal_podcast", false));
        list.add(makeAppRule("com.soundcloud.android", "SoundCloud", "deep_sub", false));
        return list;
    }

    private static AppPresetRule makeAppRule(String pkg, String label, String presetId, boolean enabled) {
        AppPresetRule r = new AppPresetRule();
        r.packageName = pkg;
        r.appLabel = label;
        r.presetId = presetId;
        r.enabled = enabled;
        return r;
    }

    public static void smoothBands(EqPreset p) {
        if (p == null) return;
        ensureBandArrays(p);
        float[] s10 = new float[10];
        for (int i = 0; i < 10; i++) {
            float prev = i > 0 ? p.bands10[i - 1] : p.bands10[i];
            float next = i < 9 ? p.bands10[i + 1] : p.bands10[i];
            s10[i] = Math.round((prev * 0.25f + p.bands10[i] * 0.50f + next * 0.25f) * 10f) / 10f;
        }
        p.bands10 = s10;
        float[] s15 = new float[15];
        for (int i = 0; i < 15; i++) {
            float prev = i > 0 ? p.bands15[i - 1] : p.bands15[i];
            float next = i < 14 ? p.bands15[i + 1] : p.bands15[i];
            s15[i] = Math.round((prev * 0.25f + p.bands15[i] * 0.50f + next * 0.25f) * 10f) / 10f;
        }
        p.bands15 = s15;
    }

    public static String firstCodePoint(String raw, String fallback) {
        if (raw == null) return fallback;
        String t = raw.trim();
        if (t.isEmpty()) return fallback;
        try {
            int end = t.offsetByCodePoints(0, 1);
            return t.substring(0, end);
        } catch (Throwable ignored) {
            return t.substring(0, 1);
        }
    }

    public static String limiterCeilingLabel(int mode) {
        if (mode == LIM_LOUD) return "-0.1dB Loud";
        if (mode == LIM_STUDIO) return "-3.0dB Studio";
        return "-1.0dB Safe";
    }

    /** Plain-language label for the DSP hook mode, used by the Health Check diagnostics. */
    public static String hookModeLabel(int mode) {
        if (mode == HOOK_GLOBAL) return "Global output mix";
        if (mode == HOOK_SESSION) return "Active session only";
        return "Dual (session + global fallback)";
    }

    public synchronized int restoreFactoryPresets() {
        List<EqPreset> defaults = createDefaultPresets();
        int restored = 0;
        for (EqPreset def : defaults) {
            if (settings.presetLocked && def.id != null && def.id.equals(settings.activePresetId)) {
                continue;
            }
            int existingIdx = -1;
            for (int i = 0; i < presets.size(); i++) {
                if (presets.get(i).id.equals(def.id)) {
                    existingIdx = i;
                    break;
                }
            }
            if (existingIdx >= 0) {
                presets.set(existingIdx, def);
            } else {
                presets.add(0, def);
            }
            restored++;
        }
        if (settings.presetLocked) captureLockedSnapshot();
        save();
        return restored;
    }

    /**
     * A snapshot of the current settings for reading (audit P2-3). Mutating the returned object has
     * no effect on the store — write through {@link #updateSettings(SettingsChange)} instead.
     */
    public synchronized Settings getSettings() { return settings.copy(); }

    /**
     * Alias of {@link #getSettings()} kept for the engine's per-pass read (audit P2-3): both return
     * a copy, and neither exposes the live instance.
     */
    public synchronized Settings getSettingsSnapshot() { return settings.copy(); }

    /** A copy-on-write settings change; see {@link #updateSettings(SettingsChange)}. */
    public interface SettingsChange {
        void apply(Settings s);
    }

    /**
     * Applies one settings change atomically and persists it (audit P2-3).
     *
     * <p>The store never hands out its live settings object: readers get a copy, and a write is a
     * copy-mutate-swap under the store lock. The engine therefore always applies a single coherent
     * state even if a toggle lands mid-apply, and no caller can mutate state without going through
     * here. The swap happens before {@link #save()} so the in-memory state is never the older one.
     */
    public void updateSettings(SettingsChange change) {
        if (change == null) return;
        synchronized (this) {
            String beforeId = settings.activePresetId;
            boolean beforeLocked = settings.presetLocked;
            Settings next = settings.copy();
            change.apply(next);
            settings = next;
            boolean idChanged = settings.activePresetId == null
                    ? beforeId != null
                    : !settings.activePresetId.equals(beforeId);
            boolean snapshotStale = lockedSnapshot == null
                    || lockedSnapshot.id == null
                    || !lockedSnapshot.id.equals(settings.activePresetId);
            if (!settings.presetLocked) {
                lockedSnapshot = null;
            } else if (!beforeLocked || idChanged || snapshotStale) {
                captureLockedSnapshot();
            }
        }
        save();
    }

    /** Freeze or release the active preset. Turning the lock on snapshots it first. */
    public void setPresetLocked(boolean locked) {
        updateSettings(s -> s.presetLocked = locked);
    }
    public synchronized List<EqPreset> getPresets() { return new ArrayList<>(presets); }

    public synchronized List<EqPreset> getCarPinnedPresets() {
        List<EqPreset> out = new ArrayList<>();
        for (EqPreset p : presets) {
            if (p.pinnedCar) out.add(p);
        }
        if (out.isEmpty()) {
            for (int i = 0; i < Math.min(6, presets.size()); i++) out.add(presets.get(i));
        }
        return out;
    }

    public synchronized EqPreset findPreset(String id) {
        if (id == null) return null;
        for (EqPreset p : presets) {
            if (id.equals(p.id)) return p;
        }
        return null;
    }

    public synchronized EqPreset getActivePreset() {
        EqPreset p = findPreset(settings.activePresetId);
        if (p == null && !presets.isEmpty()) {
            p = presets.get(0);
            settings.activePresetId = p.id;
            if (settings.presetLocked) captureLockedSnapshot();
            save();
        }
        return p;
    }

    public synchronized void setActivePreset(String id) {
        EqPreset p = findPreset(id);
        if (p != null) {
            boolean changed = !id.equals(settings.activePresetId);
            settings.activePresetId = id;
            if (changed) {
                p.lastUsedAt = System.currentTimeMillis();
                p.useCount = Math.max(0, p.useCount) + 1;
            }
            if (changed && settings.presetLocked) captureLockedSnapshot();
            save();
        }
    }

    public synchronized EqPreset cyclePreset(int delta) {
        if (presets.isEmpty()) return null;
        int idx = 0;
        for (int i = 0; i < presets.size(); i++) {
            if (presets.get(i).id.equals(settings.activePresetId)) {
                idx = i;
                break;
            }
        }
        int n = presets.size();
        int next = idx + delta;
        next %= n;
        if (next < 0) next += n;
        EqPreset p = presets.get(next);
        boolean changed = !p.id.equals(settings.activePresetId);
        settings.activePresetId = p.id;
        if (changed) {
            p.lastUsedAt = System.currentTimeMillis();
            p.useCount = Math.max(0, p.useCount) + 1;
        }
        if (changed && settings.presetLocked) captureLockedSnapshot();
        save();
        return p;
    }

    /**
     * @return false when the preset is null or the lock refused a write to the active preset.
     *         A refused write puts the lock snapshot back onto the live object and does not save.
     */
    public synchronized boolean addOrUpdatePreset(EqPreset preset) {
        if (preset == null || preset.id == null) return false;
        if (settings.presetLocked && preset.id.equals(settings.activePresetId)) {
            revertLockedPreset(preset);
            return false;
        }
        for (int i = 0; i < presets.size(); i++) {
            if (presets.get(i).id.equals(preset.id)) {
                presets.set(i, preset);
                save();
                return true;
            }
        }
        presets.add(preset);
        save();
        return true;
    }

    public synchronized boolean deletePreset(String id) {
        if (presets.size() <= 1) return false;
        for (int i = 0; i < presets.size(); i++) {
            if (presets.get(i).id.equals(id)) {
                presets.remove(i);
                boolean activeRemoved = id.equals(settings.activePresetId);
                if (activeRemoved) settings.activePresetId = presets.get(0).id;
                if (id.equals(settings.phonePresetId)) settings.phonePresetId = presets.get(0).id;
                if (id.equals(settings.wiredPresetId)) settings.wiredPresetId = presets.get(0).id;
                if (id.equals(settings.comparePresetId)) settings.comparePresetId = null;
                repairMissingPresetRefs();
                if (settings.presetLocked && (activeRemoved || lockedSnapshot == null
                        || findPreset(lockedSnapshot.id) == null)) {
                    captureLockedSnapshot();
                }
                save();
                return true;
            }
        }
        return false;
    }

    public synchronized List<BtDeviceRule> getBtRules() { return new ArrayList<>(btRules); }

    public synchronized BtDeviceRule findBtRule(String address) {
        if (address == null) return null;
        for (BtDeviceRule r : btRules) {
            if (address.equalsIgnoreCase(r.address)) return r;
        }
        return null;
    }

    public synchronized void putBtRule(BtDeviceRule rule) {
        for (int i = 0; i < btRules.size(); i++) {
            if (btRules.get(i).address.equalsIgnoreCase(rule.address)) {
                btRules.set(i, rule);
                save();
                return;
            }
        }
        btRules.add(rule);
        save();
    }

    private static final Set<String> KNOWN_FULL_ROOT_KEYS = keySet(
            "app", "formatVersion", "presets", "btRules", "appRules", "settings");
    private static final Set<String> KNOWN_SINGLE_ROOT_KEYS = keySet(
            "app", "formatVersion", "preset");
    private static final Set<String> KNOWN_PRESET_KEYS = keySet(
            "id", "name", "accentColor", "builtIn", "favorite", "pinnedCar",
            "bands10", "bands15", "bassBoost", "bassStyle", "punchMbc", "preampDb",
            "limiter", "virtualizer", "balance", "reverbMode", "carSubMode",
            "subSonicFilter", "crossoverHz", "subExciter", "analogWarmth", "crossfeed",
            "crossfeedAmount", "stereoWidth", "vocalFocus",
            "parametricEnabled", "peqFreqs", "peqGains", "peqQ",
            "nightWhisper", "limiterCeilingMode", "bassTiltDb", "trebleTiltDb",
            "tags", "notes", "lastUsedAt", "useCount");
    private static final Set<String> KNOWN_BARE_PRESET_ROOT_KEYS = unionKeys(
            KNOWN_PRESET_KEYS, "app", "formatVersion");
    private static final Set<String> KNOWN_BT_RULE_KEYS = keySet(
            "address", "name", "autoStart", "presetId", "setVolume",
            "volumePercent", "autoCarMode");
    private static final Set<String> KNOWN_APP_RULE_KEYS = keySet(
            "packageName", "appLabel", "presetId", "enabled");
    private static final Set<String> KNOWN_SETTINGS_KEYS = keySet(
            "eqEnabled", "bandMode", "tenBandMode", "curveViewMode", "brushMode",
            "presetLocked", "autoGain", "autoLoudness", "monoAudio", "hapticsEnabled",
            "reactiveGlow", "highwayBoost", "carVizBackdrop", "wiredAutoSwitch",
            "wiredPresetId", "visualizerMode", "hookMode", "startOnBoot",
            "carKeepScreenOn", "bubbleEnabled", "bubbleAutoOnBt", "bubbleY",
            "bubbleRightEdge", "morphPadVisible", "tiltBarVisible", "smoothGainRamp",
            "vizEqOverlay", "vizDecaySpeed", "vizGradientBars", "compactDeckMode",
            "comparePresetId", "bottomBarPulse", "orbBeatReactive", "orbSizeMode",
            "orbAutoFade", "orbDoubleTapAction", "orbLetter", "orbAutoTuckLandscape",
            "carVoiceAnnounce", "carNightDim", "carGpsHighway", "perAppAutoSwitch",
            "lowPowerVisuals", "waveGestureEnabled", "btAutoSwitch", "btDefaultPresetId",
            "activePresetId", "phonePresetId", "waveHoldPlayPause", "shakeSkipEnabled", "carSpeedSensitiveEq",
            "vizSeed", "vizAutoCycle", "vizTapToSwitch", "vizTallCanvas",
            "orbTheme", "orbFlickEnabled", "orbFlickHorizMode", "orbFlickVertMode",
            "orbLongPressEnabled", "orbLongPressAction",
            "appTheme", "themeOverrideAccent", "deckShowYouTube",
            "deckShowPresetStrip", "deckShowKnobRack", "deckEqOnTop",
            "vizPalette", "vizGlowIntensity", "vizParticleDensity",
            "vizFullscreenKeepScreenOn", "showCrossoverControls", "localPlayerEnabled",
            "showParametricEq", "outputProfilesEnabled", "showOutputBindBar", "usbPresetId",
            "useCaseMode", "showUseCaseBar", "showSpatialControls",
            "presetSortMode", "showPresetPowerTools");

    private static Set<String> keySet(String... keys) {
        Set<String> s = new HashSet<>(keys.length * 2);
        Collections.addAll(s, keys);
        return Collections.unmodifiableSet(s);
    }

    private static Set<String> unionKeys(Set<String> base, String... extra) {
        Set<String> s = new HashSet<>(base);
        Collections.addAll(s, extra);
        return Collections.unmodifiableSet(s);
    }

    /**
     * Pure, immutable summary of a dry-run backup JSON inspection (PR2). Never touches live store
     * state, so callers can inspect an arbitrary backup document safely before deciding to import.
     */
    public static final class BackupValidationResult {
        public final boolean valid;
        public final String error;
        /** 0 when legacy/unversioned; 1..{@link #CURRENT_BACKUP_FORMAT_VERSION} when versioned. */
        public final int formatVersion;
        public final boolean singlePreset;
        public final int presetCount;
        public final int btRuleCount;
        public final int appRuleCount;
        public final boolean hasSettings;
        public final int duplicatePresetIdCount;
        public final boolean missingActivePreset;
        public final int unknownFieldCount;
        public final List<String> warnings;
        /** Automation this backup would switch on (boot/overlay/BT volume/car), for import preview. */
        public final List<String> automationWarnings;

        private BackupValidationResult(boolean valid, String error, int formatVersion,
                                       boolean singlePreset, int presetCount, int btRuleCount,
                                       int appRuleCount, boolean hasSettings,
                                       int duplicatePresetIdCount, boolean missingActivePreset,
                                       int unknownFieldCount, List<String> warnings,
                                       List<String> automationWarnings) {
            this.valid = valid;
            this.error = error;
            this.formatVersion = formatVersion;
            this.singlePreset = singlePreset;
            this.presetCount = presetCount;
            this.btRuleCount = btRuleCount;
            this.appRuleCount = appRuleCount;
            this.hasSettings = hasSettings;
            this.duplicatePresetIdCount = duplicatePresetIdCount;
            this.missingActivePreset = missingActivePreset;
            this.unknownFieldCount = unknownFieldCount;
            this.warnings = warnings == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(warnings));
            this.automationWarnings = automationWarnings == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(automationWarnings));
        }

        static BackupValidationResult invalid(String error) {
            return new BackupValidationResult(false, error, 0, false, 0, 0, 0, false,
                    0, false, 0, Collections.emptyList(), Collections.emptyList());
        }
    }

    /** Read-only instance convenience wrapper around {@link #validateBackupJson(String)}. */
    public synchronized BackupValidationResult validateBackup(String jsonText) {
        return validateBackupJson(jsonText);
    }

    /**
     * Dry-run validation for Kokerqualizer backup and single-preset JSON files.
     * Pure static: parses and checks structure, formatVersion, array/object types and non-fatal
     * warnings without mutating any {@link EqStore} instance.
     */
    public static BackupValidationResult validateBackupJson(String jsonText) {
        if (jsonText == null) {
            return BackupValidationResult.invalid("The selected file is empty");
        }
        if (jsonText.length() > MAX_BACKUP_BYTES
                || (jsonText.length() > (MAX_BACKUP_BYTES / 4)
                    && jsonText.getBytes(StandardCharsets.UTF_8).length > MAX_BACKUP_BYTES)) {
            return BackupValidationResult.invalid("Backup file too large (>2 MB)");
        }
        String trimmed = stripBom(jsonText).trim();
        if (trimmed.isEmpty()) {
            return BackupValidationResult.invalid("The selected file is empty");
        }
        JSONObject root;
        try {
            root = new JSONObject(trimmed);
        } catch (Exception e) {
            return BackupValidationResult.invalid("Not a Kokerqualizer JSON file");
        }
        if (root.has("app")) {
            Object appObj = root.opt("app");
            if (!(appObj instanceof String)
                    || !"Kokerqualizer".equalsIgnoreCase(((String) appObj).trim())) {
                return BackupValidationResult.invalid("This file belongs to another app");
            }
        }
        int formatVersion = 0;
        if (root.has("formatVersion")) {
            Object fvObj = root.opt("formatVersion");
            if (!(fvObj instanceof Number)) {
                return BackupValidationResult.invalid("Invalid formatVersion in backup");
            }
            double fvDouble = ((Number) fvObj).doubleValue();
            if (Double.isNaN(fvDouble) || Double.isInfinite(fvDouble)
                    || fvDouble != Math.floor(fvDouble)
                    || fvDouble < 1 || fvDouble > Integer.MAX_VALUE) {
                return BackupValidationResult.invalid("Invalid formatVersion in backup");
            }
            formatVersion = (int) fvDouble;
            if (formatVersion > CURRENT_BACKUP_FORMAT_VERSION) {
                return BackupValidationResult.invalid(
                        "File format " + formatVersion + " is newer than this version supports");
            }
        }
        if (!root.has("preset") && !root.has("presets") && !root.has("bands10")) {
            return BackupValidationResult.invalid("No presets found in this file");
        }

        boolean singlePreset = false;
        int presetCount = 0;
        int btRuleCount = 0;
        int appRuleCount = 0;
        boolean hasSettings = false;
        int duplicateIds = 0;
        boolean missingActive = false;
        String missingActiveId = null;
        int unknownFields = 0;

        if (root.has("preset")) {
            JSONObject pObj = root.optJSONObject("preset");
            if (pObj == null) {
                return BackupValidationResult.invalid("Invalid 'preset' object in backup");
            }
            String bandErr = validatePresetBands(pObj, "preset");
            if (bandErr != null) return BackupValidationResult.invalid(bandErr);
            singlePreset = true;
            presetCount = 1;
            unknownFields += countUnknownKeys(root, KNOWN_SINGLE_ROOT_KEYS);
            unknownFields += countUnknownKeys(pObj, KNOWN_PRESET_KEYS);
        } else if (root.has("presets")) {
            JSONArray arr = root.optJSONArray("presets");
            if (arr == null) {
                return BackupValidationResult.invalid("Invalid 'presets' array in backup");
            }
            if (arr.length() == 0) {
                return BackupValidationResult.invalid("No presets found in this file");
            }
            if (arr.length() > MAX_IMPORT_PRESETS) {
                return BackupValidationResult.invalid(
                        "Too many presets in backup (max " + MAX_IMPORT_PRESETS + ")");
            }
            Set<String> seenIds = new HashSet<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject pObj = arr.optJSONObject(i);
                if (pObj == null) {
                    return BackupValidationResult.invalid(
                            "Preset #" + (i + 1) + " is not a JSON object");
                }
                String bandErr = validatePresetBands(pObj, "preset #" + (i + 1));
                if (bandErr != null) return BackupValidationResult.invalid(bandErr);
                String id = optStr(pObj, "id", "");
                if (!id.isEmpty() && !seenIds.add(id)) {
                    duplicateIds++;
                }
                unknownFields += countUnknownKeys(pObj, KNOWN_PRESET_KEYS);
            }
            presetCount = arr.length();

            if (root.has("btRules")) {
                JSONArray bArr = root.optJSONArray("btRules");
                if (bArr == null) {
                    return BackupValidationResult.invalid("Invalid 'btRules' array in backup");
                }
                if (bArr.length() > MAX_IMPORT_BT_RULES) {
                    return BackupValidationResult.invalid(
                            "Too many Bluetooth rules in backup (max " + MAX_IMPORT_BT_RULES + ")");
                }
                for (int i = 0; i < bArr.length(); i++) {
                    JSONObject rObj = bArr.optJSONObject(i);
                    if (rObj == null) {
                        return BackupValidationResult.invalid(
                                "Bluetooth rule #" + (i + 1) + " is not a JSON object");
                    }
                    unknownFields += countUnknownKeys(rObj, KNOWN_BT_RULE_KEYS);
                }
                btRuleCount = bArr.length();
            }

            if (root.has("appRules")) {
                JSONArray aArr = root.optJSONArray("appRules");
                if (aArr == null) {
                    return BackupValidationResult.invalid("Invalid 'appRules' array in backup");
                }
                if (aArr.length() > MAX_IMPORT_APP_RULES) {
                    return BackupValidationResult.invalid(
                            "Too many per-app rules in backup (max " + MAX_IMPORT_APP_RULES + ")");
                }
                for (int i = 0; i < aArr.length(); i++) {
                    JSONObject aObj = aArr.optJSONObject(i);
                    if (aObj == null) {
                        return BackupValidationResult.invalid(
                                "App rule #" + (i + 1) + " is not a JSON object");
                    }
                    unknownFields += countUnknownKeys(aObj, KNOWN_APP_RULE_KEYS);
                }
                appRuleCount = aArr.length();
            }

            if (root.has("settings")) {
                JSONObject sObj = root.optJSONObject("settings");
                if (sObj == null) {
                    return BackupValidationResult.invalid("Invalid 'settings' object in backup");
                }
                hasSettings = true;
                String activeId = optStr(sObj, "activePresetId", "");
                if (!activeId.isEmpty() && !seenIds.contains(activeId)) {
                    missingActive = true;
                    missingActiveId = activeId;
                }
                unknownFields += countUnknownKeys(sObj, KNOWN_SETTINGS_KEYS);
            }
            unknownFields += countUnknownKeys(root, KNOWN_FULL_ROOT_KEYS);
        } else {
            JSONArray b10 = root.optJSONArray("bands10");
            if (b10 == null || b10.length() == 0) {
                return BackupValidationResult.invalid("Invalid 'bands10' array in preset");
            }
            String bandErr = validatePresetBands(root, "preset");
            if (bandErr != null) return BackupValidationResult.invalid(bandErr);
            singlePreset = true;
            presetCount = 1;
            unknownFields += countUnknownKeys(root, KNOWN_BARE_PRESET_ROOT_KEYS);
        }

        List<String> warnings = new ArrayList<>();
        if (duplicateIds > 0) {
            warnings.add("Duplicate preset IDs in file: " + duplicateIds);
        }
        if (missingActive) {
            warnings.add("Active preset '" + missingActiveId + "' is not in this backup");
        }
        if (unknownFields > 0) {
            warnings.add("Unrecognised fields ignored: " + unknownFields);
        }
        return new BackupValidationResult(true, null, formatVersion, singlePreset,
                presetCount, btRuleCount, appRuleCount, hasSettings,
                duplicateIds, missingActive, unknownFields, warnings,
                automationWarnings(root));
    }

    /** Lists automation an imported backup would enable, so preview can disclose it first. */
    private static List<String> automationWarnings(JSONObject root) {
        List<String> out = new ArrayList<>();
        JSONObject s = root.optJSONObject("settings");
        if (s != null) {
            if (s.optBoolean("startOnBoot", false)) out.add("Start on boot");
            if (s.optBoolean("bubbleEnabled", false)) out.add("Floating bubble overlay");
            if (s.optBoolean("bubbleAutoOnBt", false)) out.add("Bubble auto-show on Bluetooth");
            if (s.optBoolean("btAutoSwitch", false)) out.add("Bluetooth preset auto-switch");
            if (s.optBoolean("perAppAutoSwitch", false)) out.add("Per-app preset auto-switch");
            if (s.optBoolean("wiredAutoSwitch", false)) out.add("Wired preset auto-switch");
            if (s.optBoolean("carGpsHighway", false)) out.add("Car GPS highway detection");
        }
        JSONArray bt = root.optJSONArray("btRules");
        if (bt != null) {
            int autoStart = 0, setVol = 0, maxVol = 0, autoCar = 0;
            for (int i = 0; i < bt.length(); i++) {
                JSONObject r = bt.optJSONObject(i);
                if (r == null) continue;
                if (r.optBoolean("autoStart", false)) autoStart++;
                if (r.optBoolean("setVolume", false)) {
                    setVol++;
                    maxVol = Math.max(maxVol, r.optInt("volumePercent", 0));
                }
                if (r.optBoolean("autoCarMode", false)) autoCar++;
            }
            if (autoStart > 0) out.add(autoStart + " Bluetooth rule(s) auto-start EQ");
            if (setVol > 0) out.add(setVol + " Bluetooth rule(s) set media volume (up to "
                    + Math.max(0, Math.min(100, maxVol)) + "%)");
            if (autoCar > 0) out.add(autoCar + " Bluetooth rule(s) auto-launch Car Mode");
        }
        return out;
    }

    private static String stripBom(String s) {
        return (!s.isEmpty() && s.charAt(0) == '\uFEFF') ? s.substring(1) : s;
    }

    private static String validatePresetBands(JSONObject pObj, String label) {
        if (pObj.has("bands10") && !pObj.isNull("bands10") && pObj.optJSONArray("bands10") == null) {
            return "Invalid 'bands10' array in " + label;
        }
        if (pObj.has("bands15") && !pObj.isNull("bands15") && pObj.optJSONArray("bands15") == null) {
            return "Invalid 'bands15' array in " + label;
        }
        return null;
    }

    private static int countUnknownKeys(JSONObject obj, Set<String> allowed) {
        if (obj == null) return 0;
        int unknown = 0;
        Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (k != null && !allowed.contains(k)) {
                unknown++;
            }
        }
        return unknown;
    }

    public String exportAllJson() {
        return exportAllJson(true);
    }

    public String exportAllJson(boolean includeBtRules) {
        PersistSnap snap;
        synchronized (this) {
            snap = snapshotLocked(0);
        }
        return encodeBackupJson(snap, includeBtRules);
    }

    private static String encodeBackupJson(PersistSnap snap, boolean includeBtRules) {
        JSONObject root = new JSONObject();
        try {
            root.put("app", "Kokerqualizer");
            root.put("formatVersion", CURRENT_BACKUP_FORMAT_VERSION);
            JSONArray pArr = new JSONArray();
            for (EqPreset p : snap.presets) pArr.put(p.toJson());
            root.put("presets", pArr);
            if (includeBtRules) {
                JSONArray bArr = new JSONArray();
                for (BtDeviceRule r : snap.btRules) bArr.put(r.toJson());
                root.put("btRules", bArr);
            }
            JSONArray aArr = new JSONArray();
            for (AppPresetRule ar : snap.appRules) aArr.put(ar.toJson());
            root.put("appRules", aArr);
            root.put("settings", snap.settings.toJson());
            return root.toString(2);
        } catch (Exception e) {
            return "{}";
        }
    }

    public synchronized String exportSinglePresetJson(EqPreset preset) {
        JSONObject root = new JSONObject();
        try {
            root.put("app", "Kokerqualizer");
            root.put("formatVersion", CURRENT_BACKUP_FORMAT_VERSION);
            root.put("preset", preset.toJson());
            return root.toString(2);
        } catch (Exception e) {
            return "{}";
        }
    }

    public synchronized int importJson(String jsonText) throws Exception {
        BackupValidationResult check = validateBackupJson(jsonText);
        if (!check.valid) {
            throw new Exception(check.error);
        }
        JSONObject root = new JSONObject(stripBom(jsonText).trim());
        int count = 0;
        if (root.has("preset")) {
            EqPreset p = EqPreset.fromJson(root.getJSONObject("preset"));
            p.id = "imp_" + UUID.randomUUID().toString().substring(0, 8);
            p.builtIn = false;
            presets.add(p);
            settings.activePresetId = p.id;
            count = 1;
        } else if (root.has("presets")) {
            JSONArray arr = root.getJSONArray("presets");
            for (int i = 0; i < arr.length(); i++) {
                EqPreset p = EqPreset.fromJson(arr.getJSONObject(i));
                int existingIdx = -1;
                for (int k = 0; k < presets.size(); k++) {
                    if (presets.get(k).id.equals(p.id)) { existingIdx = k; break; }
                }
                if (existingIdx >= 0) {
                    p.builtIn = presets.get(existingIdx).builtIn;
                    presets.set(existingIdx, p);
                } else {
                    presets.add(p);
                }
                count++;
            }
            if (root.has("btRules")) {
                JSONArray bArr = root.getJSONArray("btRules");
                for (int i = 0; i < bArr.length(); i++) {
                    BtDeviceRule rule = BtDeviceRule.fromJson(bArr.getJSONObject(i));
                    int idx = -1;
                    for (int k = 0; k < btRules.size(); k++) {
                        if (btRules.get(k).address.equalsIgnoreCase(rule.address)) { idx = k; break; }
                    }
                    if (idx >= 0) btRules.set(idx, rule);
                    else btRules.add(rule);
                }
            }
            if (root.has("appRules")) {
                JSONArray aArr = root.getJSONArray("appRules");
                for (int i = 0; i < aArr.length(); i++) {
                    AppPresetRule ar = AppPresetRule.fromJson(aArr.getJSONObject(i));
                    int idx = -1;
                    for (int k = 0; k < appRules.size(); k++) {
                        if (appRules.get(k).packageName.equalsIgnoreCase(ar.packageName)) { idx = k; break; }
                    }
                    if (idx >= 0) appRules.set(idx, ar);
                    else appRules.add(ar);
                }
            }
            if (root.has("settings")) {
                settings = Settings.mergeFrom(settings, root.getJSONObject("settings"));
            }
            if (findPreset(settings.activePresetId) == null && !presets.isEmpty()) {
                settings.activePresetId = presets.get(0).id;
            }
            if (findPreset(settings.phonePresetId) == null && !presets.isEmpty()) {
                settings.phonePresetId = presets.get(0).id;
            }
            if (findPreset(settings.wiredPresetId) == null && !presets.isEmpty()) {
                settings.wiredPresetId = presets.get(0).id;
            }
            if (settings.comparePresetId != null && findPreset(settings.comparePresetId) == null) {
                settings.comparePresetId = null;
            }
            repairMissingPresetRefs();
        } else if (root.has("bands10")) {
            EqPreset p = EqPreset.fromJson(root);
            p.id = "imp_" + UUID.randomUUID().toString().substring(0, 8);
            p.builtIn = false;
            presets.add(p);
            settings.activePresetId = p.id;
            count = 1;
        }
        if (!root.has("presets")) repairMissingPresetRefs();
        if (settings.presetLocked) captureLockedSnapshot();
        save();
        return count;
    }

    /** Caller holds the store lock. Point dangling output and rule preset ids at a live preset. */
    private void repairMissingPresetRefs() {
        if (findPreset(settings.usbPresetId) == null) settings.usbPresetId = "";
        if (findPreset(settings.btDefaultPresetId) == null) {
            settings.btDefaultPresetId = fallbackPresetId();
        }
        for (BtDeviceRule r : btRules) {
            if (r != null && findPreset(r.presetId) == null) r.presetId = fallbackPresetId();
        }
        for (AppPresetRule r : appRules) {
            if (r != null && findPreset(r.presetId) == null) r.presetId = fallbackPresetId();
        }
    }

    private String fallbackPresetId() {
        if (findPreset("car_bass") != null) return "car_bass";
        if (!presets.isEmpty() && presets.get(0) != null && presets.get(0).id != null) {
            return presets.get(0).id;
        }
        return "car_bass";
    }

    public static float[] to5Bands(float[] b10) {
        float[] src = fitBands(b10, 10);
        float[] b5 = new float[5];
        for (int i = 0; i < 5; i++) {
            b5[i] = (src[i * 2] + src[i * 2 + 1]) * 0.5f;
        }
        return b5;
    }

    public static void apply5BandChange(EqPreset p, int idx5, float valueDb) {
        if (p == null || idx5 < 0 || idx5 >= 5) return;
        ensureBandArrays(p);
        float clamped = clamp(valueDb, -MAX_GAIN_DB, MAX_GAIN_DB);
        p.bands10[idx5 * 2] = clamped;
        p.bands10[idx5 * 2 + 1] = clamped;
        p.bands15 = resample10To15(p.bands10);
    }

    public static float[] resample10To15(float[] b10) {
        b10 = fitBands(b10, 10);
        float[] b15 = new float[15];
        for (int i = 0; i < 15; i++) {
            float pos = (i * 9f) / 14f;
            int lo = (int) Math.floor(pos);
            int hi = Math.min(9, lo + 1);
            float f = pos - lo;
            b15[i] = Math.round((b10[lo] * (1f - f) + b10[hi] * f) * 10f) / 10f;
        }
        return b15;
    }

    public static float[] resample15To10(float[] b15) {
        b15 = fitBands(b15, 15);
        float[] b10 = new float[10];
        for (int i = 0; i < 10; i++) {
            float pos = (i * 14f) / 9f;
            int lo = (int) Math.floor(pos);
            int hi = Math.min(14, lo + 1);
            float f = pos - lo;
            b10[i] = Math.round((b15[lo] * (1f - f) + b15[hi] * f) * 10f) / 10f;
        }
        return b10;
    }

    // ------------------------------------------------------------------
    // Pure DSP math (audit P2-7 / P2-8). None of this touches Android, so
    // tests/KokerUnitTests.java can exercise the real gain arithmetic on a
    // plain JVM instead of trusting a second implementation.
    // ------------------------------------------------------------------

    /**
     * Effective per-band gain curve for one preset under one settings snapshot.
     *
     * <p>This is the arithmetic that used to live inline in
     * {@code EqEngine.applyCurrent()}. Everything that depends on live Android state is
     * passed in: the band centre frequencies, and the Fletcher-Munson weight that
     * {@code EqEngine} derives from the music stream volume.
     *
     * @param centersHz        band centre frequencies, low to high (10 or 15 entries)
     * @param loudnessStrength 0..1 auto-loudness weight; pass 0 when the feature is off
     * @param soloIndex        band to audition, or -1 for none
     * @param soloSpan         how many bands the solo window covers (>= 1)
     * @return a new array, every value clamped to +/-{@link #MAX_GAIN_DB}
     */
    /**
     * Pure speed-to-compensation curve for Car Mode GALA / road-noise compensation.
     * 0.0 at or below 30 km/h (city/stopped), ramping smoothly to 1.0 at 110+ km/h.
     */
    public static float computeSpeedCompStrength(float kmh) {
        if (Float.isNaN(kmh) || Float.isInfinite(kmh) || kmh <= 30f) return 0f;
        return clamp((kmh - 30f) / 80f, 0f, 1f);
    }

    public static float[] computeEffectiveGains(EqPreset p, Settings s, float[] centersHz,
                                                float loudnessStrength, int soloIndex, int soloSpan) {
        return computeEffectiveGains(p, s, centersHz, loudnessStrength, soloIndex, soloSpan, 0f);
    }

    public static float[] computeEffectiveGains(EqPreset p, Settings s, float[] centersHz,
                                                float loudnessStrength, int soloIndex, int soloSpan,
                                                float speedCompStrength) {
        if (p == null || s == null || centersHz == null || centersHz.length == 0) return new float[0];
        int bc = centersHz.length;
        float[] effective = Arrays.copyOf((bc >= 15) ? normalized15(p) : normalized10(p), bc);

        // #9 Quick Bass & Treble Macro Tilt sliders
        if (Math.abs(p.bassTiltDb) > 0.05f || Math.abs(p.trebleTiltDb) > 0.05f) {
            for (int i = 0; i < bc; i++) {
                float hz = centersHz[i];
                if (hz <= 260f && Math.abs(p.bassTiltDb) > 0.05f) {
                    float w = hz <= 80f ? 1.0f : (hz <= 160f ? 0.72f : 0.40f);
                    effective[i] += p.bassTiltDb * w;
                }
                if (hz >= 2400f && Math.abs(p.trebleTiltDb) > 0.05f) {
                    float w = hz >= 8000f ? 1.0f : (hz >= 4000f ? 0.75f : 0.42f);
                    effective[i] += p.trebleTiltDb * w;
                }
            }
        }

        // Sub-Bass Harmonic Punch Exciter (tight upper-bass 2nd/3rd harmonics without sub-mud)
        if (p.subExciter) {
            for (int i = 0; i < bc; i++) {
                float hz = centersHz[i];
                if (hz >= 75f && hz <= 165f) effective[i] += 2.8f;
                else if (hz > 165f && hz <= 280f) effective[i] += 1.6f;
                else if (hz >= 2500f && hz <= 5000f) effective[i] += 0.9f;
            }
        }

        // #2 Analog Warmth / Soft-Clip Exciter curve
        if (p.analogWarmth) {
            for (int i = 0; i < bc; i++) {
                float hz = centersHz[i];
                if (hz >= 80f && hz <= 260f) effective[i] += 2.2f;
                else if (hz >= 3000f && hz <= 6500f) effective[i] += 1.0f;
                else if (hz >= 12000f) effective[i] -= 1.2f;
            }
        }

        // 5-Band Parametric EQ surgical bell filters (Freq / Gain / Q)
        if (p.parametricEnabled) {
            for (int i = 0; i < bc; i++) {
                effective[i] += computeParametricContributionDb(p, centersHz[i]);
            }
        }

        // Adjustable Headphone Crossfeed contour (Meier/Bauer speaker warmth + head-shadow)
        float cfFrac = clamp(p.crossfeedAmount > 0.5f ? p.crossfeedAmount : (p.crossfeed ? 50f : 0f), 0f, 100f) / 100f;
        if (cfFrac > 0.01f) {
            for (int i = 0; i < bc; i++) {
                float hz = centersHz[i];
                if (hz >= 100f && hz <= 350f) effective[i] += cfFrac * 1.1f;
                else if (hz >= 2000f && hz <= 5200f) effective[i] -= cfFrac * 0.9f;
                else if (hz >= 8000f) effective[i] -= cfFrac * 1.1f;
            }
        }

        // 3D Stereo Width air/stage shimmer (>50% adds open air, <50% focuses center)
        float widthNorm = (clamp(p.stereoWidth, 0f, 100f) - 50f) / 50f; // -1..+1
        if (Math.abs(widthNorm) > 0.02f) {
            for (int i = 0; i < bc; i++) {
                float hz = centersHz[i];
                if (widthNorm > 0f && hz >= 5500f && hz <= 15000f) {
                    effective[i] += widthNorm * 1.6f;
                } else if (widthNorm < 0f && hz >= 600f && hz <= 2800f) {
                    effective[i] += (-widthNorm) * 1.0f;
                }
            }
        }

        // Vocal Center Focus (-50..+50% sculpts 900 Hz - 3.6 kHz vocal presence)
        float vocNorm = clamp(p.vocalFocus, -50f, 50f) / 50f;
        if (Math.abs(vocNorm) > 0.02f) {
            for (int i = 0; i < bc; i++) {
                float hz = centersHz[i];
                if (hz >= 900f && hz <= 3600f) effective[i] += vocNorm * 3.5f;
                else if (hz >= 450f && hz < 900f) effective[i] += vocNorm * 1.2f;
            }
        }

        // One-Tap Use-Case DSP Layer (Podcast / Movie / Gaming / Late-Night Whisper)
        if (s.useCaseMode != USE_MODE_NONE) {
            for (int i = 0; i < bc; i++) {
                effective[i] += useCaseModeGainDelta(s.useCaseMode, centersHz[i]);
            }
        }

        // #6 Late-Night Whisper Boost (lifts dialogue clarity & tames boom)
        if (p.nightWhisper) {
            for (int i = 0; i < bc; i++) {
                float hz = centersHz[i];
                if (hz <= 65f) effective[i] -= 5.0f;
                else if (hz >= 900f && hz <= 4200f) effective[i] += 4.2f;
            }
        }

        // Bass Boost character shaping by real Hz frequency (10 & 15 band safe)
        float bassFrac = p.bassBoost / 100f;
        if (bassFrac > 0.001f) {
            for (int i = 0; i < bc; i++) {
                float hz = centersHz[i];
                if (p.bassStyle == BASS_TIGHT) {
                    if (hz <= 45f) effective[i] += bassFrac * 4.0f;
                    else if (hz <= 90f) effective[i] += bassFrac * 7.5f;
                    else if (hz <= 170f) effective[i] += bassFrac * 4.0f;
                } else if (p.bassStyle == BASS_DEEP) {
                    if (hz <= 45f) effective[i] += bassFrac * 9.5f;
                    else if (hz <= 90f) effective[i] += bassFrac * 7.5f;
                    else if (hz <= 150f) effective[i] += bassFrac * 3.5f;
                } else { // BOOMY
                    if (hz <= 45f) effective[i] += bassFrac * 8.5f;
                    else if (hz <= 100f) effective[i] += bassFrac * 10.0f;
                    else if (hz <= 180f) effective[i] += bassFrac * 7.0f;
                    else if (hz <= 280f) effective[i] += bassFrac * 3.0f;
                }
            }
        }

        // Volume-Aware Auto-Loudness (Fletcher-Munson: fuller bass & sparkle at low volume)
        if (loudnessStrength > 0.02f) {
            for (int i = 0; i < bc; i++) {
                float hz = centersHz[i];
                if (hz <= 70f) effective[i] += loudnessStrength * 5.5f;
                else if (hz <= 140f) effective[i] += loudnessStrength * 3.2f;
                else if (hz >= 8000f) effective[i] += loudnessStrength * 3.2f;
                else if (hz >= 4000f) effective[i] += loudnessStrength * 1.6f;
            }
        }

        // Highway Road-Noise Compensation
        if (s.highwayBoost) {
            for (int i = 0; i < bc; i++) {
                float hz = centersHz[i];
                if (hz <= 90f) effective[i] += 3.5f;
                else if (hz <= 180f) effective[i] += 1.5f;
                else if (hz >= 1000f && hz <= 4500f) effective[i] += 2.4f;
                else if (hz >= 6000f && hz <= 12000f) effective[i] += 1.5f;
            }
        }

        // Smooth GPS Speed-Sensitive Road-Noise Compensation (Car Mode, 0..1)
        float spd = clamp(speedCompStrength, 0f, 1f);
        if (spd > 0.02f) {
            for (int i = 0; i < bc; i++) {
                float hz = centersHz[i];
                if (hz <= 90f) effective[i] += spd * 3.0f;
                else if (hz <= 180f) effective[i] += spd * 1.5f;
                else if (hz >= 1000f && hz <= 4500f) effective[i] += spd * 2.2f;
                else if (hz >= 6000f && hz <= 12000f) effective[i] += spd * 1.2f;
            }
        }

        // #1 Sub-Sonic High-Pass Rumble Filter (cuts 20-35 Hz door rattle cleanly!)
        // Applied after boosts so a later bass lift cannot undo the rumble cut.
        if (p.subSonicFilter) {
            for (int i = 0; i < bc; i++) {
                float hz = centersHz[i];
                if (hz <= 32f) effective[i] -= 12.0f;
                else if (hz <= 45f) effective[i] -= 4.0f;
            }
        }

        // Adjustable High-Pass Door-Rattle Crossover (30..120 Hz, 12 dB/oct roll-off below cutoff)
        if (p.crossoverHz >= 30 && p.crossoverHz <= 120) {
            float cut = p.crossoverHz;
            for (int i = 0; i < bc; i++) {
                float hz = centersHz[i];
                if (hz > 0f && hz < cut) {
                    float octavesBelow = (float) (Math.log(cut / hz) / Math.log(2.0));
                    effective[i] -= Math.min(18.0f, 3.0f + octavesBelow * 12.0f);
                } else if (hz > 0f && hz <= cut * 1.25f) {
                    effective[i] -= 1.5f;
                }
            }
        }

        // #19 Per-Band Solo Audition (isolates chosen band while cutting neighbors)
        if (soloIndex >= 0 && soloIndex < bc) {
            int soloEnd = Math.min(bc, soloIndex + Math.max(1, soloSpan));
            for (int i = 0; i < bc; i++) {
                if (i < soloIndex || i >= soloEnd) effective[i] = -16.0f;
            }
        }

        for (int i = 0; i < bc; i++) {
            effective[i] = clamp(effective[i], -MAX_GAIN_DB, MAX_GAIN_DB);
        }
        return effective;
    }

    /** Highest band gain in a curve; the auto-gain stage keys off this. */
    public static float peakGainDb(float[] gains) {
        if (gains == null) return 0f;
        float peak = 0f;
        for (float g : gains) {
            if (Float.isNaN(g) || Float.isInfinite(g)) continue;
            if (g > peak) peak = g;
        }
        return peak;
    }

    /**
     * Output trim that keeps a boosted curve from clipping the limiter (audit P2-8).
     * 0 dB below +1.5 dB of peak boost, then 0.55 dB of cut per dB of excess, capped at 12 dB.
     */
    /** Batch 3 gain budget: cap peak band + preamp/highway/speed + MBC makeup stack. */
    public static final float GAIN_BUDGET_DB = 12.0f;
    public static float gainBudgetTrimDb(float peakBoostDb, float baseGainDb, float makeupDb) {
        if (Float.isNaN(peakBoostDb) || Float.isInfinite(peakBoostDb)
                || Float.isNaN(baseGainDb) || Float.isInfinite(baseGainDb)
                || Float.isNaN(makeupDb) || Float.isInfinite(makeupDb)) return 0f;
        float stack = Math.max(0f, peakBoostDb) + Math.max(0f, baseGainDb) + Math.max(0f, makeupDb);
        return stack <= GAIN_BUDGET_DB ? 0f : -(stack - GAIN_BUDGET_DB);
    }

    public static float autoGainCompDb(float peakBoostDb) {
        if (Float.isNaN(peakBoostDb) || Float.isInfinite(peakBoostDb)) return 0f;
        if (peakBoostDb <= 1.5f) return 0f;
        return -Math.min(12.0f, (peakBoostDb - 1.5f) * 0.55f);
    }

    /**
     * Gain of a curve at an arbitrary frequency, linearly interpolated on a log2 axis
     * (audit P2-7). A 15-band curve therefore renders as a smooth slope through a 5-band
     * HAL instead of the stair-steps nearest-neighbour mapping used to produce.
     */
    public static float interpolateGainAt(float[] gains, float[] centersHz, float targetHz) {
        if (gains == null || centersHz == null) return 0f;
        int n = Math.min(gains.length, centersHz.length);
        if (n <= 0) return 0f;
        if (n == 1) return clamp(gains[0], -MAX_GAIN_DB, MAX_GAIN_DB);

        float t = log2Hz(targetHz);
        float lo = log2Hz(centersHz[0]);
        float hi = log2Hz(centersHz[n - 1]);
        if (t != t) return 0f; // NaN target
        if (t <= lo) return clamp(gains[0], -MAX_GAIN_DB, MAX_GAIN_DB);
        if (t >= hi) return clamp(gains[n - 1], -MAX_GAIN_DB, MAX_GAIN_DB);

        for (int i = 1; i < n; i++) {
            float b = log2Hz(centersHz[i]);
            if (t <= b) {
                float a = log2Hz(centersHz[i - 1]);
                float span = b - a;
                float f = span > 1e-4f ? (t - a) / span : 0f;
                float v = gains[i - 1] + (gains[i] - gains[i - 1]) * clamp(f, 0f, 1f);
                return clamp(v, -MAX_GAIN_DB, MAX_GAIN_DB);
            }
        }
        return clamp(gains[n - 1], -MAX_GAIN_DB, MAX_GAIN_DB);
    }

    /**
     * Resample a curve onto a device band layout, interpolating on a log2 axis.
     * Used by the {@code Equalizer} fallback when the HAL exposes a band count the preset
     * was not authored for (audit P2-7).
     */
    public static float[] resampleGains(float[] gains, float[] sourceCentersHz, int[] targetCentersHz) {
        if (targetCentersHz == null || targetCentersHz.length == 0) return new float[0];
        float[] out = new float[targetCentersHz.length];
        for (int i = 0; i < targetCentersHz.length; i++) {
            out[i] = interpolateGainAt(gains, sourceCentersHz, targetCentersHz[i]);
        }
        return out;
    }

    /**
     * log2 of a frequency in Hz, with a 1 Hz floor so 0 and negatives cannot blow up.
     * NaN is propagated rather than floored, so callers can reject a bad band layout instead of
     * silently treating it as 1 Hz.
     */
    private static float log2Hz(float hz) {
        if (Float.isNaN(hz)) return Float.NaN;
        if (Float.isInfinite(hz)) return hz > 0f ? Float.POSITIVE_INFINITY : 0f;
        return (float) (Math.log(Math.max(1f, hz)) / Math.log(2.0));
    }

    /** Keep a preset's band arrays at 10 and 15 entries so DSP and undo never crash. */
    public static void ensureBandArrays(EqPreset p) {
        if (p == null) return;
        p.bands10 = normalized10(p);
        p.bands15 = normalized15(p);
    }

    private static float[] fitBands(float[] src, int n) {
        float[] out = new float[n];
        if (src == null || n <= 0) return out;
        System.arraycopy(src, 0, out, 0, Math.min(n, src.length));
        return out;
    }

    /** Non-mutating band normalization used by copy() and toJson(). */
    private static float[] normalized10(EqPreset p) {
        return fitBands(p.bands10, 10);
    }

    private static float[] normalized15(EqPreset p) {
        if (p.bands15 == null || p.bands15.length == 0) return resample10To15(normalized10(p));
        return fitBands(p.bands15, 15);
    }

    /** Android's optString returns the literal "null" for a JSON null; fall back instead. */
    private static String optStr(JSONObject o, String name, String fallback) {
        if (o == null || !o.has(name)) return fallback;
        String v = o.optString(name, fallback);
        if (v == null) return fallback;
        v = v.trim();
        return (v.isEmpty() || "null".equals(v)) ? fallback : v;
    }

    public static float clamp(float v, float min, float max) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return Math.max(min, Math.min(max, 0f));
        return Math.max(min, Math.min(max, v));
    }

    public static String bassStyleName(int style) {
        switch (style) {
            case BASS_DEEP: return "Deep";
            case BASS_BOOMY: return "Boomy";
            default: return "Tight";
        }
    }

    public static String reverbName(int mode) {
        switch (mode) {
            case REVERB_STUDIO: return "Studio";
            case REVERB_CLUB: return "Club";
            case REVERB_HALL: return "Hall";
            case REVERB_CAR: return "Cabin";
            default: return "Off";
        }
    }

    private static List<EqPreset> createDefaultPresets() {
        List<EqPreset> list = new ArrayList<>();

        list.add(make("flat", "Flat", DEFAULT_ACCENT, true, false, false,
                new float[]{0, 0, 0, 0, 0, 0, 0, 0, 0, 0},
                0f, BASS_TIGHT, 0f, 0f, 55f, 0f, false));

        list.add(make("phone_speaker", "Phone Speaker", DEFAULT_ACCENT, true, true, false,
                new float[]{-2f, 1f, 2.5f, 2f, 1.5f, 2f, 3.5f, 4f, 3f, 2f},
                18f, BASS_TIGHT, 35f, 2f, 70f, 15f, false));

        list.add(make("car_bass", "Car Bass", DEFAULT_ACCENT, true, true, true,
                new float[]{9f, 8f, 5.5f, 2f, 0f, 1f, 3f, 4.5f, 5f, 4f},
                62f, BASS_DEEP, 50f, 2.5f, 75f, 20f, true));

        list.add(make("portable_speaker", "Portable Speaker", DEFAULT_ACCENT, true, true, true,
                new float[]{5f, 6.5f, 4.5f, 2f, 0.5f, 1.5f, 3f, 4f, 4.5f, 3.5f},
                48f, BASS_DEEP, 45f, 2f, 72f, 25f, false));

        list.add(make("headphones", "Headphones", DEFAULT_ACCENT, true, true, true,
                new float[]{3.5f, 4f, 2.5f, 0.5f, -0.5f, 0.5f, 2f, 3.5f, 4f, 3f},
                28f, BASS_TIGHT, 20f, 1f, 65f, 35f, false));

        list.add(make("deep_sub", "Deep Sub", DEFAULT_ACCENT, true, true, true,
                new float[]{13f, 11.5f, 7.5f, 2.5f, -1f, 0f, 2.5f, 4f, 5f, 4f},
                82f, BASS_BOOMY, 60f, 3f, 85f, 15f, true));

        list.add(make("edm_club", "EDM / Club", DEFAULT_ACCENT, true, false, true,
                new float[]{8.5f, 7.5f, 4.5f, 1f, -1.5f, 0.5f, 3.5f, 5.5f, 6.5f, 5.5f},
                68f, BASS_DEEP, 55f, 2f, 80f, 30f, true));

        list.add(make("hip_hop", "Hip-Hop", DEFAULT_ACCENT, true, false, true,
                new float[]{10f, 9f, 6f, 2f, -1f, 1.5f, 3f, 2.5f, 4f, 4.5f},
                75f, BASS_BOOMY, 55f, 2f, 80f, 20f, true));

        list.add(make("rock_metal", "Rock / Metal", DEFAULT_ACCENT, true, false, false,
                new float[]{5f, 4.5f, 2f, -1f, -2.5f, 1f, 4f, 5.5f, 6f, 4.5f},
                35f, BASS_TIGHT, 40f, 1.5f, 70f, 15f, false));

        list.add(make("vocal_podcast", "Vocal / Podcast", DEFAULT_ACCENT, true, false, true,
                new float[]{-4f, -3f, -1f, 1.5f, 3.5f, 5f, 5.5f, 3.5f, 1f, -1f},
                0f, BASS_TIGHT, 45f, 2.5f, 65f, 0f, false));

        list.add(make("late_night", "Late Night", DEFAULT_ACCENT, true, false, false,
                new float[]{4f, 3.5f, 2f, 1f, 1.5f, 2f, 2.5f, 3f, 2.5f, 2f},
                25f, BASS_TIGHT, 75f, 3f, 90f, 20f, false));

        return list;
    }

    private static EqPreset make(String id, String name, int color, boolean builtIn,
                                 boolean fav, boolean pinCar, float[] b10,
                                 float bass, int bassStyle, float punchMbc, float preamp,
                                 float limiter, float virt, boolean subMode) {
        EqPreset p = new EqPreset();
        p.id = id;
        p.name = name;
        p.accentColor = color;
        p.builtIn = builtIn;
        p.favorite = fav;
        p.pinnedCar = pinCar;
        p.bands10 = Arrays.copyOf(b10, 10);
        p.bands15 = resample10To15(p.bands10);
        p.bassBoost = bass;
        p.bassStyle = bassStyle;
        p.punchMbc = punchMbc;
        p.preampDb = preamp;
        p.limiter = limiter;
        p.virtualizer = virt;
        p.balance = 0f;
        p.reverbMode = REVERB_OFF;
        p.carSubMode = subMode;
        return p;
    }

    public static int withAlpha(int color, int alpha) {
        return Color.argb(Math.max(0, Math.min(255, alpha)), Color.red(color), Color.green(color), Color.blue(color));
    }

    /** Pure audio file helpers shared by LocalMusicPlayer and unit tests. */
    public static boolean isSupportedAudioFile(String displayName, String mimeType) {
        if (displayName != null) {
            String lower = displayName.toLowerCase(java.util.Locale.US);
            if (lower.endsWith(".mp3") || lower.endsWith(".flac") || lower.endsWith(".wav")
                    || lower.endsWith(".m4a") || lower.endsWith(".aac") || lower.endsWith(".ogg")
                    || lower.endsWith(".opus") || lower.endsWith(".wma") || lower.endsWith(".alac")) {
                return true;
            }
        }
        if (mimeType != null) {
            String m = mimeType.toLowerCase(java.util.Locale.US);
            if (m.startsWith("audio/") && !m.equals("audio/x-mpegurl") && !m.equals("audio/mpegurl")) {
                return true;
            }
        }
        return false;
    }

    public static String stripFileExtension(String name) {
        if (name == null || name.isEmpty()) return "Unknown Track";
        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot >= name.length() - 6) {
            return name.substring(0, dot);
        }
        return name;
    }

    public static String fileFormatBadge(String displayName) {
        if (displayName == null) return "AUDIO";
        int dot = displayName.lastIndexOf('.');
        if (dot >= 0 && dot + 1 < displayName.length()) {
            String ext = displayName.substring(dot + 1).toUpperCase(java.util.Locale.US);
            if (ext.length() <= 5) return ext;
        }
        return "AUDIO";
    }

    public static String formatDurationMs(int ms) {
        int totalSec = Math.max(0, ms / 1000);
        int mins = totalSec / 60;
        int secs = totalSec % 60;
        return String.format(java.util.Locale.US, "%d:%02d", mins, secs);
    }

    // -------------------------------------------------------------------------
    // Parametric EQ, Output Profiles, Use-Case Modes, Preset Blender & Import Diff
    // -------------------------------------------------------------------------
    public static float[] normalizePeqFreqs(float[] src) {
        float[] out = Arrays.copyOf(DEFAULT_PEQ_FREQS, PEQ_BANDS);
        if (src != null) {
            for (int i = 0; i < Math.min(PEQ_BANDS, src.length); i++) {
                out[i] = clamp(src[i], 20f, 18000f);
            }
        }
        return out;
    }

    public static float[] normalizePeqGains(float[] src) {
        float[] out = new float[PEQ_BANDS];
        if (src != null) {
            for (int i = 0; i < Math.min(PEQ_BANDS, src.length); i++) {
                out[i] = clamp(src[i], -15f, 15f);
            }
        }
        return out;
    }

    public static float[] normalizePeqQ(float[] src) {
        float[] out = Arrays.copyOf(DEFAULT_PEQ_Q, PEQ_BANDS);
        if (src != null) {
            for (int i = 0; i < Math.min(PEQ_BANDS, src.length); i++) {
                out[i] = clamp(src[i], 0.4f, 8.0f);
            }
        }
        return out;
    }

    /** Evaluates the sum of all 5 parametric bell filters at {@code freqHz}. */
    public static float computeParametricContributionDb(EqPreset p, float freqHz) {
        if (p == null || !p.parametricEnabled || freqHz <= 0f) return 0f;
        float[] freqs = normalizePeqFreqs(p.peqFreqs);
        float[] gains = normalizePeqGains(p.peqGains);
        float[] qs = normalizePeqQ(p.peqQ);
        double total = 0.0;
        double log2 = Math.log(2.0);
        for (int k = 0; k < PEQ_BANDS; k++) {
            float g = gains[k];
            if (Math.abs(g) < 0.05f) continue;
            double fc = Math.max(20.0, freqs[k]);
            double q = Math.max(0.4, qs[k]);
            double octDist = Math.log(freqHz / fc) / log2;
            double halfBw = 0.55 / q;
            double weight = 1.0 / (1.0 + Math.pow(octDist / halfBw, 2.0));
            total += g * weight;
        }
        return clamp((float) total, -18f, 18f);
    }

    /** Resolves which preset ID should apply for a given output route. */
    public static String resolveOutputPresetId(Settings s, int outputType, String btDeviceRulePresetId) {
        if (s == null) return null;
        switch (outputType) {
            case OUTPUT_BT:
                if (btDeviceRulePresetId != null && !btDeviceRulePresetId.isEmpty()) return btDeviceRulePresetId;
                return s.btDefaultPresetId;
            case OUTPUT_USB:
                if (s.usbPresetId != null && !s.usbPresetId.isEmpty()) return s.usbPresetId;
                return s.wiredPresetId;
            case OUTPUT_WIRED:
                return s.wiredPresetId;
            case OUTPUT_SPEAKER:
            default:
                return s.phonePresetId;
        }
    }

    /** Frequency gain delta (dB) layered by the active One-Tap Use-Case DSP mode. */
    public static float useCaseModeGainDelta(int mode, float hz) {
        switch (mode) {
            case USE_MODE_PODCAST:
                if (hz <= 100f) return -4.5f;
                if (hz >= 900f && hz <= 4200f) return 3.2f;
                if (hz >= 8000f) return -1.5f;
                return 0f;
            case USE_MODE_MOVIE:
                if (hz <= 65f) return 2.8f;
                if (hz >= 1400f && hz <= 3600f) return 1.8f;
                if (hz >= 8000f) return 1.5f;
                return 0f;
            case USE_MODE_GAMING:
                if (hz <= 110f) return -3.0f;
                if (hz >= 2000f && hz <= 6000f) return 3.8f;
                if (hz > 6000f && hz <= 10500f) return 2.0f;
                return 0f;
            case USE_MODE_LATE_NIGHT:
                if (hz <= 70f) return -3.5f;
                if (hz >= 500f && hz <= 3600f) return 2.2f;
                return 0f;
            case USE_MODE_NONE:
            default:
                return 0f;
        }
    }

    public static float useCaseModeMbcBoost(int mode) {
        if (mode == USE_MODE_LATE_NIGHT) return 45f;
        if (mode == USE_MODE_PODCAST) return 25f;
        if (mode == USE_MODE_GAMING) return 15f;
        return 0f;
    }

    public static float useCaseModeVirtBoost(int mode) {
        if (mode == USE_MODE_MOVIE) return 30f;
        if (mode == USE_MODE_GAMING) return 25f;
        return 0f;
    }

    /** Smoothly blends two presets into a new custom hybrid preset ({@code weightB} in 0..1). */
    public static EqPreset blendPresets(EqPreset a, EqPreset b, float weightB, String newName) {
        if (a == null && b == null) return new EqPreset();
        if (a == null) return b.copy("usr_" + UUID.randomUUID().toString().substring(0, 8), newName, false);
        if (b == null) return a.copy("usr_" + UUID.randomUUID().toString().substring(0, 8), newName, false);
        float t = clamp(weightB, 0f, 1f);
        float inv = 1f - t;
        EqPreset out = a.copy("usr_" + UUID.randomUUID().toString().substring(0, 8),
                (newName != null && !newName.trim().isEmpty()) ? newName.trim() : (a.name + " × " + b.name), false);
        float[] a10 = normalized10(a);
        float[] b10 = normalized10(b);
        for (int i = 0; i < 10; i++) {
            out.bands10[i] = Math.round((a10[i] * inv + b10[i] * t) * 10f) / 10f;
        }
        float[] a15 = normalized15(a);
        float[] b15 = normalized15(b);
        for (int i = 0; i < 15; i++) {
            out.bands15[i] = Math.round((a15[i] * inv + b15[i] * t) * 10f) / 10f;
        }
        out.bassBoost = Math.round(a.bassBoost * inv + b.bassBoost * t);
        out.punchMbc = Math.round(a.punchMbc * inv + b.punchMbc * t);
        out.preampDb = Math.round((a.preampDb * inv + b.preampDb * t) * 10f) / 10f;
        out.limiter = Math.round(a.limiter * inv + b.limiter * t);
        out.virtualizer = Math.round(a.virtualizer * inv + b.virtualizer * t);
        out.balance = Math.round(a.balance * inv + b.balance * t);
        out.bassTiltDb = Math.round((a.bassTiltDb * inv + b.bassTiltDb * t) * 10f) / 10f;
        out.trebleTiltDb = Math.round((a.trebleTiltDb * inv + b.trebleTiltDb * t) * 10f) / 10f;
        out.crossfeedAmount = Math.round(a.crossfeedAmount * inv + b.crossfeedAmount * t);
        out.crossfeed = out.crossfeedAmount > 0.5f;
        out.stereoWidth = Math.round(a.stereoWidth * inv + b.stereoWidth * t);
        out.vocalFocus = Math.round(a.vocalFocus * inv + b.vocalFocus * t);
        if (a.crossoverHz > 0 || b.crossoverHz > 0) {
            int xo = Math.round(a.crossoverHz * inv + b.crossoverHz * t);
            out.crossoverHz = xo < 30 ? 0 : Math.min(120, xo);
        } else {
            out.crossoverHz = 0;
        }
        EqPreset discrete = t < 0.5f ? a : b;
        out.bassStyle = discrete.bassStyle;
        out.reverbMode = discrete.reverbMode;
        out.carSubMode = discrete.carSubMode;
        out.subSonicFilter = discrete.subSonicFilter;
        out.analogWarmth = discrete.analogWarmth;
        out.nightWhisper = discrete.nightWhisper;
        out.limiterCeilingMode = discrete.limiterCeilingMode;
        out.subExciter = discrete.subExciter;
        blendParametric(out, a, b, t, inv);
        out.accentColor = t >= 0.5f ? b.accentColor : a.accentColor;
        out.tags = "#Blend";
        return out;
    }

    /** Exact copy at the endpoints; one-sided PEQ scales gain; both sides interpolate by frequency. */
    private static void blendParametric(EqPreset out, EqPreset a, EqPreset b, float t, float inv) {
        if (t <= 0f) {
            copyPeqFrom(out, a);
            return;
        }
        if (t >= 1f) {
            copyPeqFrom(out, b);
            return;
        }
        if (a.parametricEnabled && b.parametricEnabled) {
            out.parametricEnabled = true;
            float[] af = normalizePeqFreqs(a.peqFreqs);
            float[] bf = normalizePeqFreqs(b.peqFreqs);
            float[] ag = normalizePeqGains(a.peqGains);
            float[] bg = normalizePeqGains(b.peqGains);
            float[] aq = normalizePeqQ(a.peqQ);
            float[] bq = normalizePeqQ(b.peqQ);
            int[] oa = peqOrderByFreq(af);
            int[] ob = peqOrderByFreq(bf);
            out.peqFreqs = new float[PEQ_BANDS];
            out.peqGains = new float[PEQ_BANDS];
            out.peqQ = new float[PEQ_BANDS];
            for (int k = 0; k < PEQ_BANDS; k++) {
                int ia = oa[k];
                int ib = ob[k];
                out.peqFreqs[k] = Math.round(af[ia] * inv + bf[ib] * t);
                out.peqGains[k] = Math.round((ag[ia] * inv + bg[ib] * t) * 10f) / 10f;
                out.peqQ[k] = Math.round((aq[ia] * inv + bq[ib] * t) * 10f) / 10f;
            }
        } else if (a.parametricEnabled) {
            scalePeqFrom(out, a, inv);
        } else if (b.parametricEnabled) {
            scalePeqFrom(out, b, t);
        } else {
            out.parametricEnabled = false;
            float[] af = normalizePeqFreqs(a.peqFreqs);
            float[] bf = normalizePeqFreqs(b.peqFreqs);
            float[] ag = normalizePeqGains(a.peqGains);
            float[] bg = normalizePeqGains(b.peqGains);
            float[] aq = normalizePeqQ(a.peqQ);
            float[] bq = normalizePeqQ(b.peqQ);
            out.peqFreqs = new float[PEQ_BANDS];
            out.peqGains = new float[PEQ_BANDS];
            out.peqQ = new float[PEQ_BANDS];
            for (int k = 0; k < PEQ_BANDS; k++) {
                out.peqFreqs[k] = Math.round(af[k] * inv + bf[k] * t);
                out.peqGains[k] = Math.round((ag[k] * inv + bg[k] * t) * 10f) / 10f;
                out.peqQ[k] = Math.round((aq[k] * inv + bq[k] * t) * 10f) / 10f;
            }
        }
    }

    private static void copyPeqFrom(EqPreset out, EqPreset src) {
        out.parametricEnabled = src.parametricEnabled;
        out.peqFreqs = normalizePeqFreqs(src.peqFreqs);
        out.peqGains = normalizePeqGains(src.peqGains);
        out.peqQ = normalizePeqQ(src.peqQ);
    }

    private static void scalePeqFrom(EqPreset out, EqPreset src, float gainScale) {
        out.parametricEnabled = true;
        out.peqFreqs = normalizePeqFreqs(src.peqFreqs);
        float[] g = normalizePeqGains(src.peqGains);
        for (int k = 0; k < PEQ_BANDS; k++) {
            g[k] = Math.round(g[k] * gainScale * 10f) / 10f;
        }
        out.peqGains = g;
        out.peqQ = normalizePeqQ(src.peqQ);
    }

    private static int[] peqOrderByFreq(float[] freqs) {
        Integer[] idx = new Integer[freqs.length];
        for (int i = 0; i < idx.length; i++) idx[i] = i;
        Arrays.sort(idx, (x, y) -> Float.compare(freqs[x], freqs[y]));
        int[] order = new int[idx.length];
        for (int i = 0; i < idx.length; i++) order[i] = idx[i];
        return order;
    }

    /** Read-only diff preview of what importing a JSON backup will add or update. */
    public static final class ImportDiffResult {
        public final BackupValidationResult validation;
        public final int addedCount;
        public final int updatedCount;
        public final List<String> addedNames;
        public final List<String> updatedNames;

        ImportDiffResult(BackupValidationResult validation, int addedCount, int updatedCount,
                         List<String> addedNames, List<String> updatedNames) {
            this.validation = validation;
            this.addedCount = addedCount;
            this.updatedCount = updatedCount;
            this.addedNames = Collections.unmodifiableList(addedNames);
            this.updatedNames = Collections.unmodifiableList(updatedNames);
        }
    }

    public synchronized ImportDiffResult computeImportDiff(String jsonText) {
        return computeImportDiff(jsonText, presets);
    }

    public static ImportDiffResult computeImportDiff(String jsonText, List<EqPreset> existingPresets) {
        BackupValidationResult vr = validateBackupJson(jsonText);
        if (!vr.valid) {
            return new ImportDiffResult(vr, 0, 0, Collections.emptyList(), Collections.emptyList());
        }
        Set<String> existingIds = new HashSet<>();
        if (existingPresets != null) {
            for (EqPreset ep : existingPresets) {
                if (ep != null && ep.id != null) existingIds.add(ep.id);
            }
        }
        List<String> added = new ArrayList<>();
        List<String> updated = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(stripBom(jsonText).trim());
            if (root.has("presets")) {
                JSONArray arr = root.optJSONArray("presets");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject po = arr.optJSONObject(i);
                        if (po == null) continue;
                        String id = optStr(po, "id", "");
                        String name = optStr(po, "name", "Custom");
                        if (!id.isEmpty() && existingIds.contains(id)) updated.add(name);
                        else added.add(name);
                    }
                }
            } else {
                JSONObject po = root.has("preset") ? root.optJSONObject("preset") : root;
                if (po != null) {
                    String id = optStr(po, "id", "");
                    String name = optStr(po, "name", "Custom");
                    if (!id.isEmpty() && existingIds.contains(id)) updated.add(name);
                    else added.add(name);
                }
            }
        } catch (Throwable ignored) {}
        return new ImportDiffResult(vr, added.size(), updated.size(), added, updated);
    }

    /** Returns a sorted copy of presets according to {@code sortMode} (SORT_DEFAULT..SORT_NAME). */
    public static List<EqPreset> sortPresets(List<EqPreset> src, int sortMode) {
        List<EqPreset> out = new ArrayList<>();
        if (src != null) out.addAll(src);
        if (sortMode == SORT_FAVORITES) {
            Collections.sort(out, (a, b) -> {
                if (a.favorite != b.favorite) return a.favorite ? -1 : 1;
                return (a.name != null ? a.name : "").compareToIgnoreCase(b.name != null ? b.name : "");
            });
        } else if (sortMode == SORT_MOST_USED) {
            Collections.sort(out, (a, b) -> {
                if (b.useCount != a.useCount) return Integer.compare(b.useCount, a.useCount);
                return Long.compare(b.lastUsedAt, a.lastUsedAt);
            });
        } else if (sortMode == SORT_RECENT) {
            Collections.sort(out, (a, b) -> Long.compare(b.lastUsedAt, a.lastUsedAt));
        } else if (sortMode == SORT_NAME) {
            Collections.sort(out, (a, b) ->
                    (a.name != null ? a.name : "").compareToIgnoreCase(b.name != null ? b.name : ""));
        }
        return out;
    }
}
