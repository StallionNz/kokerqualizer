package com.buddyapps.kokerqualizer;

import java.util.Locale;

/**
 * YouTube URL construction and host checks, deliberately free of {@code android.*} so the unit
 * harness can compile and test them on a plain JVM (audit P4-2). {@link YouTubePlayerView}
 * delegates here and keeps its public {@code watchUrl} entry point.
 */
final class YouTubeUrls {
    private YouTubeUrls() {}

    /**
     * Host of a page whose scripts may call the KokerYT bridge: youtube.com, its subdomains, and
     * youtu.be. Media and sign-in hosts are not document hosts.
     */
    static boolean isYouTubeDocumentHost(String host) {
        String h = normalizeHost(host);
        if (h == null) return false;
        return "youtube.com".equals(h) || h.endsWith(".youtube.com") || "youtu.be".equals(h);
    }

    /**
     * Hosts a main-frame or subframe navigation may stay inside the player WebView for. This is
     * the player, its media and static hosts, and the two Google account hosts sign-in uses.
     * It is not every {@code *.google.com} or {@code *.googleapis.com} host.
     */
    static boolean isTrustedNavigationHost(String host) {
        String h = normalizeHost(host);
        if (h == null) return false;
        if (isYouTubeDocumentHost(h)) return true;
        if ("googlevideo.com".equals(h) || h.endsWith(".googlevideo.com")) return true;
        if ("ytimg.com".equals(h) || h.endsWith(".ytimg.com")) return true;
        if ("ggpht.com".equals(h) || h.endsWith(".ggpht.com")) return true;
        if ("gstatic.com".equals(h) || h.endsWith(".gstatic.com")) return true;
        if ("accounts.google.com".equals(h) || "myaccount.google.com".equals(h)) return true;
        return "youtube.googleapis.com".equals(h)
                || "youtubei.googleapis.com".equals(h)
                || "www.googleapis.com".equals(h)
                || "jnn-pa.googleapis.com".equals(h);
    }

    private static String normalizeHost(String host) {
        if (host == null) return null;
        String h = host.trim().toLowerCase(Locale.US);
        if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        if (h.isEmpty() || h.indexOf('/') >= 0 || h.indexOf(':') >= 0) return null;
        return h;
    }

    /**
     * Strips everything that is not a YouTube id character, so a hostile or pasted id cannot add
     * query parameters or change the host of the resulting URL.
     */
    static String sanitize(String id) {
        return id == null ? "" : id.replaceAll("[^A-Za-z0-9_-]", "");
    }

    /**
     * Mobile watch URL. When {@code videoOnly}, the playlist query is omitted so YouTube does not
     * render its list; an empty video id falls back to the playlist page, or to no URL at all.
     */
    static String watchUrl(String videoId, String playlistId, boolean videoOnly) {
        String safeVid = sanitize(videoId);
        String safePl = playlistId == null ? "" : sanitize(playlistId);
        if (safeVid.isEmpty()) {
            if (!videoOnly && !safePl.isEmpty()) return "https://m.youtube.com/playlist?list=" + safePl;
            return "";
        }
        String url = "https://m.youtube.com/watch?v=" + safeVid;
        if (!videoOnly && !safePl.isEmpty()) url += "&list=" + safePl;
        return url;
    }
}
