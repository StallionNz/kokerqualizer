package com.buddyapps.kokerqualizer;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Xml;
import android.webkit.CookieManager;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class YouTubePlaylistSync {
    public interface Callback {
        void onSuccess(String fetchedTitle, List<YouTubeStore.Track> tracks);
        /**
         * @param fromRss true when the rows came from the 15-item RSS feed rather than the
         *                playlist page. The default keeps older callers on {@link #onSuccess(String, List)}.
         */
        default void onSuccess(String fetchedTitle, List<YouTubeStore.Track> tracks, boolean fromRss) {
            onSuccess(fetchedTitle, tracks);
        }
        /**
         * @param noTracks true when the playlist resolved to nothing (private, empty or not found),
         *                 false for a network or parse failure.
         * @param detail   the technical failure text, or null when there is none. The caller owns
         *                 the wording, so this class stays free of UI copy.
         */
        void onError(boolean noTracks, String detail);
    }

    private static final Pattern LIST_PARAM = Pattern.compile("[?&]list=([A-Za-z0-9_-]{10,80})");
    private static final Pattern INNERTUBE_KEY = Pattern.compile("\"(?:INNERTUBE_API_KEY|innertubeApiKey)\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern INNERTUBE_VERSION = Pattern.compile("\"(?:INNERTUBE_CLIENT_VERSION|innertubeContextClientVersion)\"\\s*:\\s*\"([^\"]+)\"");
    private static final int MAX_CONTINUATION_PAGES = 10;
    static final int MAX_PLAYLIST_TRACKS = 500;
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private static final AtomicInteger SYNC_GEN = new AtomicInteger(0);
    private static volatile HttpURLConnection activeConnection;

    public static String extractPlaylistId(String input) {
        if (input == null) return null;
        String s = input.trim();
        if (s.isEmpty()) return null;

        // Works even when pasted from YouTube Share sheet with surrounding text!
        Matcher m = LIST_PARAM.matcher(s);
        if (m.find()) {
            return m.group(1);
        }

        if (s.startsWith("http://") || s.startsWith("https://") || s.contains("youtube.com") || s.contains("youtu.be")) {
            if (!s.startsWith("http")) s = "https://" + s;
            try {
                Uri uri = Uri.parse(s);
                String list = uri.getQueryParameter("list");
                if (list != null && !list.trim().isEmpty()) return list.trim();
            } catch (Throwable ignored) {}
        }

        if (s.matches("[A-Za-z0-9_-]{10,80}")) {
            return s;
        }
        return null;
    }

    public static void syncAsync(String playlistId, Callback callback) {
        final int gen = SYNC_GEN.incrementAndGet();
        // A superseded sync must stop its network work, not just drop its callback.
        HttpURLConnection previous = activeConnection;
        if (previous != null) {
            try { previous.disconnect(); } catch (Throwable ignored) {}
        }
        final Handler main = new Handler(Looper.getMainLooper());
        final String playlistUrl = "https://www.youtube.com/playlist?list=" + Uri.encode(playlistId) + "&hl=en";
        // CookieManager is main-thread only. Read the header here, then do the network off-thread.
        main.post(() -> {
            String cookies = null;
            try { cookies = CookieManager.getInstance().getCookie(playlistUrl); }
            catch (Throwable ignored) {}
            final String cookieHeader = cookies;
            KokerWork.submit(() -> {
                try {
                    SyncResult res = fetchViaHtml(playlistId, cookieHeader);
                    if (res == null) {
                        // HTML 200 with no ytInitialData. RSS is the fallback and is marked as such.
                        res = fetchViaRss(playlistId, cookieHeader);
                        if (res != null) res.fromRss = true;
                    }
                    if (gen != SYNC_GEN.get()) return; // Discard stale superseded sync
                    if (res != null && !res.tracks.isEmpty()) {
                        final SyncResult ok = res;
                        main.post(() -> {
                            if (gen == SYNC_GEN.get()) callback.onSuccess(ok.title, ok.tracks, ok.fromRss);
                        });
                    } else {
                        main.post(() -> { if (gen == SYNC_GEN.get()) callback.onError(true, null); });
                    }
                } catch (Throwable t) {
                    if (gen != SYNC_GEN.get()) return;
                    final String detail = t.getMessage();
                    main.post(() -> { if (gen == SYNC_GEN.get()) callback.onError(false, detail); });
                }
            });
        });
    }

    private static class SyncResult {
        String title;
        boolean fromRss;
        List<YouTubeStore.Track> tracks = new ArrayList<>();
    }

    /**
     * Playlist page plus up to 10 continuation pages. Network and HTTP failures throw so the
     * caller keeps the stored list. A 200 response with no ytInitialData returns null.
     */
    private static SyncResult fetchViaHtml(String playlistId, String cookies) throws Exception {
        String url = "https://www.youtube.com/playlist?list=" + Uri.encode(playlistId) + "&hl=en";
        String html = httpGet(url, cookies);
        if (html == null || html.isEmpty()) return null;

        String jsonStr = extractJsonAfterMarker(html, "var ytInitialData = ");
        if (jsonStr == null) jsonStr = extractJsonAfterMarker(html, "window[\"ytInitialData\"] = ");
        if (jsonStr == null) return null;

        JSONObject root = new JSONObject(jsonStr);
        SyncResult res = new SyncResult();

        JSONObject meta = root.optJSONObject("metadata");
        if (meta != null) {
            JSONObject pmr = meta.optJSONObject("playlistMetadataRenderer");
            if (pmr != null) {
                String t = pmr.optString("title", "");
                if (!t.isEmpty() && !"null".equals(t)) res.title = t;
            }
        }

        Set<String> seen = new LinkedHashSet<>();
        collectTracksRecursive(root, res.tracks, seen);
        followContinuations(html, root, cookies, res, seen);
        return res;
    }

    /**
     * Best-effort youtubei browse pages. Missing API key keeps page 1. A failed POST throws
     * so a partial continuation is not written over the saved playlist.
     */
    private static void followContinuations(String html, JSONObject root, String cookies,
                                             SyncResult res, Set<String> seen) throws Exception {
        String apiKey = firstGroup(INNERTUBE_KEY, html);
        if (apiKey == null || apiKey.isEmpty()) return;
        String clientVersion = firstGroup(INNERTUBE_VERSION, html);
        if (clientVersion == null || clientVersion.isEmpty()) clientVersion = "2.20241201.01.00";
        String token = findContinuationToken(root);
        int pages = 1;
        while (token != null && pages < MAX_CONTINUATION_PAGES
                && res.tracks.size() < MAX_PLAYLIST_TRACKS) {
            JSONObject body = new JSONObject();
            JSONObject client = new JSONObject();
            client.put("clientName", "WEB");
            client.put("clientVersion", clientVersion);
            JSONObject context = new JSONObject();
            context.put("client", client);
            body.put("context", context);
            body.put("continuation", token);
            String endpoint = "https://www.youtube.com/youtubei/v1/browse?key=" + Uri.encode(apiKey);
            String page = httpPostJson(endpoint, body.toString(), cookies);
            if (page == null || page.trim().isEmpty()) {
                throw new java.io.IOException("empty continuation response");
            }
            JSONObject next = new JSONObject(page);
            int before = res.tracks.size();
            collectTracksRecursive(next, res.tracks, seen);
            String nextToken = findContinuationToken(next);
            if (nextToken == null || nextToken.equals(token) || res.tracks.size() == before) break;
            token = nextToken;
            pages++;
        }
    }

    private static String firstGroup(Pattern pattern, String text) {
        if (text == null) return null;
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    /** Playlist "load more" token. Walks the whole tree because track collectors return early. */
    private static String findContinuationToken(Object node) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            if (obj.has("continuationItemRenderer")) {
                String token = tokenFromContinuation(obj.optJSONObject("continuationItemRenderer"));
                if (token != null) return token;
            }
            JSONArray names = obj.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String key = names.optString(i);
                    if ("continuationItemRenderer".equals(key)) continue;
                    String token = findContinuationToken(obj.opt(key));
                    if (token != null) return token;
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                String token = findContinuationToken(arr.opt(i));
                if (token != null) return token;
            }
        }
        return null;
    }

    private static String tokenFromContinuation(JSONObject node) {
        if (node == null) return null;
        JSONObject endpoint = node.optJSONObject("continuationEndpoint");
        JSONObject cmd = endpoint != null ? endpoint.optJSONObject("continuationCommand") : null;
        if (cmd == null) cmd = node.optJSONObject("continuationCommand");
        if (cmd == null) return null;
        String token = cmd.optString("token", "");
        if (token.isEmpty() || "null".equals(token)) return null;
        return token;
    }

    private static void collectTracksRecursive(Object node, List<YouTubeStore.Track> out, Set<String> seen) {
        if (out.size() >= MAX_PLAYLIST_TRACKS) return;
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;

            // 1. YouTube 2025/2026 modern schema: lockupViewModel
            if (obj.has("lockupViewModel")) {
                JSONObject lvm = obj.optJSONObject("lockupViewModel");
                if (lvm != null && "LOCKUP_CONTENT_TYPE_VIDEO".equals(lvm.optString("contentType", ""))) {
                    String vid = lvm.optString("contentId", "");
                    if (!vid.isEmpty() && !seen.contains(vid)) {
                        seen.add(vid);
                        String title = "";
                        String channel = "";
                        String dur = "";

                        JSONObject mdWrap = lvm.optJSONObject("metadata");
                        JSONObject lmd = mdWrap != null ? mdWrap.optJSONObject("lockupMetadataViewModel") : null;
                        if (lmd != null) {
                            JSONObject tObj = lmd.optJSONObject("title");
                            if (tObj != null) title = tObj.optString("content", "");

                            JSONObject innerMd = lmd.optJSONObject("metadata");
                            JSONObject cmd = innerMd != null ? innerMd.optJSONObject("contentMetadataViewModel") : null;
                            JSONArray rows = cmd != null ? cmd.optJSONArray("metadataRows") : null;
                            if (rows != null && rows.length() > 0) {
                                JSONObject row0 = rows.optJSONObject(0);
                                JSONArray parts = row0 != null ? row0.optJSONArray("metadataParts") : null;
                                if (parts != null && parts.length() > 0) {
                                    JSONObject p0 = parts.optJSONObject(0);
                                    JSONObject pt = p0 != null ? p0.optJSONObject("text") : null;
                                    if (pt != null) channel = pt.optString("content", "");
                                }
                            }
                        }

                        // Duration badge from thumbnailViewModel.overlays
                        JSONObject ci = lvm.optJSONObject("contentImage");
                        JSONObject tvm = ci != null ? ci.optJSONObject("thumbnailViewModel") : null;
                        JSONArray overlays = tvm != null ? tvm.optJSONArray("overlays") : null;
                        if (overlays != null) {
                            for (int k = 0; k < overlays.length(); k++) {
                                JSONObject ov = overlays.optJSONObject(k);
                                JSONObject bot = ov != null ? ov.optJSONObject("thumbnailBottomOverlayViewModel") : null;
                                JSONArray badges = bot != null ? bot.optJSONArray("badges") : null;
                                if (badges != null && badges.length() > 0) {
                                    JSONObject b0 = badges.optJSONObject(0);
                                    JSONObject tb = b0 != null ? b0.optJSONObject("thumbnailBadgeViewModel") : null;
                                    if (tb != null) {
                                        String txt = tb.optString("text", "");
                                        if (!txt.isEmpty()) { dur = txt; break; }
                                    }
                                }
                            }
                        }

                        if (!title.isEmpty() && !"[Deleted video]".equals(title) && !"[Private video]".equals(title)) {
                            if (out.size() < MAX_PLAYLIST_TRACKS) out.add(new YouTubeStore.Track(vid, title, channel, dur));
                        }
                    }
                }
                return;
            }

            // 2. Classic YouTube schema: playlistVideoRenderer
            if (obj.has("playlistVideoRenderer")) {
                JSONObject r = obj.optJSONObject("playlistVideoRenderer");
                if (r != null) {
                    String vid = r.optString("videoId", "");
                    if (!vid.isEmpty() && !seen.contains(vid)) {
                        seen.add(vid);
                        String title = readText(r.optJSONObject("title"));
                        String channel = readText(r.optJSONObject("shortBylineText"));
                        String dur = readText(r.optJSONObject("lengthText"));
                        if (title != null && !title.isEmpty()
                                && !"[Deleted video]".equals(title)
                                && !"[Private video]".equals(title)) {
                            if (out.size() < MAX_PLAYLIST_TRACKS) out.add(new YouTubeStore.Track(vid, title, channel, dur));
                        }
                    }
                }
                return;
            }

            JSONArray names = obj.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String k = names.optString(i);
                    collectTracksRecursive(obj.opt(k), out, seen);
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                collectTracksRecursive(arr.opt(i), out, seen);
            }
        }
    }

    private static String readText(JSONObject o) {
        if (o == null) return "";
        if (o.has("simpleText")) return o.optString("simpleText", "");
        JSONArray runs = o.optJSONArray("runs");
        if (runs != null && runs.length() > 0) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < runs.length(); i++) {
                JSONObject r = runs.optJSONObject(i);
                if (r != null) sb.append(r.optString("text", ""));
            }
            return sb.toString();
        }
        return "";
    }

    private static String extractJsonAfterMarker(String html, String marker) {
        int start = html.indexOf(marker);
        if (start < 0) return null;
        start += marker.length();
        while (start < html.length() && html.charAt(start) != '{') {
            if (html.charAt(start) == '\'' || html.charAt(start) == '"') return null;
            start++;
        }
        if (start >= html.length()) return null;

        int depth = 0;
        boolean inStr = false;
        boolean esc = false;
        for (int i = start; i < html.length(); i++) {
            char c = html.charAt(i);
            if (esc) {
                esc = false;
                continue;
            }
            if (inStr) {
                if (c == '\\') esc = true;
                else if (c == '"') inStr = false;
            } else {
                if (c == '"') inStr = true;
                else if (c == '{') depth++;
                else if (c == '}') {
                    depth--;
                    if (depth == 0) {
                        return html.substring(start, i + 1);
                    }
                }
            }
        }
        return null;
    }

    private static SyncResult fetchViaRss(String playlistId, String cookies) throws Exception {
        String url = "https://www.youtube.com/feeds/videos.xml?playlist_id=" + Uri.encode(playlistId);
        String xml = httpGet(url, cookies);
        SyncResult res = new SyncResult();
        if (xml == null || xml.isEmpty()) return res;
        try {

            XmlPullParser p = Xml.newPullParser();
            p.setInput(new StringReader(xml));
            boolean inEntry = false;
            String curVid = "";
            String curTitle = "";
            String curAuthor = "";
            int ev = p.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    String name = p.getName();
                    if ("entry".equals(name)) {
                        inEntry = true;
                        curVid = "";
                        curTitle = "";
                        curAuthor = "";
                    } else if ("title".equals(name)) {
                        String txt = p.nextText();
                        if (inEntry) curTitle = txt;
                        else if (res.title == null) res.title = txt;
                    } else if (inEntry && ("videoId".equals(name) || "yt:videoId".equals(name))) {
                        curVid = p.nextText();
                    } else if (inEntry && "name".equals(name)) {
                        curAuthor = p.nextText();
                    }
                } else if (ev == XmlPullParser.END_TAG && "entry".equals(p.getName())) {
                    if (!curVid.isEmpty() && res.tracks.size() < MAX_PLAYLIST_TRACKS) {
                        res.tracks.add(new YouTubeStore.Track(curVid, curTitle, curAuthor, ""));
                    }
                    inEntry = false;
                }
                ev = p.next();
            }
            return res;
        } catch (Exception parse) {
            throw parse;
        }
    }

    private static String httpGet(String urlStr, String webCookies) throws Exception {
        return httpExchange(urlStr, webCookies, null);
    }

    private static String httpPostJson(String urlStr, String json, String webCookies) throws Exception {
        return httpExchange(urlStr, webCookies, json);
    }

    private static String httpExchange(String urlStr, String webCookies, String jsonBody) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            activeConnection = conn;
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(12000);
            // Desktop Chrome UA ensures clean unescaped JSON ytInitialData with up to 100 tracks!
            conn.setRequestProperty("User-Agent", DESKTOP_UA);
            conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
            // Cookies were read on the main thread. This worker must not call CookieManager.
            if (webCookies != null && !webCookies.trim().isEmpty()) {
                conn.setRequestProperty("Cookie", webCookies + "; CONSENT=YES+cb");
            } else {
                conn.setRequestProperty("Cookie", "CONSENT=YES+cb");
            }
            if (jsonBody != null) {
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json");
                byte[] body = jsonBody.getBytes(StandardCharsets.UTF_8);
                conn.setFixedLengthStreamingMode(body.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body);
                }
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new java.io.IOException("HTTP " + code);
            }
            try (InputStream is = conn.getInputStream();
                 BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append('\n');
                    if (sb.length() > 6 * 1024 * 1024) break;
                }
                return sb.toString();
            }
        } finally {
            if (activeConnection == conn) activeConnection = null;
            if (conn != null) conn.disconnect();
        }
    }
}
