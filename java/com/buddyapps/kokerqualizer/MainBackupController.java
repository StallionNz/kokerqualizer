package com.buddyapps.kokerqualizer;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Owns preset backup export/import: the SAF picker intents, the off-main-thread file work and the
 * result banners, so {@code MainActivity} only forwards {@code onActivityResult} to it.
 */
class MainBackupController {
    interface Host {
        /** Imported settings can change band mode / car-sub layout, so the deck must resync. */
        void onImportApplied();

        boolean isHostGone();
    }

    static final int REQ_EXPORT_JSON = 201;
    static final int REQ_IMPORT_JSON = 202;

    private static final int MAX_IMPORT_BYTES = 2 * 1024 * 1024;

    private final Activity activity;
    private final EqStore store;
    private final Host host;

    MainBackupController(Activity activity, EqStore store, Host host) {
        this.activity = activity;
        this.store = store;
        this.host = host;
    }

    void requestExport() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/json");
        i.putExtra(Intent.EXTRA_TITLE, "kokerqualizer_backup.json");
        try {
            activity.startActivityForResult(i, REQ_EXPORT_JSON);
        } catch (Throwable t) {
            try {
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("text/plain");
                share.putExtra(Intent.EXTRA_TEXT, store.exportAllJson());
                activity.startActivity(Intent.createChooser(share, "Export Kokerqualizer Backup"));
            } catch (Throwable t2) {
                KokerStatus.show(activity, R.string.status_backup_no_app);
            }
        }
    }

    void requestImport() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            activity.startActivityForResult(i, REQ_IMPORT_JSON);
        } catch (Throwable t) {
            KokerStatus.show(activity, R.string.status_file_picker_unavailable);
        }
    }

    /** @return true when this result belonged to the backup flow. */
    boolean handleActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_EXPORT_JSON && requestCode != REQ_IMPORT_JSON) return false;
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return true;

        Uri uri = data.getData();
        if (requestCode == REQ_EXPORT_JSON) {
            writeBackup(uri);
        } else {
            readBackup(uri);
        }
        return true;
    }

    private void writeBackup(Uri exportUri) {
        KokerWork.submit(() -> {
            String message = activity.getString(R.string.status_export_failed);
            try (OutputStream os = activity.getContentResolver().openOutputStream(exportUri)) {
                if (os != null) {
                    os.write(store.exportAllJson().getBytes(StandardCharsets.UTF_8));
                    message = activity.getString(R.string.status_export_done);
                }
            } catch (Throwable t) {
                message = activity.getString(R.string.status_export_failed_reason, t.getMessage());
            }
            final String resultMessage = message;
            activity.runOnUiThread(() -> {
                if (host.isHostGone()) return;
                KokerStatus.show(activity, resultMessage);
            });
        });
    }

    private void readBackup(Uri importUri) {
        KokerWork.submit(() -> {
            boolean ok = false;
            String message = activity.getString(R.string.status_import_failed);
            // Reading up to 2 MB of SAF content on the main thread can trigger an ANR.
            try (InputStream is = activity.getContentResolver().openInputStream(importUri)) {
                if (is != null) {
                    BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) {
                        sb.append(line).append('\n');
                        if (sb.length() > MAX_IMPORT_BYTES) {
                            throw new IllegalArgumentException("Backup file too large (>2 MB)");
                        }
                    }
                    int count = store.importJson(sb.toString());
                    message = activity.getString(R.string.status_import_done, count);
                    ok = true;
                }
            } catch (Throwable t) {
                String reason = t.getMessage();
                message = (reason == null || reason.isEmpty())
                        ? activity.getString(R.string.status_import_failed)
                        : activity.getString(R.string.status_import_failed_reason, reason);
            }
            final String resultMessage = message;
            final boolean imported = ok;
            activity.runOnUiThread(() -> {
                if (host.isHostGone()) return;
                if (imported) host.onImportApplied();
                KokerStatus.show(activity, resultMessage);
            });
        });
    }
}
