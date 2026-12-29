package com.buddyapps.kokerqualizer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Owns preset backup export, import and dry-run validation: the SAF picker intents, the
 * off-main-thread file work and the result banners/dialogs, so {@code MainActivity} only forwards
 * {@code onActivityResult} to it.
 */
class MainBackupController {
    interface Host {
        /** Imported settings can change band mode / car-sub layout, so the deck must resync. */
        void onImportApplied();

        boolean isHostGone();
    }

    static final int REQ_EXPORT_JSON = 201;
    static final int REQ_IMPORT_JSON = 202;
    static final int REQ_VALIDATE_JSON = 203;

    private static final int MAX_IMPORT_BYTES = EqStore.MAX_BACKUP_BYTES;

    private final Activity activity;
    private final EqStore store;
    private final Host host;

    MainBackupController(Activity activity, EqStore store, Host host) {
        this.activity = activity;
        this.store = store;
        this.host = host;
    }

    void requestExport() {
        // Full export carries Bluetooth rule device addresses (MACs); warn before it leaves.
        new AlertDialog.Builder(activity)
                .setTitle("Export full backup?")
                .setMessage("This backup includes Bluetooth device addresses (MACs) from "
                        + "your Bluetooth rules. Only share it with people you trust. "
                        + "The Downloads backup in the drawer excludes them.")
                .setPositiveButton("Export", (d, w) -> startExport())
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    private void startExport() {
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
        openJsonPicker(REQ_IMPORT_JSON);
    }

    void requestValidate() {
        openJsonPicker(REQ_VALIDATE_JSON);
    }

    private void openJsonPicker(int requestCode) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            activity.startActivityForResult(i, requestCode);
        } catch (Throwable t) {
            KokerStatus.show(activity, R.string.status_file_picker_unavailable);
        }
    }

    /** @return true when this result belonged to the backup flow. */
    boolean handleActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_EXPORT_JSON
                && requestCode != REQ_IMPORT_JSON
                && requestCode != REQ_VALIDATE_JSON) {
            return false;
        }
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return true;

        Uri uri = data.getData();
        if (requestCode == REQ_EXPORT_JSON) {
            writeBackup(uri);
        } else if (requestCode == REQ_VALIDATE_JSON) {
            validateBackup(uri);
        } else {
            readBackup(uri);
        }
        return true;
    }

    /**
     * Reads up to {@link #MAX_IMPORT_BYTES} raw bytes before UTF-8 decoding so a multi-byte
     * file cannot slip past the 2 MB backup cap.
     */
    private String readBoundedUtf8(Uri uri) throws Exception {
        try (InputStream is = activity.getContentResolver().openInputStream(uri)) {
            if (is == null) return null;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int total = 0;
            int n;
            while ((n = is.read(buf)) != -1) {
                if (total + n > MAX_IMPORT_BYTES) {
                    throw new IllegalArgumentException("Backup file too large (>2 MB)");
                }
                bos.write(buf, 0, n);
                total += n;
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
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
            String content = null;
            String readErr = null;
            try {
                content = readBoundedUtf8(importUri);
                if (content == null) readErr = activity.getString(R.string.status_validate_unreadable);
            } catch (Throwable t) {
                readErr = t.getMessage();
            }
            if (readErr != null) {
                final String err = readErr;
                activity.runOnUiThread(() -> {
                    if (host.isHostGone()) return;
                    KokerStatus.show(activity, activity.getString(R.string.status_import_failed_reason, err));
                });
                return;
            }
            final String jsonText = content;
            final EqStore.ImportDiffResult diff = store.computeImportDiff(jsonText);
            activity.runOnUiThread(() -> {
                if (host.isHostGone() || activity.isFinishing() || activity.isDestroyed()) return;
                if (!diff.validation.valid) {
                    String err = diff.validation.error != null ? diff.validation.error
                            : activity.getString(R.string.status_import_failed);
                    KokerStatus.show(activity, activity.getString(R.string.status_import_failed_reason, err));
                    return;
                }
                showImportDiffPreviewDialog(jsonText, diff);
            });
        });
    }

    private void showImportDiffPreviewDialog(String jsonText, EqStore.ImportDiffResult diff) {
        EqStore.BackupValidationResult res = diff.validation;
        StringBuilder sb = new StringBuilder();
        sb.append("Ready to import ");
        sb.append(res.formatVersion > 0 ? ("Backup v" + res.formatVersion) : "Legacy Backup");
        sb.append(":\n\n");
        sb.append("• +").append(diff.addedCount).append(" new preset(s)");
        if (!diff.addedNames.isEmpty()) {
            sb.append(" (").append(summarizeNames(diff.addedNames)).append(")");
        }
        sb.append("\n• ↻ ").append(diff.updatedCount).append(" existing preset(s) to update");
        if (!diff.updatedNames.isEmpty()) {
            sb.append(" (").append(summarizeNames(diff.updatedNames)).append(")");
        }
        if (res.btRuleCount > 0) sb.append("\n• ").append(res.btRuleCount).append(" Bluetooth rule(s)");
        if (res.appRuleCount > 0) sb.append("\n• ").append(res.appRuleCount).append(" per-app rule(s)");
        sb.append("\n• Global Settings included: ").append(res.hasSettings ? "Yes" : "No");
        if (!res.automationWarnings.isEmpty()) {
            sb.append("\n\n⚠ This backup switches on automation:");
            for (String w : res.automationWarnings) sb.append("\n• ").append(w);
        }
        if (!res.warnings.isEmpty()) {
            sb.append("\n\nWarnings:");
            for (String w : res.warnings) sb.append("\n• ").append(w);
        }

        new AlertDialog.Builder(activity)
                .setTitle("Import Backup Preview")
                .setMessage(sb.toString())
                .setPositiveButton("Apply Import", (d, w) -> applyConfirmedImport(jsonText))
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    private static String summarizeNames(java.util.List<String> names) {
        StringBuilder sb = new StringBuilder();
        int cap = Math.min(3, names.size());
        for (int i = 0; i < cap; i++) {
            if (i > 0) sb.append(", ");
            sb.append(names.get(i));
        }
        if (names.size() > cap) sb.append(" +").append(names.size() - cap).append(" more");
        return sb.toString();
    }

    private void applyConfirmedImport(String content) {
        KokerWork.submit(() -> {
            boolean ok = false;
            String message = activity.getString(R.string.status_import_failed);
            try {
                int count = store.importJson(content);
                message = activity.getString(R.string.status_import_done, count);
                ok = true;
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

    /**
     * Dry-run backup check (PR2): parses via {@link EqStore#validateBackupJson(String)} without
     * calling {@code importJson}, {@code save} or {@code onImportApplied}.
     */
    private void validateBackup(Uri validateUri) {
        KokerWork.submit(() -> {
            EqStore.BackupValidationResult result;
            try {
                String content = readBoundedUtf8(validateUri);
                result = (content == null)
                        ? EqStore.BackupValidationResult.invalid(
                                activity.getString(R.string.status_validate_unreadable))
                        : EqStore.validateBackupJson(content);
            } catch (Throwable t) {
                String reason = t.getMessage();
                result = EqStore.BackupValidationResult.invalid(
                        (reason == null || reason.isEmpty())
                                ? activity.getString(R.string.status_validate_unreadable)
                                : reason);
            }
            final EqStore.BackupValidationResult res = result;
            activity.runOnUiThread(() -> {
                if (host.isHostGone() || activity.isFinishing() || activity.isDestroyed()) return;
                presentValidationResult(res);
            });
        });
    }

    private void presentValidationResult(EqStore.BackupValidationResult res) {
        final String title;
        final String body;
        final String banner;
        if (!res.valid) {
            String err = (res.error == null || res.error.isEmpty())
                    ? activity.getString(R.string.status_validate_unreadable)
                    : res.error;
            title = activity.getString(R.string.dialog_validate_fail_title);
            body = activity.getString(R.string.dialog_validate_fail_body, err);
            banner = activity.getString(R.string.status_validate_failed, err);
        } else {
            boolean hasWarnings = !res.warnings.isEmpty();
            title = activity.getString(hasWarnings
                    ? R.string.dialog_validate_warn_title
                    : R.string.dialog_validate_ok_title);

            String kind;
            if (res.singlePreset) {
                kind = res.formatVersion > 0
                        ? activity.getString(R.string.dialog_validate_kind_single, res.formatVersion)
                        : activity.getString(R.string.dialog_validate_kind_single_legacy);
            } else {
                kind = res.formatVersion > 0
                        ? activity.getString(R.string.dialog_validate_kind_full, res.formatVersion)
                        : activity.getString(R.string.dialog_validate_kind_full_legacy);
            }

            String settingsLabel = activity.getString(
                    res.hasSettings ? R.string.dialog_validate_yes : R.string.dialog_validate_no);
            StringBuilder sb = new StringBuilder();
            sb.append(kind).append("\n\n");
            sb.append(activity.getString(R.string.dialog_validate_counts,
                    res.presetCount, res.btRuleCount, res.appRuleCount, settingsLabel));
            if (hasWarnings) {
                sb.append("\n\n")
                        .append(activity.getString(R.string.dialog_validate_warnings_header));
                for (String w : res.warnings) {
                    sb.append("\n• ").append(w);
                }
            }
            sb.append("\n\n").append(activity.getString(R.string.dialog_validate_dry_run_note));
            body = sb.toString();

            if (hasWarnings) {
                banner = activity.getString(R.string.status_validate_warn,
                        res.presetCount, res.warnings.size());
            } else if (res.formatVersion > 0) {
                banner = activity.getString(R.string.status_validate_ok,
                        res.presetCount, res.formatVersion);
            } else {
                banner = activity.getString(R.string.status_validate_ok_legacy, res.presetCount);
            }
        }

        KokerStatus.show(activity, banner);
        try {
            new AlertDialog.Builder(activity)
                    .setTitle(title)
                    .setMessage(body)
                    .setPositiveButton(R.string.dialog_validate_close, null)
                    .show();
        } catch (Throwable ignored) {}
    }
}
