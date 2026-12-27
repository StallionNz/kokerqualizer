package com.buddyapps.kokerqualizer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Facade & shared UI helper kit for all slide-out drawer sub-panels.
 * Individual panel implementations live in {@link PresetPanels},
 * {@link RoutingAndSettingsPanels}, {@link AudioToolsPanels}, and
 * {@link YouTubeDrawerPanel}.
 */
public class DrawerPanels {
    private static final String TAG = "DrawerPanels";
    private static AlertDialog activeDialog;
    private static final Set<View> hookedDecorViews = Collections.newSetFromMap(new WeakHashMap<>());

    public static void dismissActiveDialogs() {
        AlertDialog dlg = activeDialog;
        activeDialog = null;
        if (dlg != null) {
            try {
                if (dlg.isShowing()) dlg.dismiss();
            } catch (Throwable ignored) {}
        }
    }

    static AlertDialog showTrackedDialog(Context ctx, AlertDialog.Builder builder) {
        if (ctx instanceof Activity) {
            Activity act = (Activity) ctx;
            if (act.isFinishing() || act.isDestroyed()) return null;
            Window w = act.getWindow();
            View decor = w != null ? w.getDecorView() : null;
            if (decor != null && hookedDecorViews.add(decor)) {
                decor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                    @Override public void onViewAttachedToWindow(View v) {}
                    @Override public void onViewDetachedFromWindow(View v) {
                        dismissActiveDialogs();
                    }
                });
            }
        }
        dismissActiveDialogs();
        AlertDialog dlg = builder.create();
        dlg.setOnDismissListener(d -> {
            if (activeDialog == dlg) activeDialog = null;
        });
        activeDialog = dlg;
        try {
            dlg.show();
            return dlg;
        } catch (Throwable t) {
            if (activeDialog == dlg) activeDialog = null;
            KokerLog.w(TAG, "could not show drawer dialog", t);
            return null;
        }
    }
    public interface Host {
        void onStateMutated();
        void closePanel();
        void requestExportJson();
        void requestImportJson();
        void requestValidateJson();
        void requestBtPermission();
        void requestAudioPermission();
        void requestNotifPermission();
        SoundTestEngine getSoundTestEngine();

        /** Start a microphone measurement; false when one is already running. */
        boolean startMicMeasurement(MicMeasurementSession.Listener listener, boolean flattenFirst);

        /** Stop the measurement (if any) and put the previous preset back. */
        void stopMicMeasurement();

        boolean isMicMeasurementRunning();

        /** Read-only mic capture / audio-focus state for the Health Check. */
        String getMeasurementDiagnostic();

        void onYtPlayTrack(int index);
        void onYtPlayDirectTrack(YouTubeStore.Track track);
        void onYtSyncNow();
        void onYtPlaylistChanged();
        void onYtFullWebChanged(boolean fullWeb);
        void requestPickLocalMusicFolder();
    }

    interface PresetPickCb { void onPick(String id); }
    interface BoolCb { void onChange(boolean v); }

    // -------------------------------------------------------------------------
    // Panel Delegators (preserve clean public API for callers)
    // -------------------------------------------------------------------------
    public static View buildPresetsPanel(Context ctx, Host host, boolean[] favOnlyRef, String[] searchRef) {
        return PresetPanels.buildPresetsPanel(ctx, host, favOnlyRef, searchRef);
    }

    public static View buildAutoEqPanel(Context ctx, Host host, String[] filterRef) {
        return PresetPanels.buildAutoEqPanel(ctx, host, filterRef);
    }

    public static void showSaveAsDialog(Context ctx, EqStore store, EqStore.EqPreset base, Host host) {
        PresetPanels.showSaveAsDialog(ctx, store, base, host);
    }

    public static void showRenameDialog(Context ctx, EqStore store, EqStore.EqPreset p, Host host) {
        PresetPanels.showRenameDialog(ctx, store, p, host);
    }

    public static void showColorPicker(Context ctx, EqStore store, EqStore.EqPreset p, Host host) {
        PresetPanels.showColorPicker(ctx, store, p, host);
    }

    public static View buildBluetoothPanel(Context ctx, Host host) {
        return RoutingAndSettingsPanels.buildBluetoothPanel(ctx, host);
    }

    public static View buildHealthPanel(Context ctx, Host host) {
        return RoutingAndSettingsPanels.buildHealthPanel(ctx, host);
    }

    public static View buildSettingsPanel(Context ctx, Host host) {
        return RoutingAndSettingsPanels.buildSettingsPanel(ctx, host);
    }

    public static View buildSoundTestPanel(Context ctx, Host host) {
        return AudioToolsPanels.buildSoundTestPanel(ctx, host);
    }

    public static View buildCalibrationPanel(Context ctx, Host host, int[] stepRef, float[] offsetsRef) {
        return AudioToolsPanels.buildCalibrationPanel(ctx, host, stepRef, offsetsRef);
    }

    public static View buildMeasurementPanel(Context ctx, Host host) {
        return AudioToolsPanels.buildMeasurementPanel(ctx, host);
    }

    public static View buildYouTubePanel(Context ctx, Host host, String[] filterRef) {
        return YouTubeDrawerPanel.buildYouTubePanel(ctx, host, filterRef);
    }

    public static void showAddYouTubePlaylistDialog(Context ctx, Host host) {
        YouTubeDrawerPanel.showAddYouTubePlaylistDialog(ctx, host);
    }

    public static View buildLocalMusicPanel(Context ctx, Host host, String[] filterRef) {
        return LocalMusicPanel.buildLocalMusicPanel(ctx, host, filterRef);
    }

    // -------------------------------------------------------------------------
    // Shared Panel Helpers & Backup/Restore Actions
    // -------------------------------------------------------------------------
    public static void saveBackupToDownloads(Context ctx, EqStore store) {
        saveBackupToDownloads(ctx, store, ctx instanceof Host ? (Host) ctx : null);
    }

    public static void saveBackupToDownloads(Context ctx, EqStore store, Host host) {
        if (ctx == null || store == null) return;
        if (Build.VERSION.SDK_INT < 29) {
            Host h = host != null ? host : (ctx instanceof Host ? (Host) ctx : null);
            if (h != null) {
                h.requestExportJson();
            } else {
                KokerStatus.show(ctx, R.string.status_export_need_json);
            }
            return;
        }
        final Context appCtx = ctx.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        KokerWork.submit(() -> {
            ContentResolver cr = appCtx.getContentResolver();
            Uri uri = null;
            try {
                // Privacy-safe local backup (presets, app rules & settings; excludes raw Bluetooth MAC addresses)
                String json = store.exportAllJson(false);
                byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                String requestedName = "kokerqualizer_backup.json";

                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, requestedName);
                cv.put(MediaStore.Downloads.MIME_TYPE, "application/json");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Kokerqualizer");
                cv.put(MediaStore.Downloads.IS_PENDING, 1);

                uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) {
                    throw new IllegalStateException("MediaStore returned null URI");
                }
                try (OutputStream os = cr.openOutputStream(uri)) {
                    if (os == null) {
                        throw new IllegalStateException("Could not open backup output stream");
                    }
                    os.write(bytes);
                    os.flush();
                }

                ContentValues done = new ContentValues();
                done.put(MediaStore.Downloads.IS_PENDING, 0);
                cr.update(uri, done, null, null);

                String finalName = queryDisplayName(cr, uri, requestedName);
                main.post(() -> KokerStatus.showLong(appCtx,
                        appCtx.getString(R.string.status_export_saved_to, finalName)));
            } catch (Throwable t) {
                if (uri != null) {
                    try {
                        cr.delete(uri, null, null);
                    } catch (Throwable delErr) {
                        KokerLog.w(TAG, "failed to clean up orphaned backup URI", delErr);
                    }
                }
                KokerLog.w(TAG, "saveBackupToDownloads failed", t);
                final String reason = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                main.post(() -> KokerStatus.show(appCtx,
                        appCtx.getString(R.string.status_backup_failed, reason)));
            }
        });
    }

    private static String queryDisplayName(ContentResolver cr, Uri uri, String fallback) {
        try (Cursor c = cr.query(uri, new String[]{MediaStore.Downloads.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String name = c.getString(0);
                if (name != null && !name.trim().isEmpty()) return name;
            }
        } catch (Throwable t) {
            KokerLog.w(TAG, "could not query backup display name", t);
        }
        return fallback;
    }

    public static void showRestoreFactoryDialog(Context ctx, EqStore store, Host host) {
        showTrackedDialog(ctx, new AlertDialog.Builder(ctx)
                .setTitle(R.string.dialog_restore_factory_title)
                .setMessage(R.string.dialog_restore_factory_message)
                .setPositiveButton(R.string.dialog_restore_factory_confirm, (d, w) -> {
                    if (store.getSettings().presetLocked) {
                        KokerStatus.show(ctx, R.string.status_preset_locked);
                        return;
                    }
                    int n = store.restoreFactoryPresets();
                    EqService.startOrRefresh(ctx);
                    KokerStatus.show(ctx, ctx.getString(R.string.status_factory_restored, n));
                    host.onStateMutated();
                })
                .setNegativeButton(R.string.dialog_cancel, null));
    }

    static void addSmallAction(Context ctx, LinearLayout row, String label,
                               boolean active, int accent, int rightMargin, View.OnClickListener l) {
        TextView tv = UiStyle.makePill(ctx, label, active, accent);
        tv.setTextSize(11f);
        tv.setPadding(UiStyle.dp(ctx, 9), UiStyle.dp(ctx, 5), UiStyle.dp(ctx, 9), UiStyle.dp(ctx, 5));
        tv.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            l.onClick(v);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(rightMargin);
        row.addView(tv, lp);
    }

    static Spinner makePresetSpinner(Context ctx, List<EqStore.EqPreset> presets,
                                     String currentId, PresetPickCb cb) {
        List<String> names = new ArrayList<>();
        int sel = 0;
        for (int i = 0; i < presets.size(); i++) {
            names.add(presets.get(i).name);
            if (presets.get(i).id.equals(currentId)) sel = i;
        }
        Spinner sp = new Spinner(ctx);
        sp.setBackground(UiStyle.roundRect(UiStyle.SURFACE_ELEV, UiStyle.BORDER_SUBTLE, UiStyle.dp(ctx, 1), UiStyle.dp(ctx, 12)));
        ArrayAdapter<String> ad = new ArrayAdapter<String>(ctx, android.R.layout.simple_spinner_item, names) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                tv.setTextColor(UiStyle.TEXT_PRIMARY);
                tv.setTextSize(14f);
                tv.setPadding(UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 10), UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 10));
                return tv;
            }
            @Override
            public View getDropDownView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getDropDownView(position, convertView, parent);
                tv.setTextColor(UiStyle.TEXT_PRIMARY);
                tv.setBackgroundColor(UiStyle.SURFACE_ELEV);
                tv.setTextSize(14f);
                tv.setPadding(UiStyle.dp(ctx, 14), UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 14), UiStyle.dp(ctx, 12));
                return tv;
            }
        };
        sp.setAdapter(ad);
        sp.setSelection(sel, false);
        final int initialPos = sel;
        final String[] lastId = new String[]{currentId};
        final boolean[] initialized = new boolean[]{false};
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                if (!initialized[0]) {
                    initialized[0] = true;
                    if (pos == initialPos) return;
                }
                if (pos >= 0 && pos < presets.size()) {
                    String pickedId = presets.get(pos).id;
                    if (pickedId == null || pickedId.equals(lastId[0])) return;
                    lastId[0] = pickedId;
                    cb.onPick(pickedId);
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        return sp;
    }

    static void stylePlayBtn(Context ctx, TextView playBtn, boolean playing, int accent) {
        playBtn.setText(playing ? "■  STOP TEST TONE" : "▶  START TEST TONE");
        playBtn.setTextColor(playing ? 0xFFFF5252 : accent);
        playBtn.setTextSize(15f);
        playBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        playBtn.setGravity(Gravity.CENTER);
        playBtn.setPadding(0, UiStyle.dp(ctx, 14), 0, UiStyle.dp(ctx, 14));
        playBtn.setBackground(UiStyle.roundRect(
                playing ? 0x33FF1744 : EqStore.withAlpha(accent, 38),
                playing ? 0xFFFF5252 : accent,
                UiStyle.dp(ctx, 1.5f), UiStyle.dp(ctx, 16)));
    }

    static void addSettingSwitch(Context ctx, LinearLayout parent, String label,
                                 boolean checked, BoolCb cb) {
        Switch sw = new Switch(ctx);
        sw.setText(label);
        sw.setTextColor(UiStyle.TEXT_PRIMARY);
        sw.setTextSize(13.5f);
        sw.setChecked(checked);
        sw.setPadding(0, UiStyle.dp(ctx, 8), 0, UiStyle.dp(ctx, 8));
        sw.setOnCheckedChangeListener((b, v) -> cb.onChange(v));
        parent.addView(sw);
    }

    static LinearLayout makeCard(Context ctx, int borderColor) {
        LinearLayout c = new LinearLayout(ctx);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, EqStore.withAlpha(borderColor, 110), UiStyle.dp(ctx, 1.2f), UiStyle.dp(ctx, 18)));
        c.setPadding(UiStyle.dp(ctx, 14), UiStyle.dp(ctx, 14), UiStyle.dp(ctx, 14), UiStyle.dp(ctx, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiStyle.dp(ctx, 12);
        c.setLayoutParams(lp);
        return c;
    }
}
