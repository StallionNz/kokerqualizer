package com.buddyapps.kokerqualizer;

import android.Manifest;
import android.app.Activity;
import android.app.AppOpsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.UriPermission;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;

import android.view.View;
import android.view.ViewGroup;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity implements DrawerPanels.Host {
    private EqStore store;
    private YouTubeStore ytStore;
    private EqEngine engine;
    private SoundTestEngine soundTestEngine;
    private MicMeasurementSession measurementSession;
    private Boolean measurementRestoreEqEnabled;

    private MainYouTubeController ytCtrl;
    private MainKnobRackController knobRackCtrl;
    private ParametricEqController peqCtrl;
    private DeckQuickBarsController quickBarsCtrl;
    private MainNavigationController navCtrl;
    private MainBottomBarController bottomBarCtrl;
    private MainPermissionController permCtrl;
    private MainBackupController backupCtrl;
    private final MainUndoController undoCtrl = new MainUndoController();

    private static final int REQ_LOCAL_FOLDER = 4105;

    private FrameLayout rootFrame;
    private LinearLayout deckBody;
    private View ytCardView;
    private LocalMusicPanel.DeckCard localDeckCard;
    private View localDeckCardView;
    private View presetBannerView;
    private View presetStripView;
    private View tiltCardView;
    private View eqDeckCardView;
    private View peqCardView;
    private boolean appliedEqOnTop = false;
    private String lastActivePresetId;

    private final LocalMusicPlayer.Listener localPlayerListener = () -> {
        if (isFinishing() || isDestroyed()) return;
        EqStore.Settings s = store.getSettings();
        EqStore.EqPreset p = store.getActivePreset();
        int accent = UiStyle.resolveAccent(s, p);
        if (localDeckCard != null) localDeckCard.sync(s, accent);
        if (navCtrl != null && navCtrl.getOpenSubPanel() == MainNavigationController.PANEL_LOCAL) {
            if (isLocalPanelInteractive()) {
                LocalMusicPanel.refreshActivePanelIfPresent(rootFrame, MainActivity.this);
            } else {
                navCtrl.renderOpenSubPanel();
            }
        }
    };

    private MainTiltController tiltCtrl;
    private OnBackInvokedCallback backCallback;
    private boolean backCallbackRegistered = false;
    private MainHeaderController headerCtrl;
    private MainVisualizerController vizCtrl;

    private MainPresetBarController presetBarCtrl;

    private MainEqDeckController deckCtrl;
    private MainMorphPadController morphCtrl;
    private WaveGestureController waveCtrl;
    private ShakeGestureController shakeCtrl;

    private long lastLockToastMs = 0;

    private final Handler stateRefreshHandler = new Handler(Looper.getMainLooper());
    private final Runnable stateRefreshTask = () -> {
        stateRefreshPending = false;
        if (isFinishing() || isDestroyed()) return;
        if (undoCtrl.isDragging()) {
            updateStatusBadge(engine.getStatusText(), engine.isEngineActive());
            vizCtrl.refreshTelemetry();
        } else {
            // Avoid tearing down interactive sub-panels during passive broadcasts
            boolean rebuildSub = (navCtrl.getOpenSubPanel() == MainNavigationController.PANEL_HEALTH);
            refreshAllUi(true, rebuildSub);
        }
    };
    private boolean stateRefreshPending = false;
    private boolean playAudioWatcherRegistered = false;
    private boolean lastPlayAudioBlocked = false;

    private final Runnable playAudioCheckTask = () -> {
        if (isFinishing() || isDestroyed()) return;
        boolean nowBlocked = RoutingAndSettingsPanels.isPlayAudioBlocked(this);
        boolean changed = (nowBlocked != lastPlayAudioBlocked);
        if (!lastPlayAudioBlocked && nowBlocked) {
            KokerLog.w("PlayAudioOp", "Android switched android:play_audio to blocked while active");
            KokerStatus.showLong(this, R.string.status_play_audio_blocked);
        }
        lastPlayAudioBlocked = nowBlocked;
        if (changed && navCtrl != null
                && navCtrl.getOpenSubPanel() == MainNavigationController.PANEL_HEALTH) {
            navCtrl.renderOpenSubPanel();
        }
    };

    // Stored in a final field so stopWatchingMode matches the exact instance on D8/--release 8.
    private final AppOpsManager.OnOpChangedListener playAudioOpListener = (op, packageName) -> {
        if (packageName != null && !packageName.isEmpty() && !getPackageName().equals(packageName)) {
            return;
        }
        stateRefreshHandler.removeCallbacks(playAudioCheckTask);
        stateRefreshHandler.post(playAudioCheckTask);
    };

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (isFinishing() || isDestroyed()) return;
            if (undoCtrl.isDragging()) {
                updateStatusBadge(engine.getStatusText(), engine.isEngineActive());
                vizCtrl.refreshTelemetry();
                return;
            }
            // EQ broadcasts fire on every volume tick / BT event; coalesce them so a
            // burst cannot rebuild every chip and seekbar on the UI thread.
            if (!stateRefreshPending) {
                stateRefreshPending = true;
                stateRefreshHandler.postDelayed(stateRefreshTask, 180);
            }
        }
    };

    private final BroadcastReceiver shutdownReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            soundTestEngine.clearCallbacks();
            soundTestEngine.stop();
            LocalMusicPlayer.get(MainActivity.this).stopAndRelease();
            if (ytCtrl != null) ytCtrl.stopAndReset();
            finishAndRemoveTask();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = EqStore.get(this);
        UiStyle.applyTheme(store.getSettings().appTheme);
        ytStore = YouTubeStore.get(this);
        engine = EqEngine.get(this);
        soundTestEngine = new SoundTestEngine(this);
        measurementSession = new MicMeasurementSession(this);

        initControllers();
        initWaveGesture();

        applySystemBarColors(UiStyle.BG_AMOLED, UiStyle.SURFACE_CARD);

        buildRootLayout();
        setContentView(rootFrame);

        UiStyle.applyEdgeToEdgeInsets(rootFrame, headerCtrl.getView(), UiStyle.dp(this, 10), bottomBarCtrl.getBar(), UiStyle.dp(this, 10));
        navCtrl.applyInsets();

        permCtrl.askNotificationPermissionOnStartup();

        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = this::handleBackAction;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
            backCallbackRegistered = true;
        }

        IntentFilter sf = new IntentFilter(EqService.ACTION_APP_SHUTDOWN);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(shutdownReceiver, sf, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(shutdownReceiver, sf);
        }

        EqService.startOrRefresh(this);
        refreshAllUi(false);
        ytCtrl.initializePlaybackAndBridge();
    }

    private void initWaveGesture() {
        waveCtrl = new WaveGestureController(this);
        waveCtrl.setListener(new WaveGestureController.Listener() {
            @Override
            public void onWaveNext() {
                runOnUiThread(() -> handleWaveGesture(true));
            }

            @Override
            public void onWavePrevious() {
                runOnUiThread(() -> handleWaveGesture(false));
            }

            @Override
            public void onWaveHoldPlayPause() {
                runOnUiThread(MainActivity.this::handleWaveHoldPlayPause);
            }
        });
        shakeCtrl = new ShakeGestureController(this);
        shakeCtrl.setListener(() -> runOnUiThread(this::handleShakeSkip));
    }

    private void syncWaveGesture() {
        EqStore.Settings s = store.getSettingsSnapshot();
        if (waveCtrl != null) {
            waveCtrl.setSkipEnabled(s.waveGestureEnabled);
            waveCtrl.setHoldEnabled(s.waveHoldPlayPause);
            if ((s.waveGestureEnabled || s.waveHoldPlayPause) && waveCtrl.isAvailable()) {
                waveCtrl.start();
            } else {
                waveCtrl.stop();
            }
        }
        if (shakeCtrl != null) {
            if (s.shakeSkipEnabled && shakeCtrl.isAvailable()) {
                shakeCtrl.start();
            } else {
                shakeCtrl.stop();
            }
        }
    }

    private boolean preferLocalPlayer() {
        LocalMusicPlayer local = LocalMusicPlayer.get(this);
        if (!local.hasActiveTrack()) return false;
        if (local.isPlaying()) return true;
        return ytCtrl == null || !ytCtrl.isPlayerViewActive();
    }

    private void handleWaveGesture(boolean next) {
        if (isFinishing() || isDestroyed()) return;
        EqStore.Settings s = store.getSettingsSnapshot();
        if (!s.waveGestureEnabled) return;

        boolean handled = false;
        if (preferLocalPlayer()) {
            LocalMusicPlayer local = LocalMusicPlayer.get(this);
            if (next) local.skipNext(); else local.skipPrev();
            handled = true;
        } else if (ytCtrl != null && ytCtrl.isPlayerViewActive()) {
            try {
                handled = ytCtrl.stepTrack(next ? 1 : -1);
            } catch (Throwable ignored) {
                handled = false;
            }
        }
        if (!handled) {
            if (next) KokerMediaListenerService.skipNext(this);
            else KokerMediaListenerService.skipPrev(this);
        }
        KokerStatus.show(this, next ? "👋 Wave: next track" : "👋👋 Wave: previous track");
    }

    private void handleWaveHoldPlayPause() {
        if (isFinishing() || isDestroyed()) return;
        EqStore.Settings s = store.getSettingsSnapshot();
        if (!s.waveHoldPlayPause) return;
        boolean handled = false;
        if (preferLocalPlayer()) {
            LocalMusicPlayer.get(this).togglePlayPause();
            handled = true;
        } else if (ytCtrl != null && ytCtrl.isPlayerViewActive()) {
            try {
                handled = ytCtrl.togglePlayPause();
            } catch (Throwable ignored) {
                handled = false;
            }
        }
        if (!handled) {
            KokerMediaListenerService.playPause(this);
        }
        KokerStatus.show(this, "✋ Wave hold: Play / Pause");
    }

    private void handleShakeSkip() {
        if (isFinishing() || isDestroyed()) return;
        EqStore.Settings s = store.getSettingsSnapshot();
        if (!s.shakeSkipEnabled) return;
        boolean handled = false;
        if (preferLocalPlayer()) {
            LocalMusicPlayer.get(this).skipNext();
            handled = true;
        } else if (ytCtrl != null && ytCtrl.isPlayerViewActive()) {
            try {
                handled = ytCtrl.stepTrack(1);
            } catch (Throwable ignored) {
                handled = false;
            }
        }
        if (!handled) {
            KokerMediaListenerService.skipNext(this);
        }
        KokerStatus.show(this, "📳 Shake: next track");
    }

    private void initControllers() {
        ytCtrl = new MainYouTubeController(this, store, ytStore, new MainYouTubeController.Host() {
            @Override public void openYouTubePanel() { navCtrl.openPanel(MainNavigationController.PANEL_YOUTUBE); }
            @Override public void showSleepTimerDialog() {
                MainDialogsHelper.showSleepTimerDialog(MainActivity.this, () -> ytCtrl.refreshCard());
            }
            @Override public void onRefreshDeckRequested() { refreshAllUi(false); }
            @Override public void onRefreshYouTubeSubPanelIfOpen() {
                if (navCtrl.getOpenSubPanel() == MainNavigationController.PANEL_YOUTUBE) {
                    navCtrl.renderOpenSubPanel();
                }
            }
            @Override public void onStopSoundTest() {
                soundTestEngine.stop();
            }
            @Override public boolean isHostDestroyed() { return isFinishing() || isDestroyed(); }
            @Override public DrawerPanels.Host getDrawerHost() { return MainActivity.this; }
        });

        knobRackCtrl = new MainKnobRackController(this, store, engine, new MainKnobRackController.Host() {
            @Override public void ensureDragSnapshot() {
                exitSlotBIfComparing();
                undoCtrl.beginDrag(store.getActivePreset());
            }
            @Override public void commitDragSnapshot() { undoCtrl.commitDrag(); }
            @Override public void clearDragSnapshot() { undoCtrl.clearDrag(); }
            @Override public void pushUndo(EqStore.EqPreset preset) {
                exitSlotBIfComparing();
                MainActivity.this.pushUndo(preset);
            }
            @Override public void resetMorphPadBase() { MainActivity.this.resetMorphPadBase(); }
            @Override public void refreshTelemetry() { vizCtrl.refreshTelemetry(); }
            @Override public void refreshUndoRedoPills() { MainActivity.this.refreshUndoRedoPills(); }
            @Override public void refreshAllUi(boolean animate) { MainActivity.this.refreshAllUi(animate); }
            @Override public void showLockedToast() { MainActivity.this.showLockedToast(); }
        });

        peqCtrl = new ParametricEqController(this, store, engine, new ParametricEqController.Host() {
            @Override public void ensureDragSnapshot() {
                exitSlotBIfComparing();
                undoCtrl.beginDrag(store.getActivePreset());
            }
            @Override public void commitDragSnapshot() { undoCtrl.commitDrag(); }
            @Override public void pushUndo(EqStore.EqPreset preset) {
                exitSlotBIfComparing();
                MainActivity.this.pushUndo(preset);
            }
            @Override public void refreshTelemetry() { vizCtrl.refreshTelemetry(); }
            @Override public void refreshUndoRedoPills() { MainActivity.this.refreshUndoRedoPills(); }
            @Override public void refreshAllUi(boolean animate) { MainActivity.this.refreshAllUi(animate); }
            @Override public void showLockedToast() { MainActivity.this.showLockedToast(); }
        });

        quickBarsCtrl = new DeckQuickBarsController(this, store, engine, () -> refreshAllUi(false));

        navCtrl = new MainNavigationController(this, this, new MainNavigationController.Callbacks() {
            @Override public void onToggleFloatingBubble() { toggleFloatingBubble(); }
            @Override public void onToggleMorphPad() {
                store.updateSettings(s -> s.morphPadVisible = !s.morphPadVisible);
                store.save();
                resetMorphPadBase();
                refreshAllUi(false);
            }
            @Override public void onShowSleepTimer() {
                MainDialogsHelper.showSleepTimerDialog(MainActivity.this, () -> ytCtrl.refreshCard());
            }
            @Override public void onStopSoundTest() {
                soundTestEngine.clearCallbacks();
                soundTestEngine.stop();
            }
            @Override public void onStopMeasurement() { stopMicMeasurement(); }
            @Override public void onPanelClosed() { refreshAllUi(false); }
        });

        bottomBarCtrl = new MainBottomBarController(this, store, engine, new MainBottomBarController.Host() {
            @Override public void refreshDeck(boolean animate) { refreshAllUi(animate); }
            @Override public void openPresetPanel() { navCtrl.openPanel(MainNavigationController.PANEL_PRESETS); }
        });

        permCtrl = new MainPermissionController(this);

        backupCtrl = new MainBackupController(this, store, new MainBackupController.Host() {
            @Override public void onImportApplied() {
                engine.rebuildIfNeeded(true);
                EqService.startOrRefresh(MainActivity.this);
                refreshAllUi(true);
            }
            @Override public boolean isHostGone() { return isFinishing() || isDestroyed(); }
        });

        headerCtrl = new MainHeaderController(this, new MainHeaderController.Host() {
            @Override public void openDrawer() { navCtrl.openDrawer(); }
            @Override public void toggleBubble() { toggleFloatingBubble(); }
            @Override public void openHealthPanel() {
                navCtrl.openPanel(MainNavigationController.PANEL_HEALTH);
            }
            @Override public void shutdownApp() { EqService.shutdownAppAndMusic(MainActivity.this); }
            @Override public boolean canShowBubble() { return BubbleOverlayManager.canDraw(MainActivity.this); }
        });

        vizCtrl = new MainVisualizerController(this, store, engine, new MainVisualizerController.Host() {
            @Override public void requestAudioPermission() { MainActivity.this.requestAudioPermission(); }
            @Override public void onSpectrumModeChanged() { refreshAllUi(false); }
            @Override public void onAutoTrimApplied() {
                refreshAllUi(true);
                KokerStatus.show(MainActivity.this, R.string.status_auto_trim);
            }
            @Override public void pulseBottomBar(int alpha) { bottomBarCtrl.pulse(alpha); }
            @Override public void tintDeckGlow(int accent, int alpha, float bassEnergy) {
                deckCtrl.tintGlow(accent, alpha, bassEnergy);
            }
            @Override public void resetDeckGlow() { deckCtrl.resetGlow(); }
        });

        morphCtrl = new MainMorphPadController(this, store, engine, undoCtrl,
                new MainMorphPadController.Host() {
            @Override public void onMorphFrame(EqStore.EqPreset p) {
                exitSlotBIfComparing();
                EqStore.Settings s = store.getSettings();
                boolean act = s.eqEnabled && !engine.isAbFlatCompare();
                deckCtrl.setDeckState(p, s, act, false);
                vizCtrl.setEqOverlayCurve(
                        s.bandMode == EqStore.BANDS_15 ? p.bands15 : p.bands10,
                        s.vizEqOverlay);
                knobRackCtrl.setBassAndPunchValues(p.bassBoost, p.punchMbc);
                vizCtrl.refreshTelemetry();
            }
            @Override public void onMorphCommitted() {
                EqStore.EqPreset p = store.getActivePreset();
                if (p != null) {
                    store.addOrUpdatePreset(p);
                    EqService.startOrRefresh(MainActivity.this);
                }
                refreshUndoRedoPills();
                vizCtrl.refreshTelemetry();
            }
            @Override public void showLockedToast() { MainActivity.this.showLockedToast(); }
        });

        deckCtrl = new MainEqDeckController(this, store, engine, undoCtrl,
                new MainEqDeckController.Host() {
            @Override public void refreshAllUi(boolean animate) {
                MainActivity.this.refreshAllUi(animate);
            }
            @Override public void resetMorphPadBase() { MainActivity.this.resetMorphPadBase(); }
            @Override public void showLockedToast() { MainActivity.this.showLockedToast(); }
            @Override public void onGestureCommitted() { commitTiltDrag(); }
            @Override public void setEqOverlayCurve(float[] curve, boolean show) {
                vizCtrl.setEqOverlayCurve(curve, show);
            }
            @Override public void refreshTelemetry() { vizCtrl.refreshTelemetry(); }
        });

        presetBarCtrl = new MainPresetBarController(this, store, engine, undoCtrl,
                new MainPresetBarController.Host() {
            @Override public void refreshDeck(boolean animate) { refreshAllUi(animate); }
            @Override public void resetMorphPadBase() { MainActivity.this.resetMorphPadBase(); }
            @Override public DrawerPanels.Host drawerHost() { return MainActivity.this; }
        });

        tiltCtrl = new MainTiltController(this, store, engine, undoCtrl,
                new MainTiltController.Host() {
            @Override public void onDragCommitted() { commitTiltDrag(); }
            @Override public void showLockedToast() { MainActivity.this.showLockedToast(); }
            @Override public void updateTelemetry() { vizCtrl.refreshTelemetry(); }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ytCtrl != null) ytCtrl.onHostForegrounded();
        IntentFilter f = new IntentFilter(EqService.ACTION_STATE_BROADCAST);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(stateReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(stateReceiver, f);
        }
        engine.setStatusListener((txt, active) -> runOnUiThread(() -> {
            updateStatusBadge(txt, active);
            vizCtrl.refreshTelemetry();
        }));
        if (store.getSettings().bubbleEnabled && BubbleOverlayManager.canDraw(this)) {
            EqService.startOrRefresh(this);
        }
        SleepTimerManager.get(this).setListener(() -> ytCtrl.refreshCard());
        LocalMusicPlayer.get(this).addListener(localPlayerListener);
        if (store.getSettings().localPlayerEnabled) {
            LocalMusicPlayer.get(this).ensureLoadedAsync(null);
        }
        registerPlayAudioWatcher();
        EqStore.Settings snap = store.getSettingsSnapshot();
        engine.setVisualizerPaused(snap.compactDeckMode || navCtrl.hasOpenPanel());
        vizCtrl.attach();
        syncWaveGesture();
        refreshAllUi(false);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (deckCtrl != null) deckCtrl.cancelPendingDrag();
        if (peqCtrl != null) peqCtrl.cancelPendingDrag();
        if (knobRackCtrl != null) knobRackCtrl.cancelPendingDrags();
        if (morphCtrl != null) morphCtrl.cancelPendingDrags();
        if (tiltCtrl != null) tiltCtrl.cancelPendingDrags();
        undoCtrl.clearDrag();
        if (ytCtrl != null) ytCtrl.onHostBackgrounded();
        stateRefreshHandler.removeCallbacks(stateRefreshTask);
        stateRefreshHandler.removeCallbacks(playAudioCheckTask);
        stateRefreshPending = false;
        unregisterPlayAudioWatcher();
        YouTubePlayerView.flushCookiesAsync();
        try { unregisterReceiver(stateReceiver); } catch (Throwable ignored) {}
        SleepTimerManager.get(this).setListener(null);
        LocalMusicPlayer.get(this).removeListener(localPlayerListener);
        engine.setStatusListener(null);
        vizCtrl.detach();
        engine.setSoloBandIndex(-1);
        if (waveCtrl != null) waveCtrl.stop();
        if (shakeCtrl != null) shakeCtrl.stop();
        soundTestEngine.clearCallbacks();
        soundTestEngine.stop();
        stopMicMeasurement();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (store != null) store.flushSync();
        YouTubePlayerView.flushCookiesAsync();
    }

    @Override
    protected void onDestroy() {
        if (deckCtrl != null) deckCtrl.cancelPendingDrag();
        if (peqCtrl != null) peqCtrl.cancelPendingDrag();
        if (knobRackCtrl != null) knobRackCtrl.cancelPendingDrags();
        if (morphCtrl != null) morphCtrl.cancelPendingDrags();
        if (tiltCtrl != null) tiltCtrl.cancelPendingDrags();
        undoCtrl.clearDrag();
        MainDialogsHelper.dismissActive();
        if (permCtrl != null) permCtrl.dismissOpenDialogs();
        DrawerPanels.dismissActiveDialogs();
        stateRefreshHandler.removeCallbacks(stateRefreshTask);
        stateRefreshHandler.removeCallbacks(playAudioCheckTask);
        stateRefreshPending = false;
        unregisterPlayAudioWatcher();
        YouTubePlayerView.flushCookiesNow();
        try { unregisterReceiver(shutdownReceiver); } catch (Throwable ignored) {}
        if (ytCtrl != null) ytCtrl.destroy();
        soundTestEngine.clearCallbacks();
        soundTestEngine.stop();
        stopMicMeasurement();
        if (Build.VERSION.SDK_INT >= 33 && backCallbackRegistered && backCallback != null) {
            try { getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback); } catch (Throwable ignored) {}
            backCallbackRegistered = false;
        }
        super.onDestroy();
    }

    private void registerPlayAudioWatcher() {
        if (!playAudioWatcherRegistered) {
            try {
                AppOpsManager appOps = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
                if (appOps != null) {
                    appOps.startWatchingMode("android:play_audio", getPackageName(), playAudioOpListener);
                    playAudioWatcherRegistered = true;
                }
            } catch (Throwable t) {
                KokerLog.w("PlayAudioOp", "could not watch android:play_audio", t);
            }
        }
        boolean nowBlocked = RoutingAndSettingsPanels.isPlayAudioBlocked(this);
        if (!lastPlayAudioBlocked && nowBlocked) {
            KokerStatus.showLong(this, R.string.status_play_audio_blocked);
        }
        lastPlayAudioBlocked = nowBlocked;
    }

    private void unregisterPlayAudioWatcher() {
        if (!playAudioWatcherRegistered) return;
        playAudioWatcherRegistered = false;
        try {
            AppOpsManager appOps = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
            if (appOps != null) appOps.stopWatchingMode(playAudioOpListener);
        } catch (Throwable t) {
            KokerLog.w("PlayAudioOp", "could not stop watching android:play_audio", t);
        }
    }

    private void handleBackAction() {
        if (navCtrl.isDrawerOpen()) {
            navCtrl.closeDrawer();
        } else if (navCtrl.hasOpenPanel()) {
            closePanel();
        } else {
            // Don't webView.goBack(): each song is its own page, so Back was starting the previous song.
            YouTubePlayerView.flushCookiesAsync();
            moveTaskToBack(true);
        }
    }

    /**
     * The manifest leaves orientation/screen-size/keyboard changes to the activity (audit P5-3), so
     * this is the path the framework would otherwise take: re-apply insets, rebuild an open panel for
     * the new width, then redraw. Other configs (uiMode, fontScale, smallestScreenSize) still recreate.
     */
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (rootFrame != null) {
            UiStyle.applyEdgeToEdgeInsets(rootFrame, headerCtrl.getView(), UiStyle.dp(this, 10),
                    bottomBarCtrl.getBar(), UiStyle.dp(this, 10));
        }
        navCtrl.applyInsets();
        refreshAllUi(false, true);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        handleBackAction();
    }

    private void buildRootLayout() {
        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(UiStyle.BG_AMOLED);

        LinearLayout mainCol = new LinearLayout(this);
        mainCol.setOrientation(LinearLayout.VERTICAL);

        mainCol.addView(headerCtrl.build());

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        deckBody = new LinearLayout(this);
        deckBody.setOrientation(LinearLayout.VERTICAL);
        int pad = UiStyle.dp(this, 14);
        deckBody.setPadding(pad, UiStyle.dp(this, 4), pad, UiStyle.dp(this, 16));

        ytCardView = ytCtrl.buildCard();
        localDeckCard = new LocalMusicPanel.DeckCard(this, () -> navCtrl.openPanel(MainNavigationController.PANEL_LOCAL));
        localDeckCardView = localDeckCard.build();
        presetBannerView = presetBarCtrl.buildBanner();
        presetStripView = presetBarCtrl.buildStrip();
        tiltCardView = tiltCtrl.buildCard();
        eqDeckCardView = deckCtrl.build();
        peqCardView = peqCtrl.buildCard();

        deckBody.addView(vizCtrl.build());
        deckBody.addView(quickBarsCtrl.buildOutputBindBar());
        deckBody.addView(quickBarsCtrl.buildUseCaseBar());
        deckBody.addView(ytCardView);
        deckBody.addView(localDeckCardView);
        deckBody.addView(presetBannerView);
        deckBody.addView(presetStripView);
        deckBody.addView(tiltCardView);
        deckBody.addView(eqDeckCardView);
        deckBody.addView(peqCardView);
        deckBody.addView(morphCtrl.build());
        deckBody.addView(knobRackCtrl.buildCard());

        scroll.addView(deckBody);
        mainCol.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        mainCol.addView(bottomBarCtrl.buildPulseLine(), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiStyle.dp(this, 2)));

        mainCol.addView(bottomBarCtrl.buildBar());

        rootFrame.addView(mainCol, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        navCtrl.attachToRoot(rootFrame);
    }

    private void commitTiltDrag() {
        exitSlotBIfComparing();
        undoCtrl.commitDrag();
        resetMorphPadBase();
        EqStore.EqPreset p = store.getActivePreset();
        if (p != null) {
            store.addOrUpdatePreset(p);
            EqService.startOrRefresh(this);
        }
        refreshUndoRedoPills();
    }

    private void exitSlotBIfComparing() {
        if (engine != null && engine.getCompareMode() == 2) {
            engine.setAbFlatCompare(false);
            EqStore.Settings s = store.getSettings();
            EqStore.EqPreset p = store.getActivePreset();
            if (p != null && bottomBarCtrl != null) {
                bottomBarCtrl.syncUi(s, p, UiStyle.resolveAccent(s, p));
            }
        }
    }

    @SuppressWarnings("deprecation")
    private void applySystemBarColors(int statusColor, int navColor) {
        if (Build.VERSION.SDK_INT < 35) {
            getWindow().setStatusBarColor(statusColor);
            getWindow().setNavigationBarColor(navColor);
        }
    }

    private boolean isLocalPanelInteractive() {
        View focused = getCurrentFocus();
        if (focused instanceof EditText && focused.isShown()) return true;
        return hasPressedSeekBar(rootFrame);
    }

    private static boolean hasPressedSeekBar(View v) {
        if (v == null || !v.isShown()) return false;
        if (v instanceof SeekBar && v.isPressed()) return true;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                if (hasPressedSeekBar(g.getChildAt(i))) return true;
            }
        }
        return false;
    }

    // =========================================================================
    // STATE REFRESH & UNDO/REDO
    // =========================================================================
    private void resetMorphPadBase() {
        morphCtrl.resetBase();
    }

    private void refreshAllUi(boolean animate) {
        refreshAllUi(animate, true);
    }

    /**
     * Reorders EQ/Preset cards above or below the YouTube card without detaching ytCardView,
     * so in-app YouTube playback keeps running without a WebView lifecycle reload.
     */
    private void applyDeckCardOrder(boolean eqOnTop) {
        if (deckBody == null || ytCardView == null || eqOnTop == appliedEqOnTop) return;
        appliedEqOnTop = eqOnTop;
        View[] movable = {presetBannerView, presetStripView, tiltCardView, eqDeckCardView, peqCardView};
        for (View v : movable) {
            if (v != null) deckBody.removeView(v);
        }
        int ytIdx = deckBody.indexOfChild(ytCardView);
        if (ytIdx < 0) ytIdx = 1;
        int localIdx = localDeckCardView != null ? deckBody.indexOfChild(localDeckCardView) : -1;
        int insertAt = eqOnTop ? ytIdx : (Math.max(ytIdx, localIdx) + 1);
        for (View v : movable) {
            if (v != null) {
                deckBody.addView(v, insertAt++);
            }
        }
    }

    private void refreshAllUi(boolean animate, boolean rebuildOpenSubPanel) {
        EqStore.Settings s = store.getSettings();
        UiStyle.applyTheme(s.appTheme);
        if (rootFrame != null) rootFrame.setBackgroundColor(UiStyle.BG_AMOLED);
        applySystemBarColors(UiStyle.BG_AMOLED, UiStyle.SURFACE_CARD);
        if (navCtrl != null) navCtrl.applyThemeSurface();

        EqStore.EqPreset p = store.getActivePreset();
        if (p == null) return;
        if (lastActivePresetId != null && !lastActivePresetId.equals(p.id)) {
            undoCtrl.clear();
        }
        lastActivePresetId = p.id;
        int accent = UiStyle.resolveAccent(s, p);
        boolean active = s.eqEnabled && !engine.isAbFlatCompare();

        headerCtrl.setAccent(accent);
        headerCtrl.setBubble(s.bubbleEnabled);
        updateStatusBadge(engine.getStatusText(), engine.isEngineActive());
        vizCtrl.refreshTelemetry();
        ytCtrl.refreshCard();
        if (ytCardView != null) {
            ytCardView.setVisibility(s.deckShowYouTube ? View.VISIBLE : View.GONE);
        }
        if (localDeckCard != null) {
            localDeckCard.sync(s, accent);
        }
        if (presetStripView != null) {
            presetStripView.setVisibility(s.deckShowPresetStrip ? View.VISIBLE : View.GONE);
        }
        applyDeckCardOrder(s.deckEqOnTop);

        vizCtrl.sync(s, p, active);
        bottomBarCtrl.setPulseVisible(s.bottomBarPulse, active);
        // Audit P2-5: capture only while the spectrum is actually on screen.
        engine.setVisualizerPaused(s.compactDeckMode || navCtrl.hasOpenPanel());
        knobRackCtrl.setVisible(!s.compactDeckMode && s.deckShowKnobRack);

        presetBarCtrl.sync(p, accent);

        deckCtrl.sync(s, p, active, animate);
        peqCtrl.sync(s, p, accent);
        quickBarsCtrl.sync(s, p, accent);
        tiltCtrl.sync(s, p, accent);
        morphCtrl.sync(s, p, active);

        knobRackCtrl.syncUi(p, s, accent, active, animate);

        bottomBarCtrl.syncUi(s, p, accent);

        if (rebuildOpenSubPanel && navCtrl.hasOpenPanel()) {
            if (navCtrl.getOpenSubPanel() == MainNavigationController.PANEL_LOCAL
                    && isLocalPanelInteractive()) {
                LocalMusicPanel.refreshActivePanelIfPresent(rootFrame, this);
            } else {
                navCtrl.renderOpenSubPanel();
            }
        }
    }

    private void updateStatusBadge(String text, boolean isActive) {
        EqStore.Settings s = store.getSettings();
        EqStore.EqPreset p = store.getActivePreset();
        int accent = UiStyle.resolveAccent(s, p);
        headerCtrl.setStatus(text, isActive, accent);
    }

    private void refreshUndoRedoPills() {
        deckCtrl.refreshUndoRedoPills();
    }

    private void pushUndo(EqStore.EqPreset p) {
        undoCtrl.pushUndo(p);
    }

    private void toggleFloatingBubble() {
        if (!BubbleOverlayManager.canDraw(this)) {
            store.updateSettings(st -> st.bubbleEnabled = true);
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
                KokerStatus.showLong(this, R.string.status_bubble_overlay_permission);
            } catch (Throwable t) {
                KokerStatus.showLong(this, R.string.status_bubble_overlay_fallback);
            }
            return;
        }
        final boolean[] nowOn = new boolean[1];
        store.updateSettings(st -> {
            st.bubbleEnabled = !st.bubbleEnabled;
            nowOn[0] = st.bubbleEnabled;
        });
        EqService.startOrRefresh(this);
        KokerStatus.show(this, nowOn[0] ? R.string.status_bubble_on : R.string.status_bubble_off);
        refreshAllUi(false);
    }

    private void showLockedToast() {
        long now = System.currentTimeMillis();
        if (now - lastLockToastMs < 4000) return;
        lastLockToastMs = now;
        KokerStatus.show(this, R.string.status_preset_locked);
    }

    // =========================================================================
    // DrawerPanels.Host IMPLEMENTATION
    // =========================================================================
    @Override public void onStateMutated() { syncWaveGesture(); refreshAllUi(true); }
    @Override public void closePanel() { navCtrl.closePanel(); }
    @Override public SoundTestEngine getSoundTestEngine() { return soundTestEngine; }

    /**
     * Run the mic measurement (post-audit feature). The previous preset is restored as soon as the
     * run ends, including on cancel, so a flattened EQ can never be left behind by a crash in the
     * panel. The wrapping listener restores before the panel sees the result, which lets the panel
     * apply a measured preset on top of the original state.
     */
    @Override
    public boolean startMicMeasurement(MicMeasurementSession.Listener listener, boolean flattenFirst) {
        if (measurementSession == null) measurementSession = new MicMeasurementSession(this);
        if (measurementSession.isRunning() || listener == null) return false;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return measurementSession.start(listener);
        }
        soundTestEngine.setFreqCallback(null);
        soundTestEngine.stop();
        YouTubePlayerView.RemoteBridge yt = YouTubePlayerView.getActiveRemoteBridge();
        if (yt != null && yt.isPlaying()) yt.togglePlayPause();
        if (LocalMusicPlayer.get(this).isPlaying()) LocalMusicPlayer.get(this).pause();

        if (flattenFirst && store.getSettingsSnapshot().eqEnabled) {
            measurementRestoreEqEnabled = Boolean.TRUE;
            store.updateSettings(s -> s.eqEnabled = false);
            store.save();
            EqEngine.get(this).setAbFlatCompare(false);
            EqService.startOrRefresh(this);
        }

        final MicMeasurementSession.Listener target = listener;
        boolean started = measurementSession.start(new MicMeasurementSession.Listener() {
            @Override public void onProgress(int percent, int stage) {
                target.onProgress(percent, stage);
            }
            @Override public void onResult(MeasurementAnalyzer.Result result) {
                restoreEqStateAfterMeasurement();
                target.onResult(result);
            }
            @Override public void onError(int code) {
                restoreEqStateAfterMeasurement();
                target.onError(code);
            }
        });
        if (!started) restoreEqStateAfterMeasurement();
        return started;
    }

    @Override
    public void stopMicMeasurement() {
        if (measurementSession != null) measurementSession.stop();
        restoreEqStateAfterMeasurement();
    }

    @Override
    public boolean isMicMeasurementRunning() {
        return measurementSession != null && measurementSession.isRunning();
    }

    @Override
    public String getMeasurementDiagnostic() {
        if (!isMicMeasurementRunning()) return "Idle — no mic measurement running.";
        return measurementSession.isPlaying()
                ? "Running — mic capture + pink-noise stimulus, transient audio focus held."
                : "Running — mic capture active, stimulus finished.";
    }

    /** Undo the measurement's EQ bypass, if this run applied one. Safe to call repeatedly. */
    private void restoreEqStateAfterMeasurement() {
        Boolean restore = measurementRestoreEqEnabled;
        measurementRestoreEqEnabled = null;
        if (restore == null) return;
        store.updateSettings(s -> s.eqEnabled = restore);
        store.save();
        // Do not start a service from onDestroy just to re-apply; the saved state is enough.
        if (!isFinishing() && !isDestroyed()) EqService.startOrRefresh(this);
    }

    @Override public void onYtPlayTrack(int index) { ytCtrl.onPlayTrack(index); }
    @Override public void onYtPlayDirectTrack(YouTubeStore.Track track) { ytCtrl.onPlayDirectTrack(track); }
    @Override public void onYtSyncNow() { ytCtrl.syncActiveYouTubePlaylist(true); }
    @Override public void onYtPlaylistChanged() { ytCtrl.onPlaylistChanged(); }
    @Override public void onYtFullWebChanged(boolean fullWeb) { ytCtrl.onFullWebChanged(fullWeb); }

    @Override
    public void requestPickLocalMusicFolder() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i, REQ_LOCAL_FOLDER);
        } catch (Throwable t) {
            KokerStatus.show(this, "Folder picker unavailable on this device");
        }
    }

    @Override public void requestExportJson() { backupCtrl.requestExport(); }
    @Override public void requestImportJson() { backupCtrl.requestImport(); }
    @Override public void requestValidateJson() { backupCtrl.requestValidate(); }

    @Override public void requestBtPermission() { permCtrl.requestBluetooth(); }
    @Override public void requestAudioPermission() { permCtrl.requestAudio(); }
    @Override public void requestNotifPermission() { permCtrl.requestNotifications(); }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (permCtrl != null) {
            permCtrl.onRequestPermissionsResult(requestCode, permissions, grantResults);
        }
        if (requestCode == MainPermissionController.REQ_AUDIO_PERM
                && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            engine.startVisualizerIfPermitted();
        }
        refreshAllUi(false);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_LOCAL_FOLDER && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri treeUri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable t) {
                KokerLog.w("MainActivity", "takePersistableUriPermission failed", t);
            }
            try {
                List<UriPermission> persisted = getContentResolver().getPersistedUriPermissions();
                if (persisted != null) {
                    for (UriPermission perm : persisted) {
                        Uri oldUri = perm != null ? perm.getUri() : null;
                        if (oldUri != null && !oldUri.equals(treeUri)) {
                            try {
                                getContentResolver().releasePersistableUriPermission(
                                        oldUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            } catch (Throwable t) {
                                KokerLog.w("MainActivity", "releasePersistableUriPermission failed", t);
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                KokerLog.w("MainActivity", "getPersistedUriPermissions failed", t);
            }
            LocalMusicPlayer.get(this).setFolderUri(treeUri, () -> {
                if (isFinishing() || isDestroyed()) return;
                int count = LocalMusicPlayer.get(this).getTrackCount();
                KokerStatus.show(this, count > 0
                        ? ("Found " + count + " audio files in " + LocalMusicPlayer.get(this).getFolderLabel())
                        : "No supported audio files found in that folder");
                refreshAllUi(false, true);
            });
            return;
        }
        backupCtrl.handleActivityResult(requestCode, resultCode, data);
    }
}
