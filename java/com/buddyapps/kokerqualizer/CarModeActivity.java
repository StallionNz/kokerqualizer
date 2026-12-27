package com.buddyapps.kokerqualizer;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class CarModeActivity extends Activity {
    private static final String TAG = "CarModeActivity";
    private static final int REQ_LOC_PERM = 301;
    private static final long BASS_APPLY_THROTTLE_MS = 32L;
    private EqStore store;
    private EqEngine engine;
    private CarExtrasHelper carExtras;
    private FrameLayout frameRoot;
    private VisualizerView backdropViz;
    private View nightDimScrim;
    private LinearLayout root;
    private TextView clockBatTv;
    private TextView nowPlayingTv;
    private TextView playPauseBtn;
    private TextView abBtnRef;
    private View bassKnobRef;
    private View bassSeekBarRef;
    private AlertDialog activeDialog;
    private boolean userDragging = false;
    private boolean bassApplyPending = false;
    private ScrollView presetScroll;
    private float swipeDownX, swipeDownY;
    private boolean trackingSwipe = false;
    private WaveGestureController waveCtrl;
    private ShakeGestureController shakeCtrl;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable bassApplyTask = () -> {
        bassApplyPending = false;
        if (engine != null && !isFinishing() && !isDestroyed()) {
            engine.applyCurrent();
        }
    };
    private final Runnable nowPlayingPoller = new Runnable() {
        @Override
        public void run() {
            refreshNowPlayingStrip();
            refreshClockAndBattery();
            uiHandler.postDelayed(this, 1500);
        }
    };
    private final java.util.Random vizRng = new java.util.Random();
    private final Runnable carVizCycleTask = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            EqStore.Settings s = store.getSettingsSnapshot();
            if (!s.carVizBackdrop || !s.vizAutoCycle || backdropViz == null) return;
            int nextMode = (s.visualizerMode + 1) % EqStore.VIZ_MODE_COUNT;
            if (nextMode == EqStore.VIZ_INFINITE) {
                int nextSeed = vizRng.nextInt(1_000_000) + 1;
                store.updateSettings(st -> {
                    st.visualizerMode = nextMode;
                    st.vizSeed = nextSeed;
                });
                backdropViz.setVizSeed(nextSeed);
                backdropViz.setMode(nextMode);
            } else {
                store.updateSettings(st -> st.visualizerMode = nextMode);
                backdropViz.setMode(nextMode);
            }
            uiHandler.postDelayed(this, 20_000L);
        }
    };

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            // Volume/BT broadcasts can arrive in bursts; rebuild at most once per burst.
            if (!userDragging && !stateBuildPending) {
                stateBuildPending = true;
                uiHandler.postDelayed(stateBuildTask, 180);
            }
        }
    };
    private final Runnable stateBuildTask = () -> {
        stateBuildPending = false;
        if (!userDragging && !isFinishing() && !isDestroyed()) buildUi();
    };
    private boolean stateBuildPending = false;

    private final BroadcastReceiver shutdownReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            finishAndRemoveTask();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = EqStore.get(this);
        UiStyle.applyTheme(store.getSettings().appTheme);
        engine = EqEngine.get(this);
        carExtras = new CarExtrasHelper(this);
        if (store.getSettings().carVoiceAnnounce) carExtras.initTts();
        initWaveGesture();
        applySystemBarColors(UiStyle.BG_AMOLED);
        if (store.getSettings().carKeepScreenOn) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        frameRoot = new FrameLayout(this);
        frameRoot.setBackgroundColor(UiStyle.BG_AMOLED);

        backdropViz = new VisualizerView(this);
        backdropViz.setAlpha(0.28f);
        frameRoot.addView(backdropViz, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = UiStyle.dp(this, 14);
        root.setPadding(pad, pad, pad, pad);
        frameRoot.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // #30 Night-Dim low-glare AMOLED scrim (non-blocking overlay)
        nightDimScrim = new View(this);
        nightDimScrim.setBackgroundColor(0x88140404);
        nightDimScrim.setVisibility(View.GONE);
        nightDimScrim.setClickable(false);
        frameRoot.addView(nightDimScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(frameRoot);
        UiStyle.applyEdgeToEdgeInsets(frameRoot, root, pad, root, pad);
        IntentFilter sf = new IntentFilter(EqService.ACTION_APP_SHUTDOWN);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(shutdownReceiver, sf, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(shutdownReceiver, sf);
        }
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        syncWaveGesture();
        if (store.getSettings().carKeepScreenOn) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        IntentFilter f = new IntentFilter(EqService.ACTION_STATE_BROADCAST);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(stateReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(stateReceiver, f);
        }
        syncBackdropListener();
        applyNightDimVisual();
        EqStore.Settings carSnap = store.getSettingsSnapshot();
        if ((carSnap.carGpsHighway || carSnap.carSpeedSensitiveEq) && carExtras.hasLocationPermission()) {
            boolean started = carExtras.startGpsSpeed((kmh, autoHwy) -> runOnUiThread(this::refreshClockAndBattery));
            if (!started) {
                KokerStatus.showLong(this, "GPS is disabled — enable Location / GPS on your phone for speed boost");
            }
        }
        buildUi();
        uiHandler.removeCallbacks(nowPlayingPoller);
        uiHandler.postDelayed(nowPlayingPoller, 400);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (waveCtrl != null) waveCtrl.stop();
        if (shakeCtrl != null) shakeCtrl.stop();
        uiHandler.removeCallbacksAndMessages(null);
        stateBuildPending = false;
        bassApplyPending = false;
        userDragging = false;
        trackingSwipe = false;
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
            getWindow().setAttributes(lp);
        } catch (Throwable ignored) {}
        if (carExtras != null) carExtras.stopGpsSpeed();
        try { unregisterReceiver(stateReceiver); } catch (Throwable ignored) {}
        engine.setVisualizerListener(null);
    }

    @Override
    protected void onDestroy() {
        dismissActiveDialog();
        uiHandler.removeCallbacksAndMessages(null);
        bassApplyPending = false;
        if (carExtras != null) carExtras.release();
        try { unregisterReceiver(shutdownReceiver); } catch (Throwable ignored) {}
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    private void applySystemBarColors(int color) {
        if (Build.VERSION.SDK_INT < 35) {
            getWindow().setStatusBarColor(color);
            getWindow().setNavigationBarColor(color);
        }
    }

    private void dismissActiveDialog() {
        AlertDialog dlg = activeDialog;
        activeDialog = null;
        if (dlg != null) {
            try {
                if (dlg.isShowing()) dlg.dismiss();
            } catch (Throwable ignored) {}
        }
    }

    private void showTrackedDialog(AlertDialog.Builder builder) {
        if (isFinishing() || isDestroyed()) return;
        dismissActiveDialog();
        AlertDialog dlg = builder.create();
        dlg.setOnDismissListener(d -> {
            if (activeDialog == dlg) activeDialog = null;
        });
        activeDialog = dlg;
        try {
            dlg.show();
        } catch (Throwable t) {
            if (activeDialog == dlg) activeDialog = null;
            KokerLog.w(TAG, "could not show Car Mode dialog", t);
        }
    }

    private void scheduleBassApply() {
        if (bassApplyPending) return;
        bassApplyPending = true;
        uiHandler.postDelayed(bassApplyTask, BASS_APPLY_THROTTLE_MS);
    }

    private void flushBassApply() {
        uiHandler.removeCallbacks(bassApplyTask);
        bassApplyPending = false;
        if (engine != null) engine.applyCurrent();
    }

    private void exitSlotBIfActive() {
        if (engine != null && engine.getCompareMode() == 2) {
            engine.setAbFlatCompare(false);
            if (abBtnRef != null) {
                EqStore.Settings s = store.getSettingsSnapshot();
                boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
                styleAbButton(abBtnRef, s, landscape ? UiStyle.SURFACE_ELEV : UiStyle.SURFACE_CARD);
            }
        }
    }

    private static final String PREFS_PERMISSION = "kokerqualizer_permission_prefs";

    /**
     * Ask for location with the same shape as the main app (audit P5-5): a plain-language reason
     * first, a usable "not now", and a route to the app settings page once Android will no longer
     * show a prompt. Car Mode used to fire the raw system dialog from a dashboard button.
     */
    private void requestLocationWithRationale() {
        final String permission = Manifest.permission.ACCESS_FINE_LOCATION;
        boolean askedBefore = getSharedPreferences(PREFS_PERMISSION, MODE_PRIVATE)
                .getBoolean("asked_" + permission, false);
        boolean canPrompt = !askedBefore || shouldShowRequestPermissionRationale(permission);

        if (canPrompt) {
            showTrackedDialog(new AlertDialog.Builder(this)
                    .setTitle(R.string.perm_loc_title)
                    .setMessage(R.string.perm_loc_why)
                    .setPositiveButton(R.string.perm_continue, (d, w) ->
                            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC_PERM))
                    .setNegativeButton(R.string.perm_not_now, (d, w) ->
                            KokerStatus.showLong(this, R.string.perm_loc_without)));
            return;
        }

        showTrackedDialog(new AlertDialog.Builder(this)
                .setTitle(R.string.perm_loc_title)
                .setMessage(R.string.perm_denied_message)
                .setPositiveButton(R.string.perm_open_settings, (d, w) -> openAppPermissionSettings())
                .setNegativeButton(R.string.perm_not_now, (d, w) ->
                        KokerStatus.showLong(this, R.string.perm_loc_without)));
    }

    private void openAppPermissionSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Throwable t) {
            KokerLog.w("CarModeActivity", "app details settings unavailable", t);
            KokerStatus.showLong(this, R.string.perm_settings_fallback);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOC_PERM) {
            if (permissions != null && permissions.length > 0) {
                SharedPreferences.Editor ed = getSharedPreferences(PREFS_PERMISSION, MODE_PRIVATE).edit();
                boolean wrote = false;
                for (String p : permissions) {
                    if (p != null && !p.isEmpty()) {
                        ed.putBoolean("asked_" + p, true);
                        wrote = true;
                    }
                }
                if (wrote) ed.apply();
            }
            if (carExtras != null && carExtras.hasLocationPermission()) {
                boolean started = carExtras.startGpsSpeed((kmh, autoHwy) -> runOnUiThread(this::refreshClockAndBattery));
                if (started) {
                    store.updateSettings(s -> s.carGpsHighway = true);
                } else {
                    store.updateSettings(s -> s.carGpsHighway = false);
                    KokerStatus.showLong(this, "GPS is disabled — enable Location / GPS on your phone first");
                }
                buildUi();
            } else {
                KokerStatus.showLong(this, R.string.perm_loc_without);
            }
        }
    }

    // #27 Full-Screen Swipe Gestures (Left/Right anywhere = Next/Prev; Up/Down outside preset grid = Volume)
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (!userDragging) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                swipeDownX = ev.getRawX();
                swipeDownY = ev.getRawY();
                trackingSwipe = !isInsideView(bassKnobRef, swipeDownX, swipeDownY)
                        && !isInsideView(bassSeekBarRef, swipeDownX, swipeDownY);
            } else if (action == MotionEvent.ACTION_UP && trackingSwipe) {
                trackingSwipe = false;
                float dx = ev.getRawX() - swipeDownX;
                float dy = ev.getRawY() - swipeDownY;
                float thresh = UiStyle.dpf(this, 92f);
                if (Math.abs(dx) > thresh && Math.abs(dx) > Math.abs(dy) * 1.9f) {
                    boolean next = dx < 0;
                    if (preferLocalPlayer()) {
                        LocalMusicPlayer local = LocalMusicPlayer.get(this);
                        if (next) local.skipNext(); else local.skipPrev();
                    } else {
                        YouTubePlayerView.RemoteBridge inApp = preferredBridge();
                        if (inApp != null) {
                            if (next) inApp.playNext(); else inApp.playPrev();
                        } else {
                            if (next) KokerMediaListenerService.skipNext(this); else KokerMediaListenerService.skipPrev(this);
                        }
                    }
                    KokerStatus.show(this, next ? R.string.car_track_next : R.string.car_track_prev);
                    uiHandler.postDelayed(this::refreshNowPlayingStrip, 350);
                    MotionEvent cancel = MotionEvent.obtain(ev);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    return true;
                } else if (Math.abs(dy) > thresh && Math.abs(dy) > Math.abs(dx) * 1.9f && !isInsidePresetScroll(swipeDownX, swipeDownY)) {
                    adjustCarVolume(dy < 0 ? 1 : -1);
                    MotionEvent cancel = MotionEvent.obtain(ev);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    return true;
                }
            } else if (action == MotionEvent.ACTION_CANCEL) {
                trackingSwipe = false;
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    private boolean isInsideView(View v, float rawX, float rawY) {
        if (v == null || v.getVisibility() != View.VISIBLE || !v.isAttachedToWindow()) return false;
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        return rawX >= loc[0] && rawX <= loc[0] + v.getWidth()
                && rawY >= loc[1] && rawY <= loc[1] + v.getHeight();
    }

    private boolean isInsidePresetScroll(float rawX, float rawY) {
        return isInsideView(presetScroll, rawX, rawY);
    }

    private void adjustCarVolume(int dir) {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    dir > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI);
        } catch (Throwable ignored) {}
    }

    private void applyNightDimVisual() {
        boolean dim = store.getSettings().carNightDim;
        if (nightDimScrim != null) {
            nightDimScrim.setVisibility(dim ? View.VISIBLE : View.GONE);
        }
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.screenBrightness = dim ? 0.12f : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
            getWindow().setAttributes(lp);
        } catch (Throwable ignored) {}
    }

    private void refreshClockAndBattery() {
        if (clockBatTv == null) return;
        String timeStr = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
        int batPct = -1;
        try {
            BatteryManager bm = (BatteryManager) getSystemService(Context.BATTERY_SERVICE);
            if (bm != null) batPct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        } catch (Throwable ignored) {}
        StringBuilder sb = new StringBuilder(timeStr);
        if (batPct >= 0 && batPct <= 100) sb.append(" • ").append(batPct).append("%");
        EqStore.Settings s = store.getSettingsSnapshot();
        if ((s.carGpsHighway || s.carSpeedSensitiveEq) && carExtras != null && carExtras.getLastSpeedKmh() >= 0f) {
            sb.append(" • ").append(Math.round(carExtras.getLastSpeedKmh())).append(" km/h");
            if (s.carSpeedSensitiveEq && engine != null) {
                float spd = engine.getSpeedCompStrength();
                if (spd > 0.02f) {
                    sb.append(String.format(Locale.US, " (+%.1f dB)", spd * 2.5f));
                }
            }
        }
        clockBatTv.setText(sb.toString());
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        userDragging = false;
        buildUi();
    }

    private void syncBackdropListener() {
        EqStore.Settings s = store.getSettingsSnapshot();
        uiHandler.removeCallbacks(carVizCycleTask);
        if (s.carVizBackdrop) {
            backdropViz.setVisibility(View.VISIBLE);
            engine.setVisualizerPaused(false);
            engine.setVisualizerListener((bars, wave, l, r, clip, bass) ->
                    backdropViz.updateAudio(bars, wave, l, r, clip));
            if (s.vizAutoCycle) {
                uiHandler.postDelayed(carVizCycleTask, 20_000L);
            }
        } else {
            backdropViz.setVisibility(View.GONE);
            engine.setVisualizerListener(null);
        }
    }

    private void styleAbButton(TextView abBtn, EqStore.Settings s, int offBg) {
        int cmpMode = engine.getCompareMode();
        boolean cmpOn = cmpMode != 0;
        String label;
        String desc;
        if (cmpMode == 1) {
            label = getString(R.string.car_ab_flat);
            desc = "A/B compare: Flat bypass active. Tap to switch";
        } else if (cmpMode == 2) {
            EqStore.EqPreset bSlot = store.findPreset(s.comparePresetId);
            String bName = bSlot != null ? bSlot.name : "Slot B";
            label = bSlot != null ? ("B: " + bSlot.name) : "SLOT B";
            desc = "A/B compare: listening to " + bName + ". Tap to return to Preset A";
        } else {
            label = s.comparePresetId != null ? "A/B/C" : getString(R.string.car_ab);
            desc = "A/B compare: Preset A active. Tap to compare flat";
        }
        abBtn.setText(label);
        abBtn.setContentDescription(desc);
        abBtn.setTextColor(cmpOn ? 0xFFFFB300 : UiStyle.TEXT_PRIMARY);
        abBtn.setBackground(UiStyle.roundRect(
                cmpOn ? 0x33FFB300 : offBg,
                cmpOn ? 0xFFFFB300 : UiStyle.BORDER_SUBTLE,
                UiStyle.dp(this, 1.8f), UiStyle.dp(this, 18)));
    }

    private TextView makeAbButton(EqStore.Settings s, int offBg, float textSp) {
        TextView abBtn = makeBigAction("", UiStyle.TEXT_PRIMARY, offBg, UiStyle.BORDER_SUBTLE, textSp);
        abBtn.setSingleLine(true);
        abBtn.setEllipsize(TextUtils.TruncateAt.END);
        abBtn.setPadding(UiStyle.dp(this, 6), 0, UiStyle.dp(this, 6), 0);
        styleAbButton(abBtn, s, offBg);
        abBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            engine.cycleCompareMode();
            EqService.startOrRefresh(this);
            buildUi();
        });
        abBtnRef = abBtn;
        return abBtn;
    }

    private void buildUi() {
        userDragging = false;
        trackingSwipe = false;
        uiHandler.removeCallbacks(bassApplyTask);
        bassApplyPending = false;
        bassKnobRef = null;
        bassSeekBarRef = null;
        abBtnRef = null;
        root.removeAllViews();
        EqStore.Settings s = store.getSettings();
        UiStyle.applyTheme(s.appTheme);
        if (frameRoot != null) frameRoot.setBackgroundColor(UiStyle.BG_AMOLED);
        applySystemBarColors(UiStyle.BG_AMOLED);
        EqStore.EqPreset active = store.getActivePreset();
        int accent = UiStyle.resolveAccent(s, active);
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;

        backdropViz.setMode(s.visualizerMode);
        backdropViz.setVizSeed(s.vizSeed);
        backdropViz.setPalette(s.vizPalette);
        backdropViz.setGlowIntensity(s.vizGlowIntensity);
        backdropViz.setParticleDensity(s.vizParticleDensity);
        backdropViz.setAccentColor(accent);
        backdropViz.setDecaySpeed(s.vizDecaySpeed);
        backdropViz.setGradientBars(s.vizGradientBars);
        backdropViz.setEqOverlayCurve(null, false);
        backdropViz.setEqActive(s.eqEnabled && !engine.isAbFlatCompare());
        backdropViz.setVisibility(s.carVizBackdrop ? View.VISIBLE : View.GONE);

        // Top compact dash header
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText(R.string.car_title);
        title.setTextColor(accent);
        title.setTextSize(15f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tLp.setMarginEnd(UiStyle.dp(this, 8));
        top.addView(title, tLp);

        // #29 Big Digital Clock + Battery % + GPS Speed Pill
        clockBatTv = new TextView(this);
        clockBatTv.setTextColor(UiStyle.TEXT_PRIMARY);
        clockBatTv.setTextSize(13f);
        clockBatTv.setTypeface(null, android.graphics.Typeface.BOLD);
        clockBatTv.setSingleLine(true);
        top.addView(clockBatTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        refreshClockAndBattery();

        int hGap = UiStyle.dp(this, 6);

        // #30 Night-Dim Low-Glare Toggle
        TextView dimBtn = makeBigAction(
                getString(s.carNightDim ? R.string.car_night_dim_on : R.string.car_night_dim_off),
                s.carNightDim ? 0xFFFF8A80 : UiStyle.TEXT_SECONDARY,
                s.carNightDim ? 0x33FF5252 : UiStyle.SURFACE_ELEV,
                s.carNightDim ? 0xFFFF5252 : UiStyle.BORDER_SUBTLE, 12.5f);
        dimBtn.setPadding(UiStyle.dp(this, 10), UiStyle.dp(this, 8), UiStyle.dp(this, 10), UiStyle.dp(this, 8));
        dimBtn.setContentDescription(getString(R.string.car_night_dim_desc));
        dimBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            store.updateSettings(st -> st.carNightDim = !st.carNightDim);
            applyNightDimVisual();
            buildUi();
        });
        top.addView(dimBtn, UiStyle.wrapLp(0, hGap));

        // #31 GPS Speed-Linked Highway Boost Toggle
        boolean gpsActiveNow = s.carGpsHighway && carExtras != null && carExtras.isGpsRunning();
        TextView gpsBtn = makeBigAction(
                getString(gpsActiveNow ? R.string.car_gps_on : R.string.car_gps_off),
                gpsActiveNow ? 0xFF00E676 : UiStyle.TEXT_SECONDARY,
                gpsActiveNow ? 0x3300E676 : UiStyle.SURFACE_ELEV,
                gpsActiveNow ? 0xFF00E676 : UiStyle.BORDER_SUBTLE, 11.5f);
        gpsBtn.setPadding(UiStyle.dp(this, 10), UiStyle.dp(this, 8), UiStyle.dp(this, 10), UiStyle.dp(this, 8));
        gpsBtn.setContentDescription(getString(R.string.car_gps_desc));
        gpsBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            boolean currentlyRunning = store.getSettingsSnapshot().carGpsHighway
                    && carExtras != null && carExtras.isGpsRunning();
            if (!currentlyRunning && !carExtras.hasLocationPermission()) {
                requestLocationWithRationale();
                return;
            }
            if (!currentlyRunning) {
                boolean started = carExtras.startGpsSpeed((kmh, autoHwy) -> runOnUiThread(this::refreshClockAndBattery));
                if (!started) {
                    store.updateSettings(st -> st.carGpsHighway = false);
                    KokerStatus.showLong(this, "GPS is disabled — enable Location / GPS on your phone first");
                    buildUi();
                    return;
                }
                store.updateSettings(st -> st.carGpsHighway = true);
            } else {
                store.updateSettings(st -> st.carGpsHighway = false);
                carExtras.clearAutoHighwayBoost();
                if (!store.getSettingsSnapshot().carSpeedSensitiveEq) {
                    carExtras.stopGpsSpeed();
                }
            }
            buildUi();
        });
        top.addView(gpsBtn, UiStyle.wrapLp(0, hGap));

        TextView vizBtn = makeBigAction(
                getString(R.string.car_viz),
                s.carVizBackdrop ? accent : UiStyle.TEXT_SECONDARY,
                s.carVizBackdrop ? EqStore.withAlpha(accent, 34) : UiStyle.SURFACE_ELEV,
                s.carVizBackdrop ? accent : UiStyle.BORDER_SUBTLE, 11.5f);
        vizBtn.setPadding(UiStyle.dp(this, 10), UiStyle.dp(this, 8), UiStyle.dp(this, 10), UiStyle.dp(this, 8));
        vizBtn.setContentDescription(getString(R.string.car_viz_desc));
        vizBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            store.updateSettings(st -> st.carVizBackdrop = !st.carVizBackdrop);
            syncBackdropListener();
            buildUi();
        });
        top.addView(vizBtn, UiStyle.wrapLp(0, hGap));

        TextView exitBtn = makeBigAction(getString(R.string.car_exit), UiStyle.TEXT_PRIMARY, UiStyle.SURFACE_ELEV, UiStyle.BORDER_SUBTLE, 11.5f);
        exitBtn.setPadding(UiStyle.dp(this, 10), UiStyle.dp(this, 8), UiStyle.dp(this, 10), UiStyle.dp(this, 8));
        exitBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            finish();
        });
        top.addView(exitBtn, UiStyle.wrapLp(0, hGap));

        TextView stopAllBtn = makeBigAction(getString(R.string.car_stop_all), 0xFFFF5252, 0x33FF1744, 0xFFFF5252, 13f);
        stopAllBtn.setContentDescription(getString(R.string.car_stop_all_desc));
        stopAllBtn.setPadding(UiStyle.dp(this, 10), UiStyle.dp(this, 8), UiStyle.dp(this, 10), UiStyle.dp(this, 8));
        stopAllBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            EqService.shutdownAppAndMusic(this);
        });
        top.addView(stopAllBtn);
        root.addView(top);

        if (landscape) {
            buildLandscapeBody(s, active, accent);
        } else {
            buildPortraitBody(s, active, accent);
        }
    }

    private void buildPortraitBody(EqStore.Settings s, EqStore.EqPreset active, int accent) {
        LinearLayout powerRow = new LinearLayout(this);
        powerRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiStyle.dp(this, 64));
        prLp.topMargin = UiStyle.dp(this, 12);
        powerRow.setLayoutParams(prLp);

        TextView powerBtn = makeBigAction(
                getString(s.eqEnabled ? R.string.car_eq_on : R.string.car_eq_bypass),
                s.eqEnabled ? accent : UiStyle.TEXT_SECONDARY,
                s.eqEnabled ? EqStore.withAlpha(accent, 44) : UiStyle.SURFACE_CARD,
                s.eqEnabled ? accent : UiStyle.BORDER_SUBTLE,
                16f);
        powerBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            store.updateSettings(st -> st.eqEnabled = !st.eqEnabled);
            EqService.startOrRefresh(this);
            buildUi();
        });
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.1f);
        lp1.setMarginEnd(UiStyle.dp(this, 8));
        powerRow.addView(powerBtn, lp1);

        TextView hwyBtn = makeBigAction(
                getString(s.highwayBoost ? R.string.car_hwy_on : R.string.car_hwy_off),
                s.highwayBoost ? 0xFF00E676 : UiStyle.TEXT_PRIMARY,
                s.highwayBoost ? 0x3800E676 : UiStyle.SURFACE_CARD,
                s.highwayBoost ? 0xFF00E676 : UiStyle.BORDER_SUBTLE,
                14.5f);
        hwyBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            store.updateSettings(st -> st.highwayBoost = !st.highwayBoost);
            EqService.startOrRefresh(this);
            buildUi();
        });
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.1f);
        lp2.setMarginEnd(UiStyle.dp(this, 8));
        powerRow.addView(hwyBtn, lp2);

        TextView abBtn = makeAbButton(s, UiStyle.SURFACE_CARD, 15f);
        powerRow.addView(abBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.8f));
        root.addView(powerRow);

        presetScroll = new ScrollView(this);
        ScrollView sv = presetScroll;
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        svLp.topMargin = UiStyle.dp(this, 12);
        svLp.bottomMargin = UiStyle.dp(this, 10);
        sv.addView(buildPresetGrid(2, s, active));
        root.addView(sv, svLp);

        if (active != null) {
            LinearLayout bassCard = new LinearLayout(this);
            bassCard.setOrientation(LinearLayout.VERTICAL);
            bassCard.setBackground(UiStyle.roundRect(EqStore.withAlpha(UiStyle.SURFACE_CARD, 221), EqStore.withAlpha(accent, 110), UiStyle.dp(this, 1.2f), UiStyle.dp(this, 18)));
            bassCard.setPadding(UiStyle.dp(this, 16), UiStyle.dp(this, 10), UiStyle.dp(this, 16), UiStyle.dp(this, 10));

            TextView bLabel = new TextView(this);
            bLabel.setText(String.format(Locale.US, getString(R.string.car_bass_boost),
                    EqStore.bassStyleName(active.bassStyle), Math.round(active.bassBoost)));
            bLabel.setTextColor(accent);
            bLabel.setTextSize(14f);
            bLabel.setTypeface(null, android.graphics.Typeface.BOLD);
            bassCard.addView(bLabel);

            SeekBar sb = new SeekBar(this);
            sb.setMax(100);
            sb.setProgress(Math.round(active.bassBoost));
            sb.setContentDescription("Bass boost");
            UiStyle.tintSeekBar(sb, accent);
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    if (store.getSettings().presetLocked) {
                        seekBar.setProgress(Math.round(active.bassBoost));
                        return;
                    }
                    exitSlotBIfActive();
                    active.bassBoost = progress;
                    bLabel.setText(String.format(Locale.US, getString(R.string.car_bass_boost),
                            EqStore.bassStyleName(active.bassStyle), progress));
                    scheduleBassApply();
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {
                    userDragging = true;
                    if (store.getSettings().presetLocked) {
                        KokerStatus.show(CarModeActivity.this, R.string.status_preset_locked);
                    } else {
                        exitSlotBIfActive();
                    }
                }
                @Override public void onStopTrackingTouch(SeekBar seekBar) {
                    userDragging = false;
                    if (store.getSettings().presetLocked) return;
                    flushBassApply();
                    store.addOrUpdatePreset(active);
                    EqService.startOrRefresh(CarModeActivity.this);
                }
            });
            bassSeekBarRef = sb;
            bassCard.addView(sb);
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bLp.bottomMargin = UiStyle.dp(this, 10);
            root.addView(bassCard, bLp);
        }

        root.addView(buildNowPlayingStrip(accent));
        root.addView(buildMediaBar(accent, UiStyle.dp(this, 66)));
    }

    private void buildLandscapeBody(EqStore.Settings s, EqStore.EqPreset active, int accent) {
        LinearLayout split = new LinearLayout(this);
        split.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        spLp.topMargin = UiStyle.dp(this, 10);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setGravity(Gravity.CENTER_HORIZONTAL);
        left.setBackground(UiStyle.roundRect(EqStore.withAlpha(UiStyle.SURFACE_CARD, 221), EqStore.withAlpha(accent, 90), UiStyle.dp(this, 1.2f), UiStyle.dp(this, 20)));
        left.setPadding(UiStyle.dp(this, 10), UiStyle.dp(this, 8), UiStyle.dp(this, 10), UiStyle.dp(this, 8));

        RotaryKnobView bassKnob = new RotaryKnobView(this);
        if (active != null) {
            bassKnob.configure(getString(R.string.car_bass_knob, EqStore.bassStyleName(active.bassStyle).toUpperCase(Locale.US)),
                    0f, 100f, 0f, false,
                    v -> Math.round(v) + "%",
                    new RotaryKnobView.Listener() {
                        @Override public void onValueChanging(float value) {
                            if (store.getSettings().presetLocked) return;
                            userDragging = true;
                            exitSlotBIfActive();
                            active.bassBoost = value;
                            scheduleBassApply();
                        }
                        @Override public void onValueFinished(float value) {
                            userDragging = false;
                            if (store.getSettings().presetLocked) return;
                            exitSlotBIfActive();
                            active.bassBoost = value;
                            flushBassApply();
                            store.addOrUpdatePreset(active);
                            EqService.startOrRefresh(CarModeActivity.this);
                        }
                        @Override public void onLockedTouch() {
                            KokerStatus.show(CarModeActivity.this, R.string.status_preset_locked);
                        }
                    });
            bassKnob.setValue(active.bassBoost);
            bassKnob.setStyle(accent, s.eqEnabled, s.presetLocked);
            bassKnobRef = bassKnob;
        }
        left.addView(bassKnob, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView pwr = makeBigAction(
                getString(s.eqEnabled ? R.string.car_eq_on_short : R.string.car_eq_off_short),
                s.eqEnabled ? accent : UiStyle.TEXT_SECONDARY,
                s.eqEnabled ? EqStore.withAlpha(accent, 45) : UiStyle.SURFACE_ELEV,
                s.eqEnabled ? accent : UiStyle.BORDER_SUBTLE, 14f);
        pwr.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            store.updateSettings(st -> st.eqEnabled = !st.eqEnabled);
            EqService.startOrRefresh(this);
            buildUi();
        });
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, UiStyle.dp(this, 50), 1f);
        pLp.setMarginEnd(UiStyle.dp(this, 6));
        btnRow.addView(pwr, pLp);

        TextView hwy = makeBigAction(
                getString(s.highwayBoost ? R.string.car_hwy_on_short : R.string.car_hwy_short),
                s.highwayBoost ? 0xFF00E676 : UiStyle.TEXT_PRIMARY,
                s.highwayBoost ? 0x3800E676 : UiStyle.SURFACE_ELEV,
                s.highwayBoost ? 0xFF00E676 : UiStyle.BORDER_SUBTLE, 14f);
        hwy.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            store.updateSettings(st -> st.highwayBoost = !st.highwayBoost);
            EqService.startOrRefresh(this);
            buildUi();
        });
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(0, UiStyle.dp(this, 50), 1f);
        hLp.setMarginEnd(UiStyle.dp(this, 6));
        btnRow.addView(hwy, hLp);

        TextView abBtn = makeAbButton(s, UiStyle.SURFACE_ELEV, 14f);
        btnRow.addView(abBtn, new LinearLayout.LayoutParams(0, UiStyle.dp(this, 50), 0.9f));
        left.addView(btnRow);

        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.95f);
        leftLp.setMarginEnd(UiStyle.dp(this, 10));
        split.addView(left, leftLp);

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);

        presetScroll = new ScrollView(this);
        ScrollView sv = presetScroll;
        sv.addView(buildPresetGrid(3, s, active));
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        svLp.bottomMargin = UiStyle.dp(this, 8);
        right.addView(sv, svLp);

        right.addView(buildNowPlayingStrip(accent));
        right.addView(buildMediaBar(accent, UiStyle.dp(this, 58)));
        split.addView(right, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.35f));

        root.addView(split, spLp);
    }

    private GridLayout buildPresetGrid(int cols, EqStore.Settings s, EqStore.EqPreset active) {
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(cols);
        List<EqStore.EqPreset> list = store.getCarPinnedPresets();
        int m = UiStyle.dp(this, 5);
        int cardBg = EqStore.withAlpha(UiStyle.SURFACE_CARD, 221);

        for (EqStore.EqPreset p : list) {
            boolean sel = active != null && p.id.equals(active.id);
            int tileAccent = UiStyle.resolveAccent(s, p);
            TextView tile = makeBigAction(
                    p.name,
                    sel ? tileAccent : UiStyle.TEXT_PRIMARY,
                    sel ? EqStore.withAlpha(tileAccent, 55) : cardBg,
                    sel ? tileAccent : EqStore.withAlpha(tileAccent, 85),
                    17f);
            tile.setOnClickListener(v -> {
                UiStyle.hapticTick(v, this);
                store.setActivePreset(p.id);
                engine.setAbFlatCompare(false);
                engine.triggerSmoothRamp();
                EqService.startOrRefresh(this);
                if (carExtras != null) carExtras.announcePreset(p.name);
                buildUi();
            });
            GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
            glp.width = 0;
            glp.height = UiStyle.dp(this, 76);
            glp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            glp.setMargins(m, m, m, m);
            grid.addView(tile, glp);
        }
        return grid;
    }

    private TextView buildNowPlayingStrip(int accent) {
        nowPlayingTv = new TextView(this);
        nowPlayingTv.setSingleLine(true);
        nowPlayingTv.setEllipsize(TextUtils.TruncateAt.END);
        nowPlayingTv.setGravity(Gravity.CENTER);
        nowPlayingTv.setTextSize(12.5f);
        nowPlayingTv.setTypeface(null, android.graphics.Typeface.BOLD);
        nowPlayingTv.setPadding(UiStyle.dp(this, 12), UiStyle.dp(this, 6), UiStyle.dp(this, 12), UiStyle.dp(this, 6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiStyle.dp(this, 8);
        nowPlayingTv.setLayoutParams(lp);
        nowPlayingTv.setOnClickListener(v -> {
            if (!KokerMediaListenerService.hasMediaAccess(this)) {
                openMediaAccessSettings();
            }
        });
        refreshNowPlayingStrip();
        return nowPlayingTv;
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
                runOnUiThread(CarModeActivity.this::handleWaveHoldPlayPause);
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
        YouTubePlayerView.RemoteBridge inApp = YouTubePlayerView.getActiveRemoteBridge();
        if (inApp != null && inApp.isPlaying()) return false;
        return !KokerMediaListenerService.isPlayingNow(this);
    }

    private void handleWaveGesture(boolean next) {
        if (isFinishing() || isDestroyed()) return;
        EqStore.Settings s = store.getSettingsSnapshot();
        if (!s.waveGestureEnabled) return;
        if (preferLocalPlayer()) {
            LocalMusicPlayer local = LocalMusicPlayer.get(this);
            if (next) local.skipNext(); else local.skipPrev();
        } else {
            YouTubePlayerView.RemoteBridge inApp = preferredBridge();
            if (inApp != null) {
                if (next) inApp.playNext(); else inApp.playPrev();
            } else {
                if (next) KokerMediaListenerService.skipNext(this); else KokerMediaListenerService.skipPrev(this);
            }
        }
        KokerStatus.show(this, next ? R.string.car_track_next : R.string.car_track_prev);
        refreshNowPlayingStrip();
    }

    private void handleWaveHoldPlayPause() {
        if (isFinishing() || isDestroyed()) return;
        EqStore.Settings s = store.getSettingsSnapshot();
        if (!s.waveHoldPlayPause) return;
        if (preferLocalPlayer()) {
            LocalMusicPlayer.get(this).togglePlayPause();
        } else {
            YouTubePlayerView.RemoteBridge inApp = preferredBridge();
            if (inApp != null) {
                inApp.togglePlayPause();
            } else {
                KokerMediaListenerService.playPause(this);
            }
        }
        KokerStatus.show(this, "✋ Wave hold: Play / Pause");
        uiHandler.postDelayed(this::refreshNowPlayingStrip, 250);
    }

    private void handleShakeSkip() {
        if (isFinishing() || isDestroyed()) return;
        EqStore.Settings s = store.getSettingsSnapshot();
        if (!s.shakeSkipEnabled) return;
        if (preferLocalPlayer()) {
            LocalMusicPlayer.get(this).skipNext();
        } else {
            YouTubePlayerView.RemoteBridge inApp = preferredBridge();
            if (inApp != null) {
                inApp.playNext();
            } else {
                KokerMediaListenerService.skipNext(this);
            }
        }
        KokerStatus.show(this, "📳 Shake: next track");
        uiHandler.postDelayed(this::refreshNowPlayingStrip, 350);
    }

    private YouTubePlayerView.RemoteBridge preferredBridge() {
        YouTubePlayerView.RemoteBridge inApp = YouTubePlayerView.getActiveRemoteBridge();
        if (inApp == null || inApp.getNowPlayingLabel() == null) return null;
        if (inApp.isPlaying()) return inApp;
        return !KokerMediaListenerService.isPlayingNow(this) ? inApp : null;
    }

    private void refreshNowPlayingStrip() {
        if (nowPlayingTv == null) return;
        EqStore.Settings s = store.getSettingsSnapshot();
        UiStyle.applyTheme(s.appTheme);
        EqStore.EqPreset active = store.getActivePreset();
        int accent = UiStyle.resolveAccent(s, active);
        int stripBg = EqStore.withAlpha(UiStyle.SURFACE_CARD, 204);

        if (preferLocalPlayer()) {
            LocalMusicPlayer local = LocalMusicPlayer.get(this);
            String lbl = local.getNowPlayingLabel();
            nowPlayingTv.setText(lbl != null ? lbl : "📂 Offline Music");
            nowPlayingTv.setTextColor(accent);
            nowPlayingTv.setBackground(UiStyle.roundRect(stripBg, EqStore.withAlpha(accent, 110), UiStyle.dp(this, 1), UiStyle.dp(this, 12)));
            if (playPauseBtn != null) {
                playPauseBtn.setText(local.isPlaying() ? R.string.car_pause : R.string.car_play);
            }
            return;
        }

        YouTubePlayerView.RemoteBridge inApp = preferredBridge();
        String inAppLabel = inApp != null ? inApp.getNowPlayingLabel() : null;
        if (inApp != null && inAppLabel != null) {
            nowPlayingTv.setText(inAppLabel);
            nowPlayingTv.setTextColor(accent);
            nowPlayingTv.setBackground(UiStyle.roundRect(stripBg, EqStore.withAlpha(accent, 110), UiStyle.dp(this, 1), UiStyle.dp(this, 12)));
            if (playPauseBtn != null) {
                playPauseBtn.setText(inApp.isPlaying() ? R.string.car_pause : R.string.car_play);
            }
            return;
        }

        if (!KokerMediaListenerService.hasMediaAccess(this)) {
            nowPlayingTv.setText(R.string.car_media_warning);
            nowPlayingTv.setTextColor(0xFFFFB300);
            nowPlayingTv.setBackground(UiStyle.roundRect(0x28FFB300, 0xAAFFB300, UiStyle.dp(this, 1), UiStyle.dp(this, 12)));
        } else {
            String np = KokerMediaListenerService.getNowPlayingLabel(this);
            nowPlayingTv.setText(np != null ? np : getString(R.string.car_media_ready));
            nowPlayingTv.setTextColor(np != null ? accent : UiStyle.TEXT_SECONDARY);
            nowPlayingTv.setBackground(UiStyle.roundRect(stripBg, EqStore.withAlpha(accent, 75), UiStyle.dp(this, 1), UiStyle.dp(this, 12)));
        }
        if (playPauseBtn != null && KokerMediaListenerService.hasMediaAccess(this)) {
            boolean playing = KokerMediaListenerService.isPlayingNow(this);
            playPauseBtn.setText(playing ? R.string.car_pause : R.string.car_play);
        }
    }

    private void openMediaAccessSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            KokerStatus.showLong(this, R.string.car_media_access_hint);
        } catch (Throwable t) {
            KokerLog.w(TAG, "notification listener settings unavailable", t);
            KokerStatus.showLong(this, R.string.car_media_access_fallback);
        }
    }

    private LinearLayout buildMediaBar(int accent, int heightPx) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, heightPx));
        int mediaBg = EqStore.withAlpha(UiStyle.SURFACE_CARD, 221);

        TextView prev = makeBigAction(getString(R.string.car_prev), UiStyle.TEXT_PRIMARY, mediaBg, UiStyle.BORDER_SUBTLE, 15.5f);
        prev.setContentDescription(getString(R.string.car_prev_desc));
        prev.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            if (preferLocalPlayer()) {
                LocalMusicPlayer.get(this).skipPrev();
            } else {
                YouTubePlayerView.RemoteBridge inApp = preferredBridge();
                if (inApp != null) {
                    inApp.playPrev();
                } else {
                    KokerMediaListenerService.skipPrev(this);
                }
            }
            uiHandler.postDelayed(this::refreshNowPlayingStrip, 350);
        });

        playPauseBtn = makeBigAction(getString(R.string.car_play_pause), accent, EqStore.withAlpha(accent, 42), accent, 15.5f);
        playPauseBtn.setContentDescription(getString(R.string.car_play_pause_desc));
        playPauseBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            if (preferLocalPlayer()) {
                LocalMusicPlayer.get(this).togglePlayPause();
            } else {
                YouTubePlayerView.RemoteBridge inApp = preferredBridge();
                if (inApp != null) {
                    inApp.togglePlayPause();
                } else {
                    KokerMediaListenerService.playPause(this);
                }
            }
            uiHandler.postDelayed(this::refreshNowPlayingStrip, 250);
        });

        TextView next = makeBigAction(getString(R.string.car_next), UiStyle.TEXT_PRIMARY, mediaBg, UiStyle.BORDER_SUBTLE, 15.5f);
        next.setContentDescription(getString(R.string.car_next_desc));
        next.setOnClickListener(v -> {
            UiStyle.hapticTick(v, this);
            if (preferLocalPlayer()) {
                LocalMusicPlayer.get(this).skipNext();
            } else {
                YouTubePlayerView.RemoteBridge inApp = preferredBridge();
                if (inApp != null) {
                    inApp.playNext();
                } else {
                    KokerMediaListenerService.skipNext(this);
                }
            }
            uiHandler.postDelayed(this::refreshNowPlayingStrip, 350);
        });

        LinearLayout.LayoutParams lpL = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        lpL.setMarginEnd(UiStyle.dp(this, 8));
        LinearLayout.LayoutParams lpM = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.3f);
        lpM.setMarginEnd(UiStyle.dp(this, 8));
        LinearLayout.LayoutParams lpR = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);

        bar.addView(prev, lpL);
        bar.addView(playPauseBtn, lpM);
        bar.addView(next, lpR);
        refreshNowPlayingStrip();
        return bar;
    }

    private TextView makeBigAction(String text, int txtColor, int bgColor, int strokeColor, float sp) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(txtColor);
        tv.setTextSize(sp);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(UiStyle.roundRect(bgColor, strokeColor, UiStyle.dp(this, 1.8f), UiStyle.dp(this, 18)));
        return tv;
    }
}
