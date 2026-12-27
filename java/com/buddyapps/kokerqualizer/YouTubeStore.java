package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

public class YouTubeStore {
    private static final String PREFS = "kokerqualizer_yt_prefs";
    private static final String KEY_PLAYLISTS = "playlists_json";
    private static final String KEY_STATE = "yt_state_json";
    private static final String KEY_HISTORY = "yt_history_json";
    private static final String KEY_QUEUE = "yt_queue_json";

    /** Android's optString returns the literal "null" for a JSON null; ids/names must fall back instead. */
    private static String optStr(JSONObject o, String name, String fallback) {
        if (o == null || !o.has(name)) return fallback;
        String v = o.optString(name, fallback);
        if (v == null) return fallback;
        v = v.trim();
        return (v.isEmpty() || "null".equals(v)) ? fallback : v;
    }

    public static class Track {
        public String videoId;
        public String title;
        public String channel;
        public String duration;
        /** True when the user added this row with Save. A sync must not drop it. */
        public boolean localSaved;

        public Track(String videoId, String title, String channel, String duration) {
            this.videoId = videoId != null ? videoId : "";
            this.title = title != null ? title : "Untitled";
            this.channel = channel != null ? channel : "";
            this.duration = duration != null ? duration : "";
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("videoId", videoId);
                o.put("title", title);
                o.put("channel", channel);
                o.put("duration", duration);
                if (localSaved) o.put("localSaved", true);
            } catch (Exception ignored) {}
            return o;
        }

        public static Track fromJson(JSONObject o) {
            Track t = new Track(
                    optStr(o, "videoId", ""),
                    optStr(o, "title", "Untitled"),
                    optStr(o, "channel", ""),
                    optStr(o, "duration", "")
            );
            t.localSaved = o != null && o.optBoolean("localSaved", false);
            return t;
        }
    }

    public static class SavedPlaylist {
        public String id;
        public String name;
        public String playlistId;
        public String sourceUrl;
        public long lastSyncedMs;
        public volatile List<Track> tracks = Collections.emptyList();

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("name", name);
                o.put("playlistId", playlistId);
                o.put("sourceUrl", sourceUrl);
                o.put("lastSyncedMs", lastSyncedMs);
                JSONArray arr = new JSONArray();
                for (Track t : tracks) arr.put(t.toJson());
                o.put("tracks", arr);
            } catch (Exception ignored) {}
            return o;
        }

        public static SavedPlaylist fromJson(JSONObject o) {
            SavedPlaylist p = new SavedPlaylist();
            p.id = optStr(o, "id", "");
            if (p.id.isEmpty()) p.id = UUID.randomUUID().toString();
            p.name = optStr(o, "name", "YouTube Playlist");
            p.playlistId = optStr(o, "playlistId", "");
            p.sourceUrl = optStr(o, "sourceUrl", "");
            p.lastSyncedMs = o.optLong("lastSyncedMs", 0L);
            JSONArray arr = o.optJSONArray("tracks");
            if (arr != null && arr.length() > 0) {
                List<Track> loaded = new ArrayList<>(arr.length());
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject to = arr.optJSONObject(i);
                    if (to != null) loaded.add(Track.fromJson(to));
                }
                p.tracks = Collections.unmodifiableList(loaded);
            }
            return p;
        }
    }

    public static final class ResolvedTrack {
        public final Track track;
        public final String playlistId;
        public final boolean direct;
        public final float playbackSpeed;

        public ResolvedTrack(Track track, String playlistId, boolean direct, float playbackSpeed) {
            this.track = track;
            this.playlistId = playlistId;
            this.direct = direct;
            this.playbackSpeed = playbackSpeed;
        }
    }

    /** Pure index stepper (clamps stale currentIndex before modulo/shuffle) for thread-safe advance. */
    public static int computeSteppedIndex(int currentIndex, int trackCount, int delta, boolean shuffle, Random rng) {
        if (trackCount <= 1) return 0;
        int cur = Math.max(0, Math.min(trackCount - 1, currentIndex));
        if (shuffle && rng != null) {
            int pick = rng.nextInt(trackCount);
            return pick == cur ? (pick + 1) % trackCount : pick;
        }
        return ((cur + delta) % trackCount + trackCount) % trackCount;
    }

    public static class YtState {
        public String activePlaylistId = null;
        public int currentIndex = 0;
        public boolean autoSyncOnStartup = true;
        public boolean autoPlayOnStartup = true;
        public boolean shuffle = false;
        public boolean repeatOne = false;      // #33
        public float playbackSpeed = 1.0f;     // #34 (0.75 / 1.0 / 1.25 / 1.5)
        public boolean fullWebMode = false;
        public boolean videoExpanded = true;
        /** Video pill: player shows only the current video, with the in-page playlist hidden. */
        public boolean videoOnly = false;
        public String lastWebUrl = null;

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                if (activePlaylistId != null) o.put("activePlaylistId", activePlaylistId);
                o.put("currentIndex", currentIndex);
                o.put("autoSyncOnStartup", autoSyncOnStartup);
                o.put("autoPlayOnStartup", autoPlayOnStartup);
                o.put("shuffle", shuffle);
                o.put("repeatOne", repeatOne);
                o.put("playbackSpeed", (double) playbackSpeed);
                o.put("fullWebMode", fullWebMode);
                o.put("videoExpanded", videoExpanded);
                o.put("videoOnly", videoOnly);
                if (lastWebUrl != null) o.put("lastWebUrl", lastWebUrl);
            } catch (Exception ignored) {}
            return o;
        }

        public static YtState fromJson(JSONObject o) {
            YtState s = new YtState();
            if (o == null) return s;
            s.activePlaylistId = optStr(o, "activePlaylistId", null);
            s.currentIndex = Math.max(0, o.optInt("currentIndex", 0));
            s.autoSyncOnStartup = o.optBoolean("autoSyncOnStartup", true);
            s.autoPlayOnStartup = o.optBoolean("autoPlayOnStartup", true);
            s.shuffle = o.optBoolean("shuffle", false);
            s.repeatOne = o.optBoolean("repeatOne", false);
            s.playbackSpeed = EqStore.clamp((float) o.optDouble("playbackSpeed", 1.0), 0.5f, 2.0f);
            s.fullWebMode = o.optBoolean("fullWebMode", false);
            s.videoExpanded = o.optBoolean("videoExpanded", true);
            s.videoOnly = o.optBoolean("videoOnly", false);
            s.lastWebUrl = optStr(o, "lastWebUrl", null);
            return s;
        }
    }

    private static YouTubeStore instance;
    private final SharedPreferences prefs;
    private final List<SavedPlaylist> playlists = new ArrayList<>();
    private final List<Track> recentHistory = new ArrayList<>();
    private final List<Track> playNextQueue = new ArrayList<>();
    private YtState state = new YtState();

    public static synchronized YouTubeStore get(Context ctx) {
        if (instance == null) {
            instance = new YouTubeStore(ctx.getApplicationContext());
        }
        return instance;
    }

    private YouTubeStore(Context ctx) {
        prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        load();
    }

    private void load() {
        playlists.clear();
        String pJson = prefs.getString(KEY_PLAYLISTS, null);
        if (pJson != null) {
            try {
                JSONArray arr = new JSONArray(pJson);
                for (int i = 0; i < arr.length(); i++) {
                    playlists.add(SavedPlaylist.fromJson(arr.getJSONObject(i)));
                }
            } catch (Exception ignored) {}
        }
        String sJson = prefs.getString(KEY_STATE, null);
        if (sJson != null) {
            try {
                state = YtState.fromJson(new JSONObject(sJson));
            } catch (Exception ignored) {
                state = new YtState();
            }
        }
        playNextQueue.clear();
        String qJson = prefs.getString(KEY_QUEUE, null);
        if (qJson != null) {
            try {
                JSONArray arr = new JSONArray(qJson);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject to = arr.optJSONObject(i);
                    if (to != null) playNextQueue.add(Track.fromJson(to));
                }
            } catch (Exception ignored) {}
        }
        if (getActivePlaylist() == null && !playlists.isEmpty()) {
            state.activePlaylistId = playlists.get(0).id;
        }
        recentHistory.clear();
        String hJson = prefs.getString(KEY_HISTORY, null);
        if (hJson != null) {
            try {
                JSONArray arr = new JSONArray(hJson);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject to = arr.optJSONObject(i);
                    if (to != null) recentHistory.add(Track.fromJson(to));
                }
            } catch (Exception ignored) {}
        }
    }

    public synchronized void save() {
        JSONArray arr = new JSONArray();
        for (SavedPlaylist p : playlists) arr.put(p.toJson());
        JSONArray hArr = new JSONArray();
        for (Track t : recentHistory) hArr.put(t.toJson());
        JSONArray qArr = new JSONArray();
        for (Track t : playNextQueue) qArr.put(t.toJson());
        prefs.edit()
                .putString(KEY_PLAYLISTS, arr.toString())
                .putString(KEY_STATE, state.toJson().toString())
                .putString(KEY_HISTORY, hArr.toString())
                .putString(KEY_QUEUE, qArr.toString())
                .apply();
    }

    public synchronized void recordHistory(Track t) {
        if (t == null || t.videoId == null || t.videoId.isEmpty()) return;
        for (int i = recentHistory.size() - 1; i >= 0; i--) {
            if (t.videoId.equals(recentHistory.get(i).videoId)) recentHistory.remove(i);
        }
        recentHistory.add(0, new Track(t.videoId, t.title, t.channel, t.duration));
        while (recentHistory.size() > 25) recentHistory.remove(recentHistory.size() - 1);
        save();
    }

    public synchronized List<Track> getRecentHistory() {
        return new ArrayList<>(recentHistory);
    }

    public synchronized void queuePlayNext(Track t) {
        if (t == null || t.videoId == null || t.videoId.isEmpty()) return;
        if (playNextQueue.size() >= 50) playNextQueue.remove(0);
        playNextQueue.add(new Track(t.videoId, t.title, t.channel, t.duration));
        save();
    }

    public synchronized Track pollPlayNextQueue() {
        if (playNextQueue.isEmpty()) return null;
        Track t = playNextQueue.remove(0);
        save();
        return t;
    }

    public synchronized int getQueueSize() {
        return playNextQueue.size();
    }

    public synchronized void clearPlayNextQueue() {
        playNextQueue.clear();
        save();
    }

    public synchronized YtState getState() { return state; }

    public synchronized List<SavedPlaylist> getPlaylists() {
        return new ArrayList<>(playlists);
    }

    public synchronized SavedPlaylist findPlaylist(String id) {
        if (id == null) return null;
        for (SavedPlaylist p : playlists) {
            if (id.equals(p.id)) return p;
        }
        return null;
    }

    public synchronized SavedPlaylist getActivePlaylist() {
        SavedPlaylist p = findPlaylist(state.activePlaylistId);
        if (p == null && !playlists.isEmpty()) {
            p = playlists.get(0);
            state.activePlaylistId = p.id;
        }
        return p;
    }

    public synchronized void setActivePlaylist(String id) {
        if (findPlaylist(id) != null) {
            state.activePlaylistId = id;
            state.currentIndex = 0;
            save();
        }
    }

    public synchronized SavedPlaylist addOrUpdatePlaylist(String customName, String playlistId, String rawUrl) {
        for (SavedPlaylist existing : playlists) {
            if (existing.playlistId.equals(playlistId)) {
                if (customName != null && !customName.trim().isEmpty()) existing.name = customName.trim();
                existing.sourceUrl = rawUrl;
                state.activePlaylistId = existing.id;
                save();
                return existing;
            }
        }
        SavedPlaylist p = new SavedPlaylist();
        p.id = "yt_" + UUID.randomUUID().toString().substring(0, 8);
        p.playlistId = playlistId;
        p.sourceUrl = rawUrl;
        p.name = (customName != null && !customName.trim().isEmpty()) ? customName.trim() : "YouTube Playlist";
        playlists.add(p);
        state.activePlaylistId = p.id;
        state.currentIndex = 0;
        save();
        return p;
    }

    /** Creates a local Kokerqualizer playlist (no YouTube playlist id required) and optionally adds a track. */
    public synchronized SavedPlaylist createLocalPlaylist(String name, Track initialTrack) {
        SavedPlaylist p = new SavedPlaylist();
        p.id = "yt_local_" + UUID.randomUUID().toString().substring(0, 8);
        p.playlistId = "";
        p.sourceUrl = "";
        p.name = (name != null && !name.trim().isEmpty()) ? name.trim() : "My Playlist";
        p.lastSyncedMs = System.currentTimeMillis();
        if (initialTrack != null && initialTrack.videoId != null && !initialTrack.videoId.isEmpty()) {
            List<Track> list = new ArrayList<>(1);
            list.add(copyLocalSaved(initialTrack));
            p.tracks = Collections.unmodifiableList(list);
        }
        playlists.add(p);
        if (state.activePlaylistId == null) {
            state.activePlaylistId = p.id;
            state.currentIndex = 0;
        }
        save();
        return p;
    }

    /**
     * Appends {@code track} to the saved playlist with {@code id} unless its videoId is already present.
     * Returns true if added, false if duplicate or invalid.
     */
    public synchronized boolean addTrackToPlaylist(String id, Track track) {
        if (track == null || track.videoId == null || track.videoId.isEmpty()) return false;
        SavedPlaylist p = findPlaylist(id);
        if (p == null) return false;
        for (Track existing : p.tracks) {
            if (track.videoId.equals(existing.videoId)) return false;
        }
        List<Track> next = new ArrayList<>(p.tracks.size() + 1);
        next.addAll(p.tracks);
        next.add(copyLocalSaved(track));
        p.tracks = Collections.unmodifiableList(next);
        p.lastSyncedMs = System.currentTimeMillis();
        save();
        return true;
    }

    public synchronized void updatePlaylistTracks(String id, String fetchedTitle, List<Track> newTracks) {
        updatePlaylistTracks(id, fetchedTitle, newTracks, false);
    }

    /**
     * Replaces the fetched rows, keeps locally saved tracks that upstream did not return,
     * and re-anchors the active index by video id.
     * A short RSS feed must not wipe a playlist that already has more than 15 tracks.
     *
     * @return false when the playlist is missing or the RSS result was refused
     */
    public synchronized boolean updatePlaylistTracks(String id, String fetchedTitle, List<Track> newTracks, boolean fromRss) {
        SavedPlaylist p = findPlaylist(id);
        if (p == null) return false;
        int oldCount = p.tracks.size();
        int newSize = newTracks == null ? 0 : newTracks.size();
        if (fromRss && oldCount > 15 && newSize <= 15) return false;

        String prevVideoId = null;
        if (id != null && id.equals(state.activePlaylistId)
                && state.currentIndex >= 0 && state.currentIndex < oldCount) {
            Track prev = p.tracks.get(state.currentIndex);
            if (prev != null) prevVideoId = prev.videoId;
        }

        List<Track> merged = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (newTracks != null) {
            for (Track t : newTracks) {
                if (t == null || t.videoId == null || t.videoId.isEmpty() || !seen.add(t.videoId)) continue;
                merged.add(new Track(t.videoId, t.title, t.channel, t.duration));
            }
        }
        for (Track old : p.tracks) {
            if (old != null && old.localSaved && old.videoId != null
                    && !old.videoId.isEmpty() && seen.add(old.videoId)) {
                merged.add(copyLocalSaved(old));
            }
        }

        if (fetchedTitle != null && !fetchedTitle.trim().isEmpty()
                && ("YouTube Playlist".equals(p.name) || p.name.isEmpty())) {
            p.name = fetchedTitle.trim();
        }
        p.tracks = merged.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(merged);
        p.lastSyncedMs = System.currentTimeMillis();
        if (id != null && id.equals(state.activePlaylistId)) {
            int idx = 0;
            if (prevVideoId != null) {
                for (int i = 0; i < p.tracks.size(); i++) {
                    if (prevVideoId.equals(p.tracks.get(i).videoId)) {
                        idx = i;
                        break;
                    }
                }
            }
            state.currentIndex = idx;
        }
        save();
        return true;
    }

    private static Track copyLocalSaved(Track src) {
        Track copy = new Track(src.videoId, src.title, src.channel, src.duration);
        copy.localSaved = true;
        return copy;
    }

    public synchronized void setShuffle(boolean on) {
        state.shuffle = on;
        save();
    }

    public synchronized void setRepeatOne(boolean on) {
        state.repeatOne = on;
        save();
    }

    public synchronized void setPlaybackSpeed(float speed) {
        state.playbackSpeed = EqStore.clamp(speed, 0.5f, 2.0f);
        save();
    }

    /** Video pill and the expanded card follow the same flag. */
    public synchronized void setVideoOnly(boolean only) {
        state.videoOnly = only;
        state.videoExpanded = only;
        save();
    }

    public synchronized void setAutoSyncOnStartup(boolean on) {
        state.autoSyncOnStartup = on;
        save();
    }

    public synchronized void setAutoPlayOnStartup(boolean on) {
        state.autoPlayOnStartup = on;
        save();
    }

    public synchronized void setFullWebMode(boolean on) {
        state.fullWebMode = on;
        save();
    }

    /** Hot navigation path. The caller debounces {@link #save()}. */
    public synchronized void assignLastWebUrl(String url) {
        state.lastWebUrl = url;
    }

    /** Snapshot for readers that must not mutate the live playback flags. */
    public synchronized YtState copyState() {
        YtState c = new YtState();
        c.activePlaylistId = state.activePlaylistId;
        c.currentIndex = state.currentIndex;
        c.autoSyncOnStartup = state.autoSyncOnStartup;
        c.autoPlayOnStartup = state.autoPlayOnStartup;
        c.shuffle = state.shuffle;
        c.repeatOne = state.repeatOne;
        c.playbackSpeed = state.playbackSpeed;
        c.fullWebMode = state.fullWebMode;
        c.videoExpanded = state.videoExpanded;
        c.videoOnly = state.videoOnly;
        c.lastWebUrl = state.lastWebUrl;
        return c;
    }

    public synchronized boolean deletePlaylist(String id) {
        for (int i = 0; i < playlists.size(); i++) {
            if (playlists.get(i).id.equals(id)) {
                playlists.remove(i);
                if (id.equals(state.activePlaylistId)) {
                    state.activePlaylistId = playlists.isEmpty() ? null : playlists.get(0).id;
                    state.currentIndex = 0;
                }
                save();
                return true;
            }
        }
        return false;
    }

    public synchronized Track getCurrentTrack() {
        SavedPlaylist p = getActivePlaylist();
        if (p == null || p.tracks.isEmpty()) return null;
        if (state.currentIndex < 0 || state.currentIndex >= p.tracks.size()) {
            state.currentIndex = 0;
        }
        return p.tracks.get(state.currentIndex);
    }

    /**
     * Atomically resolves the next/previous track under YouTubeStore's lock so WebView bridge
     * auto-advance and UI playlist sync/edits cannot race on tracks.size() or currentIndex.
     */
    public synchronized ResolvedTrack advanceTrack(
            int delta, boolean honorRepeatOne, boolean checkQueue, Track activeDirect, Random rng) {
        if (honorRepeatOne && state.repeatOne) {
            Track cur = activeDirect != null ? activeDirect : getCurrentTrack();
            if (cur == null || cur.videoId == null || cur.videoId.isEmpty()) return null;
            SavedPlaylist pl = getActivePlaylist();
            return new ResolvedTrack(cur, pl != null ? pl.playlistId : null,
                    activeDirect != null, state.playbackSpeed);
        }
        if (checkQueue && delta > 0 && !playNextQueue.isEmpty()) {
            Track queued = playNextQueue.remove(0);
            if (queued != null && queued.videoId != null && !queued.videoId.isEmpty()) {
                recordHistory(queued);
                SavedPlaylist pl = getActivePlaylist();
                return new ResolvedTrack(queued, pl != null ? pl.playlistId : null,
                        true, state.playbackSpeed);
            }
            save();
        }
        SavedPlaylist pl = getActivePlaylist();
        if (pl == null || pl.tracks.isEmpty()) return null;
        int nextIdx = computeSteppedIndex(state.currentIndex, pl.tracks.size(), delta, state.shuffle, rng);
        state.currentIndex = nextIdx;
        state.lastWebUrl = null;
        Track t = pl.tracks.get(nextIdx);
        recordHistory(t);
        return new ResolvedTrack(t, pl.playlistId, false, state.playbackSpeed);
    }

    /** Atomically clamps, selects, records history, and persists a playlist track index. */
    public synchronized ResolvedTrack selectTrackAt(int index) {
        SavedPlaylist pl = getActivePlaylist();
        if (pl == null || pl.tracks.isEmpty()) return null;
        int clamped = Math.max(0, Math.min(pl.tracks.size() - 1, index));
        state.currentIndex = clamped;
        state.lastWebUrl = null;
        Track t = pl.tracks.get(clamped);
        recordHistory(t);
        return new ResolvedTrack(t, pl.playlistId, false, state.playbackSpeed);
    }
}
