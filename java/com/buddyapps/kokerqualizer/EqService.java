package com.buddyapps.kokerqualizer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.audiofx.AudioEffect;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.List;

public class EqService extends Service {
    private static final String TAG = "KokerEqService";
    public static final String CHANNEL_ID = "kokerqualizer_dsp";
    public static final int NOTIF_ID = 1042;

    public static final String ACTION_START = "com.buddyapps.kokerqualizer.START";
    public static final String ACTION_REFRESH = "com.buddyapps.kokerqualizer.REFRESH";
    public static final String ACTION_TOGGLE_POWER = "com.buddyapps.kokerqualizer.TOGGLE_POWER";
    public static final String ACTION_PREV_PRESET = "com.buddyapps.kokerqualizer.PREV_PRESET";
    public static final String ACTION_NEXT_PRESET = "com.buddyapps.kokerqualizer.NEXT_PRESET";
    public static final String ACTION_BT_CONNECTED = "com.buddyapps.kokerqualizer.BT_CONNECTED";
    public static final String ACTION_BT_DISCONNECTED = "com.buddyapps.kokerqualizer.BT_DISCONNECTED";
    public static final String ACTION_STATE_BROADCAST = "com.buddyapps.kokerqualizer.STATE_CHANGED";
    public static final String ACTION_APP_SHUTDOWN = "com.buddyapps.kokerqualizer.APP_SHUTDOWN";

    public static final String EXTRA_BT_ADDRESS = "bt_address";
    public static final String EXTRA_BT_NAME = "bt_name";

    private static final Object BT_LOCK = new Object();
    private static String lastBtConnectAddr = null;
    private static long lastBtConnectMs = 0;
    private static String lastBtDisconnectAddr = null;
    private static long lastBtDisconnectMs = 0;

    private BroadcastReceiver dynamicReceiver;
    private AudioDeviceCallback audioDeviceCallback;
    private BubbleOverlayManager bubbleManager;
    private boolean isForeground = false;
    private boolean wiredPluggedLast = false;
    private final Handler appPollHandler = new Handler(Looper.getMainLooper());
    /** Bumped on every session broadcast so a delayed check from an older one does not fire. */
    private int pendingSessionGen = 0;
    /** AudioPlaybackConfiguration.PLAYER_STATE_STARTED. The compile stub omits the getter. */
    private static final int PLAYER_STATE_STARTED = 2;
    /** AudioPlaybackConfiguration.PLAYER_STATE_PAUSED. */
    private static final int PLAYER_STATE_PAUSED = 3;
    private static final long SESSION_OPEN_RETRY_MS = 350L;
    private static final long SESSION_CLOSE_RETRY_MS = 500L;
    private String lastAutoAppPkg = null;
    private final Runnable appWatchTick = new Runnable() {
        @Override
        public void run() {
            EqStore store = EqStore.get(EqService.this);
            EqStore.Settings s = store.getSettings();
            // Zero wakeups when the feature cannot do anything (audit P2-6).
            if (!s.perAppAutoSwitch) return;
            if (!KokerMediaListenerService.hasMediaAccess(EqService.this)) {
                appPollHandler.postDelayed(this, 15000L);
                return;
            }
            if (s.eqEnabled) {
                String pkg = KokerMediaListenerService.getActivePlayingPackage(EqService.this);
                if (pkg != null && !pkg.equals(lastAutoAppPkg)) {
                    lastAutoAppPkg = pkg;
                    EqStore.AppPresetRule rule = store.findAppRule(pkg);
                    if (rule != null && rule.enabled && rule.presetId != null
                            && !rule.presetId.equals(s.activePresetId)
                            && store.findPreset(rule.presetId) != null) {
                        store.setActivePreset(rule.presetId);
                        EqEngine.get(EqService.this).setAbFlatCompare(false);
                        EqEngine.get(EqService.this).triggerSmoothRamp();
                        EqEngine.get(EqService.this).applyCurrent();
                        updateNotificationAndUi();
                    }
                }
            }
            appPollHandler.postDelayed(this, 3000L);
        }
    };

    private void syncAppWatchSchedule() {
        appPollHandler.removeCallbacks(appWatchTick);
        if (EqStore.get(this).getSettings().perAppAutoSwitch) {
            appPollHandler.postDelayed(appWatchTick, 3000L);
        }
    }

    public static void startOrRefresh(Context ctx) {
        Intent i = new Intent(ctx, EqService.class);
        i.setAction(ACTION_REFRESH);
        try {
            ctx.startForegroundService(i);
        } catch (Throwable t) {
            Log.w(TAG, "startForegroundService blocked: " + t.getMessage());
            EqEngine.get(ctx).applyCurrent();
            KokerWidgetProvider.updateAll(ctx);
            KokerMiniWidgetProvider.updateAll(ctx);
            EqTileService.requestRefresh(ctx);
        }
    }

    public static void shutdownAppAndMusic(Context ctx) {
        Context app = ctx.getApplicationContext();
        // 1. Preserve YouTube sign-in cookies & immediately stop in-app playback
        YouTubePlayerView.flushCookiesNow();
        YouTubePlayerView.RemoteBridge yt = YouTubePlayerView.getActiveRemoteBridge();
        if (yt != null) {
            try { yt.stopAll(); } catch (Throwable ignored) {}
        }
        // 2. Pause all active external music apps (Spotify, YouTube, YT Music, etc.)
        KokerMediaListenerService.pauseAllMedia(app);
        // 3. Tear down DSP engine & visualizer immediately
        EqEngine.get(app).stopVisualizer();
        EqEngine.get(app).releaseDsp();
        // 4. Close MainActivity & CarModeActivity completely (even if backgrounded)
        Intent done = new Intent(ACTION_APP_SHUTDOWN);
        done.setPackage(app.getPackageName());
        app.sendBroadcast(done);
        // 5. Refresh widget/tile, cancel sleep timer silently (no DSP re-init!) & stop EqService
        SleepTimerManager.get(app).cancelSilent();
        KokerWidgetProvider.updateAll(app);
        KokerMiniWidgetProvider.updateAll(app);
        EqTileService.requestRefresh(app);
        try { app.stopService(new Intent(app, EqService.class)); } catch (Throwable ignored) {}
    }

    public static void applyBtRuleDirect(Context ctx, EqStore.BtDeviceRule rule, boolean launchCar) {
        if (rule == null) return;
        EqStore store = EqStore.get(ctx);
        final boolean hasRulePreset = rule.presetId != null && store.findPreset(rule.presetId) != null;
        final String rulePresetId = rule.presetId;
        store.updateSettings(s -> {
            s.eqEnabled = true;
            if (hasRulePreset) s.activePresetId = rulePresetId;
        });
        EqEngine.get(ctx).setAbFlatCompare(false);
        EqEngine.get(ctx).applyCurrent();

        if (rule.setVolume) {
            try {
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                    int target = Math.round((rule.volumePercent / 100f) * max);
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
                }
            } catch (Throwable ignored) {}
        }

        if (launchCar && rule.autoCarMode) {
            try {
                Intent car = new Intent(ctx, CarModeActivity.class);
                car.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                ctx.startActivity(car);
            } catch (Throwable ignored) {}
        }

        KokerWidgetProvider.updateAll(ctx);
        KokerMiniWidgetProvider.updateAll(ctx);
        EqTileService.requestRefresh(ctx);
        Intent b = new Intent(ACTION_STATE_BROADCAST);
        b.setPackage(ctx.getPackageName());
        ctx.sendBroadcast(b);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        bubbleManager = new BubbleOverlayManager(this);
        registerDynamicReceivers();
        registerWiredAudioCallback();
        syncAppWatchSchedule();
        // A countdown that was running when the process died keeps counting (audit P0-3).
        SleepTimerManager.get(this).restorePendingTimer();
    }

    private void registerWiredAudioCallback() {
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        wiredPluggedLast = hasWiredOrUsbOutput(am);
        audioDeviceCallback = new AudioDeviceCallback() {
            @Override
            public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
                checkWiredStateChange(am);
            }
            @Override
            public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
                checkWiredStateChange(am);
            }
        };
        am.registerAudioDeviceCallback(audioDeviceCallback, new Handler(Looper.getMainLooper()));
    }

    private boolean hasWiredOrUsbOutput(AudioManager am) {
        try {
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                        || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                        || t == AudioDeviceInfo.TYPE_USB_HEADSET
                        || t == AudioDeviceInfo.TYPE_USB_DEVICE) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private boolean hasBluetoothOutput(AudioManager am) {
        try {
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                        || t == AudioDeviceInfo.TYPE_BLE_HEADSET
                        || t == AudioDeviceInfo.TYPE_BLE_SPEAKER) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private void checkWiredStateChange(AudioManager am) {
        boolean nowWired = hasWiredOrUsbOutput(am);
        if (nowWired == wiredPluggedLast) return;
        wiredPluggedLast = nowWired;

        EqStore store = EqStore.get(this);
        EqStore.Settings s = store.getSettings();
        if (!s.wiredAutoSwitch) return;

        if (nowWired) {
            final String wiredId = s.wiredPresetId;
            if (wiredId != null && store.findPreset(wiredId) != null) {
                store.updateSettings(st -> {
                    st.eqEnabled = true;
                    st.activePresetId = wiredId;
                });
                EqEngine.get(this).setAbFlatCompare(false);
                EqEngine.get(this).applyCurrent();
                updateNotificationAndUi();
            }
        } else if (!hasBluetoothOutput(am)) {
            if (s.phonePresetId != null && store.findPreset(s.phonePresetId) != null) {
                final String phoneId = s.phonePresetId;
                store.updateSettings(st -> st.activePresetId = phoneId);
                EqEngine.get(this).setAbFlatCompare(false);
                EqEngine.get(this).applyCurrent();
                updateNotificationAndUi();
            }
        }
    }

    private void registerDynamicReceivers() {
        dynamicReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || intent.getAction() == null) return;
                String a = intent.getAction();
                if (AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION.equals(a)) {
                    handleSessionBroadcast(true, intent);
                } else if (AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION.equals(a)) {
                    handleSessionBroadcast(false, intent);
                } else if ("android.media.VOLUME_CHANGED_ACTION".equals(a)) {
                    if (EqStore.get(context).getSettings().autoLoudness) {
                        EqEngine.get(context).applyCurrent();
                        updateNotificationAndUi();
                    }
                } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(a)) {
                    BluetoothDevice dev = extractBtDevice(intent);
                    String addr = safeBtAddress(dev);
                    if (addr != null) handleBtConnected(addr, safeDevName(dev));
                } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(a)) {
                    String addr = safeBtAddress(extractBtDevice(intent));
                    if (addr != null) handleBtDisconnected(addr);
                } else if (BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(a)) {
                    int state = intent.getIntExtra(BluetoothA2dp.EXTRA_STATE, -1);
                    BluetoothDevice dev = extractBtDevice(intent);
                    String addr = safeBtAddress(dev);
                    if (addr != null) {
                        if (state == BluetoothA2dp.STATE_CONNECTED) {
                            handleBtConnected(addr, safeDevName(dev));
                        } else if (state == BluetoothA2dp.STATE_DISCONNECTED) {
                            handleBtDisconnected(addr);
                        }
                    }
                }
            }
        };

        IntentFilter f = new IntentFilter();
        f.addAction("android.media.VOLUME_CHANGED_ACTION");
        f.addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION);
        f.addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION);
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        f.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        // Music apps send these from other processes, so the receiver stays exported.
        // A forged open or close is ignored unless the session is an observed playback.
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(dynamicReceiver, f, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(dynamicReceiver, f);
        }
    }

    private void handleSessionBroadcast(boolean open, Intent intent) {
        int sid = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0);
        if (sid <= 0) return;
        final int gen = ++pendingSessionGen;
        int observation = observePlaybackSession(sid);
        int decision = open
                ? AudioSessionGate.onOpen(observation, legacySessionOpenTrusted(intent))
                : AudioSessionGate.onClose(observation);
        if (decision == AudioSessionGate.ACCEPT) {
            applySessionBroadcast(open, sid);
            return;
        }
        if (decision == AudioSessionGate.REJECT) {
            KokerLog.w(TAG, "ignored audio-session " + (open ? "open " : "close ") + sid);
            return;
        }
        long delay = open ? SESSION_OPEN_RETRY_MS : SESSION_CLOSE_RETRY_MS;
        appPollHandler.postDelayed(() -> {
            if (gen != pendingSessionGen) return;
            int later = observePlaybackSession(sid);
            boolean accept = open ? later > 0 : later <= 0;
            if (accept) {
                applySessionBroadcast(open, sid);
            } else {
                KokerLog.w(TAG, "ignored audio-session " + (open ? "open " : "close ") + sid);
            }
        }, delay);
    }

    private void applySessionBroadcast(boolean open, int sid) {
        if (open) EqEngine.get(this).onExternalSessionOpened(sid);
        else EqEngine.get(this).onExternalSessionClosed(sid);
        updateNotificationAndUi();
    }

    /**
     * @return 1 if this session is started or paused, 0 if playback configs are visible and this
     *         session is not among them, -1 if session ids cannot be read (API below 31, or a
     *         stub). getAudioSessionId and getPlayerState are invoked by reflection because the
     *         compile SDK jar does not declare them.
     */
    private int observePlaybackSession(int sessionId) {
        if (sessionId <= 0) return 0;
        AudioManager am;
        try {
            am = (AudioManager) getSystemService(AUDIO_SERVICE);
        } catch (Throwable t) {
            return -1;
        }
        if (am == null) return -1;
        List<AudioPlaybackConfiguration> configs;
        try {
            configs = am.getActivePlaybackConfigurations();
        } catch (Throwable t) {
            return -1;
        }
        if (configs == null) return -1;
        boolean sawSessionMethod = false;
        for (int i = 0; i < configs.size(); i++) {
            AudioPlaybackConfiguration c = configs.get(i);
            if (c == null) continue;
            Integer sid = invokeInt(c, "getAudioSessionId");
            if (sid == null) continue;
            sawSessionMethod = true;
            if (sid != sessionId) continue;
            Integer state = invokeInt(c, "getPlayerState");
            if (state == null || state == PLAYER_STATE_STARTED || state == PLAYER_STATE_PAUSED) {
                return 1;
            }
        }
        return sawSessionMethod ? 0 : -1;
    }

    /** API below 31 cannot match session ids. Require a package name and some active playback. */
    private boolean legacySessionOpenTrusted(Intent intent) {
        String pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME);
        if (pkg == null || pkg.trim().isEmpty()) return false;
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am == null) return false;
            List<AudioPlaybackConfiguration> configs = am.getActivePlaybackConfigurations();
            return configs != null && !configs.isEmpty();
        } catch (Throwable t) {
            return false;
        }
    }

    private static Integer invokeInt(Object target, String name) {
        try {
            Method m = target.getClass().getMethod(name);
            Object v = m.invoke(target);
            if (v instanceof Integer) return (Integer) v;
        } catch (Throwable ignored) {}
        return null;
    }

    @SuppressWarnings("deprecation")
    public static BluetoothDevice extractBtDevice(Intent intent) {
        if (intent == null) return null;
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
            }
            return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        } catch (Throwable ignored) {
            return null; // BLUETOOTH_CONNECT may have been revoked
        }
    }

    private String safeBtAddress(BluetoothDevice dev) {
        try { return dev == null ? null : dev.getAddress(); }
        catch (SecurityException ignored) { return null; }
    }

    private String safeDevName(BluetoothDevice dev) {
        try {
            String n = dev.getName();
            return n != null ? n : "Bluetooth Device";
        } catch (SecurityException e) {
            return "Bluetooth Device";
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        boolean fgOk = ensureForeground();
        EqStore store = EqStore.get(this);
        String action = intent != null ? intent.getAction() : ACTION_START;

        if (ACTION_TOGGLE_POWER.equals(action)) {
            store.updateSettings(s -> s.eqEnabled = !s.eqEnabled);
            EqEngine.get(this).triggerSmoothRamp();
            EqEngine.get(this).applyCurrent();
        } else if (ACTION_PREV_PRESET.equals(action)) {
            store.cyclePreset(-1);
            EqEngine.get(this).setAbFlatCompare(false);
            EqEngine.get(this).triggerSmoothRamp();
            EqEngine.get(this).applyCurrent();
        } else if (ACTION_NEXT_PRESET.equals(action)) {
            store.cyclePreset(1);
            EqEngine.get(this).setAbFlatCompare(false);
            EqEngine.get(this).triggerSmoothRamp();
            EqEngine.get(this).applyCurrent();
        } else if (ACTION_BT_CONNECTED.equals(action) && intent != null) {
            handleBtConnected(
                    intent.getStringExtra(EXTRA_BT_ADDRESS),
                    intent.getStringExtra(EXTRA_BT_NAME));
        } else if (ACTION_BT_DISCONNECTED.equals(action) && intent != null) {
            handleBtDisconnected(intent.getStringExtra(EXTRA_BT_ADDRESS));
        } else {
            EqEngine.get(this).applyCurrent();
        }

        syncAppWatchSchedule();
        updateNotificationAndUi();
        if (!fgOk) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private void handleBtConnected(String address, String name) {
        if (address == null) return;
        long now = System.currentTimeMillis();
        synchronized (BT_LOCK) {
            if (address.equalsIgnoreCase(lastBtConnectAddr) && (now - lastBtConnectMs) < 3500) {
                return;
            }
            lastBtConnectAddr = address;
            lastBtConnectMs = now;
        }

        EqStore store = EqStore.get(this);
        EqStore.BtDeviceRule rule = store.findBtRule(address);
        if (rule == null || !rule.autoStart) return;

        applyBtRuleDirect(this, rule, true);
        if (store.getSettings().bubbleAutoOnBt && BubbleOverlayManager.canDraw(this)) {
            store.updateSettings(s -> s.bubbleEnabled = true);
        }
        updateNotificationAndUi();
    }

    private void handleBtDisconnected(String address) {
        if (address == null) return;
        long now = System.currentTimeMillis();
        synchronized (BT_LOCK) {
            if (address.equalsIgnoreCase(lastBtDisconnectAddr) && (now - lastBtDisconnectMs) < 3500) {
                return;
            }
            lastBtDisconnectAddr = address;
            lastBtDisconnectMs = now;
        }

        EqStore store = EqStore.get(this);
        EqStore.BtDeviceRule rule = store.findBtRule(address);
        if (rule == null || !rule.autoStart) return;

        String phoneId = store.getSettings().phonePresetId;
        if (phoneId != null && store.findPreset(phoneId) != null) {
            store.updateSettings(s -> s.activePresetId = phoneId);
            EqEngine.get(this).setAbFlatCompare(false);
            EqEngine.get(this).applyCurrent();
            updateNotificationAndUi();
        }
    }

    private boolean ensureForeground() {
        Notification n = buildNotification();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIF_ID, n);
            }
            isForeground = true;
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "startForeground failed: " + t.getMessage());
            return isForeground;
        }
    }

    private void updateNotificationAndUi() {
        if (bubbleManager != null) {
            bubbleManager.syncVisibility();
        }
        if (isForeground) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                try { nm.notify(NOTIF_ID, buildNotification()); } catch (Throwable ignored) {}
            }
        }
        KokerWidgetProvider.updateAll(this);
        KokerMiniWidgetProvider.updateAll(this);
        EqTileService.requestRefresh(this);
        Intent b = new Intent(ACTION_STATE_BROADCAST);
        b.setPackage(getPackageName());
        sendBroadcast(b);
    }

    private Notification buildNotification() {
        EqStore store = EqStore.get(this);
        EqStore.Settings s = store.getSettings();
        EqStore.EqPreset p = store.getActivePreset();
        String presetName = p != null ? p.name : "Flat";
        String status = EqEngine.get(this).getStatusText();

        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 1, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        PendingIntent prevPi = serviceActionPi(ACTION_PREV_PRESET, 2);
        PendingIntent togglePi = serviceActionPi(ACTION_TOGGLE_POWER, 3);
        PendingIntent nextPi = serviceActionPi(ACTION_NEXT_PRESET, 4);

        Notification.Builder nb = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_tile)
                .setContentTitle("Kokerqualizer • " + presetName)
                .setContentText(s.eqEnabled ? status : "Bypassed — Tap to resume")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(null, "◀ Preset", prevPi).build())
                .addAction(new Notification.Action.Builder(null, s.eqEnabled ? "Bypass" : "Enable", togglePi).build())
                .addAction(new Notification.Action.Builder(null, "Preset ▶", nextPi).build());

        return nb.build();
    }

    private PendingIntent serviceActionPi(String action, int reqCode) {
        Intent i = new Intent(this, EqService.class);
        i.setAction(action);
        return PendingIntent.getService(this, reqCode, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void createChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.channel_name),
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription(getString(R.string.channel_description));
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (bubbleManager != null) {
            bubbleManager.onScreenConfigChanged();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onDestroy() {
        isForeground = false;
        appPollHandler.removeCallbacksAndMessages(null);
        try {
            if (Build.VERSION.SDK_INT >= 33) stopForeground(STOP_FOREGROUND_REMOVE);
            else stopForeground(true);
        } catch (Throwable ignored) {}
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_ID);
        } catch (Throwable ignored) {}
        if (bubbleManager != null) {
            bubbleManager.hide();
        }
        if (dynamicReceiver != null) {
            try { unregisterReceiver(dynamicReceiver); } catch (Throwable ignored) {}
        }
        if (audioDeviceCallback != null) {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                try { am.unregisterAudioDeviceCallback(audioDeviceCallback); } catch (Throwable ignored) {}
            }
        }
        EqEngine.get(this).stopVisualizer();
        EqEngine.get(this).releaseDsp();
        // One dispatcher, stopped with the thing that owns it (audit P5-4). KokerWork restarts
        // lazily if an activity that outlives the service still needs background work.
        KokerWork.shutdown();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
