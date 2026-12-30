package com.buddyapps.kokerqualizer;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Presets Library, Auto-EQ Headphone/Speaker Profile Directory, and preset
 * management dialogs (Save As, Rename, Color Picker, Tags/Notes, Share Codes).
 */
class PresetPanels {

    static View buildPresetsPanel(Context ctx, DrawerPanels.Host host, boolean[] favOnlyRef, String[] searchRef) {
        EqStore store = EqStore.get(ctx);
        EqStore.Settings settings = store.getSettings();
        EqStore.EqPreset active = store.getActivePreset();
        int accent = UiStyle.resolveAccent(settings, active);

        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);

        TextView favFilter = UiStyle.makePill(ctx, favOnlyRef[0] ? "★ Favorites" : "☆ All", favOnlyRef[0], accent);
        favFilter.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            favOnlyRef[0] = !favOnlyRef[0];
            host.onStateMutated();
        });
        actions.addView(favFilter);

        actions.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        int leftGap = UiStyle.dp(ctx, 6);
        if (settings.showPresetPowerTools) {
            TextView blendBtn = UiStyle.makePill(ctx, "🧬 Blend", false, accent);
            blendBtn.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                showBlendPresetsDialog(ctx, store, host);
            });
            actions.addView(blendBtn, UiStyle.wrapLp(0, leftGap));
        }

        TextView saveNew = UiStyle.makePill(ctx, "+ Save As", true, accent);
        saveNew.setOnClickListener(v -> showSaveAsDialog(ctx, store, active, host));
        actions.addView(saveNew);

        TextView restoreBtn = UiStyle.makePill(ctx, "↺ Factory", false, accent);
        restoreBtn.setOnClickListener(v -> {
            if (store.getSettings().presetLocked) {
                KokerStatus.show(ctx, R.string.status_preset_locked);
                return;
            }
            DrawerPanels.showRestoreFactoryDialog(ctx, store, host);
        });
        actions.addView(restoreBtn, UiStyle.wrapLp(leftGap, 0));
        wrap.addView(actions);

        // Preset Search & Tag Filter Bar
        LinearLayout searchRow = new LinearLayout(ctx);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText sEt = new EditText(ctx);
        sEt.setHint(R.string.preset_search_hint);
        sEt.setText(searchRef[0]);
        sEt.setTextColor(UiStyle.TEXT_PRIMARY);
        sEt.setHintTextColor(UiStyle.TEXT_MUTED);
        sEt.setTextSize(13f);
        sEt.setSingleLine(true);
        sEt.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE, UiStyle.dp(ctx, 1), UiStyle.dp(ctx, 14)));
        sEt.setPadding(UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 8));
        searchRow.addView(sEt, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView goFind = UiStyle.makePill(ctx, "Find", false, accent);
        goFind.setOnClickListener(v -> {
            searchRef[0] = sEt.getText().toString().trim();
            host.onStateMutated();
        });
        searchRow.addView(goFind, UiStyle.wrapLp(leftGap, 0));
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = UiStyle.dp(ctx, 10);
        wrap.addView(searchRow, srLp);

        // Row 1: JSON Export / Import
        LinearLayout ioRow = new LinearLayout(ctx);
        ioRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams ioLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ioLp.topMargin = UiStyle.dp(ctx, 10);
        ioLp.bottomMargin = UiStyle.dp(ctx, 6);

        TextView expBtn = UiStyle.makePill(ctx, "Export JSON", false, accent);
        expBtn.setOnClickListener(v -> host.requestExportJson());
        TextView impBtn = UiStyle.makePill(ctx, "Import JSON", false, accent);
        impBtn.setOnClickListener(v -> host.requestImportJson());

        int pGapPx = UiStyle.dp(ctx, 6);
        ioRow.addView(expBtn, UiStyle.rowLp(1f, pGapPx));
        ioRow.addView(impBtn, UiStyle.rowLp(1f, 0));
        wrap.addView(ioRow, ioLp);

        // Row 2: Dry-Run Validate Backup / 1-Tap Downloads Backup
        LinearLayout valRow = new LinearLayout(ctx);
        valRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams valLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        valLp.bottomMargin = UiStyle.dp(ctx, 6);

        TextView valBtn = UiStyle.makePill(ctx, ctx.getString(R.string.preset_validate_backup), false, accent);
        valBtn.setOnClickListener(v -> host.requestValidateJson());
        TextView dlBakBtn = UiStyle.makePill(ctx, "⬇ Backup", false, accent);
        dlBakBtn.setOnClickListener(v -> DrawerPanels.saveBackupToDownloads(ctx, store));
        valRow.addView(valBtn, UiStyle.rowLp(1f, pGapPx));
        valRow.addView(dlBakBtn, UiStyle.rowLp(1f, 0));
        wrap.addView(valRow, valLp);

        // Row 2: Short Copy/Paste Preset Share Codes
        LinearLayout codeRow = new LinearLayout(ctx);
        codeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        crLp.bottomMargin = UiStyle.dp(ctx, 12);

        TextView copyCodeBtn = UiStyle.makePill(ctx, "📋 Copy Code", false, accent);
        copyCodeBtn.setOnClickListener(v -> {
            if (active == null) return;
            String code = AutoEqCatalog.encodeShareCode(active);
            try {
                ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("Kokerqualizer Preset", code));
                    KokerStatus.show(ctx, ctx.getString(R.string.status_preset_copied, active.name));
                } else {
                    KokerLog.w("PresetPanels", "clipboard service missing");
                    KokerStatus.show(ctx, R.string.status_preset_code_invalid);
                }
            } catch (Throwable t) {
                KokerLog.w("PresetPanels", "clipboard copy failed", t);
                KokerStatus.show(ctx, R.string.status_preset_code_invalid);
            }
        });
        TextView pasteCodeBtn = UiStyle.makePill(ctx, "📥 Paste Code", false, accent);
        pasteCodeBtn.setOnClickListener(v -> showPasteShareCodeDialog(ctx, store, host));
        codeRow.addView(copyCodeBtn, UiStyle.rowLp(1f, pGapPx));
        codeRow.addView(pasteCodeBtn, UiStyle.rowLp(1f, 0));
        wrap.addView(codeRow, crLp);

        List<EqStore.EqPreset> rawList = store.getPresets();
        if (settings.showPresetPowerTools) {
            // Smart Sort Chip Row
            HorizontalScrollView sortScroll = new HorizontalScrollView(ctx);
            sortScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout sortRow = new LinearLayout(ctx);
            sortRow.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < EqStore.SORT_LABELS.length; i++) {
                final int mode = i;
                TextView sp = UiStyle.makePill(ctx, EqStore.SORT_LABELS[i], settings.presetSortMode == i, accent);
                sp.setTextSize(10.5f);
                sp.setPadding(UiStyle.dp(ctx, 9), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 9), UiStyle.dp(ctx, 4));
                sp.setOnClickListener(v -> {
                    UiStyle.hapticTick(v, ctx);
                    store.updateSettings(st -> st.presetSortMode = mode);
                    store.save();
                    host.onStateMutated();
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                if (i > 0) lp.leftMargin = UiStyle.dp(ctx, 6);
                sortRow.addView(sp, lp);
            }
            sortScroll.addView(sortRow);
            LinearLayout.LayoutParams ssLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ssLp.bottomMargin = UiStyle.dp(ctx, 8);
            wrap.addView(sortScroll, ssLp);

            // Auto-discovered Tag Filter Chips
            Set<String> tagSet = new LinkedHashSet<>();
            for (EqStore.EqPreset p : rawList) {
                if (p.tags == null || p.tags.trim().isEmpty()) continue;
                for (String tok : p.tags.trim().split("[\\s,]+")) {
                    if (tok != null && tok.length() >= 2) {
                        tagSet.add(tok.startsWith("#") ? tok : ("#" + tok));
                    }
                }
            }
            if (!tagSet.isEmpty()) {
                HorizontalScrollView tagScroll = new HorizontalScrollView(ctx);
                tagScroll.setHorizontalScrollBarEnabled(false);
                LinearLayout tagRow = new LinearLayout(ctx);
                tagRow.setOrientation(LinearLayout.HORIZONTAL);
                String curQ = searchRef[0] != null ? searchRef[0].trim() : "";
                boolean first = true;
                for (String tag : tagSet) {
                    boolean sel = tag.equalsIgnoreCase(curQ);
                    TextView tp = UiStyle.makePill(ctx, tag, sel, accent);
                    tp.setTextSize(10f);
                    tp.setPadding(UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 4), UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 4));
                    tp.setOnClickListener(v -> {
                        UiStyle.hapticTick(v, ctx);
                        searchRef[0] = sel ? "" : tag;
                        host.onStateMutated();
                    });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    if (!first) lp.leftMargin = UiStyle.dp(ctx, 5);
                    first = false;
                    tagRow.addView(tp, lp);
                }
                tagScroll.addView(tagRow);
                LinearLayout.LayoutParams tsLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                tsLp.bottomMargin = UiStyle.dp(ctx, 10);
                wrap.addView(tagScroll, tsLp);
            }
        }

        String q = searchRef[0] != null ? searchRef[0].toLowerCase(Locale.US) : "";
        List<EqStore.EqPreset> list = settings.showPresetPowerTools
                ? EqStore.sortPresets(rawList, settings.presetSortMode)
                : rawList;
        for (EqStore.EqPreset p : list) {
            if (favOnlyRef[0] && !p.favorite) continue;
            if (!q.isEmpty()
                    && !p.name.toLowerCase(Locale.US).contains(q)
                    && !(p.tags != null && p.tags.toLowerCase(Locale.US).contains(q))
                    && !(p.notes != null && p.notes.toLowerCase(Locale.US).contains(q))) {
                continue;
            }
            boolean isActive = active != null && p.id.equals(active.id);

            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(UiStyle.roundRect(
                    isActive ? EqStore.withAlpha(p.accentColor, 26) : UiStyle.SURFACE_CARD,
                    isActive ? p.accentColor : UiStyle.BORDER_SUBTLE,
                    UiStyle.dp(ctx, isActive ? 1.5f : 1f),
                    UiStyle.dp(ctx, 16)));
            card.setPadding(UiStyle.dp(ctx, 14), UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 14), UiStyle.dp(ctx, 12));

            LinearLayout row1 = new LinearLayout(ctx);
            row1.setOrientation(LinearLayout.HORIZONTAL);
            row1.setGravity(Gravity.CENTER_VERTICAL);

            View dot = new View(ctx);
            dot.setBackground(UiStyle.roundRect(p.accentColor, p.accentColor, 0, UiStyle.dp(ctx, 7)));
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(UiStyle.dp(ctx, 14), UiStyle.dp(ctx, 14));
            dLp.rightMargin = UiStyle.dp(ctx, 10);
            row1.addView(dot, dLp);

            TextView nameTv = new TextView(ctx);
            nameTv.setText(p.name);
            nameTv.setTextColor(isActive ? p.accentColor : UiStyle.TEXT_PRIMARY);
            nameTv.setTextSize(15.5f);
            nameTv.setTypeface(null, android.graphics.Typeface.BOLD);
            row1.addView(nameTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView meta = new TextView(ctx);
            String usedTag = p.useCount > 0 ? (" • " + p.useCount + "×") : "";
            meta.setText((p.carSubMode ? "SUB" : "ISO") + " • " + EqStore.bassStyleName(p.bassStyle) + " • MBC " + Math.round(p.punchMbc) + "%" + usedTag);
            meta.setTextColor(UiStyle.TEXT_MUTED);
            meta.setTextSize(10.5f);
            row1.addView(meta);
            card.addView(row1);

            if ((p.tags != null && !p.tags.trim().isEmpty()) || (p.notes != null && !p.notes.trim().isEmpty())) {
                TextView tagTv = new TextView(ctx);
                String tLine = (p.tags != null ? p.tags.trim() : "");
                if (p.notes != null && !p.notes.trim().isEmpty()) {
                    tLine = tLine.isEmpty() ? p.notes.trim() : (tLine + "  •  " + p.notes.trim());
                }
                tagTv.setText(tLine);
                tagTv.setTextColor(UiStyle.TEXT_SECONDARY);
                tagTv.setTextSize(11f);
                tagTv.setPadding(0, UiStyle.dp(ctx, 4), 0, 0);
                card.addView(tagTv);
            }

            card.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                store.setActivePreset(p.id);
                EqEngine.get(ctx).setAbFlatCompare(false);
                EqEngine.get(ctx).triggerSmoothRamp();
                EqService.startOrRefresh(ctx);
                host.onStateMutated();
            });

            HorizontalScrollView hsv = new HorizontalScrollView(ctx);
            hsv.setHorizontalScrollBarEnabled(false);
            LinearLayout ctrls = new LinearLayout(ctx);
            ctrls.setOrientation(LinearLayout.HORIZONTAL);
            int gap = UiStyle.dp(ctx, 6);

            boolean isSlotB = p.id.equals(store.getSettings().comparePresetId);
            DrawerPanels.addSmallAction(ctx, ctrls, p.favorite ? "★ Fav" : "☆ Fav", p.favorite, p.accentColor, gap, v -> {
                if (rejectLockedEdit(ctx, store, p)) return;
                p.favorite = !p.favorite;
                if (!commitPresetEdit(ctx, store, p)) return;
                host.onStateMutated();
            });
            DrawerPanels.addSmallAction(ctx, ctrls, isSlotB ? "⚖ Slot B" : "⚖ Set B", isSlotB, 0xFFFFB300, gap, v -> {
                store.updateSettings(s -> s.comparePresetId = isSlotB ? null : p.id);
                KokerStatus.show(ctx, isSlotB
                        ? ctx.getString(R.string.status_slot_b_cleared)
                        : ctx.getString(R.string.status_slot_b_set, p.name));
                host.onStateMutated();
            });
            DrawerPanels.addSmallAction(ctx, ctrls, p.pinnedCar ? "🚗 Pinned" : "🚗 Pin Car", p.pinnedCar, p.accentColor, gap, v -> {
                if (rejectLockedEdit(ctx, store, p)) return;
                p.pinnedCar = !p.pinnedCar;
                if (!commitPresetEdit(ctx, store, p)) return;
                host.onStateMutated();
            });
            DrawerPanels.addSmallAction(ctx, ctrls, "🏷 Tag/Note", false, p.accentColor, gap, v -> showTagsNotesDialog(ctx, store, p, host));
            DrawerPanels.addSmallAction(ctx, ctrls, "🎨 Color", false, p.accentColor, gap, v -> showColorPicker(ctx, store, p, host));
            DrawerPanels.addSmallAction(ctx, ctrls, "Set Default…", false, p.accentColor, gap, v -> showSetDefaultDialog(ctx, store, p, host));
            DrawerPanels.addSmallAction(ctx, ctrls, "Duplicate", false, p.accentColor, gap, v -> {
                EqStore.EqPreset dup = p.copy("usr_" + UUID.randomUUID().toString().substring(0, 8), p.name + " Copy", false);
                store.addOrUpdatePreset(dup);
                store.setActivePreset(dup.id);
                EqEngine.get(ctx).setAbFlatCompare(false);
                EqService.startOrRefresh(ctx);
                host.onStateMutated();
            });
            DrawerPanels.addSmallAction(ctx, ctrls, "Rename", false, p.accentColor, gap, v -> showRenameDialog(ctx, store, p, host));
            DrawerPanels.addSmallAction(ctx, ctrls, "Share", false, p.accentColor, gap, v -> {
                try {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("text/plain");
                    share.putExtra(Intent.EXTRA_SUBJECT, "Kokerqualizer: " + p.name);
                    share.putExtra(Intent.EXTRA_TEXT, "Kokerqualizer Preset (" + p.name + "):\n" + AutoEqCatalog.encodeShareCode(p));
                    ctx.startActivity(Intent.createChooser(share, "Share Preset"));
                } catch (Throwable t) {
                    KokerStatus.show(ctx, R.string.status_no_share_target);
                }
            });
            if (list.size() > 1) {
                DrawerPanels.addSmallAction(ctx, ctrls, "Delete", false, 0xFFFF5252, gap, v -> {
                    String label = p.name != null ? p.name : "this preset";
                    new AlertDialog.Builder(ctx)
                            .setTitle("Delete preset")
                            .setMessage("Delete \"" + label + "\"?")
                            .setPositiveButton("Delete", (d, w) -> {
                                if (store.deletePreset(p.id)) {
                                    EqService.startOrRefresh(ctx);
                                    host.onStateMutated();
                                }
                            })
                            .setNegativeButton(R.string.dialog_cancel, null)
                            .show();
                });
            }

            hsv.addView(ctrls);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hLp.topMargin = UiStyle.dp(ctx, 10);
            card.addView(hsv, hLp);

            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cLp.bottomMargin = UiStyle.dp(ctx, 10);
            wrap.addView(card, cLp);
        }
        return wrap;
    }

    private static void showPasteShareCodeDialog(Context ctx, EqStore store, DrawerPanels.Host host) {
        EditText et = new EditText(ctx);
        et.setHint(R.string.dialog_import_code_hint);
        et.setTextColor(UiStyle.TEXT_PRIMARY);
        et.setHintTextColor(UiStyle.TEXT_MUTED);
        int pad = UiStyle.dp(ctx, 16);
        et.setPadding(pad, pad, pad, pad);
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence clip = cm.getPrimaryClip().getItemAt(0).getText();
                if (clip != null) {
                    String clipText = clip.toString();
                    if (clipText.contains("KOKER1:") || clipText.contains("KOKER2:")) et.setText(clipText);
                }
            }
        } catch (Throwable ignored) {}

        new AlertDialog.Builder(ctx)
                .setTitle(R.string.dialog_import_code_title)
                .setView(et)
                .setPositiveButton(R.string.dialog_import_apply, (d, w) -> {
                    try {
                        EqStore.EqPreset p = AutoEqCatalog.decodeShareCode(et.getText().toString());
                        store.addOrUpdatePreset(p);
                        store.setActivePreset(p.id);
                        EqEngine.get(ctx).setAbFlatCompare(false);
                        EqService.startOrRefresh(ctx);
                        KokerStatus.show(ctx, ctx.getString(R.string.status_preset_imported, p.name));
                        host.onStateMutated();
                    } catch (Throwable t) {
                        KokerStatus.showLong(ctx, R.string.status_preset_code_invalid);
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    private static void showTagsNotesDialog(Context ctx, EqStore store, EqStore.EqPreset p, DrawerPanels.Host host) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = UiStyle.dp(ctx, 16);
        box.setPadding(pad, pad, pad, pad);

        EditText tagEt = new EditText(ctx);
        tagEt.setHint(R.string.dialog_tags_hint);
        tagEt.setText(p.tags != null ? p.tags : "");
        tagEt.setTextColor(UiStyle.TEXT_PRIMARY);
        tagEt.setHintTextColor(UiStyle.TEXT_MUTED);
        box.addView(tagEt);

        EditText noteEt = new EditText(ctx);
        noteEt.setHint(R.string.dialog_notes_hint);
        noteEt.setText(p.notes != null ? p.notes : "");
        noteEt.setTextColor(UiStyle.TEXT_PRIMARY);
        noteEt.setHintTextColor(UiStyle.TEXT_MUTED);
        box.addView(noteEt);

        new AlertDialog.Builder(ctx)
                .setTitle(ctx.getString(R.string.dialog_tags_title, p.name))
                .setView(box)
                .setPositiveButton(R.string.dialog_save, (d, w) -> {
                    if (rejectLockedEdit(ctx, store, p)) return;
                    p.tags = tagEt.getText().toString().trim();
                    p.notes = noteEt.getText().toString().trim();
                    if (!commitPresetEdit(ctx, store, p)) return;
                    host.onStateMutated();
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    private static void showAutoEqImportDialog(Context ctx, EqStore store, DrawerPanels.Host host) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = UiStyle.dp(ctx, 16);
        box.setPadding(pad, pad, pad, pad);

        EditText nameEt = new EditText(ctx);
        nameEt.setHint(R.string.autoeq_import_name_hint);
        nameEt.setTextColor(UiStyle.TEXT_PRIMARY);
        nameEt.setHintTextColor(UiStyle.TEXT_MUTED);
        nameEt.setSingleLine(true);
        box.addView(nameEt);

        EditText et = new EditText(ctx);
        et.setHint(R.string.autoeq_import_hint);
        et.setTextColor(UiStyle.TEXT_PRIMARY);
        et.setHintTextColor(UiStyle.TEXT_MUTED);
        et.setMinLines(6);
        et.setGravity(Gravity.TOP | Gravity.START);
        et.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE,
                UiStyle.dp(ctx, 1), UiStyle.dp(ctx, 12)));
        int ep = UiStyle.dp(ctx, 12);
        et.setPadding(ep, ep, ep, ep);
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        etLp.topMargin = UiStyle.dp(ctx, 10);
        box.addView(et, etLp);
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence clip = cm.getPrimaryClip().getItemAt(0).getText();
                if (clip != null) {
                    String t = clip.toString();
                    if (t.contains("Filter ") || t.contains("GraphicEQ") || t.contains("Preamp:")) et.setText(t);
                }
            }
        } catch (Throwable ignored) {}

        new AlertDialog.Builder(ctx)
                .setTitle(R.string.autoeq_import_title)
                .setView(box)
                .setPositiveButton(R.string.dialog_import_apply, (d, w) -> {
                    try {
                        EqStore.EqPreset p = AutoEqCatalog.parseAutoEqProfile(
                                et.getText().toString(), nameEt.getText().toString().trim());
                        store.addOrUpdatePreset(p);
                        store.setActivePreset(p.id);
                        EqEngine.get(ctx).setAbFlatCompare(false);
                        EqEngine.get(ctx).triggerSmoothRamp();
                        EqService.startOrRefresh(ctx);
                        KokerStatus.show(ctx, ctx.getString(R.string.autoeq_import_done, p.name));
                        host.closePanel();
                    } catch (Throwable t) {
                        KokerStatus.showLong(ctx, R.string.autoeq_import_failed);
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    static View buildAutoEqPanel(Context ctx, DrawerPanels.Host host, String[] filterRef) {
        EqStore store = EqStore.get(ctx);
        EqStore.EqPreset active = store.getActivePreset();
        int accent = active != null ? active.accentColor : EqStore.DEFAULT_ACCENT;

        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);

        // Batch 8: paste-import (ParametricEQ.txt / GraphicEQ / CSV).
        TextView importBtn = UiStyle.makePill(ctx, ctx.getString(R.string.autoeq_import_title), true, accent);
        importBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            showAutoEqImportDialog(ctx, store, host);
        });
        LinearLayout.LayoutParams impLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        impLp.bottomMargin = UiStyle.dp(ctx, 12);
        wrap.addView(importBtn, impLp);

        LinearLayout searchRow = new LinearLayout(ctx);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText et = new EditText(ctx);
        et.setHint(R.string.autoeq_search_hint);
        et.setText(filterRef[0]);
        et.setTextColor(UiStyle.TEXT_PRIMARY);
        et.setHintTextColor(UiStyle.TEXT_MUTED);
        et.setTextSize(13f);
        et.setSingleLine(true);
        et.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE, UiStyle.dp(ctx, 1), UiStyle.dp(ctx, 14)));
        et.setPadding(UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 9), UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 9));
        searchRow.addView(et, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView go = UiStyle.makePill(ctx, "Search", false, accent);
        go.setOnClickListener(v -> {
            filterRef[0] = et.getText().toString().trim();
            host.onStateMutated();
        });
        int gGapPx = UiStyle.dp(ctx, 6);
        searchRow.addView(go, UiStyle.wrapLp(gGapPx, 0));
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        srLp.bottomMargin = UiStyle.dp(ctx, 12);
        wrap.addView(searchRow, srLp);

        String q = filterRef[0] != null ? filterRef[0].toLowerCase(Locale.US) : "";
        for (AutoEqCatalog.DeviceProfile prof : AutoEqCatalog.getAllProfiles()) {
            if (!q.isEmpty()
                    && !prof.name.toLowerCase(Locale.US).contains(q)
                    && !prof.category.toLowerCase(Locale.US).contains(q)
                    && !prof.notes.toLowerCase(Locale.US).contains(q)) {
                continue;
            }
            LinearLayout card = DrawerPanels.makeCard(ctx, UiStyle.BORDER_SUBTLE);
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);

            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);

            TextView t = new TextView(ctx);
            t.setText(prof.name);
            t.setTextColor(UiStyle.TEXT_PRIMARY);
            t.setTextSize(14.5f);
            t.setTypeface(null, android.graphics.Typeface.BOLD);
            col.addView(t);

            TextView s = new TextView(ctx);
            s.setText(prof.category + "  •  " + prof.notes);
            s.setTextColor(UiStyle.TEXT_SECONDARY);
            s.setTextSize(11.5f);
            col.addView(s);
            row.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView applyBtn = UiStyle.makePill(ctx, "+ Apply", true, accent);
            applyBtn.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                EqStore.EqPreset created = prof.toPreset();
                store.addOrUpdatePreset(created);
                store.setActivePreset(created.id);
                EqEngine.get(ctx).setAbFlatCompare(false);
                EqEngine.get(ctx).triggerSmoothRamp();
                EqService.startOrRefresh(ctx);
                KokerStatus.show(ctx, ctx.getString(R.string.status_autoeq_applied, prof.name));
                host.closePanel();
            });
            row.addView(applyBtn, UiStyle.wrapLp(gGapPx, 0));
            card.addView(row);
            wrap.addView(card);
        }
        return wrap;
    }

    static void showSetDefaultDialog(Context ctx, EqStore store, EqStore.EqPreset preset, DrawerPanels.Host host) {
        final String[] options = new String[]{
                "Use for Phone speaker (disconnect fallback)",
                "Use for Wired 3.5mm auto-switch",
                "Use for USB-C DAC auto-switch",
                "Use as default Bluetooth preset"
        };
        new AlertDialog.Builder(ctx)
                .setTitle("Set “" + preset.name + "” as default")
                .setItems(options, (d, which) -> {
                    if (which == 0) {
                        store.updateSettings(s -> { s.phonePresetId = preset.id; s.outputProfilesEnabled = true; });
                        KokerStatus.show(ctx, "Default phone preset: " + preset.name);
                    } else if (which == 1) {
                        store.updateSettings(s -> { s.wiredPresetId = preset.id; s.wiredAutoSwitch = true; s.outputProfilesEnabled = true; });
                        KokerStatus.show(ctx, "Wired 3.5mm preset: " + preset.name);
                    } else if (which == 2) {
                        store.updateSettings(s -> { s.usbPresetId = preset.id; s.outputProfilesEnabled = true; });
                        KokerStatus.show(ctx, "USB-C DAC preset: " + preset.name);
                    } else {
                        store.updateSettings(s -> { s.btDefaultPresetId = preset.id; s.btAutoSwitch = true; s.outputProfilesEnabled = true; });
                        KokerStatus.show(ctx, "Default Bluetooth preset: " + preset.name);
                    }
                    EqService.startOrRefresh(ctx);
                    host.onStateMutated();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    static void showBlendPresetsDialog(Context ctx, EqStore store, DrawerPanels.Host host) {
        List<EqStore.EqPreset> presets = store.getPresets();
        if (presets.size() < 2) {
            KokerStatus.show(ctx, "Need at least 2 presets to blend");
            return;
        }
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = UiStyle.dp(ctx, 16);
        box.setPadding(pad, pad, pad, pad);

        List<String> names = new ArrayList<>();
        EqStore.EqPreset active = store.getActivePreset();
        int idxA = 0;
        for (int i = 0; i < presets.size(); i++) {
            names.add(presets.get(i).name);
            if (active != null && presets.get(i).id.equals(active.id)) idxA = i;
        }
        int idxB = (idxA + 1) % presets.size();

        TextView lblA = new TextView(ctx);
        lblA.setText("Preset A:");
        lblA.setTextColor(UiStyle.TEXT_SECONDARY);
        box.addView(lblA);
        Spinner spA = new Spinner(ctx);
        spA.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, names));
        spA.setSelection(idxA);
        box.addView(spA);

        TextView lblB = new TextView(ctx);
        lblB.setText("Preset B:");
        lblB.setTextColor(UiStyle.TEXT_SECONDARY);
        lblB.setPadding(0, UiStyle.dp(ctx, 8), 0, 0);
        box.addView(lblB);
        Spinner spB = new Spinner(ctx);
        spB.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, names));
        spB.setSelection(idxB);
        box.addView(spB);

        TextView mixLbl = new TextView(ctx);
        mixLbl.setText("Blend: 50% A / 50% B");
        mixLbl.setTextColor(UiStyle.TEXT_PRIMARY);
        mixLbl.setPadding(0, UiStyle.dp(ctx, 10), 0, UiStyle.dp(ctx, 4));
        box.addView(mixLbl);

        SeekBar mixSeek = new SeekBar(ctx);
        mixSeek.setContentDescription("Preset blend mix");
        mixSeek.setMax(100);
        mixSeek.setProgress(50);
        mixSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                mixLbl.setText("Blend: " + (100 - progress) + "% A / " + progress + "% B");
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        box.addView(mixSeek);

        EditText nameEt = new EditText(ctx);
        nameEt.setHint("New hybrid preset name (optional)");
        nameEt.setTextColor(UiStyle.TEXT_PRIMARY);
        nameEt.setHintTextColor(UiStyle.TEXT_MUTED);
        box.addView(nameEt);

        new AlertDialog.Builder(ctx)
                .setTitle("🧬 Blend 2 Presets")
                .setView(box)
                .setPositiveButton("Create Blend", (d, w) -> {
                    EqStore.EqPreset a = presets.get(spA.getSelectedItemPosition());
                    EqStore.EqPreset b = presets.get(spB.getSelectedItemPosition());
                    float weightB = mixSeek.getProgress() / 100f;
                    String customName = nameEt.getText().toString().trim();
                    EqStore.EqPreset hybrid = EqStore.blendPresets(a, b, weightB, customName);
                    store.addOrUpdatePreset(hybrid);
                    store.setActivePreset(hybrid.id);
                    EqEngine.get(ctx).setAbFlatCompare(false);
                    EqEngine.get(ctx).triggerSmoothRamp();
                    EqService.startOrRefresh(ctx);
                    KokerStatus.show(ctx, "Created blended preset: " + hybrid.name);
                    host.onStateMutated();
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    static void showSaveAsDialog(Context ctx, EqStore store, EqStore.EqPreset base, DrawerPanels.Host host) {
        EditText et = new EditText(ctx);
        et.setHint(R.string.dialog_preset_name_hint);
        et.setText(base != null
                ? ctx.getString(R.string.dialog_preset_copy_suffix, base.name)
                : ctx.getString(R.string.dialog_default_preset_name));
        et.setTextColor(UiStyle.TEXT_PRIMARY);
        et.setHintTextColor(UiStyle.TEXT_MUTED);
        int pad = UiStyle.dp(ctx, 16);
        et.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(ctx)
                .setTitle(R.string.dialog_save_preset_title)
                .setView(et)
                .setPositiveButton(R.string.dialog_save, (d, w) -> {
                    String name = et.getText().toString().trim();
                    if (name.isEmpty()) name = ctx.getString(R.string.dialog_default_custom_name);
                    EqStore.EqPreset copy = (base != null ? base : new EqStore.EqPreset())
                            .copy("usr_" + UUID.randomUUID().toString().substring(0, 8), name, false);
                    store.addOrUpdatePreset(copy);
                    store.setActivePreset(copy.id);
                    EqService.startOrRefresh(ctx);
                    host.onStateMutated();
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    static void showRenameDialog(Context ctx, EqStore store, EqStore.EqPreset p, DrawerPanels.Host host) {
        EditText et = new EditText(ctx);
        et.setText(p.name);
        et.setTextColor(UiStyle.TEXT_PRIMARY);
        int pad = UiStyle.dp(ctx, 16);
        et.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(ctx)
                .setTitle(R.string.dialog_rename_title)
                .setView(et)
                .setPositiveButton(R.string.dialog_rename_confirm, (d, w) -> {
                    String name = et.getText().toString().trim();
                    if (!name.isEmpty()) {
                        if (rejectLockedEdit(ctx, store, p)) return;
                        p.name = name;
                        if (!commitPresetEdit(ctx, store, p)) return;
                        EqService.startOrRefresh(ctx);
                        host.onStateMutated();
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    static void showColorPicker(Context ctx, EqStore store, EqStore.EqPreset p, DrawerPanels.Host host) {
        LinearLayout grid = new LinearLayout(ctx);
        grid.setOrientation(LinearLayout.HORIZONTAL);
        grid.setPadding(UiStyle.dp(ctx, 14), UiStyle.dp(ctx, 18), UiStyle.dp(ctx, 14), UiStyle.dp(ctx, 18));
        grid.setGravity(Gravity.CENTER);

        AlertDialog dialog = new AlertDialog.Builder(ctx)
                .setTitle(ctx.getString(R.string.dialog_color_title, p.name))
                .setView(grid)
                .setNegativeButton(R.string.dialog_cancel, null)
                .create();

        for (int color : EqStore.ACCENT_PALETTE) {
            View swatch = new View(ctx);
            swatch.setBackground(UiStyle.roundRect(color, 0xFFFFFFFF,
                    color == p.accentColor ? UiStyle.dp(ctx, 2.5f) : 0, UiStyle.dp(ctx, 14)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(UiStyle.dp(ctx, 26), UiStyle.dp(ctx, 26));
            lp.setMargins(UiStyle.dp(ctx, 3), 0, UiStyle.dp(ctx, 3), 0);
            swatch.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                if (rejectLockedEdit(ctx, store, p)) return;
                p.accentColor = color;
                if (!commitPresetEdit(ctx, store, p)) return;
                EqService.startOrRefresh(ctx);
                dialog.dismiss();
                host.onStateMutated();
            });
            grid.addView(swatch, lp);
        }
        dialog.show();
    }

    /** True when the lock refuses a write to the active preset. Shows status and does not save. */
    private static boolean rejectLockedEdit(Context ctx, EqStore store, EqStore.EqPreset p) {
        if (p == null || p.id == null) return true;
        EqStore.Settings s = store.getSettings();
        if (s.presetLocked && p.id.equals(s.activePresetId)) {
            KokerStatus.show(ctx, R.string.status_preset_locked);
            return true;
        }
        return false;
    }

    private static boolean commitPresetEdit(Context ctx, EqStore store, EqStore.EqPreset p) {
        if (!store.addOrUpdatePreset(p)) {
            KokerStatus.show(ctx, R.string.status_preset_locked);
            return false;
        }
        return true;
    }
}
