package com.buddyapps.kokerqualizer;

import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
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
                EqService.startOrRefresh(context);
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
        final String address;
        final String name;
        try {
            address = dev.getAddress();
            name = dev.getName();
        } catch (SecurityException ignored) {
            return;
        }
        if (address == null || address.isEmpty()) return;
        if (isDuplicate(serviceAction + "|" + address)) return;

        EqStore store = EqStore.get(context);
        EqStore.BtDeviceRule rule = store.findBtRule(address);
        if (rule == null || !rule.autoStart) return;

        Intent svc = new Intent(context, EqService.class);
        svc.setAction(serviceAction);
        svc.putExtra(EqService.EXTRA_BT_ADDRESS, address);
        if (name != null) svc.putExtra(EqService.EXTRA_BT_NAME, name);

        try {
            context.startForegroundService(svc);
        } catch (Throwable t) {
            // Android 14+ background FGS restriction fallback: apply rule directly without crashing
            if (EqService.ACTION_BT_CONNECTED.equals(serviceAction)) {
                EqService.applyBtRuleDirect(context, rule, true);
            } else {
                String phoneId = store.getSettings().phonePresetId;
                if (phoneId != null && store.findPreset(phoneId) != null) {
                    store.updateSettings(s -> s.activePresetId = phoneId);
                    EqEngine.get(context).setAbFlatCompare(false);
                    EqEngine.get(context).applyCurrent();
                    KokerWidgetProvider.updateAll(context);
                    KokerMiniWidgetProvider.updateAll(context);
                    EqTileService.requestRefresh(context);
                }
            }
        }
    }
}
