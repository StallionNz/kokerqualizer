package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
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

    public static final int LIM_LOUD = 0;   // -0.1 dB
    public static final int LIM_SAFE = 1;   // -1.0 dB
    public static final int LIM_STUDIO = 2; // -3.0 dB

    public static final int ORB_DT_POPUP = 0;
    public static final int ORB_DT_NEXT = 1;
    public static final int ORB_DT_TOGGLE_EQ = 2;
    public static final int ORB_DT_CAR = 3;

    public static final int HOOK_DUAL = 0;
    public static final int HOOK_GLOBAL = 1;
    public static final int HOOK_SESSION = 2;

    public static final float MAX_GAIN_DB = 18.0f;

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
        public boolean analogWarmth = false;   // #2 harmonic warmth exciter
        public boolean crossfeed = false;      // #5 headphone crossfeed
        public boolean nightWhisper = false;   // #6 late-night dialogue compressor
        public int limiterCeilingMode = LIM_SAFE; // #8 0=-0.1dB, 1=-1.0dB, 2=-3.0dB
        public float bassTiltDb = 0f;          // #9 -6..+6 dB quick bass tilt
        public float trebleTiltDb = 0f;        // #9 -6..+6 dB quick treble tilt
        public String tags = "";               // #17 e.g. "#Car #Bass"
        public String notes = "";              // #17 custom preset note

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
            p.analogWarmth = analogWarmth;
            p.crossfeed = crossfeed;
            p.nightWhisper = nightWhisper;
            p.limiterCeilingMode = limiterCeilingMode;
            p.bassTiltDb = bassTiltDb;
            p.trebleTiltDb = trebleTiltDb;
            p.tags = tags != null ? tags : "";
            p.notes = notes != null ? notes : "";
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
            analogWarmth = c.analogWarmth;
            crossfeed = c.crossfeed;
            nightWhisper = c.nightWhisper;
            limiterCeilingMode = c.limiterCeilingMode;
            bassTiltDb = c.bassTiltDb;
            trebleTiltDb = c.trebleTiltDb;
            tags = c.tags;
            notes = c.notes;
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
                o.put("analogWarmth", analogWarmth);
                o.put("crossfeed", crossfeed);
                o.put("nightWhisper", nightWhisper);
                o.put("limiterCeilingMode", limiterCeilingMode);
                o.put("bassTiltDb", (double) bassTiltDb);
                o.put("trebleTiltDb", (double) trebleTiltDb);
                o.put("tags", tags != null ? tags : "");
                o.put("notes", notes != null ? notes : "");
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
            p.analogWarmth = o.optBoolean("analogWarmth", false);
            p.crossfeed = o.optBoolean("crossfeed", false);
            p.nightWhisper = o.optBoolean("nightWhisper", false);
            p.limiterCeilingMode = Math.max(0, Math.min(2, o.optInt("limiterCeilingMode", LIM_SAFE)));
            p.bassTiltDb = clamp((float) o.optDouble("bassTiltDb", 0.0), -6f, 6f);
            p.trebleTiltDb = clamp((float) o.optDouble("trebleTiltDb", 0.0), -6f, 6f);
            p.tags = optStr(o, "tags", "");
            p.notes = optStr(o, "notes", "");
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
        public boolean compactDeckMode = false;   // #15 Zen mode (collapse viz/knobs)
        public String comparePresetId = null;     // #16 A/B/C comparison B-slot preset
        public boolean bottomBarPulse = true;     // #20 bass-reactive bottom bar glow
        public boolean orbBeatReactive = true;    // #21 audio-reactive 3D orb
        public int orbSizeMode = 1;               // #22 0=Small(60), 1=Med(74), 2=Large(88)
        public boolean orbAutoFade = true;        // #22 fade idle orb to 45% opacity
        public int orbDoubleTapAction = ORB_DT_POPUP; // #23 double-tap shortcut
        public String orbLetter = "K";            // #24 custom monogram inside orb
        public boolean orbAutoTuckLandscape = false; // #25 slim edge tab in landscape
        public boolean carVoiceAnnounce = false;  // #28 TTS preset announcement
        public boolean carNightDim = false;       // #30 low-glare night dash
        public boolean carGpsHighway = false;     // #31 GPS speed-linked HWY boost
        public boolean perAppAutoSwitch = false;  // #37 per-app auto-preset profiles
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
            c.compactDeckMode = compactDeckMode;
            c.comparePresetId = comparePresetId;
            c.bottomBarPulse = bottomBarPulse;
            c.orbBeatReactive = orbBeatReactive;
            c.orbSizeMode = orbSizeMode;
            c.orbAutoFade = orbAutoFade;
            c.orbDoubleTapAction = orbDoubleTapAction;
            c.orbLetter = orbLetter;
            c.orbAutoTuckLandscape = orbAutoTuckLandscape;
            c.carVoiceAnnounce = carVoiceAnnounce;
            c.carNightDim = carNightDim;
            c.carGpsHighway = carGpsHighway;
            c.perAppAutoSwitch = perAppAutoSwitch;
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
                o.put("compactDeckMode", compactDeckMode);
                if (comparePresetId != null) o.put("comparePresetId", comparePresetId);
                o.put("bottomBarPulse", bottomBarPulse);
                o.put("orbBeatReactive", orbBeatReactive);
                o.put("orbSizeMode", orbSizeMode);
                o.put("orbAutoFade", orbAutoFade);
                o.put("orbDoubleTapAction", orbDoubleTapAction);
                o.put("orbLetter", orbLetter != null ? orbLetter : "K");
                o.put("orbAutoTuckLandscape", orbAutoTuckLandscape);
                o.put("carVoiceAnnounce", carVoiceAnnounce);
                o.put("carNightDim", carNightDim);
                o.put("carGpsHighway", carGpsHighway);
                o.put("perAppAutoSwitch", perAppAutoSwitch);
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
            s.visualizerMode = Math.max(0, Math.min(3, o.optInt("visualizerMode", VIZ_BARS)));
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
            s.carVoiceAnnounce = o.optBoolean("carVoiceAnnounce", false);
            s.carNightDim = o.optBoolean("carNightDim", false);
            s.carGpsHighway = o.optBoolean("carGpsHighway", false);
            s.perAppAutoSwitch = o.optBoolean("perAppAutoSwitch", false);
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
    public synchronized void saveNow() {
        dirty = false;
        EqPreset[] presetSnap = new EqPreset[presets.size()];
        for (int i = 0; i < presets.size(); i++) {
            EqPreset p = presets.get(i);
            presetSnap[i] = p.copy(p.id, p.name, p.builtIn);
        }
        Settings settingsSnap = settings.copy();
        JSONArray pArr = new JSONArray();
        for (EqPreset p : presetSnap) pArr.put(p.toJson());
        JSONArray bArr = new JSONArray();
        for (BtDeviceRule r : btRules) bArr.put(r.toJson());
        JSONArray aArr = new JSONArray();
        for (AppPresetRule r : appRules) aArr.put(r.toJson());
        prefs.edit()
                .putString(KEY_PRESETS, pArr.toString())
                .putString(KEY_BT_RULES, bArr.toString())
                .putString(KEY_APP_RULES, aArr.toString())
                .putString(KEY_SETTINGS, settingsSnap.toJson().toString())
                .apply();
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

    public synchronized int restoreFactoryPresets() {
        List<EqPreset> defaults = createDefaultPresets();
        int restored = 0;
        for (EqPreset def : defaults) {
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
        if (findPreset(id) != null) {
            boolean changed = !id.equals(settings.activePresetId);
            settings.activePresetId = id;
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

    public synchronized String exportAllJson() {
        return exportAllJson(true);
    }

    public synchronized String exportAllJson(boolean includeBtRules) {
        JSONObject root = new JSONObject();
        try {
            root.put("app", "Kokerqualizer");
            root.put("formatVersion", 4);
            JSONArray pArr = new JSONArray();
            for (EqPreset p : presets) pArr.put(p.toJson());
            root.put("presets", pArr);
            if (includeBtRules) {
                JSONArray bArr = new JSONArray();
                for (BtDeviceRule r : btRules) bArr.put(r.toJson());
                root.put("btRules", bArr);
            }
            JSONArray aArr = new JSONArray();
            for (AppPresetRule ar : appRules) aArr.put(ar.toJson());
            root.put("appRules", aArr);
            root.put("settings", settings.toJson());
            return root.toString(2);
        } catch (Exception e) {
            return "{}";
        }
    }

    public synchronized String exportSinglePresetJson(EqPreset preset) {
        JSONObject root = new JSONObject();
        try {
            root.put("app", "Kokerqualizer");
            root.put("formatVersion", 4);
            root.put("preset", preset.toJson());
            return root.toString(2);
        } catch (Exception e) {
            return "{}";
        }
    }

    public synchronized int importJson(String jsonText) throws Exception {
        if (jsonText == null || jsonText.trim().isEmpty()) {
            throw new Exception("The selected file is empty");
        }
        JSONObject root;
        try {
            root = new JSONObject(jsonText);
        } catch (Exception e) {
            throw new Exception("Not a Kokerqualizer JSON file");
        }
        // Envelope check first, so a truncated or foreign file fails loudly instead of
        // half-applying (audit P2-2).
        if (!root.has("preset") && !root.has("presets") && !root.has("bands10")) {
            throw new Exception("No presets found in this file");
        }
        if (root.has("app") && !"Kokerqualizer".equalsIgnoreCase(root.optString("app", ""))) {
            throw new Exception("This file belongs to another app");
        }
        int formatVersion = root.optInt("formatVersion", 0);
        if (formatVersion > 4) {
            throw new Exception("File format " + formatVersion + " is newer than this version supports");
        }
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
                if (existingIdx >= 0 && !presets.get(existingIdx).builtIn) {
                    presets.set(existingIdx, p);
                } else {
                    // Never overwrite a factory preset with an imported id; give the import
                    // its own id so later lookups stay unambiguous.
                    if (existingIdx >= 0) {
                        p.id = "imp_" + UUID.randomUUID().toString().substring(0, 8);
                    }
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
        } else if (root.has("bands10")) {
            EqPreset p = EqPreset.fromJson(root);
            p.id = "imp_" + UUID.randomUUID().toString().substring(0, 8);
            p.builtIn = false;
            presets.add(p);
            settings.activePresetId = p.id;
            count = 1;
        }
        if (settings.presetLocked) captureLockedSnapshot();
        save();
        return count;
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
    public static float[] computeEffectiveGains(EqPreset p, Settings s, float[] centersHz,
                                                float loudnessStrength, int soloIndex, int soloSpan) {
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

        // #1 Sub-Sonic High-Pass Rumble Filter (cuts 20-35 Hz door rattle cleanly!)
        if (p.subSonicFilter) {
            for (int i = 0; i < bc; i++) {
                float hz = centersHz[i];
                if (hz <= 32f) effective[i] -= 12.0f;
                else if (hz <= 45f) effective[i] -= 4.0f;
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

        // #6 Late-Night Whisper Boost (lifts dialogue clarity & tames boom)
        if (p.nightWhisper) {
            for (int i = 0; i < bc; i++) {
                float hz = centersHz[i];
                if (hz <= 65f) effective[i] -= 5.0f;
                else if (hz >= 900f && hz <= 4200f) effective[i] += 4.2f;
            }
        }

        // #19 Per-Band Solo Audition (isolates chosen band while cutting neighbors)
        if (soloIndex >= 0 && soloIndex < bc) {
            int soloEnd = Math.min(bc, soloIndex + Math.max(1, soloSpan));
            for (int i = 0; i < bc; i++) {
                if (i < soloIndex || i >= soloEnd) effective[i] = -16.0f;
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
}
