package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Small on-device history of applied measurements, kept so a measured preset can be loaded again
 * and compared with the preset that was active when it was measured.
 *
 * <p>Only preset metadata and the suggested curve are stored — never microphone audio. The history
 * lives in its own preferences file and is capped at {@link #MAX_ENTRIES} entries, newest first.
 * The preset itself is saved by {@link EqStore}, and the history follows the library: a renamed
 * preset shows its current name, an entry whose preset was deleted is dropped, and a dangling
 * "before" reference is cleared so the A/B row falls back to flat.
 */
final class MeasurementHistory {

    static final String PREFS = "kokerqualizer_measure_prefs";
    private static final String KEY = "history_json";
    static final int MAX_ENTRIES = 5;

    private MeasurementHistory() {}

    /** One applied measurement. All values are copied from the result; nothing is recomputed. */
    static final class Entry {
        final String id;
        final long atMs;
        final String presetId;
        final String presetName;
        final String beforePresetId;
        final boolean cutOnly;
        final float peakCutDb;
        final float peakBoostDb;

        Entry(String id, long atMs, String presetId, String presetName, String beforePresetId,
              boolean cutOnly, float peakCutDb, float peakBoostDb) {
            this.id = id;
            this.atMs = atMs;
            this.presetId = presetId;
            this.presetName = presetName;
            this.beforePresetId = beforePresetId;
            this.cutOnly = cutOnly;
            this.peakCutDb = peakCutDb;
            this.peakBoostDb = peakBoostDb;
        }

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("atMs", atMs);
                o.put("presetId", presetId);
                o.put("presetName", presetName);
                if (beforePresetId != null) o.put("beforePresetId", beforePresetId);
                o.put("cutOnly", cutOnly);
                o.put("peakCutDb", peakCutDb);
                o.put("peakBoostDb", peakBoostDb);
            } catch (Throwable ignored) {
                // A partially written object is still readable through opt* below.
            }
            return o;
        }

        /** Same measurement, re-pointed at the preset's current name and before-reference. */
        Entry withLive(String liveName, String liveBeforeId) {
            return new Entry(id, atMs, presetId, liveName, liveBeforeId, cutOnly, peakCutDb, peakBoostDb);
        }

        static Entry fromJson(JSONObject o) {
            if (o == null) return null;
            String presetId = o.optString("presetId", null);
            if (presetId == null || presetId.isEmpty()) return null;
            String id = o.optString("id", null);
            if (id == null || id.isEmpty()) id = presetId + "@" + o.optLong("atMs", 0L);
            String before = o.optString("beforePresetId", null);
            if (before != null && before.isEmpty()) before = null;
            return new Entry(id, o.optLong("atMs", 0L), presetId,
                    o.optString("presetName", ""), before,
                    o.optBoolean("cutOnly", true),
                    (float) o.optDouble("peakCutDb", 0.0), (float) o.optDouble("peakBoostDb", 0.0));
        }
    }

    /** Entries newest first. Invalid JSON is treated as an empty history, never as a crash. */
    static List<Entry> load(Context ctx) {
        List<Entry> out = new ArrayList<>();
        String raw = prefs(ctx).getString(KEY, null);
        if (raw == null) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length() && out.size() < MAX_ENTRIES; i++) {
                Entry e = Entry.fromJson(arr.optJSONObject(i));
                if (e != null) out.add(e);
            }
        } catch (Throwable ignored) {
            // Corrupt or old data: the presets themselves live in EqStore and are unaffected.
        }
        return out;
    }

    static Entry record(Context ctx, String presetId, String presetName, String beforePresetId,
                        boolean cutOnly, float peakCutDb, float peakBoostDb) {
        if (presetId == null || presetId.isEmpty()) return null;
        long now = System.currentTimeMillis();
        String suffix = UUID.randomUUID().toString().substring(0, 4);
        Entry entry = new Entry("m" + now + "_" + suffix, now,
                presetId, presetName != null ? presetName : "", beforePresetId, cutOnly, peakCutDb, peakBoostDb);
        List<Entry> all = load(ctx);
        all.add(0, entry);
        while (all.size() > MAX_ENTRIES) all.remove(all.size() - 1);
        save(ctx, all);
        return entry;
    }

    /**
     * Reconciles the stored history with the live preset library. Rows keep their measurement but
     * take the preset's current name, rows whose preset no longer exists are dropped (reloading and
     * comparing are the only things a row does, and neither is possible once the preset is gone),
     * and a "before" reference to a deleted preset is cleared so A/B compares against flat.
     *
     * <p>Calling this is cheap and idempotent: it only writes when something actually changed.
     *
     * @return the reconciled entries, newest first.
     */
    static List<Entry> sync(Context ctx, EqStore store) {
        List<Entry> stored = load(ctx);
        List<Entry> out = new ArrayList<>(stored.size());
        boolean changed = false;
        for (Entry e : stored) {
            EqStore.EqPreset live = store.findPreset(e.presetId);
            if (live == null) {
                changed = true;
                continue;
            }
            String beforeId = e.beforePresetId;
            if (beforeId != null && store.findPreset(beforeId) == null) {
                beforeId = null;
                changed = true;
            }
            String liveName = live.name != null ? live.name : "";
            if (!sameId(liveName, e.presetName) || !sameId(beforeId, e.beforePresetId)) {
                changed = true;
                out.add(e.withLive(liveName, beforeId));
            } else {
                out.add(e);
            }
        }
        if (changed) save(ctx, out);
        return out;
    }

    private static boolean sameId(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    static void remove(Context ctx, String id) {
        List<Entry> all = load(ctx);
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).id.equals(id)) all.remove(i);
        }
        save(ctx, all);
    }

    private static void save(Context ctx, List<Entry> entries) {
        JSONArray arr = new JSONArray();
        for (Entry e : entries) arr.put(e.toJson());
        prefs(ctx).edit().putString(KEY, arr.toString()).apply();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
