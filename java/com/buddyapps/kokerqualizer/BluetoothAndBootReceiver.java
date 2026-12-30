package com.buddyapps.kokerqualizer;

import android.Manifest;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;

/**
 * Exported receiver for platform-protected broadcasts only: boot and the Bluetooth
 * ACL/A2DP stack. The audio-effect session actions are handled by EqService's runtime
 * receiver instead, so no app can reach this component to drive session attach/detach or
 * to inject arbitrary extras (audit P1-1).
 */
public class BluetoothAndBootReceiver extends BroadcastReceiver {
    /**
     * Audit P1-1: the ACL and A2DP callbacks for one connection arrive as separate broadcasts, and a
     * hostile app that can reach these protected actions could otherwise start the service in a loop.
     * The same (action, address) inside this window is treated as one event.
     */
    private static final long DEDUPE_WINDOW_MS = 4000L;
    private static final Object DEDUPE_LOCK = new Object();
    private static String lastForwardKey = null;
    private static long lastForwardAt = 0L;

    private static boolean isDuplicate(String key) {
        long now = SystemClock.elapsedRealtime();
        synchronized (DEDUPE_LOCK) {
            if (key.equals(lastForwardKey) && now - lastForwardAt < DEDUPE_WINDOW_MS) return true;
            lastForwardKey = key;
            lastForwardAt = now;
            return false;
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        EqStore store = EqStore.get(context);

        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            if (store.getSettings().startOnBoot) {
                // targetSdk 36: a mediaPlayback FGS started from BOOT_COMPLETED is blocked on API 35+.
                if (Build.VERSION.SDK_INT >= 35) {
                    KokerLog.w("KokerBoot", "skipped mediaPlayback foreground start from BOOT_COMPLETED");
                    try {
                        EqEngine.get(context).applyCurrent();
                    } catch (Throwable t) {
                        KokerLog.w("KokerBoot", "boot applyCurrent failed", t);
                    }
                    KokerWidgetProvider.updateAll(context);
                    KokerMiniWidgetProvider.updateAll(context);
                    EqTileService.requestRefresh(context);
                } else {
                    EqService.startOrRefresh(context);
                }
            }
            return;
        }

        if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
            BluetoothDevice dev = EqService.extractBtDevice(intent);
            if (dev != null) forwardBt(context, EqService.ACTION_BT_CONNECTED, dev);
        } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) {
            BluetoothDevice dev = EqService.extractBtDevice(intent);
            if (dev != null) forwardBt(context, EqService.ACTION_BT_DISCONNECTED, dev);
        } else if (BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(action)) {
            int state = intent.getIntExtra(BluetoothA2dp.EXTRA_STATE, -1);
            BluetoothDevice dev = EqService.extractBtDevice(intent);
            if (dev != null) {
                if (state == BluetoothA2dp.STATE_CONNECTED) {
                    forwardBt(context, EqService.ACTION_BT_CONNECTED, dev);
                } else if (state == BluetoothA2dp.STATE_DISCONNECTED) {
                    forwardBt(context, EqService.ACTION_BT_DISCONNECTED, dev);
                }
            }
        }
    }

    private void forwardBt(Context context, String serviceAction, BluetoothDevice dev) {
        // getAddress() and getName() both require BLUETOOTH_CONNECT on Android 12+;
        // the user can revoke it while a paired-device broadcast is in flight.
        if (Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(
                Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        final String address;
        final String name;
        try {
            address = dev.getAddress();
            name = dev.getName();
        } catch (SecurityException e) {
            KokerLog.w("KokerBt", "Bluetooth device address unavailable", e);
            return;
        }
        if (address == null || address.isEmpty()) return;
        if (isDuplicate(serviceAction + "|" + address)) return;

        EqStore store = EqStore.get(context);
        EqStore.Settings s = store.getSettings();
        EqStore.BtDeviceRule rule = store.findBtRule(address);
        boolean forward = (rule != null && rule.autoStart) || s.btAutoSwitch || s.outputProfilesEnabled;
        if (!forward) return;

        Intent svc = new Intent(context, EqService.class);
        svc.setAction(serviceAction);
        svc.putExtra(EqService.EXTRA_BT_ADDRESS, address);
        if (name != null) svc.putExtra(EqService.EXTRA_BT_NAME, name);

        try {
            context.startForegroundService(svc);
        } catch (Throwable t) {
            KokerLog.w("KokerBt", "Bluetooth foreground start blocked", t);
            // Android 14+ background FGS restriction fallback: apply the same route without crashing.
            if (EqService.ACTION_BT_CONNECTED.equals(serviceAction)) {
                if (rule != null && rule.autoStart) {
                    EqService.applyBtRuleDirect(context, rule, true);
                } else {
                    EqService.applyRoutedPreset(context, EqStore.OUTPUT_BT, true);
                }
            } else {
                int type = EqStore.OUTPUT_SPEAKER;
                try {
                    type = EqEngine.get(context).getActiveOutputType();
                } catch (Throwable ignored) {}
                EqService.applyRoutedPreset(context, type, false);
            }
        }
    }
}
