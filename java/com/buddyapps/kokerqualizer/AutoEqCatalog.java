package com.buddyapps.kokerqualizer;

import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Built-in Auto-EQ Headphone/Speaker profile catalog (#4)
 * + Compact 1-line Base64 Preset Share Code encoder/decoder (#39).
 */
public class AutoEqCatalog {
    public static class DeviceProfile {
        public final String name;
        public final String category;
        public final String notes;
        public final float[] bands10;
        public final float bassBoost;
        public final int bassStyle;
        public final float punchMbc;
        public final float limiter;
        public final float virtualizer;
        public final boolean subMode;
        public final boolean subSonicFilter;
        public final boolean crossfeed;

        public DeviceProfile(String name, String category, String notes, float[] b10,
                             float bass, int bassStyle, float mbc, float lim, float virt,
                             boolean subMode, boolean subSonic, boolean crossfeed) {
            this.name = name;
            this.category = category;
            this.notes = notes;
            this.bands10 = Arrays.copyOf(b10, 10);
            this.bassBoost = bass;
            this.bassStyle = bassStyle;
            this.punchMbc = mbc;
            this.limiter = lim;
            this.virtualizer = virt;
            this.subMode = subMode;
            this.subSonicFilter = subSonic;
            this.crossfeed = crossfeed;
        }

        public EqStore.EqPreset toPreset() {
            EqStore.EqPreset p = new EqStore.EqPreset();
            p.id = "aeq_" + UUID.randomUUID().toString().substring(0, 8);
            p.name = name;
            p.accentColor = EqStore.DEFAULT_ACCENT;
            p.builtIn = false;
            p.favorite = false;
            p.pinnedCar = "Car".equals(category);
            p.bands10 = Arrays.copyOf(bands10, 10);
            p.bands15 = EqStore.resample10To15(p.bands10);
            p.bassBoost = bassBoost;
            p.bassStyle = bassStyle;
            p.punchMbc = punchMbc;
            p.limiter = limiter;
            p.virtualizer = virtualizer;
            p.carSubMode = subMode;
            p.subSonicFilter = subSonicFilter;
            p.crossfeed = crossfeed;
            p.tags = "#" + category + " #AutoEQ";
            p.notes = notes;
            return p;
        }
    }

    private static final List<DeviceProfile> CACHED_PROFILES = buildProfiles();

    public static List<DeviceProfile> getAllProfiles() {
        return CACHED_PROFILES;
    }

    private static List<DeviceProfile> buildProfiles() {
        List<DeviceProfile> list = new ArrayList<>();
        list.add(new DeviceProfile("Samsung Galaxy Buds3 Pro", "Earbuds", "Harman target clarity + crisp air",
                new float[]{1.5f, 1.0f, -1.0f, -1.5f, 0.5f, 1.5f, 2.0f, 1.0f, 2.0f, 2.5f},
                15f, EqStore.BASS_TIGHT, 20f, 65f, 15f, false, false, true));
        list.add(new DeviceProfile("Samsung Galaxy Buds2 Pro", "Earbuds", "Tames 8k sibilance, tightens sub-bass",
                new float[]{2.0f, 1.5f, -0.5f, -1.5f, 0.5f, 1.0f, 1.5f, -1.5f, -1.0f, 2.0f},
                18f, EqStore.BASS_TIGHT, 22f, 65f, 15f, false, false, true));
        list.add(new DeviceProfile("Apple AirPods Pro 2", "Earbuds", "Adds deep sub extension & vocal sparkle",
                new float[]{3.0f, 2.0f, 0.5f, -0.5f, 0.5f, 1.5f, 2.0f, 1.5f, 2.0f, 2.5f},
                20f, EqStore.BASS_TIGHT, 20f, 65f, 18f, false, false, true));
        list.add(new DeviceProfile("Sony WH-1000XM5", "Headphones", "De-muds upper bass, opens treble stage",
                new float[]{1.0f, -1.5f, -3.5f, -2.5f, 1.0f, 2.0f, 3.0f, 2.5f, 3.0f, 3.5f},
                12f, EqStore.BASS_TIGHT, 20f, 65f, 20f, false, false, true));
        list.add(new DeviceProfile("Sony WH-1000XM4", "Headphones", "Cleans 125-250 Hz boom, lifts vocals",
                new float[]{0.5f, -2.0f, -4.0f, -3.0f, 0.5f, 2.0f, 3.5f, 2.5f, 2.5f, 3.0f},
                10f, EqStore.BASS_TIGHT, 18f, 65f, 20f, false, false, true));
        list.add(new DeviceProfile("Bose QuietComfort Ultra", "Headphones", "Balances warm mids & sparkling highs",
                new float[]{1.5f, 0.5f, -1.5f, -1.0f, 1.0f, 1.5f, 2.5f, 2.0f, 2.0f, 2.5f},
                15f, EqStore.BASS_TIGHT, 20f, 65f, 18f, false, false, true));
        list.add(new DeviceProfile("Sennheiser HD 650 / 6XX", "Headphones", "Sub-bass lift + upper-treble air",
                new float[]{5.5f, 3.5f, 0.5f, -1.5f, -0.5f, 0.5f, 1.0f, 1.5f, 2.5f, 3.0f},
                22f, EqStore.BASS_DEEP, 15f, 60f, 10f, false, false, true));
        list.add(new DeviceProfile("Beats Studio Pro", "Headphones", "Neutralizes upper-bass bump, boosts air",
                new float[]{2.0f, 1.0f, -2.0f, -2.0f, 1.0f, 2.0f, 2.5f, 2.0f, 3.0f, 3.0f},
                18f, EqStore.BASS_TIGHT, 22f, 68f, 15f, false, false, true));
        list.add(new DeviceProfile("JBL Flip 6 / Charge 5", "Speakers", "Protects passive radiators, boosts punch",
                new float[]{-2.0f, 4.5f, 3.5f, 1.0f, 0.5f, 1.5f, 2.5f, 3.0f, 3.5f, 2.5f},
                38f, EqStore.BASS_TIGHT, 42f, 78f, 15f, false, true, false));
        list.add(new DeviceProfile("JBL PartyBox / Boombox", "Speakers", "Clean chest-thump + stadium clarity",
                new float[]{6.0f, 5.5f, 2.5f, -1.0f, 0.0f, 1.5f, 3.0f, 3.5f, 4.0f, 3.0f},
                55f, EqStore.BASS_DEEP, 45f, 80f, 20f, true, false, false));
        list.add(new DeviceProfile("Car Factory Door Speakers", "Car", "Cuts door rattle, boosts kick & road clarity",
                new float[]{-3.0f, 5.5f, 4.0f, 0.5f, -1.0f, 1.5f, 3.5f, 4.5f, 4.0f, 3.0f},
                48f, EqStore.BASS_TIGHT, 48f, 80f, 18f, false, true, false));
        list.add(new DeviceProfile("Car Trunk 12\" Subwoofer", "Car", "Deep 30-55 Hz seismic slam + crisp highs",
                new float[]{11.0f, 9.5f, 5.0f, 0.5f, -1.5f, 1.0f, 3.0f, 4.5f, 5.0f, 4.0f},
                74f, EqStore.BASS_DEEP, 55f, 82f, 15f, true, false, false));
        list.add(new DeviceProfile("Car Highway Cruiser", "Car", "Cuts through tire/wind roar with clean vocals",
                new float[]{5.5f, 6.0f, 3.5f, 1.5f, 1.0f, 3.0f, 4.5f, 4.0f, 3.5f, 2.5f},
                45f, EqStore.BASS_TIGHT, 55f, 80f, 15f, false, true, false));
        list.add(new DeviceProfile("Studio Reference Monitors", "Studio", "Ultra-flat mastering baseline with gentle limiter",
                new float[]{0.5f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.5f, 0.5f, 0.5f},
                0f, EqStore.BASS_TIGHT, 0f, 50f, 0f, false, false, false));
        list.add(new DeviceProfile("Phone Built-In Speakers", "Speakers", "High-pass protects tiny driver, boosts presence",
                new float[]{-6.0f, -1.0f, 2.5f, 3.0f, 2.0f, 2.5f, 4.0f, 4.5f, 3.5f, 2.0f},
                15f, EqStore.BASS_TIGHT, 42f, 82f, 10f, false, true, false));
        return Collections.unmodifiableList(list);
    }

    /**
     * Encodes a preset into a compact 1-line copy-paste code: KOKER1: followed by base64 JSON.
     * The prefix stays KOKER1 so existing clients and tests keep matching. The payload is
     * Base64(JSON) and includes the v2.0.18 fields (15-band, parametric, spatial, crossover).
     */
    public static String encodeShareCode(EqStore.EqPreset p) {
        if (p == null) return "";
        byte[] raw = p.toJson().toString().getBytes(StandardCharsets.UTF_8);
        return "KOKER1:" + Base64.encodeToString(raw, Base64.NO_WRAP | Base64.URL_SAFE);
    }

    /**
     * Decodes a KOKER1: or KOKER2: share code. JSON payloads carry the full preset;
     * older pipe-delimited KOKER1 payloads still decode.
     */
    public static EqStore.EqPreset decodeShareCode(String code) throws Exception {
        if (code == null) throw new IllegalArgumentException("Empty code");
        String trimmed = code.trim();
        int idx1 = trimmed.indexOf("KOKER1:");
        int idx2 = trimmed.indexOf("KOKER2:");
        int idx;
        if (idx1 < 0) idx = idx2;
        else if (idx2 < 0) idx = idx1;
        else idx = Math.min(idx1, idx2);
        if (idx < 0) throw new IllegalArgumentException("Missing KOKER1: prefix");
        String b64 = trimmed.substring(idx + 7).split("\\s+")[0];
        if (b64.isEmpty() || b64.length() > 8192) throw new IllegalArgumentException("Invalid share code length");
        String decoded = new String(Base64.decode(b64, Base64.URL_SAFE), StandardCharsets.UTF_8).trim();
        if (decoded.startsWith("{")) {
            try {
                return presetFromShareJson(new JSONObject(decoded));
            } catch (Exception jsonFail) {
                // Not JSON after all — try the legacy pipe payload.
            }
        }
        return presetFromPipePayload(decoded);
    }

    private static EqStore.EqPreset presetFromShareJson(JSONObject o) {
        EqStore.EqPreset p = EqStore.EqPreset.fromJson(o);
        p.id = "shr_" + UUID.randomUUID().toString().substring(0, 8);
        p.builtIn = false;
        if (p.tags == null || p.tags.isEmpty()) p.tags = "#Shared";
        String cleanName = p.name == null ? "" : p.name.replaceAll("[\\r\\n\\t]+", " ").trim();
        p.name = cleanName.isEmpty() ? "Shared Preset" : cleanName;
        // fromJson derives crossfeed from amount, which drops a legacy "on" toggle stored at 0%.
        if (o.optBoolean("crossfeed", false) && p.crossfeedAmount <= 0.5f) {
            p.crossfeed = true;
        }
        return p;
    }

    private static EqStore.EqPreset presetFromPipePayload(String decoded) throws Exception {
        String[] parts = decoded.split("\\|");
        if (parts.length < 3) throw new IllegalArgumentException("Corrupt share code");

        EqStore.EqPreset p = new EqStore.EqPreset();
        p.id = "shr_" + UUID.randomUUID().toString().substring(0, 8);
        String cleanName = parts[0].replaceAll("[\\r\\n\\t]+", " ").trim();
        p.name = cleanName.isEmpty() ? "Shared Preset" : cleanName;
        p.accentColor = EqStore.DEFAULT_ACCENT;
        p.builtIn = false;
        p.tags = "#Shared";

        String[] bParts = parts[1].split(",");
        for (int i = 0; i < Math.min(10, bParts.length); i++) {
            p.bands10[i] = EqStore.clamp(Float.parseFloat(bParts[i]), -EqStore.MAX_GAIN_DB, EqStore.MAX_GAIN_DB);
        }
        p.bands15 = EqStore.resample10To15(p.bands10);

        String[] m = parts[2].split(",");
        if (m.length >= 8) {
            p.bassBoost = EqStore.clamp(Float.parseFloat(m[0]), 0f, 100f);
            p.bassStyle = Math.max(0, Math.min(2, Integer.parseInt(m[1])));
            p.punchMbc = EqStore.clamp(Float.parseFloat(m[2]), 0f, 100f);
            p.preampDb = EqStore.clamp(Float.parseFloat(m[3]), -12f, 12f);
            p.limiter = EqStore.clamp(Float.parseFloat(m[4]), 0f, 100f);
            p.virtualizer = EqStore.clamp(Float.parseFloat(m[5]), 0f, 100f);
            p.reverbMode = Math.max(0, Math.min(4, Integer.parseInt(m[6])));
            p.carSubMode = "1".equals(m[7]);
        }
        if (m.length >= 15) {
            p.subSonicFilter = "1".equals(m[8]);
            p.analogWarmth = "1".equals(m[9]);
            p.crossfeed = "1".equals(m[10]);
            p.nightWhisper = "1".equals(m[11]);
            p.limiterCeilingMode = Math.max(0, Math.min(2, Integer.parseInt(m[12])));
            p.bassTiltDb = EqStore.clamp(Float.parseFloat(m[13]), -6f, 6f);
            p.trebleTiltDb = EqStore.clamp(Float.parseFloat(m[14]), -6f, 6f);
        }
        return p;
    }

    /**
     * AutoEq import (batch 7): parse a pasted AutoEq / ParametricEQ.txt /
     * GraphicEQ profile into a preset. Supported lines:
     *   Preamp: -6.0 dB
     *   Filter 1: ON PK Fc 105 Hz Gain -3.2 dB Q 0.70   (also LSC/HSC, Fc in kHz)
     *   GraphicEQ: 20 -1.5; 25 -2.0; ... 20000 1.0
     *   plain CSV rows: frequency,gain[,q]
     * PK/LSC/HSC filters are sampled with the true RBJ bell response at the
     * 10 ISO centres; GraphicEQ/CSV points are log-frequency interpolated.
     * Gains clamp to +/-MAX_GAIN_DB; preamp clamps to -12..+12 dB.
     * Input is capped (64 KiB, 64 filters) and never executed or fetched.
     */
    public static EqStore.EqPreset parseAutoEqProfile(String text, String fallbackName) {
        if (text == null || text.trim().isEmpty() || text.length() > 65536) {
            throw new IllegalArgumentException("Empty or oversized AutoEq profile");
        }
        float preamp = 0f;
        java.util.List<float[]> filters = new ArrayList<>(); // fc, gain, q
        java.util.List<float[]> points = new ArrayList<>();  // freq, gain
        for (String raw : text.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) continue;
            String lower = line.toLowerCase(java.util.Locale.ROOT);
            try {
                if (lower.startsWith("preamp")) {
                    preamp = EqStore.clamp(firstNumber(line), -12f, 12f);
                } else if (lower.startsWith("filter")) {
                    if (lower.contains(" off")) continue;
                    float fc = numberAfter(line, "fc");
                    if (lower.contains("khz")) fc *= 1000f;
                    float gain = numberAfter(line, "gain");
                    float q = 0.7071f;
                    try { q = numberAfter(line, " q "); } catch (Exception ignored) { }
                    if (fc >= 10f && fc <= 24000f && filters.size() < 64) {
                        filters.add(new float[]{fc,
                                EqStore.clamp(gain, -EqStore.MAX_GAIN_DB, EqStore.MAX_GAIN_DB),
                                EqStore.clamp(q, 0.1f, 18f)});
                    }
                } else if (lower.startsWith("graphiceq")) {
                    String body = line.substring(line.indexOf(':') + 1);
                    for (String pair : body.split(";")) {
                        String[] xy = pair.trim().split("\\s+");
                        if (xy.length >= 2) addPoint(points, xy[0], xy[1]);
                    }
                } else if (line.contains(",")) {
                    String[] xy = line.split(",");
                    if (xy.length >= 2) addPoint(points, xy[0], xy[1]);
                }
            } catch (NumberFormatException ignored) {
                // Skip malformed lines; a profile with no usable data fails below.
            }
        }
        if (filters.isEmpty() && points.size() < 2) {
            throw new IllegalArgumentException("No AutoEq filters or points found");
        }
        EqStore.EqPreset p = new EqStore.EqPreset();
        p.id = "aeq_" + UUID.randomUUID().toString().substring(0, 8);
        String clean = fallbackName == null ? "" : fallbackName.replaceAll("[\\r\\n\\t]+", " ").trim();
        p.name = clean.isEmpty() ? "AutoEq Import" : clean;
        p.accentColor = EqStore.DEFAULT_ACCENT;
        p.builtIn = false;
        p.tags = "#AutoEQ #Imported";
        p.notes = "Imported AutoEq profile (" + filters.size() + " filters, "
                + points.size() + " points, preamp " + preamp + " dB)";
        p.preampDb = preamp;
        for (int i = 0; i < 10; i++) {
            float fc = EqStore.ISO_CENTERS[i];
            float gain = 0f;
            for (float[] f : filters) gain += EqMath.peakingBellGainDb(fc, f[0], f[1], f[2]);
            if (!points.isEmpty()) {
                float[] pf = new float[points.size()];
                float[] pg = new float[points.size()];
                for (int j = 0; j < points.size(); j++) { pf[j] = points.get(j)[0]; pg[j] = points.get(j)[1]; }
                gain += EqStore.interpolateGainAt(pg, pf, fc);
            }
            p.bands10[i] = EqStore.clamp(gain, -EqStore.MAX_GAIN_DB, EqStore.MAX_GAIN_DB);
        }
        p.bands15 = EqStore.resample10To15(p.bands10);
        return p;
    }

    private static void addPoint(java.util.List<float[]> points, String f, String g) {
        float freq = Float.parseFloat(f.trim());
        float gain = Float.parseFloat(g.trim());
        if (freq >= 10f && freq <= 24000f && points.size() < 512
                && !Float.isNaN(gain) && !Float.isInfinite(gain)) {
            points.add(new float[]{freq, EqStore.clamp(gain, -EqStore.MAX_GAIN_DB, EqStore.MAX_GAIN_DB)});
        }
    }

    private static float firstNumber(String line) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("-?\\d+(?:\\.\\d+)?").matcher(line);
        if (!m.find()) throw new NumberFormatException("no number");
        return Float.parseFloat(m.group());
    }

    private static float numberAfter(String line, String key) {
        int idx = line.toLowerCase(java.util.Locale.ROOT).indexOf(key);
        if (idx < 0) throw new NumberFormatException("missing " + key);
        return firstNumber(line.substring(idx + key.length()));
    }
}
