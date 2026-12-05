package com.buddyapps.kokerqualizer;

/**
 * YouTube URL construction, deliberately free of {@code android.*} so the unit harness can compile
 * and test it on a plain JVM (audit P4-2). {@link YouTubePlayerView} delegates here and keeps its
 * public {@code watchUrl} entry point, so call sites and behaviour are unchanged.
 */
final class YouTubeUrls {
    private YouTubeUrls() {}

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
