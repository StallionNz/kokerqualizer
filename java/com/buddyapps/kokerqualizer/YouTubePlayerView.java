package com.buddyapps.kokerqualizer;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

public class YouTubePlayerView extends FrameLayout {
    public interface Listener {
        void onPlaybackStateChanged(boolean playing);
        void onTrackEnded();
        /** Called on the WebView bridge thread when a watch page reaches the end. Return the next video id. */
        String nextTrackIdForAutoplay();
        void onFallbackToFullWeb(String reason);
        void onWebUrlVisited(String url);
        void onTrackUnavailable(int errorCode);
    }

    public interface RemoteBridge {
        void playNext();
        void playPrev();
        void togglePlayPause();
        void stopAll();
        boolean isPlaying();
        String getNowPlayingLabel();
    }

    private static volatile RemoteBridge activeRemoteBridge;

    public static void setActiveRemoteBridge(RemoteBridge bridge) {
        activeRemoteBridge = bridge;
    }

    public static RemoteBridge getActiveRemoteBridge() {
        return activeRemoteBridge;
    }

    private final PlayerWebView webView;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AudioManager audioManager;
    private AudioFocusRequest playbackFocusRequest;
    private boolean playbackFocusHeld;
    private boolean pausedByFocusLoss;
    private volatile boolean destroyed = false;
    private volatile boolean stoppedOrReset = false;
    private volatile boolean userPaused = false;
    private volatile Listener listener;
    private volatile boolean playerReady = false;
    private volatile boolean isPlaying = false;
    private volatile boolean fullWebMode = false;
    private volatile boolean usingWebFallback = false;
    private volatile String currentVideoId = null;
    private volatile String currentPlaylistId = null;
    private String initialIframeVideoId = null;
    private String pendingVideoId = null;
    private boolean pendingAutoplay = true;
    private volatile boolean wantAutoplay = true;
    private volatile float playbackSpeed = 1.0f; // #34
    private volatile boolean iframeLoaded = false;
    /** Watch page shows the current video only; playlist id is kept for app Next/Prev. */
    private volatile boolean videoOnly = false;
    /**
     * Host of the last page this view committed or loaded. The JS bridge reads it from the
     * WebView thread, so it is not {@code WebView.getUrl()}, which must run on the UI thread.
     */
    private volatile String committedDocumentHost = null;
    /** Last URL this view itself loaded, so a late about:blank callback cannot clear it. */
    private String lastNavigationUrl = null;
    private int revealGen = 0;

    private class PlayerWebView extends WebView {
        PlayerWebView(Context context) {
            super(context);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (fullWebMode || usingWebFallback) {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            }
            return super.onTouchEvent(event);
        }

    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    public YouTubePlayerView(Context context) {
        super(context);
        audioManager = (AudioManager) context.getApplicationContext()
                .getSystemService(Context.AUDIO_SERVICE);
        setBackgroundColor(Color.BLACK);

        webView = new PlayerWebView(context);
        webView.setBackgroundColor(Color.BLACK);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        // Popups stay disabled (audit P1-3). Nothing here implements onCreateWindow, so a
        // scripted window.open() is simply dropped instead of opening an unmanaged window;
        // the sign-in fallback path (full web mode) does not need popups to work.
        ws.setJavaScriptCanOpenWindowsAutomatically(false);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        ws.setUserAgentString(
                "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36");

        try {
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            cm.setAcceptThirdPartyCookies(webView, true);
        } catch (Throwable ignored) {}

        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (request != null && request.getUrl() != null && isAdRequest(request.getUrl())) {
                    return emptyResponse();
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request == null || request.getUrl() == null) return true;
                android.net.Uri uri = request.getUrl();
                String scheme = uri.getScheme();
                if (scheme == null) return true;
                String lower = scheme.toLowerCase(java.util.Locale.US);
                boolean trustedHttps = "https".equals(lower) && isTrustedYouTubeHost(uri.getHost());
                // Subframes may load player media. They never leave the WebView via startActivity.
                if (!request.isForMainFrame()) return !trustedHttps;
                if ("javascript".equals(lower) || "file".equals(lower)
                        || "data".equals(lower) || "content".equals(lower)) return true;
                if (trustedHttps) return false;
                launchExternal(uri);
                return true;
            }

            @Override
            public void onReceivedError(WebView view, android.webkit.WebResourceRequest request,
                                        android.webkit.WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request != null && error != null) {
                    android.util.Log.w("KokerYouTube", "Web error " + error.getErrorCode()
                            + " on " + request.getUrl());
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, android.webkit.WebResourceRequest request,
                                            android.webkit.WebResourceResponse response) {
                super.onReceivedHttpError(view, request, response);
                if (request != null && response != null) {
                    android.util.Log.w("KokerYouTube", "HTTP " + response.getStatusCode()
                            + " on " + request.getUrl());
                }
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                super.doUpdateVisitedHistory(view, url, isReload);
                noteCommittedUrl(url);
                // Re-assert the host allowlist on every committed navigation, not only on
                // the interceptable ones (audit P1-3). A non-allowlisted HTTPS page that got
                // this far is stopped and handed to the system browser instead.
                if (url == null) return;
                android.net.Uri uri = android.net.Uri.parse(url);
                String scheme = uri.getScheme();
                if (scheme == null || !"https".equalsIgnoreCase(scheme)) return;
                if (isTrustedYouTubeHost(uri.getHost())) return;
                view.stopLoading();
                launchExternal(uri);
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                noteCommittedUrl(url);
                // Cookies are flushed on the host lifecycle (MainActivity onPause/onStop and
                // shutdown), not in the page-render hot path (audit P1-4).
                if ((fullWebMode || usingWebFallback) && url != null && url.contains("youtube.com")) {
                    if (listener != null && !url.contains("accounts.google.com")) {
                        listener.onWebUrlVisited(url);
                    }
                }
                if ((fullWebMode || usingWebFallback) && url != null && url.contains("youtube.com/watch")) {
                    // Drop the previous watch page so the system Back key cannot start the last song.
                    view.clearHistory();
                    // Bind HTML5 <video> events & defeat m.youtube.com's auto-mute / persisted muted localStorage!
                    view.evaluateJavascript(
                            "(function(){"
                                    + "window.__kokerUnmuteUntil=Date.now()+5500;"
                                    + "function clearMutedStorage(){"
                                    + "  try{"
                                    + "    var now=Date.now();"
                                    + "    var payload=JSON.stringify({data:JSON.stringify({volume:100,muted:false}),expiration:now+2592000000,creation:now});"
                                    + "    localStorage.setItem('yt-player-volume',payload);"
                                    + "    sessionStorage.setItem('yt-player-volume',payload);"
                                    + "  }catch(e){}"
                                    + "}"
                                    + "function forceUnmute(v){"
                                    + "  clearMutedStorage();"
                                    + "  try{"
                                    + "    var mp=document.getElementById('movie_player');"
                                    + "    if(mp){"
                                    + "      if(typeof mp.isMuted==='function' && mp.isMuted() && typeof mp.unMute==='function') mp.unMute();"
                                    + "      if(typeof mp.setVolume==='function') mp.setVolume(100);"
                                    + "    }"
                                    + "  }catch(e){}"
                                    + "  try{"
                                    + "    if(v){ if(v.muted) v.muted=false; if(v.volume<0.99) v.volume=1.0; }"
                                    + "  }catch(e){}"
                                    + "  try{"
                                    + "    var btn=document.querySelector('.ytp-unmute,button.ytp-unmute,.ytm-unmute-button,button[aria-label*=\"Unmute\"],button[aria-label*=\"unmute\"],.ytp-mute-button[data-title-no-tooltip*=\"Unmute\"]');"
                                    + "    if(btn && btn.offsetParent!==null) btn.click();"
                                    + "  }catch(e){}"
                                    + "}"
                                    + "clearMutedStorage();"
                                    + "if(!document.__kokerNavBound){"
                                    + "  document.__kokerNavBound=true;"
                                    + "  document.addEventListener('yt-navigate-finish',function(){"
                                    + "    window.__kokerUnmuteUntil=Date.now()+5500;"
                                    + "    setTimeout(function(){ forceUnmute(document.querySelector('video')); },200);"
                                    + "  });"
                                    + "}"
                                    + "function killAds(){"
                                    + "  try{var skip=document.querySelector('.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button,button.ytp-ad-overlay-close-button,.videoAdUiSkipButton'); if(skip){skip.click();}"
                                    + "    var mp=document.getElementById('movie_player');"
                                    + "    if(mp&&mp.classList&&mp.classList.contains('ad-showing')){ var av=document.querySelector('video'); if(av&&isFinite(av.duration)&&av.duration>0){ try{av.currentTime=av.duration;}catch(e){} } var sb=document.querySelector('.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button'); if(sb) sb.click(); }"
                                    + "    var ads=document.querySelectorAll('ytm-companion-ad-renderer,ytm-promoted-sparkles-web-renderer,ad-slot-renderer,ytd-action-companion-ad-renderer,ytd-promoted-sparkles-web-renderer,#player-ads,.ytp-ad-module');"
                                    + "    for(var i=0;i<ads.length;i++){ads[i].style.display='none';}"
                                    + "  }catch(e){}"
                                    + "}"
                                    + "if(!window.__kokerAdWatch){window.__kokerAdWatch=setInterval(killAds,700);}"
                                    + "var tries=0;"
                                    + "function hook(){"
                                    + "  var v=document.querySelector('video');"
                                    + "  if(!v){ if(++tries<20) setTimeout(hook,450); return; }"
                                    + "  if(!v.__kokerBound){"
                                    + "    v.__kokerBound=true;"
                                    + "    v.addEventListener('play',function(){ if(Date.now()<(window.__kokerUnmuteUntil||0)) forceUnmute(v); if(window.KokerYT)KokerYT.onState(1); });"
                                    + "    v.addEventListener('playing',function(){ if(Date.now()<(window.__kokerUnmuteUntil||0)) forceUnmute(v); });"
                                    + "    v.addEventListener('loadedmetadata',function(){ if(Date.now()<(window.__kokerUnmuteUntil||0)) forceUnmute(v); });"
                                    + "    v.addEventListener('canplay',function(){ if(Date.now()<(window.__kokerUnmuteUntil||0)) forceUnmute(v); });"
                                    + "    v.addEventListener('volumechange',function(){ if(Date.now()<(window.__kokerUnmuteUntil||0) && (v.muted || v.volume<0.95)) forceUnmute(v); });"
                                    + "    v.addEventListener('playing',function(){ window.__kokerSawPlay=true; });"
                                    + "    v.addEventListener('pause',function(){ if(!v.ended && window.KokerYT)KokerYT.onState(2); });"
                                    + "    v.addEventListener('ended',function(){ kokerGoNext(); });"
                                    + "  }"
                                    + "  forceUnmute(v);"
                                    + "  try{v.playbackRate=" + playbackSpeed + ";}catch(e){}"
                                    + (wantAutoplay ? "  try{v.play();}catch(e){}" : "")
                                    + "  if(window.__kokerUnmuteInt) clearInterval(window.__kokerUnmuteInt);"
                                    + "  var uTicks=0;"
                                    + "  window.__kokerUnmuteInt=setInterval(function(){"
                                    + "    var curV=document.querySelector('video');"
                                    + "    if(curV && (curV.muted || curV.volume<0.95)) forceUnmute(curV);"
                                    + "    if(++uTicks>=12 || Date.now()>(window.__kokerUnmuteUntil||0)) clearInterval(window.__kokerUnmuteInt);"
                                    + "  },350);"
                                    + "}"
                                    + "function kokerIsAd(){"
                                    + "  var mp=document.getElementById('movie_player');"
                                    + "  if(mp&&mp.classList&&mp.classList.contains('ad-showing'))return true;"
                                    + "  if(document.querySelector('.ad-showing,.ytp-ad-player-overlay,ytm-ad-player-overlay-renderer'))return true;"
                                    + "  return false;"
                                    + "}"
                                    + "function kokerGoNext(){"
                                    + "  if(window.__kokerEndLock||!window.__kokerSawPlay)return;"
                                    + "  if(kokerIsAd())return;"
                                    + "  window.__kokerEndLock=true;"
                                    + "  window.__kokerSawPlay=false;"
                                    + "  var id='';"
                                    + "  try{ id=String(window.KokerYT.nextTrackId()||''); }catch(e){}"
                                    + "  if(!id){ setTimeout(function(){window.__kokerEndLock=false;},2000); return; }"
                                    + "  window.__kokerArmAt=Date.now()+4000;"
                                    + "  var played=false;"
                                    + "  function tryApi(api){"
                                    + "    if(!api||played||typeof api.loadVideoById!=='function')return;"
                                    + "    try{ api.loadVideoById(id); if(api.unMute)api.unMute(); if(api.setVolume)api.setVolume(100); if(api.playVideo)api.playVideo(); played=true; }catch(e){}"
                                    + "  }"
                                    + "  tryApi(document.getElementById('movie_player'));"
                                    + "  if(!played){"
                                    + "    var nodes=document.querySelectorAll('.html5-video-player,ytm-player');"
                                    + "    for(var i=0;i<nodes.length&&!played;i++){"
                                    + "      var n=nodes[i];"
                                    + "      tryApi(n);"
                                    + "      try{ if(n.getPlayer) tryApi(n.getPlayer()); }catch(e){}"
                                    + "      try{ if(n.player_) tryApi(n.player_); }catch(e){}"
                                    + "    }"
                                    + "  }"
                                    + "  function goPage(){ try{ if(window.KokerYT&&KokerYT.openCurrentWatch)KokerYT.openCurrentWatch(); }catch(e){} }"
                                    + "  if(!played) goPage();"
                                    + "  else {"
                                    + "    var nv=document.querySelector('video'); if(nv){ try{nv.muted=false;nv.play();}catch(e){} }"
                                    + "    setTimeout(function(){"
                                    + "      var v=document.querySelector('video');"
                                    + "      var still=v&&(v.ended||(v.duration>8&&v.currentTime>5&&(v.duration-v.currentTime)<0.4));"
                                    + "      if(still)goPage();"
                                    + "    },1600);"
                                    + "  }"
                                    + "  setTimeout(function(){window.__kokerEndLock=false;},2500);"
                                    + "}"
                                    + "if(!window.__kokerEndWatch){"
                                    + "  window.__kokerEndWatch=setInterval(function(){"
                                    + "    var v=document.querySelector('video');"
                                    + "    if(v&&!v.__kokerBound)hook();"
                                    + "    if(!v||!window.__kokerSawPlay)return;"
                                    + "    if(Date.now()<(window.__kokerArmAt||0))return;"
                                    + "    if(kokerIsAd())return;"
                                    + "    var atEnd=!!v.ended;"
                                    + "    if(!atEnd&&!v.paused&&v.duration>8&&v.currentTime>5&&(v.duration-v.currentTime)<0.4)atEnd=true;"
                                    + "    try{ var mp=document.getElementById('movie_player'); if(mp&&mp.getPlayerState&&mp.getPlayerState()===0&&v.currentTime>5)atEnd=true; }catch(e){}"
                                    + "    if(atEnd)kokerGoNext();"
                                    + "  },800);"
                                    + "}"
                                    + "hook();"
                                    + "})();", null);
                    scheduleReveal();
                }
            }
        });
        webView.addJavascriptInterface(new JsBridge(), "KokerYT");

        addView(webView, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    public void setListener(Listener l) { this.listener = l; }
    public boolean isPlaying() { return isPlaying; }
    public boolean isFullWebActive() { return fullWebMode || usingWebFallback; }
    public boolean canGoBackInWeb() { return (fullWebMode || usingWebFallback) && webView != null && webView.canGoBack(); }
    public void goBackInWeb() { if (webView != null && webView.canGoBack()) webView.goBack(); }

    public void loadDirectUrl(String url) {
        if (url == null || url.isEmpty()) return;
        try {
            android.net.Uri parsed = android.net.Uri.parse(url);
            if (!"https".equalsIgnoreCase(parsed.getScheme()) || !isTrustedYouTubeHost(parsed.getHost())) {
                return;
            }
        } catch (Throwable ignored) {
            return;
        }
        stoppedOrReset = false;
        userPaused = false;
        usingWebFallback = true;
        iframeLoaded = false;
        playerReady = false;
        initialIframeVideoId = null;
        loadWebUrl(url);
    }
    public void stopAndReset() {
        stoppedOrReset = true;
        userPaused = true;
        abandonPlaybackAudioFocus();
        pausedByFocusLoss = false;
        isPlaying = false;
        usingWebFallback = false;
        iframeLoaded = false;
        playerReady = false;
        currentVideoId = null;
        currentPlaylistId = null;
        initialIframeVideoId = null;
        pendingVideoId = null;
        try {
            webView.stopLoading();
            loadWebUrl("about:blank");
        } catch (Throwable ignored) {}
        if (listener != null) listener.onPlaybackStateChanged(false);
    }
    public static void flushCookiesNow() {
        try { CookieManager.getInstance().flush(); } catch (Throwable ignored) {}
    }
    public static void flushCookiesAsync() {
        // CookieManager must be called on the main thread
        new Handler(Looper.getMainLooper()).post(YouTubePlayerView::flushCookiesNow);
    }

    public boolean isVideoOnly() { return videoOnly; }

    /**
     * Toggle between Video view and compact Mini view. When already on a watch page, CSS and
     * layout update in place without reloading the URL so playback does not restart from 0:00.
     */
    public void setVideoOnly(boolean only) {
        if (this.videoOnly == only) {
            if (only) revealVideo();
            return;
        }
        this.videoOnly = only;
        if (only) {
            if (currentVideoId != null && !currentVideoId.isEmpty()) {
                boolean alreadyOnCurrentWatch = (fullWebMode || usingWebFallback)
                        && lastNavigationUrl != null
                        && lastNavigationUrl.contains("watch?v=" + currentVideoId);
                if (!alreadyOnCurrentWatch) {
                    String url = watchUrl(currentVideoId, currentPlaylistId, true);
                    if (!url.isEmpty()) {
                        wantAutoplay = isPlaying;
                        if (!fullWebMode) usingWebFallback = true;
                        loadWebUrl(url);
                    }
                }
                revealVideo();
            }
            return;
        }
        // Leaving video-only mode: keep the active watch/iframe session playing in place and
        // simply unhide page chrome / shrink card height instead of restarting the song.
        if (fullWebMode || usingWebFallback) {
            revealOnce();
        }
    }

    /** Scroll the WebView to the playing video. Safe to call before the page has painted. */
    public void revealVideo() {
        scheduleReveal();
    }

    /** Mobile watch URL. When {@code videoOnly}, the playlist query is omitted so YouTube does not render its list. */
    public static String watchUrl(String videoId, String playlistId, boolean videoOnly) {
        return YouTubeUrls.watchUrl(videoId, playlistId, videoOnly);
    }

    public void setFullWebMode(boolean full) {
        if (this.fullWebMode == full) return;
        this.fullWebMode = full;
        this.usingWebFallback = false;
        iframeLoaded = false;
        playerReady = false;
        initialIframeVideoId = null;
        if (currentVideoId != null && !currentVideoId.isEmpty()) {
            loadTrack(currentVideoId, currentPlaylistId, isPlaying);
        } else if (full && currentPlaylistId != null && !currentPlaylistId.isEmpty() && !videoOnly) {
            loadWebUrl("https://m.youtube.com/playlist?list=" + sanitize(currentPlaylistId));
        } else if (full) {
            // Fresh install / no playlist yet: still show YouTube so sign-in and
            // browsing work, instead of an empty black WebView.
            loadWebUrl("https://m.youtube.com/");
        }
    }

    public void loadTrack(String videoId, String playlistId, boolean autoplay) {
        if (videoId == null || videoId.isEmpty()) {
            usingWebFallback = false;
            if (playlistId != null && !playlistId.isEmpty() && fullWebMode && !videoOnly) {
                currentPlaylistId = sanitize(playlistId);
                loadWebUrl("https://m.youtube.com/playlist?list=" + currentPlaylistId);
            }
            return;
        }
        String safeVid = sanitize(videoId);
        String safePl = playlistId != null ? sanitize(playlistId) : "";
        stoppedOrReset = false;
        if (autoplay) userPaused = false;
        if (autoplay && !requestPlaybackAudioFocus()) {
            autoplay = false;
            KokerStatus.showLong(getContext(), "Audio focus is unavailable; playback was paused.");
        }
        currentVideoId = safeVid;
        currentPlaylistId = safePl.isEmpty() ? null : safePl;
        wantAutoplay = autoplay;
        if (autoplay) {
            isPlaying = true;
        }

        boolean useWatchPage = fullWebMode || videoOnly;
        if (useWatchPage) {
            if (!fullWebMode) usingWebFallback = true;
            String url = watchUrl(safeVid, currentPlaylistId, videoOnly);
            isPlaying = autoplay;
            loadWebUrl(url);
            if (listener != null) listener.onPlaybackStateChanged(isPlaying);
            return;
        }

        usingWebFallback = false;
        if (iframeLoaded && playerReady) {
            String js = autoplay
                    ? ("if(window.kokerLoad) kokerLoad('" + sanitize(videoId) + "', true);")
                    : ("if(window.kokerLoad) kokerLoad('" + sanitize(videoId) + "', false);");
            webView.evaluateJavascript(js, null);
        } else if (iframeLoaded) {
            pendingVideoId = videoId;
            pendingAutoplay = autoplay;
        } else {
            initialIframeVideoId = videoId;
            pendingVideoId = null;
            pendingAutoplay = autoplay;
            loadIframeShell(videoId, autoplay);
        }
    }

    public void play() {
        stoppedOrReset = false;
        userPaused = false;
        pausedByFocusLoss = false;
        if (!requestPlaybackAudioFocus()) {
            KokerStatus.showLong(getContext(), "Audio focus is unavailable; playback could not start.");
            return;
        }
        isPlaying = true;
        if (fullWebMode || usingWebFallback) {
            webView.evaluateJavascript(
                    "(function(){var v=document.querySelector('video');if(v){v.muted=false;v.volume=1;v.play();}"
                            + "var mp=document.getElementById('movie_player');if(mp&&mp.unMute){try{mp.unMute();mp.setVolume(100);if(mp.playVideo)mp.playVideo();}catch(e){}}})();", null);
            if (listener != null) listener.onPlaybackStateChanged(true);
            return;
        }
        if (playerReady) {
            webView.evaluateJavascript("if(window.kokerPlay) kokerPlay();", null);
            if (listener != null) listener.onPlaybackStateChanged(true);
        } else if (currentVideoId != null) {
            loadTrack(currentVideoId, currentPlaylistId, true);
        }
    }

    public void pause() {
        userPaused = true;
        pausedByFocusLoss = false;
        pauseInternal();
        abandonPlaybackAudioFocus();
    }

    /** Pauses the actual player without giving up audio focus, so a transient loss can be resumed. */
    private void pauseInternal() {
        if (fullWebMode || usingWebFallback) {
            webView.evaluateJavascript("var v=document.querySelector('video'); if(v){v.pause();}", null);
        } else if (playerReady) {
            webView.evaluateJavascript("if(window.kokerPause) kokerPause();", null);
        }
        isPlaying = false;
        if (listener != null) listener.onPlaybackStateChanged(false);
    }

    private boolean requestPlaybackAudioFocus() {
        if (playbackFocusHeld) return true;
        if (audioManager == null) return false;
        if (playbackFocusRequest == null) {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            playbackFocusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(change -> {
                        if (change == AudioManager.AUDIOFOCUS_LOSS) {
                            mainHandler.post(() -> {
                                // Permanent loss: pause and abandon focus so other apps can play.
                                pause();
                                abandonPlaybackAudioFocus();
                            });
                        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                            mainHandler.post(() -> {
                                if (isPlaying) {
                                    // Keep the focus request alive so we get AUDIOFOCUS_GAIN back.
                                    pausedByFocusLoss = true;
                                    pauseInternal();
                                }
                            });
                        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                            mainHandler.post(() -> webView.evaluateJavascript(
                                    "var v=document.querySelector('video');if(v)v.volume=0.2;", null));
                        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
                            mainHandler.post(() -> {
                                webView.evaluateJavascript(
                                        "var v=document.querySelector('video');if(v)v.volume=1;", null);
                                if (pausedByFocusLoss) {
                                    pausedByFocusLoss = false;
                                    if (!isPlaying) play();
                                }
                            });
                        }
                    }, mainHandler)
                    .build();
        }
        try {
            playbackFocusHeld = audioManager.requestAudioFocus(playbackFocusRequest)
                    == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        } catch (Throwable ignored) {
            playbackFocusHeld = false;
        }
        return playbackFocusHeld;
    }

    private void abandonPlaybackAudioFocus() {
        if (!playbackFocusHeld || audioManager == null || playbackFocusRequest == null) return;
        try { audioManager.abandonAudioFocusRequest(playbackFocusRequest); } catch (Throwable ignored) {}
        playbackFocusHeld = false;
    }

    public void togglePlayPause() {
        if (isPlaying) pause();
        else play();
    }

    public void setPlaybackSpeed(float speed) {
        this.playbackSpeed = EqStore.clamp(speed, 0.5f, 2.0f);
        if (fullWebMode || usingWebFallback) {
            webView.evaluateJavascript("var v=document.querySelector('video');if(v){v.playbackRate=" + this.playbackSpeed + ";}", null);
        } else if (playerReady) {
            webView.evaluateJavascript("if(window.kokerSpeed) kokerSpeed(" + this.playbackSpeed + ");", null);
        }
    }

    public void destroyPlayer() {
        destroyed = true;
        stoppedOrReset = true;
        userPaused = true;
        abandonPlaybackAudioFocus();
        pausedByFocusLoss = false;
        isPlaying = false;
        listener = null;
        mainHandler.removeCallbacksAndMessages(null);
        try {
            webView.stopLoading();
            loadWebUrl("about:blank");
            // WebView.destroy() expects a detached view; destroying while it is still a child
            // of the card can fail natively on some builds.
            android.view.ViewGroup parent = (android.view.ViewGroup) webView.getParent();
            if (parent != null) parent.removeView(webView);
            webView.destroy();
        } catch (Throwable ignored) {}
    }

    private void loadIframeShell(String initialVideoId, boolean autoplay) {
        iframeLoaded = true;
        playerReady = false;
        String safeVid = sanitize(initialVideoId);
        String html = "<!DOCTYPE html><html><head>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1,maximum-scale=1'/>"
                + "<style>html,body,#player{margin:0;padding:0;width:100%;height:100%;background:#05060A;overflow:hidden;}</style>"
                + "</head><body><div id='player'></div>"
                + "<script src='https://www.youtube.com/iframe_api'></script>"
                + "<script>"
                + "var player=null; var wantAuto=" + (autoplay ? "true" : "false") + ";"
                + "function onYouTubeIframeAPIReady(){"
                + "  player=new YT.Player('player',{"
                + "    width:'100%',height:'100%',videoId:'" + safeVid + "',"
                + "    playerVars:{playsinline:1,autoplay:" + (autoplay ? 1 : 0) + ",rel:0,modestbranding:1,origin:'https://www.youtube.com'},"
                + "    events:{"
                + "      onReady:function(e){ try{e.target.unMute();e.target.setVolume(100);e.target.setPlaybackRate(" + playbackSpeed + ");}catch(err){} if(window.KokerYT) KokerYT.onReady(); if(wantAuto){try{e.target.playVideo();}catch(err){}} },"
                + "      onStateChange:function(e){ if(e.data===1){try{e.target.unMute();e.target.setVolume(100);e.target.setPlaybackRate(" + playbackSpeed + ");}catch(err){}} if(window.KokerYT) KokerYT.onState(e.data); },"
                + "      onError:function(e){ if(window.KokerYT) KokerYT.onError(e.data); }"
                + "    }"
                + "  });"
                + "}"
                + "window.kokerLoad=function(vid,auto){ if(!player) return; try{player.unMute();player.setVolume(100);}catch(e){} if(auto) player.loadVideoById(vid); else player.cueVideoById(vid); };"
                + "window.kokerPlay=function(){ if(player){ try{player.unMute();player.setVolume(100);}catch(e){} player.playVideo(); } };"
                + "window.kokerPause=function(){ if(player) player.pauseVideo(); };"
                + "window.kokerSpeed=function(s){ if(player){ try{player.setPlaybackRate(s);}catch(e){} } };"
                + "</script></body></html>";

        lastNavigationUrl = "https://www.youtube.com";
        adoptDocumentUrl("https://www.youtube.com");
        webView.loadDataWithBaseURL("https://www.youtube.com", html, "text/html", "UTF-8", null);
    }

    private void scheduleReveal() {
        final int gen = ++revealGen;
        int[] delays = {0, 700, 1600};
        for (int delay : delays) {
            if (delay == 0) {
                revealOnce();
            } else {
                mainHandler.postDelayed(() -> { if (gen == revealGen) revealOnce(); }, delay);
            }
        }
    }

    private void revealOnce() {
        if (webView == null) return;
        try {
            // One absolute jump to the picture. Adding scroll offsets on a timer shoved the
            // video off the top and left the black page background.
            webView.evaluateJavascript(revealJs(videoOnly), null);
        } catch (Throwable ignored) {}
    }

    private static String revealJs(boolean videoOnly) {
        // Video-only hides the playlist block only. It must not hide the player or resize
        // the video element — that paints a black rectangle.
        String hidePlaylist = videoOnly
                ? "  var css=document.getElementById('koker-video-only');"
                    + "  if(!css){css=document.createElement('style');css.id='koker-video-only';"
                    + "(document.head||document.documentElement).appendChild(css);}"
                    + "  css.textContent='"
                    + "ytm-playlist-panel-renderer,ytd-playlist-panel-renderer,"
                    + "ytm-engagement-panel,ytd-engagement-panel-section-list-renderer,"
                    + "ytm-comments-entry-point-header-renderer,ytd-comments,#comments"
                    + "{display:none!important;}';"
                : "  var old=document.getElementById('koker-video-only'); if(old) old.remove();";
        return "(function(){"
                + "function pin(){"
                + "  var v=document.querySelector('#movie_player video, .html5-video-player video, ytm-player video, video');"
                + hidePlaylist
                + "  if(!v)return;"
                + "  try{v.scrollIntoView({block:'start',inline:'nearest'});}catch(e){try{v.scrollIntoView(true);}catch(e2){}}"
                + "}"
                + "pin();"
                + "})();";
    }

    private static String sanitize(String id) {
        return YouTubeUrls.sanitize(id);
    }

    private static boolean isAdRequest(android.net.Uri uri) {
        if (uri == null) return false;
        String host = uri.getHost();
        String h = host == null ? "" : host.toLowerCase(java.util.Locale.US);
        String path = uri.getPath();
        String p = path == null ? "" : path.toLowerCase(java.util.Locale.US);
        String full = uri.toString().toLowerCase(java.util.Locale.US);
        if (h.contains("doubleclick.net") || h.contains("googlesyndication.com")
                || h.contains("googleadservices.com") || h.contains("adservice.google")
                || h.contains("imasdk.googleapis.com") || h.contains("pagead")
                || h.contains("google-analytics.com")) return true;
        if ((h.contains("youtube.com") || h.contains("googlevideo.com"))
                && (p.contains("/api/stats/ads") || p.contains("/pagead/") || p.contains("/ptracking")
                    || p.contains("/pcs/activeview") || p.contains("/get_midroll")
                    || full.contains("adformat=") || full.contains("&ad_type=") || full.contains("adunit"))) {
            return true;
        }
        return false;
    }

    private static android.webkit.WebResourceResponse emptyResponse() {
        return new android.webkit.WebResourceResponse("text/plain", "UTF-8", 204, "No Content",
                java.util.Collections.<String, String>emptyMap(),
                new java.io.ByteArrayInputStream(new byte[0]));
    }

    private static boolean isTrustedYouTubeHost(String host) {
        return YouTubeUrls.isTrustedNavigationHost(host);
    }

    private void loadWebUrl(String url) {
        lastNavigationUrl = url;
        adoptDocumentUrl(url);
        webView.loadUrl(url);
    }

    /**
     * A committed URL updates the bridge host. A late non-https callback, usually about:blank from
     * the previous page, must not clear a YouTube document this view has already loaded.
     */
    private void noteCommittedUrl(String url) {
        if (url != null && lastNavigationUrl != null && !url.equals(lastNavigationUrl)
                && committedDocumentHost != null) {
            String scheme = null;
            try {
                scheme = android.net.Uri.parse(url).getScheme();
            } catch (Throwable ignored) {}
            if (scheme == null || !"https".equalsIgnoreCase(scheme)) return;
        }
        if (url != null) lastNavigationUrl = url;
        adoptDocumentUrl(url);
    }

    /** Remember the committed document host for the JS bridge. Null unless the URL is https. */
    private void adoptDocumentUrl(String url) {
        String host = null;
        try {
            if (url != null) {
                android.net.Uri uri = android.net.Uri.parse(url);
                if (uri.getScheme() != null && "https".equalsIgnoreCase(uri.getScheme())) {
                    host = uri.getHost();
                }
            }
        } catch (Throwable ignored) {}
        committedDocumentHost = host;
    }

    private boolean bridgeFromYouTubeDocument() {
        return YouTubeUrls.isYouTubeDocumentHost(committedDocumentHost);
    }

    /**
     * Hand a main-frame link to another app. Intent URIs lose their component, selector and
     * package so a page cannot launch a non-exported activity inside this app, and grant flags
     * are stripped so the target is not handed this app's URI permissions.
     */
    private void launchExternal(android.net.Uri uri) {
        if (uri == null) return;
        String scheme = uri.getScheme();
        if (scheme == null) return;
        String lower = scheme.toLowerCase(java.util.Locale.US);
        if ("javascript".equals(lower) || "file".equals(lower)
                || "data".equals(lower) || "content".equals(lower)) return;
        try {
            android.content.Intent ext;
            if ("intent".equals(lower)) {
                ext = android.content.Intent.parseUri(uri.toString(), android.content.Intent.URI_INTENT_SCHEME);
                if (ext == null) return;
                ext.setComponent(null);
                ext.setSelector(null);
                ext.setPackage(null);
                ext.addCategory(android.content.Intent.CATEGORY_BROWSABLE);
                ext.setFlags(ext.getFlags() & ~(
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                        | android.content.Intent.FLAG_GRANT_PREFIX_URI_PERMISSION));
            } else {
                ext = new android.content.Intent(android.content.Intent.ACTION_VIEW, uri);
            }
            ext.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(ext);
        } catch (Throwable ignored) {}
    }

    private class JsBridge {
        @JavascriptInterface
        public void onReady() {
            if (!bridgeFromYouTubeDocument()) return;
            mainHandler.post(() -> {
                playerReady = true;
                String pending = pendingVideoId;
                pendingVideoId = null;
                if (pending != null && !pending.equals(initialIframeVideoId)) {
                    loadTrack(pending, currentPlaylistId, pendingAutoplay);
                }
            });
        }

        @JavascriptInterface
        public String nextTrackId() {
            if (!bridgeFromYouTubeDocument()) return "";
            Listener l = listener;
            if (l == null) return "";
            String id = l.nextTrackIdForAutoplay();
            if (id == null || id.isEmpty()) return "";
            final String safeId = sanitize(id);
            if (safeId.isEmpty()) return "";
            // This runs on the WebView bridge thread; the player fields are owned by the
            // main thread (and read by the UI), so publish them there.
            mainHandler.post(() -> {
                currentVideoId = safeId;
                userPaused = false;
                wantAutoplay = true;
                isPlaying = true;
            });
            return safeId;
        }

        /** Same-page player API missed. Load the watch page the way Next does. */
        @JavascriptInterface
        public void openCurrentWatch() {
            if (!bridgeFromYouTubeDocument()) return;
            mainHandler.post(() -> {
                if (webView == null || currentVideoId == null || currentVideoId.isEmpty()) return;
                if (!requestPlaybackAudioFocus()) {
                    KokerStatus.showLong(getContext(), "Audio focus is unavailable; playback could not start.");
                    return;
                }
                if (!(fullWebMode || usingWebFallback || videoOnly)) {
                    loadTrack(currentVideoId, currentPlaylistId, true);
                    return;
                }
                if (!fullWebMode) usingWebFallback = true;
                String url = watchUrl(currentVideoId, currentPlaylistId, videoOnly);
                if (url.isEmpty()) return;
                if (!url.contains("autoplay=")) url += "&autoplay=1";
                wantAutoplay = true;
                userPaused = false;
                isPlaying = true;
                loadWebUrl(url);
                if (listener != null) listener.onPlaybackStateChanged(true);
            });
        }

        @JavascriptInterface
        public void onState(int state) {
            if (!bridgeFromYouTubeDocument()) return;
            mainHandler.post(() -> {
                if (state == 1) {
                    if (!requestPlaybackAudioFocus()) {
                        webView.evaluateJavascript("var v=document.querySelector('video');if(v)v.pause();if(window.kokerPause)kokerPause();", null);
                        isPlaying = false;
                        if (listener != null) listener.onPlaybackStateChanged(false);
                        KokerStatus.showLong(getContext(), "Audio focus is unavailable; playback was paused.");
                        return;
                    }
                    userPaused = false;
                    isPlaying = true;
                    if (listener != null) listener.onPlaybackStateChanged(true);
                } else if (state == 2) {
                    isPlaying = false;
                    // A transient-focus pause must keep the focus request so GAIN can resume us.
                    if (!pausedByFocusLoss) {
                        abandonPlaybackAudioFocus();
                    }
                    if (listener != null) listener.onPlaybackStateChanged(false);
                } else if (state == 0) {
                    isPlaying = false;
                    if (listener != null) {
                        listener.onPlaybackStateChanged(false);
                        listener.onTrackEnded();
                    }
                    if (!isPlaying) {
                        abandonPlaybackAudioFocus();
                }
            });
        }

        @JavascriptInterface
        public void onError(int code) {
            if (!bridgeFromYouTubeDocument()) return;
            mainHandler.post(() -> {
                if ((code == 101 || code == 150 || code == 153) && currentVideoId != null) {
                    usingWebFallback = true;
                    isPlaying = true;
                    iframeLoaded = false;
                    playerReady = false;
                    String url = watchUrl(currentVideoId, currentPlaylistId, videoOnly);
                    if (url.isEmpty()) return;
                    loadWebUrl(url);
                    if (listener != null) {
                        listener.onPlaybackStateChanged(true);
                        listener.onFallbackToFullWeb(
                                getContext().getString(R.string.status_youtube_fallback_full_web));
                    }
                } else if (code == 2 || code == 5 || code == 100) {
                    if (listener != null) listener.onTrackUnavailable(code);
                }
            });
        }
    }
}
