package com.buddyapps.kokerqualizer;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import android.os.SystemClock;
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
        default void onSaveRequested() {}
    }

    public interface RemoteBridge {
        void playNext();
        void playPrev();
        void togglePlayPause();
        void stopAll();
        boolean isPlaying();
        String getNowPlayingLabel();
    }

    private static final long BG_PAUSE_GRACE_MS = 4500L;
    private static final long AUTO_ADVANCE_PAUSE_GRACE_MS = 4500L;
    private static final long AUTO_ADVANCE_WATCHDOG_MS = 3200L;
    private static final long AUTO_ADVANCE_BUFFER_RETRY_MS = 2400L;
    private static final String BACKGROUND_PLAY_GUARD_JS =
            "(function(){"
                    + "if(window.__kokerBgGuard)return;"
                    + "window.__kokerBgGuard=true;"
                    + "try{"
                    + "  Object.defineProperty(Document.prototype,'hidden',{get:function(){return false;},configurable:true});"
                    + "  Object.defineProperty(Document.prototype,'webkitHidden',{get:function(){return false;},configurable:true});"
                    + "  Object.defineProperty(Document.prototype,'visibilityState',{get:function(){return 'visible';},configurable:true});"
                    + "  Object.defineProperty(Document.prototype,'webkitVisibilityState',{get:function(){return 'visible';},configurable:true});"
                    + "}catch(e){}"
                    + "try{"
                    + "  var blockVis=function(ev){try{ev.stopImmediatePropagation();ev.stopPropagation();}catch(e){}};"
                    + "  document.addEventListener('visibilitychange',blockVis,true);"
                    + "  document.addEventListener('webkitvisibilitychange',blockVis,true);"
                    + "  window.addEventListener('visibilitychange',blockVis,true);"
                    + "  window.addEventListener('pagehide',blockVis,true);"
                    + "}catch(e){}"
                    + "try{"
                    + "  window._lact=Date.now();"
                    + "  setInterval(function(){try{window._lact=Date.now();}catch(e){}},25000);"
                    + "}catch(e){}"
                    + "})();";

    private static volatile RemoteBridge activeRemoteBridge;

    public static void setActiveRemoteBridge(RemoteBridge bridge) {
        activeRemoteBridge = bridge;
    }

    public static RemoteBridge getActiveRemoteBridge() {
        return activeRemoteBridge;
    }

    private PlayerWebView webView;
    /** Per-instance secret required on sensitive KokerYT calls. Hex only, safe inside JS quotes. */
    private final String bridgeToken;
    /** Bumped when a load, pause, or reset supersedes a posted auto-advance. */
    private volatile int trackLoadGen = 0;
    /** True while a dead renderer is being detached, so callbacks do not touch it. */
    private volatile boolean droppingDeadRenderer = false;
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
    /** Base URL (without #fragment) last hooked in doUpdateVisitedHistory, so #bottom-sheet hashes don't re-inject. */
    private String lastHookedBaseUrl = null;
    private int revealGen = 0;
    private volatile boolean hostBackgrounded = false;
    private volatile long bgGuardUntilMs = 0L;
    private int bgAutoResumeCount = 0;
    private volatile long transitionGuardUntilMs = 0L;
    private int transitionAutoResumeCount = 0;
    private int autoAdvanceGen = 0;
    private volatile long lastAdvanceRequestedMs = 0L;
    private volatile long lastWebTouchMs = 0L;

    private class PlayerWebView extends WebView {
        PlayerWebView(Context context) {
            super(context);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event != null && (event.getAction() == MotionEvent.ACTION_DOWN
                    || event.getAction() == MotionEvent.ACTION_UP)) {
                lastWebTouchMs = SystemClock.elapsedRealtime();
            }
            if (fullWebMode || usingWebFallback) {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            }
            return super.onTouchEvent(event);
        }

        @Override
        protected void onWindowVisibilityChanged(int visibility) {
            if (visibility != View.VISIBLE && shouldKeepBackgroundPlaybackAlive()) {
                // Keep Chromium's media pipeline awake while minimized or behind another app,
                // but only while Kokerqualizer actively owns playback audio focus.
                super.onWindowVisibilityChanged(View.VISIBLE);
            } else {
                super.onWindowVisibilityChanged(visibility);
            }
        }

        void wakeWindowVisibilityForPlayback() {
            if (shouldKeepBackgroundPlaybackAlive() && getWindowVisibility() != View.VISIBLE) {
                super.onWindowVisibilityChanged(View.VISIBLE);
            }
        }

        void syncRealWindowVisibility() {
            int actual = getWindowVisibility();
            if (actual != View.VISIBLE && !shouldKeepBackgroundPlaybackAlive()) {
                super.onWindowVisibilityChanged(actual);
            }
        }
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    public YouTubePlayerView(Context context) {
        super(context);
        audioManager = (AudioManager) context.getApplicationContext()
                .getSystemService(Context.AUDIO_SERVICE);
        setBackgroundColor(Color.BLACK);
        bridgeToken = newBridgeToken();
        installWebView(context);
    }

    private static String newBridgeToken() {
        java.security.SecureRandom rng = new java.security.SecureRandom();
        return Long.toHexString(rng.nextLong()) + Long.toHexString(rng.nextLong());
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void installWebView(Context context) {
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
        try {
            String defUa = WebSettings.getDefaultUserAgent(context);
            if (defUa != null && !defUa.isEmpty()) {
                ws.setUserAgentString(defUa.replace("; wv", ""));
            } else {
                ws.setUserAgentString(
                        "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36");
            }
        } catch (Throwable ignored) {
            ws.setUserAgentString(
                    "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36");
        }

        try {
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            cm.setAcceptThirdPartyCookies(webView, true);
        } catch (Throwable ignored) {}

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage msg) {
                if (msg != null && msg.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) {
                    KokerLog.w("KokerYouTube", "JS error: " + msg.message());
                }
                return super.onConsoleMessage(msg);
            }
        });
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (droppingDeadRenderer || destroyed || view != webView) return super.shouldInterceptRequest(view, request);
                if (request != null && request.getUrl() != null && isAdRequest(request.getUrl())) {
                    return emptyResponse();
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (droppingDeadRenderer || destroyed || view != webView) return true;
                if (request == null || request.getUrl() == null) return true;
                android.net.Uri uri = request.getUrl();
                String scheme = uri.getScheme();
                if (scheme == null) return true;
                String lower = scheme.toLowerCase(java.util.Locale.US);
                boolean trustedHttps = "https".equals(lower) && isTrustedYouTubeHost(uri.getHost());
                // Subframes may load player media. They never leave the WebView via startActivity.
                if (!request.isForMainFrame()) return !trustedHttps;
                if (trustedHttps) return false;
                // Only http(s) and intent: (stripped to http(s) in launchExternal) may
                // leave the WebView. tel:/sms:/market:/app deep links from a page
                // navigation are dropped, gesture or not.
                if (!"http".equals(lower) && !"https".equals(lower)
                        && !"intent".equals(lower)) return true;
                launchExternal(uri);
                return true;
            }

            @Override
            public void onReceivedError(WebView view, android.webkit.WebResourceRequest request,
                                        android.webkit.WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request != null && error != null) {
                    KokerLog.w("KokerYouTube", "Web error " + error.getErrorCode()
                            + " on " + request.getUrl().getHost());
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, android.webkit.WebResourceRequest request,
                                            android.webkit.WebResourceResponse response) {
                super.onReceivedHttpError(view, request, response);
                if (request != null && response != null) {
                    KokerLog.w("KokerYouTube", "HTTP " + response.getStatusCode()
                            + " on " + request.getUrl().getHost());
                }
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                if (droppingDeadRenderer || destroyed || view != webView) return;
                super.doUpdateVisitedHistory(view, url, isReload);
                noteCommittedUrl(url);
                // Re-assert the host allowlist on every committed navigation, not only on
                // the interceptable ones (audit P1-3). A non-allowlisted HTTPS page that got
                // this far is stopped and handed to the system browser instead.
                if (url == null) return;
                android.net.Uri uri = android.net.Uri.parse(url);
                String scheme = uri.getScheme();
                if (scheme == null || !"https".equalsIgnoreCase(scheme)) return;
                if (isTrustedYouTubeHost(uri.getHost())) {
                    if ((fullWebMode || usingWebFallback) && url.contains("youtube.com/watch")) {
                        String baseUrl = stripUrlFragment(url);
                        if (!baseUrl.equals(lastHookedBaseUrl)) {
                            lastHookedBaseUrl = baseUrl;
                            if (listener != null && !baseUrl.contains("accounts.google.com")) {
                                listener.onWebUrlVisited(baseUrl);
                            }
                            injectWatchPageHooks(view);
                        }
                    }
                    return;
                }
                view.stopLoading();
                launchExternal(uri);
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                if (droppingDeadRenderer || destroyed || view != webView) return;
                super.onPageStarted(view, url, favicon);
                if (url != null) {
                    try {
                        String host = android.net.Uri.parse(url).getHost();
                        if (YouTubeUrls.isYouTubeDocumentHost(host)) {
                            view.evaluateJavascript(BACKGROUND_PLAY_GUARD_JS, null);
                        }
                    } catch (Throwable ignored) {}
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (droppingDeadRenderer || destroyed || view != webView) return;
                super.onPageFinished(view, url);
                noteCommittedUrl(url);
                if (url != null && bridgeFromYouTubeDocument()) {
                    view.evaluateJavascript(BACKGROUND_PLAY_GUARD_JS, null);
                }
                // Cookies are flushed on the host lifecycle (MainActivity onPause/onStop and
                // shutdown), not in the page-render hot path (audit P1-4).
                if ((fullWebMode || usingWebFallback) && url != null && url.contains("youtube.com")) {
                    if (listener != null && !url.contains("accounts.google.com")) {
                        listener.onWebUrlVisited(url);
                    }
                }
                if ((fullWebMode || usingWebFallback) && url != null && url.contains("youtube.com/watch")) {
                    lastHookedBaseUrl = stripUrlFragment(url);
                    // Drop the previous watch page so the system Back key cannot start the last song.
                    view.clearHistory();
                    if (wantAutoplay && !userPaused && !stoppedOrReset && !destroyed) {
                        armTransitionGuard();
                        if (hostBackgrounded) armBackgroundTransitionGuard();
                        webView.wakeWindowVisibilityForPlayback();
                    }
                    injectWatchPageHooks(view);
                    scheduleReveal();
                }
            }

            @Override
            public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                final WebView dead = view;
                mainHandler.post(() -> recoverDeadRenderer(dead));
                return true;
            }
        });
        webView.addJavascriptInterface(new JsBridge(), "KokerYT");

        addView(webView, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    /**
     * The renderer is already dead. Detach the view only. Do not destroy, stopLoading,
     * loadUrl, or evaluateJavascript on it. Then install a fresh WebView and cue the song.
     */
    private void recoverDeadRenderer(WebView dead) {
        if (destroyed) return;
        if (webView == null || dead != webView) return;
        String vid = currentVideoId;
        String pl = currentPlaylistId;
        boolean resume = isPlaying && !userPaused && !stoppedOrReset;
        boolean wasFull = fullWebMode;
        PlayerWebView gone = webView;
        droppingDeadRenderer = true;
        webView = null;
        try {
            android.view.ViewGroup parent = (android.view.ViewGroup) gone.getParent();
            if (parent != null) parent.removeView(gone);
        } catch (Throwable t) {
            KokerLog.w("KokerYouTube", "detach dead renderer", t);
        }
        droppingDeadRenderer = false;
        iframeLoaded = false;
        playerReady = false;
        initialIframeVideoId = null;
        pendingVideoId = null;
        installWebView(getContext());
        if (destroyed || webView == null) return;
        if (vid != null && !vid.isEmpty()) {
            loadTrack(vid, pl, resume);
        } else if (wasFull && !stoppedOrReset) {
            loadWebUrl("https://m.youtube.com/");
        }
    }

    public void setListener(Listener l) { this.listener = l; }
    public boolean isPlaying() { return isPlaying; }
    public String getCurrentVideoId() { return currentVideoId; }
    public boolean isFullWebActive() { return fullWebMode || usingWebFallback; }
    public boolean canGoBackInWeb() { return (fullWebMode || usingWebFallback) && webView != null && webView.canGoBack(); }
    public void goBackInWeb() { if (webView != null && webView.canGoBack()) webView.goBack(); }

    public boolean shouldKeepBackgroundPlaybackAlive() {
        return !destroyed && !stoppedOrReset && !userPaused
                && (isPlaying || pausedByFocusLoss) && playbackFocusHeld;
    }

    private void armBackgroundTransitionGuard() {
        bgGuardUntilMs = SystemClock.elapsedRealtime() + BG_PAUSE_GRACE_MS;
        bgAutoResumeCount = 0;
    }

    private void armTransitionGuard() {
        transitionGuardUntilMs = SystemClock.elapsedRealtime() + AUTO_ADVANCE_PAUSE_GRACE_MS;
        transitionAutoResumeCount = 0;
    }

    private void cancelAutoAdvanceWatchdog() {
        autoAdvanceGen++;
    }

    /**
     * Native-side watchdog for track auto-advance. Chromium can throttle JS timers while the
     * host activity is behind Car Mode or another app, so this verifies on the Android main
     * thread that the next track actually started playing and falls back cleanly if it stalled.
     */
    private void scheduleAutoAdvanceWatchdog(final String expectedVideoId, final int bufferRetriesLeft,
                                             final boolean allowPageReload) {
        if (expectedVideoId == null || expectedVideoId.isEmpty()) return;
        final int gen = ++autoAdvanceGen;
        final long delay = bufferRetriesLeft > 0 ? AUTO_ADVANCE_WATCHDOG_MS : AUTO_ADVANCE_BUFFER_RETRY_MS;
        mainHandler.postDelayed(() -> {
            if (gen != autoAdvanceGen || destroyed || stoppedOrReset || userPaused || pausedByFocusLoss) return;
            if (!expectedVideoId.equals(currentVideoId) || webView == null) return;
            if (fullWebMode || usingWebFallback) {
                String probe = "(function(){"
                        + "var v=document.querySelector('video');"
                        + "var mp=document.getElementById('movie_player');"
                        + "var st=(mp&&typeof mp.getPlayerState==='function')?mp.getPlayerState():-1;"
                        + "var cid='';"
                        + "try{if(mp&&mp.getVideoData){var vd=mp.getVideoData();if(vd&&vd.video_id)cid=String(vd.video_id);}}catch(e){}"
                        + "if(cid && cid!=='" + expectedVideoId + "') return 'wrong';"
                        + "if(v && !v.paused && !v.ended && (v.currentTime>0.2 || st===1)) return 'playing';"
                        + "if(st===3) return 'buffering';"
                        + "return 'stalled';"
                        + "})();";
                webView.evaluateJavascript(probe, raw -> {
                    if (gen != autoAdvanceGen || destroyed || stoppedOrReset || userPaused || pausedByFocusLoss) return;
                    if (!expectedVideoId.equals(currentVideoId)) return;
                    String state = raw == null ? "" : raw.replace("\"", "").trim();
                    if ("playing".equals(state)) return;
                    if ("buffering".equals(state) && bufferRetriesLeft > 0) {
                        scheduleAutoAdvanceWatchdog(expectedVideoId, bufferRetriesLeft - 1, allowPageReload);
                        return;
                    }
                    if ("stalled".equals(state) && bufferRetriesLeft > 0) {
                        play();
                        scheduleAutoAdvanceWatchdog(expectedVideoId, bufferRetriesLeft - 1, allowPageReload);
                        return;
                    }
                    if (allowPageReload) {
                        openCurrentWatchInternal(false);
                    }
                });
            } else if (iframeLoaded && playerReady) {
                webView.evaluateJavascript(
                        "(function(){return (typeof player!=='undefined'&&player&&player.getPlayerState)?String(player.getPlayerState()):'-99';})();",
                        raw -> {
                            if (gen != autoAdvanceGen || destroyed || stoppedOrReset || userPaused || pausedByFocusLoss) return;
                            if (!expectedVideoId.equals(currentVideoId)) return;
                            String st = raw == null ? "" : raw.replace("\"", "").trim();
                            if ("1".equals(st)) return;
                            if ("3".equals(st) && bufferRetriesLeft > 0) {
                                scheduleAutoAdvanceWatchdog(expectedVideoId, bufferRetriesLeft - 1, allowPageReload);
                                return;
                            }
                            if (bufferRetriesLeft > 0 && webView != null) {
                                webView.evaluateJavascript("if(window.kokerPlay) kokerPlay();", null);
                                scheduleAutoAdvanceWatchdog(expectedVideoId, bufferRetriesLeft - 1, allowPageReload);
                            } else if (allowPageReload) {
                                usingWebFallback = true;
                                iframeLoaded = false;
                                playerReady = false;
                                openCurrentWatchInternal(false);
                            }
                        });
            }
        }, delay);
    }

    private void openCurrentWatchInternal(boolean allowFollowUpReload) {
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
        pausedByFocusLoss = false;
        isPlaying = true;
        armTransitionGuard();
        if (hostBackgrounded) armBackgroundTransitionGuard();
        webView.wakeWindowVisibilityForPlayback();
        loadWebUrl(url);
        if (listener != null) listener.onPlaybackStateChanged(true);
        scheduleAutoAdvanceWatchdog(currentVideoId, 1, allowFollowUpReload);
    }

    /**
     * Injects HTML5 &lt;video&gt; + movie_player hooks into mobile YouTube watch pages:
     * unmute guard, ad skip, autoplay recovery, and reliable end-of-track auto-advance.
     * Safe to call on both full page loads ({@code onPageFinished}) and SPA navigations
     * ({@code doUpdateVisitedHistory}).
     */
    private void injectWatchPageHooks(WebView view) {
        if (view == null) return;
        boolean autoStart = wantAutoplay && !userPaused && !stoppedOrReset;
        view.evaluateJavascript(
                "(function(){"
                        + "if(window!==window.top)return;"
                        + "var __kokerTok='" + bridgeToken + "';"
                        + "window.__kokerUnmuteUntil=Date.now()+6000;"
                        + "window.__kokerWantAuto=" + (autoStart ? "true" : "false") + ";"
                        + "window.__kokerUserPaused=" + (userPaused ? "true" : "false") + ";"
                        + "window.__kokerAutoUntil=Date.now()+6500;"
                        + "window.__kokerSpeed=" + playbackSpeed + ";"
                        + "if(!document.__kokerTouchBound){"
                        + "  document.__kokerTouchBound=true;"
                        + "  var onTouch=function(){ window.__kokerUserPaused=false; };"
                        + "  document.addEventListener('touchstart',onTouch,true);"
                        + "  document.addEventListener('pointerdown',onTouch,true);"
                        + "}"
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
                        + "function kokerIsAd(){"
                        + "  var mp=document.getElementById('movie_player');"
                        + "  if(mp&&mp.classList&&mp.classList.contains('ad-showing'))return true;"
                        + "  if(document.querySelector('.ad-showing,.ytp-ad-player-overlay,ytm-ad-player-overlay-renderer'))return true;"
                        + "  return false;"
                        + "}"
                        + "function kokerNearEnd(v){"
                        + "  if(!v)return false;"
                        + "  if(v.ended)return true;"
                        + "  if(isFinite(v.duration)&&v.duration>3&&v.currentTime>1&&(v.duration-v.currentTime)<0.65)return true;"
                        + "  try{"
                        + "    var mp=document.getElementById('movie_player');"
                        + "    if(mp&&typeof mp.getPlayerState==='function'&&mp.getPlayerState()===0)return true;"
                        + "  }catch(e){}"
                        + "  return false;"
                        + "}"
                        + "function ensureAutoplay(v){"
                        + "  if(window.__kokerUserPaused||!window.__kokerWantAuto||Date.now()>(window.__kokerAutoUntil||0))return;"
                        + "  forceUnmute(v);"
                        + "  if(v&&v.paused&&!v.ended){"
                        + "    try{ var p=v.play(); if(p&&p.catch)p.catch(function(){}); }catch(e){}"
                        + "  }"
                        + "  try{"
                        + "    var mp=document.getElementById('movie_player');"
                        + "    if(mp&&typeof mp.playVideo==='function'){"
                        + "      var st=typeof mp.getPlayerState==='function'?mp.getPlayerState():-1;"
                        + "      if(st===-1||st===2||st===5) mp.playVideo();"
                        + "    }"
                        + "  }catch(e){}"
                        + "}"
                        + "clearMutedStorage();"
                        + "function killAds(){"
                        + "  try{"
                        + "    var skips=document.querySelectorAll('.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button,button.ytp-ad-overlay-close-button,.videoAdUiSkipButton');"
                        + "    for(var s=0;s<skips.length;s++){try{skips[s].click();}catch(e){}}"
                        + "    if(kokerIsAd()){"
                        + "      var mp=document.getElementById('movie_player');"
                        + "      var overlays=document.querySelectorAll('.ad-showing .ytp-ad-player-overlay,.ad-showing .ytp-ad-module,.ytp-ad-player-overlay,.ytm-ad-player-overlay-renderer');"
                        + "      for(var oi=0;oi<overlays.length;oi++){try{overlays[oi].style.display='none';}catch(e){}}"
                        + "      if(mp&&mp.classList&&mp.classList.contains('ad-showing')){"
                        + "        var av=document.querySelector('video');"
                        + "        if(av){try{av.muted=true;}catch(e){}}"
                        + "      }"
                        + "    }"
                        + "    var ads=document.querySelectorAll('ytm-companion-ad-renderer,ytm-promoted-sparkles-web-renderer,ad-slot-renderer,ytd-action-companion-ad-renderer,ytd-promoted-sparkles-web-renderer,#player-ads,.ytp-ad-module');"
                        + "    for(var i=0;i<ads.length;i++){ads[i].style.display='none';}"
                        + "  }catch(e){}"
                        + "}"
                        + "if(!window.__kokerAdWatch){window.__kokerAdWatch=setInterval(killAds,700);}"
                        + "function kokerGoNext(){"
                        + "  if(window.__kokerEndLock||!window.__kokerSawPlay)return;"
                        + "  if(kokerIsAd())return;"
                        + "  window.__kokerEndLock=true;"
                        + "  window.__kokerSawPlay=false;"
                        + "  var prevId='';"
                        + "  try{"
                        + "    var mp0=document.getElementById('movie_player');"
                        + "    if(mp0&&mp0.getVideoData){ var vd0=mp0.getVideoData(); if(vd0&&vd0.video_id) prevId=String(vd0.video_id); }"
                        + "  }catch(e){}"
                        + "  var id='';"
                        + "  try{ id=String(window.KokerYT.nextTrackId(__kokerTok)||''); }catch(e){}"
                        + "  if(!id){ setTimeout(function(){window.__kokerEndLock=false;},2000); return; }"
                        + "  window.__kokerArmAt=Date.now()+3500;"
                        + "  window.__kokerUnmuteUntil=Date.now()+6500;"
                        + "  window.__kokerWantAuto=true;"
                        + "  window.__kokerAutoUntil=Date.now()+6500;"
                        + "  var sameTrack=(prevId && prevId===id);"
                        + "  var played=false;"
                        + "  if(sameTrack){"
                        + "    try{"
                        + "      var sv=document.querySelector('video');"
                        + "      var smp=document.getElementById('movie_player');"
                        + "      if(smp&&typeof smp.seekTo==='function'){ smp.seekTo(0,true); if(smp.unMute)smp.unMute(); if(smp.setVolume)smp.setVolume(100); if(smp.playVideo)smp.playVideo(); played=true; }"
                        + "      if(sv){ sv.currentTime=0; sv.muted=false; sv.volume=1; var sp=sv.play(); if(sp&&sp.catch)sp.catch(function(){}); played=true; }"
                        + "    }catch(e){}"
                        + "  }"
                        + "  function tryApi(api){"
                        + "    if(!api||played||typeof api.loadVideoById!=='function')return;"
                        + "    try{ api.loadVideoById(id); if(api.unMute)api.unMute(); if(api.setVolume)api.setVolume(100); if(api.playVideo)api.playVideo(); played=true; }catch(e){}"
                        + "  }"
                        + "  if(!played) tryApi(document.getElementById('movie_player'));"
                        + "  if(!played){"
                        + "    var nodes=document.querySelectorAll('.html5-video-player,ytm-player');"
                        + "    for(var i=0;i<nodes.length&&!played;i++){"
                        + "      var n=nodes[i];"
                        + "      tryApi(n);"
                        + "      try{ if(n.getPlayer) tryApi(n.getPlayer()); }catch(e){}"
                        + "      try{ if(n.player_) tryApi(n.player_); }catch(e){}"
                        + "    }"
                        + "  }"
                        + "  function goPage(){ try{ if(window.KokerYT&&KokerYT.openCurrentWatch)KokerYT.openCurrentWatch(__kokerTok); }catch(e){} }"
                        + "  if(!played) goPage();"
                        + "  else {"
                        + "    var nv=document.querySelector('video'); if(nv){ try{nv.muted=false;var p=nv.play();if(p&&p.catch)p.catch(function(){});}catch(e){} }"
                        + "    setTimeout(function(){"
                        + "      if(!window.__kokerWantAuto)return;"
                        + "      ensureAutoplay(document.querySelector('video'));"
                        + "    },900);"
                        + "    setTimeout(function(){"
                        + "      var v=document.querySelector('video');"
                        + "      var mp=document.getElementById('movie_player');"
                        + "      var st=(mp&&typeof mp.getPlayerState==='function')?mp.getPlayerState():-1;"
                        + "      var curVid='';"
                        + "      try{ if(mp&&mp.getVideoData){ var vd=mp.getVideoData(); if(vd&&vd.video_id) curVid=String(vd.video_id); } }catch(e){}"
                        + "      var wrongVid=(!sameTrack && curVid && curVid!==id);"
                        + "      var activePlay=(!wrongVid && v && !v.paused && !v.ended && (v.currentTime>0.2 || st===1));"
                        + "      if(activePlay)return;"
                        + "      if(!wrongVid && st===3){"
                        + "        ensureAutoplay(v);"
                        + "        setTimeout(function(){"
                        + "          var v2=document.querySelector('video');"
                        + "          var mp2=document.getElementById('movie_player');"
                        + "          var st2=(mp2&&typeof mp2.getPlayerState==='function')?mp2.getPlayerState():-1;"
                        + "          if(!v2||v2.paused||v2.ended||(v2.currentTime<0.2&&st2!==1))goPage();"
                        + "        },1800);"
                        + "        return;"
                        + "      }"
                        + "      goPage();"
                        + "    },2200);"
                        + "  }"
                        + "  setTimeout(function(){window.__kokerEndLock=false;},2500);"
                        + "}"
                        + "var tries=0;"
                        + "function hook(){"
                        + "  var v=document.querySelector('video');"
                        + "  if(!v){ if(++tries<25) setTimeout(hook,400); return; }"
                        + "  if(!v.__kokerBound){"
                        + "    v.__kokerBound=true;"
                        + "    v.addEventListener('play',function(){ if(Date.now()<(window.__kokerUnmuteUntil||0)) forceUnmute(v); if(window.KokerYT)KokerYT.onState(1,__kokerTok); });"
                        + "    v.addEventListener('playing',function(){ if(Date.now()<(window.__kokerUnmuteUntil||0)) forceUnmute(v); if(!kokerIsAd()) window.__kokerSawPlay=true; if(window.KokerYT)KokerYT.onState(1,__kokerTok); });"
                        + "    v.addEventListener('timeupdate',function(){ if(!v.paused&&!v.ended&&v.currentTime>0.3&&!kokerIsAd()){ window.__kokerSawPlay=true; window.__kokerWantAuto=false; } });"
                        + "    v.addEventListener('loadedmetadata',function(){ if(Date.now()<(window.__kokerUnmuteUntil||0)) forceUnmute(v); ensureAutoplay(v); });"
                        + "    v.addEventListener('canplay',function(){ if(Date.now()<(window.__kokerUnmuteUntil||0)) forceUnmute(v); ensureAutoplay(v); });"
                        + "    v.addEventListener('volumechange',function(){ if(Date.now()<(window.__kokerUnmuteUntil||0) && (v.muted || v.volume<0.95)) forceUnmute(v); });"
                        + "    v.addEventListener('pause',function(){"
                        + "      if(kokerNearEnd(v)){ if(window.__kokerSawPlay&&!kokerIsAd()) kokerGoNext(); return; }"
                        + "      window.__kokerWantAuto=false;"
                        + "      if(window.KokerYT)KokerYT.onState(2,__kokerTok);"
                        + "    });"
                        + "    v.addEventListener('ended',function(){"
                        + "      if(kokerIsAd())return;"
                        + "      if(!window.__kokerSawPlay&&isFinite(v.duration)&&v.duration>3&&v.currentTime>1) window.__kokerSawPlay=true;"
                        + "      kokerGoNext();"
                        + "    });"
                        + "  }"
                        + "  try{"
                        + "    var mp=document.getElementById('movie_player');"
                        + "    if(mp&&!mp.__kokerMpBound&&typeof mp.addEventListener==='function'){"
                        + "      mp.__kokerMpBound=true;"
                        + "      mp.addEventListener('onStateChange',function(st){"
                        + "        if(st===1&&!kokerIsAd()){ window.__kokerSawPlay=true; if(window.KokerYT)KokerYT.onState(1,__kokerTok); }"
                        + "        else if(st===0&&!kokerIsAd()){ if(window.__kokerSawPlay) kokerGoNext(); }"
                        + "      });"
                        + "    }"
                        + "  }catch(e){}"
                        + "  if(!v.paused&&!v.ended&&v.currentTime>0&&!kokerIsAd()){"
                        + "    window.__kokerSawPlay=true;"
                        + "    if(window.KokerYT)KokerYT.onState(1,__kokerTok);"
                        + "  }"
                        + "  forceUnmute(v);"
                        + "  try{v.playbackRate=window.__kokerSpeed||1.0;}catch(e){}"
                        + "  ensureAutoplay(v);"
                        + "  if(window.__kokerUnmuteInt) clearInterval(window.__kokerUnmuteInt);"
                        + "  var uTicks=0;"
                        + "  window.__kokerUnmuteInt=setInterval(function(){"
                        + "    var curV=document.querySelector('video');"
                        + "    if(curV && (curV.muted || curV.volume<0.95)) forceUnmute(curV);"
                        + "    if(curV && window.__kokerWantAuto) ensureAutoplay(curV);"
                        + "    if(++uTicks>=16 || (Date.now()>(window.__kokerUnmuteUntil||0) && Date.now()>(window.__kokerAutoUntil||0))) clearInterval(window.__kokerUnmuteInt);"
                        + "  },350);"
                        + "}"
                        + "if(!document.__kokerSaveBound){"
                        + "  document.__kokerSaveBound=true;"
                        + "  window.__kokerLastSaveSheet=null;"
                        + "  var hideCss=document.getElementById('koker-closed-sheet-css');"
                        + "  if(!hideCss){"
                        + "    hideCss=document.createElement('style');"
                        + "    hideCss.id='koker-closed-sheet-css';"
                        + "    hideCss.textContent='[data-koker-closed=\"1\"]{display:none!important;visibility:hidden!important;opacity:0!important;pointer-events:none!important;}';"
                        + "    (document.head||document.documentElement).appendChild(hideCss);"
                        + "  }"
                        + "  function kokerFindSheetRoot(node,path){"
                        + "    var v=document.querySelector('video');"
                        + "    var best=null;"
                        + "    var list=(path&&path.length)?path:[];"
                        + "    if(!list.length){ var c=node; while(c){ list.push(c); c=c.parentElement; } }"
                        + "    for(var i=0;i<list.length;i++){"
                        + "      var cur=list[i];"
                        + "      if(!cur||cur.nodeType!==1||cur===document.body||cur===document.documentElement)continue;"
                        + "      if(v&&cur.contains&&cur.contains(v))break;"
                        + "      var tag=(cur.tagName||'').toLowerCase();"
                        + "      var cls=typeof cur.className==='string'?cur.className.toLowerCase():'';"
                        + "      var role=(cur.getAttribute&&cur.getAttribute('role')||'').toLowerCase();"
                        + "      var pos='';"
                        + "      try{pos=getComputedStyle(cur).position||'';}catch(e){}"
                        + "      if(pos==='fixed'||tag==='dialog'||tag.indexOf('sheet')>=0||tag.indexOf('dialog')>=0||tag.indexOf('overlay')>=0||tag.indexOf('popup')>=0||cls.indexOf('sheet')>=0||cls.indexOf('dialog')>=0||cls.indexOf('overlay')>=0||cls.indexOf('backdrop')>=0||cls.indexOf('scrim')>=0||role==='dialog'||role==='menu'){"
                        + "        best=cur;"
                        + "      }"
                        + "    }"
                        + "    return best;"
                        + "  }"
                        + "  function kokerHideEl(el){"
                        + "    if(!el||el.nodeType!==1)return;"
                        + "    var v=document.querySelector('video');"
                        + "    if(v&&el.contains&&el.contains(v))return;"
                        + "    try{if(el.tagName==='DIALOG'&&typeof el.close==='function')el.close();}catch(e){}"
                        + "    try{el.removeAttribute('open');}catch(e){}"
                        + "    try{el.setAttribute('data-koker-closed','1');}catch(e){}"
                        + "    try{el.style.setProperty('display','none','important');}catch(e){}"
                        + "  }"
                        + "  function kokerUnhideSheets(){"
                        + "    try{"
                        + "      var h=document.querySelectorAll('[data-koker-closed=\"1\"]');"
                        + "      for(var i=0;i<h.length;i++){"
                        + "        try{h[i].removeAttribute('data-koker-closed');}catch(e){}"
                        + "        try{h[i].style.removeProperty('display');}catch(e){}"
                        + "      }"
                        + "    }catch(e){}"
                        + "  }"
                        + "  function kokerTapEl(el){"
                        + "    if(!el)return;"
                        + "    try{el.dispatchEvent(new PointerEvent('pointerdown',{bubbles:true,cancelable:true}));}catch(e){}"
                        + "    try{el.dispatchEvent(new MouseEvent('mousedown',{bubbles:true,cancelable:true,view:window}));}catch(e){}"
                        + "    try{el.dispatchEvent(new PointerEvent('pointerup',{bubbles:true,cancelable:true}));}catch(e){}"
                        + "    try{el.dispatchEvent(new MouseEvent('mouseup',{bubbles:true,cancelable:true,view:window}));}catch(e){}"
                        + "    try{el.click();}catch(e){}"
                        + "  }"
                        + "  window.__kokerCloseSheet=function(){"
                        + "    try{"
                        + "      var dlgs=document.querySelectorAll('dialog[open],dialog');"
                        + "      for(var d=0;d<dlgs.length;d++){try{if(dlgs[d].close)dlgs[d].close();}catch(e){}}"
                        + "      var backs=document.querySelectorAll('c3-overlay,[aria-label=\"Close\"],[aria-label=\"close\"],.bottom-sheet-close-button,.bottom-sheet-overlay,.overlay-backdrop,.scrim,tp-yt-iron-overlay-backdrop');"
                        + "      for(var i=0;i<backs.length;i++){kokerTapEl(backs[i]);}"
                        + "      if(location.hash&&location.hash.indexOf('bottom-sheet')>=0){try{history.back();}catch(e){}}"
                        + "      try{document.dispatchEvent(new KeyboardEvent('keydown',{key:'Escape',code:'Escape',keyCode:27,which:27,bubbles:true}));}catch(e){}"
                        + "    }catch(e){}"
                        + "  };"
                        + "  window.__kokerForceClearSheet=function(){"
                        + "    window.__kokerCloseSheet();"
                        + "    try{"
                        + "      if(window.__kokerLastSaveSheet){"
                        + "        kokerHideEl(window.__kokerLastSaveSheet);"
                        + "        var sib=window.__kokerLastSaveSheet.previousElementSibling;"
                        + "        if(sib)kokerHideEl(sib);"
                        + "        var next=window.__kokerLastSaveSheet.nextElementSibling;"
                        + "        if(next)kokerHideEl(next);"
                        + "      }"
                        + "      var q=document.querySelectorAll('dialog[open],dialog,c3-overlay,bottom-sheet-container,ytm-bottom-sheet-renderer,yt-bottom-sheet-view-model,.bottom-sheet-renderer,.bottom-sheet-layout,.bottom-sheet-overlay,.overlay-backdrop,.scrim,tp-yt-iron-overlay-backdrop,[role=\"dialog\"]');"
                        + "      for(var i=0;i<q.length;i++){"
                        + "        var el=q[i];"
                        + "        var rc=el.getBoundingClientRect();"
                        + "        if(rc.width<=0&&rc.height<=0&&!el.hasAttribute('open'))continue;"
                        + "        kokerHideEl(el);"
                        + "      }"
                        + "      var allFixed=document.querySelectorAll('body > *, ytm-app > *');"
                        + "      var vEl=document.querySelector('video');"
                        + "      for(var f=0;f<allFixed.length;f++){"
                        + "        var fe=allFixed[f];"
                        + "        if(!fe||(vEl&&fe.contains(vEl)))continue;"
                        + "        try{"
                        + "          var cs=getComputedStyle(fe);"
                        + "          var frc=fe.getBoundingClientRect();"
                        + "          if(cs.position==='fixed'&&frc.width>=window.innerWidth*0.8&&frc.height>=window.innerHeight*0.8){kokerHideEl(fe);}"
                        + "        }catch(e){}"
                        + "      }"
                        + "      var savedTop=0;"
                        + "      try{savedTop=parseInt(document.body.style.top||'0',10)||0;}catch(e){}"
                        + "      var roots=[document.documentElement,document.body,document.querySelector('ytm-app'),document.getElementById('app')];"
                        + "      for(var r=0;r<roots.length;r++){"
                        + "        var rt=roots[r]; if(!rt)continue;"
                        + "        try{rt.removeAttribute('inert');rt.removeAttribute('aria-hidden');rt.removeAttribute('no-scroll');rt.removeAttribute('modal-open');rt.removeAttribute('lock-scroll');rt.removeAttribute('is-modal-open');}catch(e){}"
                        + "        try{"
                        + "          var cls=Array.prototype.slice.call(rt.classList||[]);"
                        + "          for(var c=0;c<cls.length;c++){"
                        + "            var cn=cls[c].toLowerCase();"
                        + "            if(cn.indexOf('no-scroll')>=0||cn.indexOf('noscroll')>=0||cn.indexOf('scroll-lock')>=0||cn.indexOf('lock-scroll')>=0||cn.indexOf('modal')>=0||cn.indexOf('sheet-open')>=0){rt.classList.remove(cls[c]);}"
                        + "          }"
                        + "        }catch(e){}"
                        + "        try{"
                        + "          rt.style.removeProperty('position');"
                        + "          rt.style.removeProperty('top');"
                        + "          rt.style.removeProperty('height');"
                        + "          rt.style.removeProperty('pointer-events');"
                        + "          rt.style.setProperty('overflow-y','auto','important');"
                        + "          rt.style.setProperty('touch-action','auto','important');"
                        + "        }catch(e){}"
                        + "      }"
                        + "      if(savedTop<0){try{window.scrollTo(0,-savedTop);}catch(e){}}"
                        + "      if(location.hash&&location.hash.indexOf('bottom-sheet')>=0){"
                        + "        try{history.replaceState(null,'',location.pathname+location.search);}catch(e){}"
                        + "      }"
                        + "    }catch(e){}"
                        + "  };"
                        + "  var saveHandler=function(ev){"
                        + "    try{"
                        + "      var path=ev.composedPath?ev.composedPath():[];"
                        + "      var rawT=(path&&path.length)?path[0]:ev.target;"
                        + "      var t=rawT&&rawT.closest?rawT.closest('[role=menuitem],yt-list-item-view-model,ytm-menu-service-item-renderer,ytm-menu-navigation-item-renderer,ytm-menu-item,button'):null;"
                        + "      if(!t)return;"
                        + "      var txt=(t.innerText||t.textContent||t.getAttribute('aria-label')||'').trim().toLowerCase();"
                        + "      if(txt.indexOf('more action')>=0||txt.indexOf('action menu')>=0||txt==='more options'){"
                        + "        kokerUnhideSheets();"
                        + "        return;"
                        + "      }"
                        + "      if(txt==='save'||txt==='save to playlist'||txt==='save to watch later'){"
                        + "        ev.preventDefault();ev.stopPropagation();ev.stopImmediatePropagation();"
                        + "        var now=Date.now();"
                        + "        if(now-(window.__kokerSaveAt||0)<600)return;"
                        + "        window.__kokerSaveAt=now;"
                        + "        window.__kokerLastSaveSheet=kokerFindSheetRoot(t,path);"
                        + "        window.__kokerForceClearSheet();"
                        + "        setTimeout(window.__kokerForceClearSheet,160);"
                        + "        if(window.KokerYT&&KokerYT.requestSave)KokerYT.requestSave(__kokerTok);"
                        + "      }"
                        + "    }catch(e){}"
                        + "  };"
                        + "  document.addEventListener('touchend',saveHandler,true);"
                        + "  document.addEventListener('click',saveHandler,true);"
                        + "}"
                        + "if(!document.__kokerNavBound){"
                        + "  document.__kokerNavBound=true;"
                        + "  document.addEventListener('yt-navigate-finish',function(){"
                        + "    window.__kokerUnmuteUntil=Date.now()+6000;"
                        + "    window.__kokerAutoUntil=Date.now()+6500;"
                        + "    window.__kokerEndLock=false;"
                        + "    setTimeout(function(){ tries=0; hook(); forceUnmute(document.querySelector('video')); },200);"
                        + "  });"
                        + "}"
                        + "if(!window.__kokerEndWatch){"
                        + "  window.__kokerEndWatch=setInterval(function(){"
                        + "    var v=document.querySelector('video');"
                        + "    if(v&&!v.__kokerBound)hook();"
                        + "    if(!v)return;"
                        + "    if(kokerIsAd())return;"
                        + "    if(!v.paused&&!v.ended&&v.currentTime>0.3){"
                        + "      window.__kokerSawPlay=true;"
                        + "      window.__kokerWantAuto=false;"
                        + "    }"
                        + "    if(!window.__kokerSawPlay)return;"
                        + "    if(Date.now()<(window.__kokerArmAt||0))return;"
                        + "    if(kokerNearEnd(v))kokerGoNext();"
                        + "  },800);"
                        + "}"
                        + "hook();"
                        + "})();", null);
    }

    public void onHostBackgrounded() {
        hostBackgrounded = true;
        if (shouldKeepBackgroundPlaybackAlive()) {
            armBackgroundTransitionGuard();
        }
    }

    public void onHostForegrounded() {
        hostBackgrounded = false;
        bgGuardUntilMs = 0L;
        bgAutoResumeCount = 0;
    }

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
        trackLoadGen++;
        stoppedOrReset = true;
        userPaused = true;
        bgGuardUntilMs = 0L;
        transitionGuardUntilMs = 0L;
        cancelAutoAdvanceWatchdog();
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
            if (webView != null) {
                webView.stopLoading();
                loadWebUrl("about:blank");
            }
        } catch (Throwable ignored) {}
        if (listener != null) listener.onPlaybackStateChanged(false);
        if (webView != null) webView.syncRealWindowVisibility();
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
        } else if (currentPlaylistId == null || currentPlaylistId.isEmpty()) {
            // Leaving full web with nothing queued. A playlist id and no video id stays put,
            // because stopAndReset would clear that playlist id.
            stopAndReset();
        }
    }

    public void loadTrack(String videoId, String playlistId, boolean autoplay) {
        trackLoadGen++;
        if (webView == null) return;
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
            armTransitionGuard();
            if (hostBackgrounded) armBackgroundTransitionGuard();
            webView.wakeWindowVisibilityForPlayback();
        } else {
            cancelAutoAdvanceWatchdog();
        }

        boolean useWatchPage = fullWebMode || videoOnly;
        if (useWatchPage) {
            if (!fullWebMode) usingWebFallback = true;
            String url = watchUrl(safeVid, currentPlaylistId, videoOnly);
            if (autoplay && !url.isEmpty() && !url.contains("autoplay=")) url += "&autoplay=1";
            isPlaying = autoplay;
            loadWebUrl(url);
            if (listener != null) listener.onPlaybackStateChanged(isPlaying);
            if (autoplay) scheduleAutoAdvanceWatchdog(safeVid, 1, false);
            return;
        }

        usingWebFallback = false;
        if (iframeLoaded && playerReady) {
            String js = autoplay
                    ? ("if(window.kokerLoad) kokerLoad('" + sanitize(videoId) + "', true);")
                    : ("if(window.kokerLoad) kokerLoad('" + sanitize(videoId) + "', false);");
            webView.evaluateJavascript(js, null);
            if (autoplay) scheduleAutoAdvanceWatchdog(safeVid, 1, true);
        } else if (iframeLoaded) {
            pendingVideoId = videoId;
            pendingAutoplay = autoplay;
        } else {
            initialIframeVideoId = videoId;
            pendingVideoId = null;
            pendingAutoplay = autoplay;
            loadIframeShell(videoId, autoplay);
            if (autoplay) scheduleAutoAdvanceWatchdog(safeVid, 1, true);
        }
    }

    public void play() {
        stoppedOrReset = false;
        userPaused = false;
        pausedByFocusLoss = false;
        wantAutoplay = true;
        if (!requestPlaybackAudioFocus()) {
            KokerStatus.showLong(getContext(), "Audio focus is unavailable; playback could not start.");
            return;
        }
        isPlaying = true;
        if (webView == null) return;
        webView.wakeWindowVisibilityForPlayback();
        if (fullWebMode || usingWebFallback) {
            webView.evaluateJavascript(
                    "(function(){window.__kokerUserPaused=false;var v=document.querySelector('video');if(v){v.muted=false;v.volume=1;var p=v.play();if(p&&p.catch)p.catch(function(){});}"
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
        trackLoadGen++;
        userPaused = true;
        wantAutoplay = false;
        pendingAutoplay = false;
        pausedByFocusLoss = false;
        lastWebTouchMs = 0L;
        bgGuardUntilMs = 0L;
        transitionGuardUntilMs = 0L;
        cancelAutoAdvanceWatchdog();
        pauseInternal();
        abandonPlaybackAudioFocus();
        if (webView != null) webView.syncRealWindowVisibility();
    }

    /** Pauses the actual player without giving up audio focus, so a transient loss can be resumed. */
    private void pauseInternal() {
        if (webView == null) {
            isPlaying = false;
            if (listener != null) listener.onPlaybackStateChanged(false);
            return;
        }
        webView.evaluateJavascript(
                "(function(){"
                        + "window.__kokerWantAuto=false;"
                        + "window.__kokerAutoUntil=0;"
                        + "window.__kokerUserPaused=true;"
                        + "if(typeof wantAuto!=='undefined') wantAuto=false;"
                        + "try{var mp=document.getElementById('movie_player');if(mp&&typeof mp.pauseVideo==='function')mp.pauseVideo();}catch(e){}"
                        + "try{var vs=document.querySelectorAll('video');for(var i=0;i<vs.length;i++){try{vs[i].pause();}catch(e){}}}catch(e){}"
                        + "try{if(window.kokerPause)window.kokerPause();}catch(e){}"
                        + "})();", null);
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
                            mainHandler.post(() -> {
                                if (webView != null) webView.evaluateJavascript(
                                        "var v=document.querySelector('video');if(v)v.volume=0.2;", null);
                            });
                        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
                            mainHandler.post(() -> {
                                if (webView != null) webView.evaluateJavascript(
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
        if (webView == null) return;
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
        bgGuardUntilMs = 0L;
        transitionGuardUntilMs = 0L;
        cancelAutoAdvanceWatchdog();
        abandonPlaybackAudioFocus();
        pausedByFocusLoss = false;
        isPlaying = false;
        listener = null;
        mainHandler.removeCallbacksAndMessages(null);
        try {
            if (webView == null) return;
            webView.syncRealWindowVisibility();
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
        if (webView == null) return;
        iframeLoaded = true;
        playerReady = false;
        String safeVid = sanitize(initialVideoId);
        String html = "<!DOCTYPE html><html><head>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1,maximum-scale=1'/>"
                + "<style>html,body,#player{margin:0;padding:0;width:100%;height:100%;background:#05060A;overflow:hidden;}</style>"
                + "<script>" + BACKGROUND_PLAY_GUARD_JS + "</script>"
                + "</head><body><div id='player'></div>"
                + "<script src='https://www.youtube.com/iframe_api'></script>"
                + "<script>"
                + "var __kokerTok=(window===window.top)?'" + bridgeToken + "':'';"
                + "var player=null; var wantAuto=" + (autoplay ? "true" : "false") + "; window.__kokerIframeSawPlay=false;"
                + "function onYouTubeIframeAPIReady(){"
                + "  player=new YT.Player('player',{"
                + "    width:'100%',height:'100%',videoId:'" + safeVid + "',"
                + "    playerVars:{playsinline:1,autoplay:" + (autoplay ? 1 : 0) + ",rel:0,modestbranding:1,origin:'https://www.youtube.com'},"
                + "    events:{"
                + "      onReady:function(e){ try{e.target.unMute();e.target.setVolume(100);e.target.setPlaybackRate(" + playbackSpeed + ");}catch(err){} if(window.KokerYT) KokerYT.onReady(__kokerTok); if(wantAuto){try{e.target.playVideo();}catch(err){}} },"
                + "      onStateChange:function(e){"
                + "        if(e.data===1){ window.__kokerIframeSawPlay=true; try{e.target.unMute();e.target.setVolume(100);e.target.setPlaybackRate(" + playbackSpeed + ");}catch(err){} }"
                + "        else if(e.data===0){ window.__kokerIframeSawPlay=false; }"
                + "        else if(e.data===5 && wantAuto){ try{e.target.unMute();e.target.setVolume(100);e.target.playVideo();}catch(err){} }"
                + "        if(window.KokerYT) KokerYT.onState(e.data,__kokerTok);"
                + "      },"
                + "      onError:function(e){ if(window.KokerYT) KokerYT.onError(e.data,__kokerTok); }"
                + "    }"
                + "  });"
                + "}"
                + "setInterval(function(){"
                + "  if(!player||!window.__kokerIframeSawPlay)return;"
                + "  try{"
                + "    var st=player.getPlayerState?player.getPlayerState():-1;"
                + "    var dur=player.getDuration?player.getDuration():0;"
                + "    var cur=player.getCurrentTime?player.getCurrentTime():0;"
                + "    if(st===0||(dur>3&&cur>1&&(dur-cur)<0.5&&st!==3)){"
                + "      window.__kokerIframeSawPlay=false;"
                + "      if(window.KokerYT)KokerYT.onState(0,__kokerTok);"
                + "    }"
                + "  }catch(e){}"
                + "},1000);"
                + "window.kokerLoad=function(vid,auto){ wantAuto=!!auto; window.__kokerIframeSawPlay=false; if(!player) return; try{player.unMute();player.setVolume(100);}catch(e){} if(auto){ player.loadVideoById(vid); try{player.playVideo();}catch(e){} setTimeout(function(){ if(!wantAuto||!player||!player.getPlayerState)return; var s=player.getPlayerState(); if(s===-1||s===2||s===5){ try{player.unMute();player.setVolume(100);player.playVideo();}catch(e){} } },1000); } else player.cueVideoById(vid); };"
                + "window.kokerPlay=function(){ wantAuto=true; if(player){ try{player.unMute();player.setVolume(100);}catch(e){} player.playVideo(); } };"
                + "window.kokerPause=function(){ wantAuto=false; if(player) player.pauseVideo(); };"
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

    private static String stripUrlFragment(String url) {
        if (url == null) return "";
        int hash = url.indexOf('#');
        return hash >= 0 ? url.substring(0, hash) : url;
    }

    public interface LiveTrackCallback {
        void onTrack(String videoId, String title, String channel);
    }

    public void dismissYouTubeBottomSheet() {
        if (webView == null || !(fullWebMode || usingWebFallback)) return;
        webView.evaluateJavascript(
                "(function(){"
                        + "if(window.__kokerForceClearSheet){window.__kokerForceClearSheet();return;}"
                        + "if(window.__kokerCloseSheet){window.__kokerCloseSheet();return;}"
                        + "try{"
                        + "  var backs=document.querySelectorAll('c3-overlay,[aria-label=\"Close\"],[aria-label=\"close\"],.bottom-sheet-overlay,.scrim');"
                        + "  for(var i=0;i<backs.length;i++){try{backs[i].click();}catch(e){}}"
                        + "  if(location.hash&&location.hash.indexOf('bottom-sheet')>=0){try{history.back();}catch(e){}}"
                        + "}catch(e){}"
                        + "})();", null);
    }

    /** Queries the WebView for the currently loaded video's id/title/channel, falling back to currentVideoId. */
    public void queryLiveTrack(final LiveTrackCallback cb) {
        if (cb == null) return;
        final String fallbackId = currentVideoId != null ? currentVideoId : "";
        if (webView == null || !(fullWebMode || usingWebFallback)) {
            cb.onTrack(fallbackId, "", "");
            return;
        }
        String js = "(function(){"
                + "var id='',title='',author='';"
                + "try{var mp=document.getElementById('movie_player');if(mp&&mp.getVideoData){var d=mp.getVideoData();if(d){id=d.video_id||'';title=d.title||'';author=d.author||'';}}}catch(e){}"
                + "if(!id){try{var m=location.href.match(/[?&]v=([A-Za-z0-9_-]{6,})/);if(m)id=m[1];}catch(e){}}"
                + "if(!title){try{title=(document.title||'').replace(/\\s*-\\s*YouTube\\s*$/i,'');}catch(e){}}"
                + "return JSON.stringify({id:String(id||''),title:String(title||''),author:String(author||'')});"
                + "})();";
        try {
            webView.evaluateJavascript(js, raw -> {
                String vid = fallbackId;
                String title = "";
                String author = "";
                if (raw != null && !raw.isEmpty() && !"null".equals(raw)) {
                    try {
                        String unwrapped = new org.json.JSONTokener(raw).nextValue().toString();
                        org.json.JSONObject obj = new org.json.JSONObject(unwrapped);
                        String jId = sanitize(obj.optString("id", ""));
                        if (!jId.isEmpty()) vid = jId;
                        title = obj.optString("title", "").trim();
                        author = obj.optString("author", "").trim();
                    } catch (Throwable ignored) {}
                }
                cb.onTrack(vid, title, author);
            });
        } catch (Throwable ignored) {
            cb.onTrack(fallbackId, "", "");
        }
    }

    private static String revealJs(boolean videoOnly) {
        // Video-only hides comments only (watchUrl already omits &list= so no inline playlist
        // drawer renders). Never hide engagement or playlist-picker panels so YouTube's
        // Save-to-playlist sheet stays interactive.
        String hidePlaylist = videoOnly
                ? "  var css=document.getElementById('koker-video-only');"
                    + "  if(!css){css=document.createElement('style');css.id='koker-video-only';"
                    + "(document.head||document.documentElement).appendChild(css);}"
                    + "  css.textContent='"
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
        if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        // Media streams must never be blocked, even when the path looks like tracking.
        if ("googlevideo.com".equals(h) || h.endsWith(".googlevideo.com")) return false;
        if (isAdHost(h)) return true;
        String path = uri.getPath();
        String p = path == null ? "" : path.toLowerCase(java.util.Locale.US);
        return p.contains("/pagead/") || p.contains("/api/stats/ads") || p.contains("/get_midroll");
    }

    private static boolean isAdHost(String h) {
        return hostIs(h, "doubleclick.net")
                || hostIs(h, "googlesyndication.com")
                || hostIs(h, "googleadservices.com")
                || hostIs(h, "adservice.google.com")
                || hostIs(h, "adservice.google")
                || hostIs(h, "google-analytics.com");
    }

    private static boolean hostIs(String host, String domain) {
        return domain.equals(host) || host.endsWith("." + domain);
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
        if (webView != null) webView.loadUrl(url);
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

    /** Token plus a YouTube document host. Subframes that lack the token do nothing. */
    private boolean bridgeCallOk(String token) {
        return token != null && bridgeToken != null && token.equals(bridgeToken)
                && bridgeFromYouTubeDocument();
    }

    /**
     * Hand a main-frame link to another app. An {@code intent:} URI becomes a fresh
     * {@code ACTION_VIEW} of its http(s) data, or of {@code browser_fallback_url} when that
     * is http(s). The original action, extras, component, selector, package and grant flags
     * are not forwarded.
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
                android.content.Intent parsed = android.content.Intent.parseUri(
                        uri.toString(), android.content.Intent.URI_INTENT_SCHEME);
                if (parsed == null) return;
                android.net.Uri target = isHttpUri(parsed.getData()) ? parsed.getData() : null;
                if (target == null) {
                    String fallback = parsed.getStringExtra("browser_fallback_url");
                    if (fallback != null && isHttpUri(android.net.Uri.parse(fallback))) {
                        target = android.net.Uri.parse(fallback);
                    }
                }
                if (target == null) return;
                ext = new android.content.Intent(android.content.Intent.ACTION_VIEW, target);
            } else {
                ext = new android.content.Intent(android.content.Intent.ACTION_VIEW, uri);
            }
            ext.setFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(ext);
        } catch (Throwable t) {
            KokerLog.w("KokerYouTube", "external launch failed", t);
        }
    }

    private static boolean isHttpUri(android.net.Uri uri) {
        if (uri == null || uri.getScheme() == null) return false;
        String s = uri.getScheme().toLowerCase(java.util.Locale.US);
        return "http".equals(s) || "https".equals(s);
    }

    private class JsBridge {
        @JavascriptInterface
        public void onReady() {
        }

        @JavascriptInterface
        public void onReady(String token) {
            if (!bridgeCallOk(token)) return;
            mainHandler.post(() -> {
                playerReady = true;
                if (userPaused || stoppedOrReset || destroyed) {
                    pauseInternal();
                    return;
                }
                String pending = pendingVideoId;
                pendingVideoId = null;
                if (pending != null && !pending.equals(initialIframeVideoId)) {
                    loadTrack(pending, currentPlaylistId, pendingAutoplay);
                }
            });
        }

        @JavascriptInterface
        public String nextTrackId() {
            return "";
        }

        @JavascriptInterface
        public String nextTrackId(String token) {
            if (!bridgeCallOk(token)) return "";
            long now = SystemClock.elapsedRealtime();
            if (now - lastAdvanceRequestedMs < 1500L) return "";
            Listener l = listener;
            if (l == null) return "";
            String id = l.nextTrackIdForAutoplay();
            if (id == null || id.isEmpty()) {
                mainHandler.post(() -> {
                    if (SystemClock.elapsedRealtime() - lastAdvanceRequestedMs < 1800L) return;
                    cancelAutoAdvanceWatchdog();
                    isPlaying = false;
                    abandonPlaybackAudioFocus();
                    if (listener != null) listener.onPlaybackStateChanged(false);
                });
                return "";
            }
            final String safeId = sanitize(id);
            if (safeId.isEmpty()) return "";
            lastAdvanceRequestedMs = now;
            final int gen = trackLoadGen;
            // This runs on the WebView bridge thread; the player fields are owned by the
            // main thread (and read by the UI), so publish them there.
            mainHandler.post(() -> {
                if (gen != trackLoadGen || destroyed || stoppedOrReset) return;
                currentVideoId = safeId;
                userPaused = false;
                pausedByFocusLoss = false;
                wantAutoplay = true;
                if (!requestPlaybackAudioFocus()) {
                    isPlaying = false;
                    if (listener != null) listener.onPlaybackStateChanged(false);
                    return;
                }
                isPlaying = true;
                armTransitionGuard();
                if (hostBackgrounded) armBackgroundTransitionGuard();
                if (webView != null) webView.wakeWindowVisibilityForPlayback();
                if (listener != null) listener.onPlaybackStateChanged(true);
                scheduleAutoAdvanceWatchdog(safeId, 1, true);
            });
            return safeId;
        }

        /** Same-page player API missed. Load the watch page the way Next does. */
        @JavascriptInterface
        public void requestSave() {
        }

        @JavascriptInterface
        public void requestSave(String token) {
            if (!bridgeCallOk(token)) return;
            mainHandler.post(() -> { if (listener != null) listener.onSaveRequested(); });
        }

        @JavascriptInterface
        public void openCurrentWatch() {
        }

        @JavascriptInterface
        public void openCurrentWatch(String token) {
            if (!bridgeCallOk(token)) return;
            mainHandler.post(() -> openCurrentWatchInternal(false));
        }

        @JavascriptInterface
        public void onState(int state) {
        }

        @JavascriptInterface
        public void onState(int state, String token) {
            if (!bridgeCallOk(token)) return;
            mainHandler.post(() -> {
                boolean recentWebTouch = (SystemClock.elapsedRealtime() - lastWebTouchMs) < 2500L;
                if (state == 1) {
                    if (stoppedOrReset || destroyed) {
                        pauseInternal();
                        abandonPlaybackAudioFocus();
                        return;
                    }
                    if (userPaused && !recentWebTouch) {
                        // A stale play event or YouTube auto-resume arrived after the user paused:
                        // enforce the pause instead of letting playback keep running.
                        pauseInternal();
                        abandonPlaybackAudioFocus();
                        if (webView != null) webView.syncRealWindowVisibility();
                        return;
                    }
                    if (!requestPlaybackAudioFocus()) {
                        pauseInternal();
                        KokerStatus.showLong(getContext(), "Audio focus is unavailable; playback was paused.");
                        return;
                    }
                    userPaused = false;
                    wantAutoplay = true;
                    isPlaying = true;
                    transitionGuardUntilMs = 0L;
                    transitionAutoResumeCount = 0;
                    if (webView != null) webView.wakeWindowVisibilityForPlayback();
                    if (listener != null) listener.onPlaybackStateChanged(true);
                } else if (state == 2) {
                    if (recentWebTouch) {
                        userPaused = true;
                        wantAutoplay = false;
                        bgGuardUntilMs = 0L;
                        transitionGuardUntilMs = 0L;
                        cancelAutoAdvanceWatchdog();
                    }
                    // When the user presses Back, switches apps, or auto-advances in the background,
                    // Chromium/YouTube can emit a transient pause even though Kokerqualizer still holds
                    // audio focus and the user did not pause. Resume within the transition window, while
                    // leaving steady-state headset/steering-wheel media pause buttons intact.
                    boolean spuriousBgPause = hostBackgrounded
                            && SystemClock.elapsedRealtime() < bgGuardUntilMs
                            && !destroyed && !stoppedOrReset && !userPaused && !pausedByFocusLoss
                            && playbackFocusHeld && bgAutoResumeCount < 2;
                    boolean spuriousTransitionPause = !spuriousBgPause
                            && SystemClock.elapsedRealtime() < transitionGuardUntilMs
                            && !destroyed && !stoppedOrReset && !userPaused && !pausedByFocusLoss
                            && playbackFocusHeld && transitionAutoResumeCount < 2;
                    if (spuriousBgPause || spuriousTransitionPause) {
                        if (spuriousBgPause) bgAutoResumeCount++;
                        else transitionAutoResumeCount++;
                        mainHandler.postDelayed(() -> {
                            if (!destroyed && !stoppedOrReset && !userPaused
                                    && !pausedByFocusLoss && playbackFocusHeld) {
                                play();
                            }
                        }, 150);
                        return;
                    }
                    isPlaying = false;
                    // A transient-focus pause must keep the focus request so GAIN can resume us.
                    if (!pausedByFocusLoss) {
                        abandonPlaybackAudioFocus();
                        if (webView != null) webView.syncRealWindowVisibility();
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
                }
            });
        }

        @JavascriptInterface
        public void onError(int code) {
        }

        @JavascriptInterface
        public void onError(int code, String token) {
            if (!bridgeCallOk(token)) return;
            mainHandler.post(() -> {
                if ((code == 101 || code == 150 || code == 153) && currentVideoId != null) {
                    String url = watchUrl(currentVideoId, currentPlaylistId, videoOnly);
                    if (url.isEmpty()) return;
                    boolean start = wantAutoplay && !userPaused && requestPlaybackAudioFocus();
                    usingWebFallback = true;
                    iframeLoaded = false;
                    playerReady = false;
                    isPlaying = start;
                    if (start) {
                        if (!url.contains("autoplay=")) url += "&autoplay=1";
                        armTransitionGuard();
                        if (hostBackgrounded) armBackgroundTransitionGuard();
                        if (webView != null) webView.wakeWindowVisibilityForPlayback();
                    }
                    loadWebUrl(url);
                    if (start) {
                        scheduleAutoAdvanceWatchdog(currentVideoId, 1, false);
                    }
                    if (listener != null) {
                        listener.onPlaybackStateChanged(start);
                        listener.onFallbackToFullWeb(
                                getContext().getString(R.string.status_youtube_fallback_full_web));
                    }
                } else if (code == 2 || code == 5 || code == 100) {
                    // Best-effort: for transient player errors, try to advance to the next track
                    // instead of leaving playback stuck. The controller also guards duplicates.
                    if (listener != null) listener.onTrackUnavailable(code);
                }
            });
        }
    }
}
