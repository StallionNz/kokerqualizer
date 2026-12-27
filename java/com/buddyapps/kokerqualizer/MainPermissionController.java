package com.buddyapps.kokerqualizer;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.view.Window;

/**
 * Owns the just-in-time permission prompts and their rationale dialogs for the deck.
 *
 * <p>Each permission is asked for at the moment it is needed, with a plain-language reason and a
 * usable "not now" path (audit P5-5). Once a permission has been denied for good the system will not
 * show a prompt again, so that case gets a route to the app's settings page instead of a dialog that
 * does nothing.
 */
class MainPermissionController {
    static final int REQ_AUDIO_PERM = 101;
    static final int REQ_BT_PERM = 102;
    static final int REQ_NOTIF_PERM = 103;

    private static final String PREFS_PERMISSION = "kokerqualizer_permission_prefs";
    private static final String KEY_STARTUP_NOTIF_PROMPTED = "startup_notif_prompted";

    private final Activity activity;
    private AlertDialog activeDialog;
    private boolean detachHooked = false;

    MainPermissionController(Activity activity) {
        this.activity = activity;
    }

    /**
     * Ask for notifications once on first launch without a rationale: this is the one prompt that is
     * expected at startup, so a dialog in front of it would only add a layer.
     */
    void askNotificationPermissionOnStartup() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) return;
        SharedPreferences prefs = activity.getSharedPreferences(PREFS_PERMISSION, Context.MODE_PRIVATE);
        if (prefs.getBoolean(KEY_STARTUP_NOTIF_PROMPTED, false)) return;
        prefs.edit().putBoolean(KEY_STARTUP_NOTIF_PROMPTED, true).apply();
        activity.requestPermissions(
                new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF_PERM);
    }

    void requestAudio() {
        request(Manifest.permission.RECORD_AUDIO, REQ_AUDIO_PERM,
                R.string.perm_audio_title, R.string.perm_audio_why, R.string.perm_audio_without);
    }

    void requestBluetooth() {
        if (Build.VERSION.SDK_INT >= 31) {
            request(Manifest.permission.BLUETOOTH_CONNECT, REQ_BT_PERM,
                    R.string.perm_bt_title, R.string.perm_bt_why, R.string.perm_bt_without);
        }
    }

    void requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33) {
            request(Manifest.permission.POST_NOTIFICATIONS, REQ_NOTIF_PERM,
                    R.string.perm_notif_title, R.string.perm_notif_why, R.string.perm_notif_without);
        }
    }

    /**
     * Record asked-state only once Android actually returns the permission prompt result
     * (so a dismissed/interrupted rationale or startup prompt never falsely locks out future asks).
     */
    void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        SharedPreferences.Editor ed = activity.getSharedPreferences(PREFS_PERMISSION, Context.MODE_PRIVATE).edit();
        boolean wrote = false;
        if (permissions != null) {
            for (String p : permissions) {
                if (p != null && !p.isEmpty()) {
                    ed.putBoolean("asked_" + p, true);
                    wrote = true;
                }
            }
        }
        if (!wrote) {
            if (requestCode == REQ_AUDIO_PERM) {
                ed.putBoolean("asked_" + Manifest.permission.RECORD_AUDIO, true);
                wrote = true;
            } else if (requestCode == REQ_BT_PERM && Build.VERSION.SDK_INT >= 31) {
                ed.putBoolean("asked_" + Manifest.permission.BLUETOOTH_CONNECT, true);
                wrote = true;
            } else if (requestCode == REQ_NOTIF_PERM && Build.VERSION.SDK_INT >= 33) {
                ed.putBoolean("asked_" + Manifest.permission.POST_NOTIFICATIONS, true);
                wrote = true;
            }
        }
        if (wrote) ed.apply();
    }

    void dismissOpenDialogs() {
        if (activeDialog != null) {
            try {
                if (activeDialog.isShowing()) activeDialog.dismiss();
            } catch (Throwable ignored) {}
            activeDialog = null;
        }
    }

    private void ensureDetachCleanupHook() {
        if (detachHooked) return;
        Window w = activity.getWindow();
        View decor = w != null ? w.getDecorView() : null;
        if (decor == null) return;
        detachHooked = true;
        decor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) { dismissOpenDialogs(); }
        });
    }

    private void showTrackedDialog(AlertDialog.Builder builder) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        dismissOpenDialogs();
        ensureDetachCleanupHook();
        AlertDialog dialog = builder.create();
        dialog.setOnDismissListener(d -> {
            if (activeDialog == dialog) activeDialog = null;
        });
        activeDialog = dialog;
        try {
            dialog.show();
        } catch (Throwable t) {
            if (activeDialog == dialog) activeDialog = null;
            KokerLog.w("MainPermission", "could not show permission dialog", t);
        }
    }

    private void request(String permission, int requestCode, int titleRes, int whyRes, int withoutRes) {
        if (activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) return;

        SharedPreferences prefs = activity.getSharedPreferences(PREFS_PERMISSION, Context.MODE_PRIVATE);
        boolean askedBefore = prefs.getBoolean("asked_" + permission, false);
        boolean canPrompt = !askedBefore || activity.shouldShowRequestPermissionRationale(permission);

        if (canPrompt) {
            showTrackedDialog(new AlertDialog.Builder(activity)
                    .setTitle(titleRes)
                    .setMessage(whyRes)
                    .setPositiveButton(R.string.perm_continue, (d, w) ->
                            activity.requestPermissions(new String[]{permission}, requestCode))
                    .setNegativeButton(R.string.perm_not_now,
                            (d, w) -> KokerStatus.showLong(activity, withoutRes)));
            return;
        }

        showTrackedDialog(new AlertDialog.Builder(activity)
                .setTitle(titleRes)
                .setMessage(R.string.perm_denied_message)
                .setPositiveButton(R.string.perm_open_settings, (d, w) -> openAppPermissionSettings())
                .setNegativeButton(R.string.perm_not_now,
                        (d, w) -> KokerStatus.showLong(activity, withoutRes)));
    }

    private void openAppPermissionSettings() {
        try {
            activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + activity.getPackageName())));
        } catch (Throwable t) {
            KokerLog.w("MainActivity", "app details settings unavailable", t);
            KokerStatus.showLong(activity, R.string.perm_settings_fallback);
        }
    }
}
