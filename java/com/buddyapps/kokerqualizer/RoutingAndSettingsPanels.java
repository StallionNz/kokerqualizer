package com.buddyapps.kokerqualizer;

import android.Manifest;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Process;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Device Automation (Bluetooth, Wired/USB-C, Per-App Rules), Audio Health
 * Diagnostic Checklist, and App/Orb Settings drawer panels.
 */
class RoutingAndSettingsPanels {

    static View buildBluetoothPanel(Context ctx, DrawerPanels.Host host) {
        EqStore store = EqStore.get(ctx);
        EqStore.Settings s = store.getSettings();
        EqStore.EqPreset active = store.getActivePreset();
        int accent = UiStyle.resolveAccent(s, active);
        List<EqStore.EqPreset> presets = store.getPresets();

        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);

        // Live active output route pill
        TextView routeBanner = new TextView(ctx);
        routeBanner.setText(ctx.getString(R.string.routing_active_output,
                EqEngine.get(ctx).getActiveOutputRouteLabel()));
        routeBanner.setTextColor(accent);
        routeBanner.setTextSize(13f);
        routeBanner.setTypeface(null, android.graphics.Typeface.BOLD);
        routeBanner.setPadding(UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 8), UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 8));
        routeBanner.setBackground(UiStyle.roundRect(EqStore.withAlpha(accent, 24), EqStore.withAlpha(accent, 130), UiStyle.dp(ctx, 1), UiStyle.dp(ctx, 14)));
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rbLp.bottomMargin = UiStyle.dp(ctx, 12);
        wrap.addView(routeBanner, rbLp);

        // Wired & USB-C Headphone / DAC Auto-Detection Card
        boolean wiredActive = s.wiredAutoSwitch || s.outputProfilesEnabled;
        LinearLayout wiredCard = DrawerPanels.makeCard(ctx, wiredActive ? accent : UiStyle.BORDER_SUBTLE);
        Switch wiredSw = new Switch(ctx);
        wiredSw.setText("🎧 Auto-Switch on Wired / USB-C Headphones");
        wiredSw.setTextColor(UiStyle.TEXT_PRIMARY);
        wiredSw.setTextSize(14f);
        wiredSw.setTypeface(null, android.graphics.Typeface.BOLD);
        wiredSw.setChecked(wiredActive);
        wiredSw.setOnCheckedChangeListener((b, checked) -> {
            store.updateSettings(st -> {
                st.wiredAutoSwitch = checked;
                if (!checked) st.outputProfilesEnabled = false;
            });
            EqService.startOrRefresh(ctx);
            host.onStateMutated();
        });
        wiredCard.addView(wiredSw);

        if (wiredActive) {
            TextView wLbl = new TextView(ctx);
            wLbl.setText("Preset when Wired 3.5mm plugs in:");
            wLbl.setTextColor(UiStyle.TEXT_MUTED);
            wLbl.setTextSize(11.5f);
            wLbl.setPadding(0, UiStyle.dp(ctx, 8), 0, UiStyle.dp(ctx, 4));
            wiredCard.addView(wLbl);

            wiredCard.addView(DrawerPanels.makePresetSpinner(ctx, presets, s.wiredPresetId, selectedId -> {
                if (selectedId == null || selectedId.equals(store.getSettingsSnapshot().wiredPresetId)) return;
                store.updateSettings(st -> st.wiredPresetId = selectedId);
            }));

            TextView uLbl = new TextView(ctx);
            uLbl.setText("Preset when USB-C DAC plugs in:");
            uLbl.setTextColor(UiStyle.TEXT_MUTED);
            uLbl.setTextSize(11.5f);
            uLbl.setPadding(0, UiStyle.dp(ctx, 10), 0, UiStyle.dp(ctx, 4));
            wiredCard.addView(uLbl);

            final String usbDisplayId = (s.usbPresetId != null && !s.usbPresetId.isEmpty())
                    ? s.usbPresetId : s.wiredPresetId;
            wiredCard.addView(DrawerPanels.makePresetSpinner(ctx, presets, usbDisplayId, selectedId -> {
                if (selectedId == null) return;
                EqStore.Settings cur = store.getSettingsSnapshot();
                if (cur.usbPresetId == null || cur.usbPresetId.isEmpty()) {
                    if (selectedId.equals(cur.wiredPresetId)) return;
                } else if (selectedId.equals(cur.usbPresetId)) {
                    return;
                }
                store.updateSettings(st -> st.usbPresetId = selectedId);
            }));
        }
        wrap.addView(wiredCard);

        // Default Bluetooth preset (when no per-device rule matches)
        boolean btAutoActive = s.btAutoSwitch || s.outputProfilesEnabled;
        LinearLayout btDefCard = DrawerPanels.makeCard(ctx, btAutoActive ? accent : UiStyle.BORDER_SUBTLE);
        Switch btDefSw = new Switch(ctx);
        btDefSw.setText("🔵 Auto-Apply Preset on Any Bluetooth Connect");
        btDefSw.setTextColor(UiStyle.TEXT_PRIMARY);
        btDefSw.setTextSize(14f);
        btDefSw.setTypeface(null, android.graphics.Typeface.BOLD);
        btDefSw.setChecked(btAutoActive);
        btDefSw.setOnCheckedChangeListener((b, checked) -> {
            store.updateSettings(st -> {
                st.btAutoSwitch = checked;
                if (!checked) st.outputProfilesEnabled = false;
            });
            EqService.startOrRefresh(ctx);
            host.onStateMutated();
        });
        btDefCard.addView(btDefSw);

        TextView btDefHint = new TextView(ctx);
        btDefHint.setText("Used when a connected Bluetooth device has no per-device rule below.");
        btDefHint.setTextColor(UiStyle.TEXT_MUTED);
        btDefHint.setTextSize(11.5f);
        btDefHint.setPadding(0, UiStyle.dp(ctx, 4), 0, UiStyle.dp(ctx, 4));
        btDefCard.addView(btDefHint);

        if (btAutoActive) {
            TextView bLbl = new TextView(ctx);
            bLbl.setText("Default Bluetooth preset:");
            bLbl.setTextColor(UiStyle.TEXT_MUTED);
            bLbl.setTextSize(11.5f);
            bLbl.setPadding(0, UiStyle.dp(ctx, 6), 0, UiStyle.dp(ctx, 4));
            btDefCard.addView(bLbl);

            btDefCard.addView(DrawerPanels.makePresetSpinner(ctx, presets, s.btDefaultPresetId, selectedId -> {
                if (selectedId == null || selectedId.equals(store.getSettingsSnapshot().btDefaultPresetId)) return;
                store.updateSettings(st -> st.btDefaultPresetId = selectedId);
            }));
        }
        wrap.addView(btDefCard);

        // Global Disconnect Fallback Card
        LinearLayout discCard = DrawerPanels.makeCard(ctx, accent);
        TextView discTitle = new TextView(ctx);
        discTitle.setText("On Disconnect → Switch To Phone Preset");
        discTitle.setTextColor(UiStyle.TEXT_PRIMARY);
        discTitle.setTextSize(14f);
        discTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        discTitle.setPadding(0, 0, 0, UiStyle.dp(ctx, 6));
        discCard.addView(discTitle);

        discCard.addView(DrawerPanels.makePresetSpinner(ctx, presets, s.phonePresetId, selectedId -> {
            if (selectedId == null || selectedId.equals(store.getSettingsSnapshot().phonePresetId)) return;
            store.updateSettings(st -> st.phonePresetId = selectedId);
        }));
        TextView discHint = new TextView(ctx);
        discHint.setText("Used when Bluetooth or wired audio disconnects and no other output takes over.");
        discHint.setTextColor(UiStyle.TEXT_MUTED);
        discHint.setTextSize(11.5f);
        discHint.setPadding(0, UiStyle.dp(ctx, 6), 0, 0);
        discCard.addView(discHint);
        wrap.addView(discCard);

        // Per-App Auto-Preset Profiles
        LinearLayout appCard = DrawerPanels.makeCard(ctx, s.perAppAutoSwitch ? accent : UiStyle.BORDER_SUBTLE);
        Switch appSw = new Switch(ctx);
        appSw.setText("📱 Per-App Auto-Preset Switching");
        appSw.setTextColor(UiStyle.TEXT_PRIMARY);
        appSw.setTextSize(14f);
        appSw.setTypeface(null, android.graphics.Typeface.BOLD);
        appSw.setChecked(s.perAppAutoSwitch);
        appSw.setOnCheckedChangeListener((b, checked) -> {
            store.updateSettings(st -> st.perAppAutoSwitch = checked);
            EqService.startOrRefresh(ctx);
            host.onStateMutated();
        });
        appCard.addView(appSw);

        if (s.perAppAutoSwitch) {
            if (!KokerMediaListenerService.hasMediaAccess(ctx)) {
                TextView warn = new TextView(ctx);
                warn.setText(R.string.routing_notif_needed);
                warn.setTextColor(0xFFFFB300);
                warn.setTextSize(11.5f);
                warn.setPadding(0, UiStyle.dp(ctx, 4), 0, UiStyle.dp(ctx, 6));
                appCard.addView(warn);
            }
            for (EqStore.AppPresetRule ar : store.getAppRules()) {
                Switch rSw = new Switch(ctx);
                rSw.setText(ar.appLabel);
                rSw.setTextColor(UiStyle.TEXT_SECONDARY);
                rSw.setTextSize(13f);
                rSw.setChecked(ar.enabled);
                rSw.setPadding(0, UiStyle.dp(ctx, 6), 0, UiStyle.dp(ctx, 2));
                rSw.setOnCheckedChangeListener((b, checked) -> {
                    ar.enabled = checked;
                    store.putAppRule(ar);
                    host.onStateMutated();
                });
                appCard.addView(rSw);
                if (ar.enabled) {
                    appCard.addView(DrawerPanels.makePresetSpinner(ctx, presets, ar.presetId, pid -> {
                        if (pid == null || pid.equals(ar.presetId)) return;
                        ar.presetId = pid;
                        store.putAppRule(ar);
                    }));
                }
            }
        }
        wrap.addView(appCard);

        boolean hasBtPerm = Build.VERSION.SDK_INT < 31 ||
                ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;

        if (!hasBtPerm) {
            LinearLayout permCard = DrawerPanels.makeCard(ctx, 0xFFFFB300);
            TextView msg = new TextView(ctx);
            msg.setText(R.string.routing_bt_permission);
            msg.setTextColor(UiStyle.TEXT_SECONDARY);
            msg.setTextSize(13f);
            permCard.addView(msg);

            TextView btn = UiStyle.makePill(ctx, "Grant Bluetooth Permission", true, accent);
            btn.setOnClickListener(v -> host.requestBtPermission());
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bLp.topMargin = UiStyle.dp(ctx, 10);
            permCard.addView(btn, bLp);
            wrap.addView(permCard);
            return wrap;
        }

        List<EqStore.BtDeviceRule> pairedList = new ArrayList<>();
        try {
            BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter adapter = bm != null ? bm.getAdapter() : null;
            if (adapter != null) {
                Set<BluetoothDevice> bonded = (Build.VERSION.SDK_INT < 31
                        || ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                                == PackageManager.PERMISSION_GRANTED)
                        ? adapter.getBondedDevices() : null;
                if (bonded != null) {
                    for (BluetoothDevice d : bonded) {
                        String addr = d.getAddress();
                        if (addr == null || addr.isEmpty()) continue;
                        String liveName = d.getName();
                        EqStore.BtDeviceRule existing = store.findBtRule(addr);
                        EqStore.BtDeviceRule rule = new EqStore.BtDeviceRule();
                        if (existing == null) {
                            rule.address = addr;
                            rule.name = liveName != null ? liveName : addr;
                        } else {
                            rule.address = existing.address;
                            rule.name = liveName != null ? liveName : existing.name;
                            rule.autoStart = existing.autoStart;
                            rule.presetId = existing.presetId;
                            rule.setVolume = existing.setVolume;
                            rule.volumePercent = existing.volumePercent;
                            rule.autoCarMode = existing.autoCarMode;
                            if (liveName != null && !liveName.equals(existing.name)) {
                                store.putBtRule(rule);
                            }
                        }
                        pairedList.add(rule);
                    }
                }
            }
        } catch (SecurityException se) {
            KokerLog.w("RoutingAndSettings", "bonded Bluetooth lookup denied", se);
        }

        if (pairedList.isEmpty()) {
            TextView empty = new TextView(ctx);
            empty.setText(R.string.routing_bt_empty);
            empty.setTextColor(UiStyle.TEXT_SECONDARY);
            empty.setTextSize(13.5f);
            empty.setPadding(UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 12), UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 12));
            wrap.addView(empty);
            return wrap;
        }

        for (EqStore.BtDeviceRule rule : pairedList) {
            LinearLayout card = DrawerPanels.makeCard(ctx, rule.autoStart ? accent : UiStyle.BORDER_SUBTLE);

            LinearLayout header = new LinearLayout(ctx);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);

            TextView devName = new TextView(ctx);
            devName.setText(rule.name);
            devName.setTextColor(UiStyle.TEXT_PRIMARY);
            devName.setTextSize(15f);
            devName.setTypeface(null, android.graphics.Typeface.BOLD);
            header.addView(devName, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            Switch autoSw = new Switch(ctx);
            autoSw.setText("Auto-Start ");
            autoSw.setTextColor(UiStyle.TEXT_SECONDARY);
            autoSw.setChecked(rule.autoStart);
            autoSw.setOnCheckedChangeListener((b, checked) -> {
                rule.autoStart = checked;
                store.putBtRule(rule);
                host.onStateMutated();
            });
            header.addView(autoSw);
            card.addView(header);

            if (rule.autoStart) {
                TextView pLbl = new TextView(ctx);
                pLbl.setText("Assigned Preset:");
                pLbl.setTextColor(UiStyle.TEXT_MUTED);
                pLbl.setTextSize(11.5f);
                pLbl.setPadding(0, UiStyle.dp(ctx, 8), 0, UiStyle.dp(ctx, 4));
                card.addView(pLbl);

                card.addView(DrawerPanels.makePresetSpinner(ctx, presets, rule.presetId, pid -> {
                    if (pid == null || pid.equals(rule.presetId)) return;
                    rule.presetId = pid;
                    store.putBtRule(rule);
                }));

                Switch volSw = new Switch(ctx);
                volSw.setText(String.format(Locale.US, "Set Media Volume on Connect (%d%%)", rule.volumePercent));
                volSw.setTextColor(UiStyle.TEXT_SECONDARY);
                volSw.setChecked(rule.setVolume);
                volSw.setPadding(0, UiStyle.dp(ctx, 6), 0, UiStyle.dp(ctx, 4));
                card.addView(volSw);

                SeekBar volBar = new SeekBar(ctx);
                volBar.setContentDescription("Media volume on Bluetooth connect");
                volBar.setMax(100);
                volBar.setProgress(rule.volumePercent);
                UiStyle.tintSeekBar(volBar, accent);
                volBar.setVisibility(rule.setVolume ? View.VISIBLE : View.GONE);
                volBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                        if (!fromUser) return;
                        rule.volumePercent = p;
                        volSw.setText(String.format(Locale.US, "Set Media Volume on Connect (%d%%)", p));
                    }
                    @Override public void onStartTrackingTouch(SeekBar sb) {}
                    @Override public void onStopTrackingTouch(SeekBar sb) { store.putBtRule(rule); }
                });
                volSw.setOnCheckedChangeListener((b, checked) -> {
                    rule.setVolume = checked;
                    volBar.setVisibility(checked ? View.VISIBLE : View.GONE);
                    store.putBtRule(rule);
                });
                card.addView(volBar);

                Switch carSw = new Switch(ctx);
                carSw.setText("Auto-Launch Car Mode Dash");
                carSw.setTextColor(UiStyle.TEXT_SECONDARY);
                carSw.setChecked(rule.autoCarMode);
                carSw.setPadding(0, UiStyle.dp(ctx, 4), 0, UiStyle.dp(ctx, 8));
                carSw.setOnCheckedChangeListener((b, checked) -> {
                    rule.autoCarMode = checked;
                    store.putBtRule(rule);
                });
                card.addView(carSw);

                TextView testBtn = UiStyle.makePill(ctx, "▶ Test This Rule Now", true, accent);
                testBtn.setOnClickListener(v -> {
                    UiStyle.hapticTick(v, ctx);
                    EqService.applyBtRuleDirect(ctx, rule, true);
                    EqService.startOrRefresh(ctx);
                    KokerStatus.show(ctx, ctx.getString(R.string.status_rule_applied, rule.name));
                    host.onStateMutated();
                });
                card.addView(testBtn, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            }
            wrap.addView(card);
        }
        return wrap;
    }

    static View buildHealthPanel(Context ctx, DrawerPanels.Host host) {
        EqStore store = EqStore.get(ctx);
        EqStore.Settings snap = store.getSettingsSnapshot();
        EqEngine engine = EqEngine.get(ctx);
        EqStore.EqPreset active = store.getActivePreset();
        int accent = UiStyle.resolveAccent(snap, active);

        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);

        boolean dspOk = engine.isDynamicsProcessingActive();
        boolean bubbleOk = BubbleOverlayManager.canDraw(ctx);
        boolean mediaOk = KokerMediaListenerService.hasMediaAccess(ctx);
        boolean micOk = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        boolean btOk = Build.VERSION.SDK_INT < 31 || ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        boolean notifOk = Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        boolean batOk = pm != null && pm.isIgnoringBatteryOptimizations(ctx.getPackageName());
        PlayAudioOpStatus playAudioStatus = readPlayAudioOpStatus(ctx);
        MusicVolumeStatus musicVolumeStatus = readMusicVolumeStatus(ctx);

        // The rows below are snapshots. Without a way to re-read them in place, an app-op or
        // volume change while this panel is open stays invisible until an unrelated UI refresh.
        TextView recheck = UiStyle.makePill(ctx, "↻  Re-check audio status", true, accent);
        recheck.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            host.onStateMutated();
        });
        LinearLayout.LayoutParams recheckLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        recheckLp.bottomMargin = UiStyle.dp(ctx, 10);
        wrap.addView(recheck, recheckLp);

        int bm = snap.bandMode;
        String bandLabel = bm == EqStore.BANDS_15 ? "15-Band Pro" : (bm == EqStore.BANDS_10 ? "10-Band" : "5-Band");
        addHealthRow(ctx, wrap,
                bandLabel + " DSP + 3-Band MBC + Limiter",
                dspOk ? ("Active (" + engine.getStatusText() + ") • Output: " + engine.getActiveOutputRouteLabel())
                        : "Engine is currently off or waiting for audio.",
                dspOk, "Re-Init Engine", accent, v -> {
                    store.updateSettings(s -> s.eqEnabled = true);
                    engine.rebuildIfNeeded(true);
                    EqService.startOrRefresh(ctx);
                    host.onStateMutated();
                });

        // Audit P2-1: the engine swallows failures to stay alive, so give the user (and the
        // bug report) a way to see that it happened instead of guessing at "EQ does nothing".
        int swallowed = KokerLog.count();
        addHealthRow(ctx, wrap,
                "Recoverable Engine Errors",
                swallowed == 0
                        ? "None this session — effects bound and stored data loaded cleanly."
                        : (swallowed + " recovered failure(s) this session. Last: " + KokerLog.lastSummary()),
                swallowed == 0, "Clear Log", accent, v -> {
                    KokerLog.reset();
                    host.onStateMutated();
                });

        // PR1: read-only live-state diagnostics. These rows only report engine/session/capture/
        // sync state; none of them change audio routing, DSP or permissions.
        int hookMode = snap.hookMode;
        addHealthRow(ctx, wrap,
                "DSP Hook Mode & Audio Session",
                EqStore.hookModeLabel(hookMode) + " • session id " + engine.getActiveSessionId(),
                engine.isEngineActive(), "Read-only status", accent, null);

        boolean capturing = engine.isVisualizerListening();
        boolean orbWantsCapture = engine.isOrbBeatCaptureWanted();
        boolean screenOn = true;
        try {
            screenOn = pm == null || pm.isInteractive();
        } catch (Throwable ignored) {}
        String captureDesc;
        if (capturing) {
            captureDesc = "Capturing — Visualizer is listening on the active session.";
        } else if (orbWantsCapture && snap.lowPowerVisuals && !screenOn) {
            captureDesc = "Paused by Low-power mode while the screen is off/hidden (will resume when screen is back).";
        } else if (orbWantsCapture) {
            captureDesc = "Orb beat capture wanted, but paused — screen off, no mic permission, or engine idle.";
        } else {
            captureDesc = "Idle — no live capture requested.";
        }
        addHealthRow(ctx, wrap,
                "Live Audio Capture (Visualizer / Orb Glow)",
                captureDesc, capturing || !orbWantsCapture || (snap.lowPowerVisuals && !screenOn), "Read-only status", accent, null);

        MainYouTubeController.SyncDiagnostic sync = MainYouTubeController.getSyncDiagnostic();
        String syncDesc;
        boolean syncOk;
        if (!sync.attempted) {
            syncDesc = "No playlist sync attempted this session.";
            syncOk = true;
        } else if (sync.syncing) {
            syncDesc = "Sync in progress...";
            syncOk = true;
        } else if (sync.ok) {
            syncDesc = "Last sync OK — " + sync.trackCount + " track(s).";
            syncOk = true;
        } else if (sync.noTracks) {
            syncDesc = "Last sync found no tracks (private, empty or missing playlist).";
            syncOk = false;
        } else {
            syncDesc = "Last sync failed"
                    + ((sync.detail == null || sync.detail.isEmpty()) ? "." : ": " + sync.detail);
            syncOk = false;
        }
        addHealthRow(ctx, wrap,
                "YouTube Playlist Sync",
                syncDesc, syncOk, "Read-only status", accent, null);

        addHealthRow(ctx, wrap,
                "Mic Measurement Capture / Focus",
                host.getMeasurementDiagnostic(), true, "Read-only status", accent, null);

        addHealthRow(ctx, wrap,
                "Android Audio Output (PLAY_AUDIO)",
                playAudioStatus.description,
                !playAudioStatus.blocked && playAudioStatus.known,
                "Read-only status", accent, null);

        addHealthRow(ctx, wrap,
                "Phone Media Volume (STREAM_MUSIC)",
                musicVolumeStatus.description,
                musicVolumeStatus.known && !musicVolumeStatus.silent,
                "Read-only status", accent, null);

        addHealthRow(ctx, wrap,
                "Floating Bubble Overlay (Appear on Top)",
                bubbleOk ? "Granted — Kokerqualizer bubble can float over YouTube, Spotify & Waze."
                        : "Allow 'Appear on top' so the floating Kokerqualizer bubble works over any app.",
                bubbleOk, "Allow Overlay", accent, v -> {
                    try {
                        Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + ctx.getPackageName()));
                        ctx.startActivity(i);
                    } catch (Throwable t) {
                        KokerLog.w("RoutingAndSettings", "overlay settings launch failed", t);
                        KokerStatus.showLong(ctx, R.string.status_overlay_enable);
                    }
                });

        addHealthRow(ctx, wrap,
                "Song Skip & Live Now Playing Control",
                mediaOk ? "Enabled — Car Mode Prev/Play/Next directly controls Spotify, YouTube & music apps."
                        : "Enable Notification Access for Kokerqualizer so Next/Prev skips songs reliably in all music apps.",
                mediaOk, "Enable Media Access", accent, v -> {
                    try {
                        ctx.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                        KokerStatus.showLong(ctx, R.string.status_media_control_enable);
                    } catch (Throwable t) {
                        KokerLog.w("RoutingAndSettings", "notification listener settings launch failed", t);
                        KokerStatus.showLong(ctx, R.string.status_notification_access);
                    }
                });

        addHealthRow(ctx, wrap,
                "Live Spectrum, Wave & Bass-Reactive Glow",
                micOk ? "Granted — live FFT visualizer & reactive glow active."
                        : "Needs audio capture permission for real-time bars, wave & VU meter.",
                micOk, "Grant Mic Viz", accent, v -> host.requestAudioPermission());

        addHealthRow(ctx, wrap,
                "Bluetooth Car & Speaker Auto-Start",
                btOk ? "Granted — can detect paired car stereo & portable speakers."
                        : "Needs Bluetooth Connect permission to detect your car stereo.",
                btOk, "Grant Bluetooth", accent, v -> host.requestBtPermission());

        addHealthRow(ctx, wrap,
                "Background Controls Notification",
                notifOk ? "Granted — interactive Bypass & Prev/Next controls active."
                        : "Needs notification permission for lock-screen/shade preset controls.",
                notifOk, "Allow Notifications", accent, v -> host.requestNotifPermission());

        addHealthRow(ctx, wrap,
                "Unrestricted Background Battery",
                batOk ? "Unrestricted — Android will keep Kokerqualizer running smoothly."
                        : "Battery optimization may sleep the EQ after a few minutes.",
                batOk, "Allow Unrestricted", accent, v -> {
                    try {
                        Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                        i.setData(Uri.parse("package:" + ctx.getPackageName()));
                        ctx.startActivity(i);
                    } catch (Throwable t) {
                        try { ctx.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
                        catch (Throwable t2) {
                            KokerLog.w("RoutingAndSettings", "battery settings launch failed", t2);
                        }
                    }
                });

        boolean isSamsung = Build.MANUFACTURER != null
                && Build.MANUFACTURER.toLowerCase(Locale.US).contains("samsung");
        addHealthRow(ctx, wrap,
                "Samsung Dolby Atmos / Built-In EQ Check",
                isSamsung
                        ? "If audio sounds unchanged or fights your curves, turn off Samsung's built-in Dolby Atmos / Equalizer."
                        : "Non-Samsung device detected. If your phone has a built-in Dolby/EQ enhancement that fights Koker, disable it in Sound Settings.",
                !isSamsung, "Open Sound Settings", accent, v -> {
                    try { ctx.startActivity(new Intent(Settings.ACTION_SOUND_SETTINGS)); }
                    catch (Throwable t) {
                        KokerLog.w("RoutingAndSettings", "sound settings launch failed", t);
                        KokerStatus.show(ctx, R.string.status_sound_settings);
                    }
                });

        return wrap;
    }

    static boolean isPlayAudioBlocked(Context ctx) {
        return readPlayAudioOpStatus(ctx).blocked;
    }

    /** Reads Android's audio-output app-op without changing it or opening system settings. */
    @SuppressWarnings("deprecation")
    private static PlayAudioOpStatus readPlayAudioOpStatus(Context ctx) {
        if (Build.VERSION.SDK_INT < 28) {
            return new PlayAudioOpStatus(false, false,
                    "Unavailable before Android 9 (API 28); Koker cannot check this app-op on this version.");
        }
        try {
            AppOpsManager appOps = (AppOpsManager) ctx.getSystemService(Context.APP_OPS_SERVICE);
            if (appOps == null) {
                return new PlayAudioOpStatus(false, false,
                        "Status unavailable: Android did not provide AppOpsManager.");
            }
            int mode = Build.VERSION.SDK_INT >= 29
                    ? appOps.unsafeCheckOpNoThrow("android:play_audio", Process.myUid(), ctx.getPackageName())
                    : appOps.checkOpNoThrow("android:play_audio", Process.myUid(), ctx.getPackageName());
            switch (mode) {
                case AppOpsManager.MODE_IGNORED:
                    return new PlayAudioOpStatus(true, true,
                            "BLOCKED — Android is ignoring Koker's audio output (android:play_audio=ignore). Audio writes may succeed without audible sound. Koker only reports this status; it does not change system settings.");
                case AppOpsManager.MODE_ERRORED:
                    return new PlayAudioOpStatus(true, true,
                            "BLOCKED — Android denies Koker's audio output (android:play_audio). Koker only reports this status; it does not change system settings.");
                case AppOpsManager.MODE_FOREGROUND:
                    return new PlayAudioOpStatus(false, false,
                            "Foreground-only — Android may block Koker's audio when the app is in the background. If sound is still silent, check the playback route or another audio policy. Koker does not change system settings.");
                case AppOpsManager.MODE_ALLOWED:
                    return new PlayAudioOpStatus(false, true,
                            "Allowed by Android (android:play_audio). If sound is still silent, check the playback route or another audio policy.");
                case AppOpsManager.MODE_DEFAULT:
                    return new PlayAudioOpStatus(false, false,
                            "No explicit block reported; Android is applying its default audio-output policy, so this is not a confirmed allow. If sound is still silent, check the playback route or another audio policy.");
                default:
                    return new PlayAudioOpStatus(false, false,
                            "Status unavailable: Android returned an unrecognized PLAY_AUDIO mode (" + mode + ").");
            }
        } catch (Throwable t) {
            return new PlayAudioOpStatus(false, false,
                    "Status unavailable: Koker could not read Android's PLAY_AUDIO app-op.");
        }
    }

    /** Reads STREAM_MUSIC volume only; it does not adjust the phone's media volume. */
    private static MusicVolumeStatus readMusicVolumeStatus(Context ctx) {
        try {
            AudioManager audio = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (audio == null) {
                return new MusicVolumeStatus(false, false,
                        "Status unavailable: Android did not provide AudioManager.");
            }
            int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int current = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            if (max <= 0) {
                return new MusicVolumeStatus(false, false,
                        "Status unavailable: Android returned an invalid media-volume range.");
            }
            int percent = Math.round(current * 100f / max);
            if (current == 0) {
                return new MusicVolumeStatus(true, true,
                        "Current phone media volume: 0/" + max + " (0%). Android's STREAM_MUSIC volume is zero, so media output is silent. Koker only reports this; it does not change the volume.");
            }
            return new MusicVolumeStatus(false, true,
                    "Current phone media volume: " + current + "/" + max + " (" + percent + "%). Zero STREAM_MUSIC volume would make media output silent. Koker does not change the volume.");
        } catch (Throwable t) {
            return new MusicVolumeStatus(false, false,
                    "Status unavailable: Koker could not read the phone's STREAM_MUSIC volume.");
        }
    }

    private static final class PlayAudioOpStatus {
        final boolean blocked;
        final boolean known;
        final String description;

        PlayAudioOpStatus(boolean blocked, boolean known, String description) {
            this.blocked = blocked;
            this.known = known;
            this.description = description;
        }
    }

    private static final class MusicVolumeStatus {
        final boolean silent;
        final boolean known;
        final String description;

        MusicVolumeStatus(boolean silent, boolean known, String description) {
            this.silent = silent;
            this.known = known;
            this.description = description;
        }
    }

    private static void addHealthRow(Context ctx, LinearLayout parent, String title, String desc,
                                     boolean ok, String fixLabel, int accent, View.OnClickListener fixAction) {
        int col = ok ? 0xFF00E676 : 0xFFFFB300;
        LinearLayout card = DrawerPanels.makeCard(ctx, col);

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        TextView badge = new TextView(ctx);
        badge.setText(ok ? "✓" : "!");
        badge.setTextColor(col);
        badge.setTextSize(15f);
        badge.setTypeface(null, android.graphics.Typeface.BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(UiStyle.roundRect(EqStore.withAlpha(col, 34), col, UiStyle.dp(ctx, 1.2f), UiStyle.dp(ctx, 12)));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(UiStyle.dp(ctx, 24), UiStyle.dp(ctx, 24));
        bLp.rightMargin = UiStyle.dp(ctx, 10);
        hdr.addView(badge, bLp);

        TextView tTv = new TextView(ctx);
        tTv.setText(title);
        tTv.setTextColor(UiStyle.TEXT_PRIMARY);
        tTv.setTextSize(14f);
        tTv.setTypeface(null, android.graphics.Typeface.BOLD);
        hdr.addView(tTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(hdr);

        TextView dTv = new TextView(ctx);
        dTv.setText(desc);
        dTv.setTextColor(UiStyle.TEXT_SECONDARY);
        dTv.setTextSize(12.5f);
        dTv.setPadding(0, UiStyle.dp(ctx, 6), 0,
                (!ok && fixAction != null) ? UiStyle.dp(ctx, 10) : 0);
        card.addView(dTv);

        if (!ok && fixAction != null) {
            TextView btn = UiStyle.makePill(ctx, fixLabel, true, accent);
            btn.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                fixAction.onClick(v);
            });
            card.addView(btn, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }

        parent.addView(card);
    }

    static View buildSettingsPanel(Context ctx, DrawerPanels.Host host) {
        EqStore store = EqStore.get(ctx);
        EqStore.Settings s = store.getSettings();
        EqStore.EqPreset active = store.getActivePreset();
        int accent = UiStyle.resolveAccent(s, active);

        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout hookCard = DrawerPanels.makeCard(ctx, accent);
        TextView hTitle = new TextView(ctx);
        hTitle.setText("Audio Engine Hook Mode");
        hTitle.setTextColor(UiStyle.TEXT_PRIMARY);
        hTitle.setTextSize(14.5f);
        hTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        hookCard.addView(hTitle);

        TextView hSub = new TextView(ctx);
        hSub.setText(R.string.routing_hook_mode_desc);
        hSub.setTextColor(UiStyle.TEXT_MUTED);
        hSub.setTextSize(12f);
        hSub.setPadding(0, UiStyle.dp(ctx, 4), 0, UiStyle.dp(ctx, 10));
        hookCard.addView(hSub);

        LinearLayout hRow = new LinearLayout(ctx);
        hRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] hNames = new String[]{"Dual (Auto)", "Global Mix", "Session Only"};
        TextView[] hBtns = new TextView[3];
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            hBtns[i] = UiStyle.makePill(ctx, hNames[i], s.hookMode == idx, accent);
            hBtns[i].setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                store.updateSettings(st -> st.hookMode = idx);
                EqEngine.get(ctx).rebuildIfNeeded(true);
                EqService.startOrRefresh(ctx);
                for (int j = 0; j < 3; j++) UiStyle.stylePill(ctx, hBtns[j], j == idx, accent);
                host.onStateMutated();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 2) lp.rightMargin = UiStyle.dp(ctx, 6);
            hRow.addView(hBtns[i], lp);
        }
        hookCard.addView(hRow);
        wrap.addView(hookCard);

        // OLED Theme & Deck Layout Card
        LinearLayout themeCard = DrawerPanels.makeCard(ctx, UiStyle.BORDER_SUBTLE);
        TextView thTitle = new TextView(ctx);
        thTitle.setText(R.string.theme_card_title);
        thTitle.setTextColor(UiStyle.TEXT_PRIMARY);
        thTitle.setTextSize(14f);
        thTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        themeCard.addView(thTitle);

        TextView thSub = new TextView(ctx);
        thSub.setText(ctx.getString(R.string.theme_active, EqStore.THEME_LABELS[Math.max(0, Math.min(EqStore.THEME_COUNT - 1, s.appTheme))]));
        thSub.setTextColor(UiStyle.TEXT_MUTED);
        thSub.setTextSize(11.5f);
        thSub.setPadding(0, UiStyle.dp(ctx, 2), 0, UiStyle.dp(ctx, 8));
        themeCard.addView(thSub);

        android.widget.HorizontalScrollView appThemeScroll = new android.widget.HorizontalScrollView(ctx);
        appThemeScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout appThemeRow = new LinearLayout(ctx);
        appThemeRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < EqStore.THEME_COUNT; i++) {
            final int ti = i;
            int sigCol = EqStore.themePalette(i)[7];
            TextView pill = UiStyle.makePill(ctx, EqStore.THEME_LABELS[i], s.appTheme == i, sigCol);
            pill.setTextSize(11f);
            pill.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                boolean autoOverride = ti >= EqStore.THEME_CAR_RED;
                store.updateSettings(st -> {
                    st.appTheme = ti;
                    st.themeOverrideAccent = autoOverride;
                });
                UiStyle.applyTheme(ti);
                EqService.startOrRefresh(ctx);
                host.onStateMutated();
                KokerStatus.show(ctx, "Theme: " + EqStore.THEME_LABELS[ti]);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = UiStyle.dp(ctx, 6);
            appThemeRow.addView(pill, lp);
        }
        appThemeScroll.addView(appThemeRow);
        themeCard.addView(appThemeScroll);

        DrawerPanels.addSettingSwitch(ctx, themeCard, "Lock theme accent color (override preset colors)", s.themeOverrideAccent, val -> {
            store.updateSettings(st -> st.themeOverrideAccent = val);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, themeCard, "Put EQ Deck above YouTube Player", s.deckEqOnTop, val -> {
            store.updateSettings(st -> st.deckEqOnTop = val);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, themeCard, "Show YouTube Player card on Deck", s.deckShowYouTube, val -> {
            store.updateSettings(st -> st.deckShowYouTube = val);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, themeCard, "Show Quick Preset strip on Deck", s.deckShowPresetStrip, val -> {
            store.updateSettings(st -> st.deckShowPresetStrip = val);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, themeCard, "Show Bass & DSP Knob Rack on Deck", s.deckShowKnobRack, val -> {
            store.updateSettings(st -> st.deckShowKnobRack = val);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, themeCard, "Show Door Crossover & Sub Exciter in Knob Rack", s.showCrossoverControls, val -> {
            store.updateSettings(st -> st.showCrossoverControls = val);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, themeCard, "Show crossfeed / stereo width / vocal contour sliders (EQ contours)", s.showSpatialControls, val -> {
            store.updateSettings(st -> st.showSpatialControls = val);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, themeCard, "Show 5-Band Parametric EQ card on Deck", s.showParametricEq, val -> {
            store.updateSettings(st -> st.showParametricEq = val);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, themeCard, "Show Output Auto-Bind bar on Deck", s.showOutputBindBar, val -> {
            store.updateSettings(st -> st.showOutputBindBar = val);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, themeCard, "Show One-Tap Use-Case DSP Mode bar on Deck", s.showUseCaseBar, val -> {
            store.updateSettings(st -> st.showUseCaseBar = val);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, themeCard, "Show Local Offline Music Player on Deck", s.localPlayerEnabled, val -> {
            store.updateSettings(st -> st.localPlayerEnabled = val);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, themeCard, "Show Preset Power Tools (Sort, Tags & Blend)", s.showPresetPowerTools, val -> {
            store.updateSettings(st -> st.showPresetPowerTools = val);
            host.onStateMutated();
        });
        wrap.addView(themeCard);

        LinearLayout swCard = DrawerPanels.makeCard(ctx, UiStyle.BORDER_SUBTLE);
        DrawerPanels.addSettingSwitch(ctx, swCard, "Smart Auto-Gain (prevents volume jumps)", s.autoGain, val -> {
            store.updateSettings(st -> st.autoGain = val);
            EqService.startOrRefresh(ctx);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Volume-Aware Auto-Loudness (richer low-vol sound)", s.autoLoudness, val -> {
            store.updateSettings(st -> st.autoLoudness = val);
            EqService.startOrRefresh(ctx);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Center Stereo Image (single speaker / earbud)", s.monoAudio, val -> {
            store.updateSettings(st -> st.monoAudio = val);
            EqService.startOrRefresh(ctx);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Smooth 250ms Gain Ramp (clickless preset switch)", s.smoothGainRamp, val -> {
            store.updateSettings(st -> st.smoothGainRamp = val);
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Per-Output Smart Auto-Profiles (Speaker / Wired / USB-C / BT)", s.outputProfilesEnabled, val -> {
            store.updateSettings(st -> {
                st.outputProfilesEnabled = val;
                if (val) st.wiredAutoSwitch = true;
            });
            EqService.startOrRefresh(ctx);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "FabFilter-Style EQ Curve Overlay on Spectrum", s.vizEqOverlay, val -> {
            store.updateSettings(st -> st.vizEqOverlay = val);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Multi-Color Neon Gradient Spectrum Bars", s.vizGradientBars, val -> {
            store.updateSettings(st -> st.vizGradientBars = val);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Auto-cycle visuals every 20s", s.vizAutoCycle, val -> {
            store.updateSettings(st -> st.vizAutoCycle = val);
            host.onStateMutated();
            if (val) KokerStatus.show(ctx, "Visual auto-cycle enabled (rotates or remixes ∞ Infinite every 20s)");
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Tap visualizer to switch / remix", s.vizTapToSwitch, val -> {
            store.updateSettings(st -> st.vizTapToSwitch = val);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Expanded tall visualizer on Deck", s.vizTallCanvas, val -> {
            store.updateSettings(st -> st.vizTallCanvas = val);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Keep screen awake in Full-Screen Visualizer", s.vizFullscreenKeepScreenOn, val -> {
            store.updateSettings(st -> st.vizFullscreenKeepScreenOn = val);
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Bass-Reactive Neon Glow on Deck Cards", s.reactiveGlow, val -> {
            store.updateSettings(st -> st.reactiveGlow = val);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Bass-Reactive Pulse on Sticky Bottom Bar", s.bottomBarPulse, val -> {
            store.updateSettings(st -> st.bottomBarPulse = val);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Low power: reduce visuals while screen is off/hidden", s.lowPowerVisuals, val -> {
            store.updateSettings(st -> st.lowPowerVisuals = val);
            EqEngine.get(ctx).refreshVisualizerCaptureState();
            EqService.startOrRefresh(ctx);
            host.onStateMutated();
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Hand-wave track skip (1 wave = next, 2 waves = previous)", s.waveGestureEnabled, val -> {
            store.updateSettings(st -> st.waveGestureEnabled = val);
            host.onStateMutated();
            if (val) KokerStatus.show(ctx, "Hand-wave enabled: 1 wave = next, 2 waves = previous (while Kokerqualizer is on screen)");
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Hand-wave cover & hold (1s) to Play / Pause", s.waveHoldPlayPause, val -> {
            store.updateSettings(st -> st.waveHoldPlayPause = val);
            host.onStateMutated();
            if (val) KokerStatus.show(ctx, "Wave hold enabled: cover the top sensor for 1 second to play/pause");
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Shake phone to skip to next track", s.shakeSkipEnabled, val -> {
            store.updateSettings(st -> st.shakeSkipEnabled = val);
            host.onStateMutated();
            if (val) KokerStatus.show(ctx, "Shake-to-skip enabled (works while Kokerqualizer or Car Mode is open)");
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Subtle Haptic Feedback on Knobs & Sliders", s.hapticsEnabled, val -> {
            store.updateSettings(st -> st.hapticsEnabled = val);
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Start Engine Automatically on Phone Boot", s.startOnBoot, val -> {
            store.updateSettings(st -> st.startOnBoot = val);
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Keep Screen Awake in Car Mode", s.carKeepScreenOn, val -> {
            store.updateSettings(st -> st.carKeepScreenOn = val);
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Live Visualizer Backdrop in Car Mode", s.carVizBackdrop, val -> {
            store.updateSettings(st -> st.carVizBackdrop = val);
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Voice-Announce Preset Changes in Car Mode (TTS)", s.carVoiceAnnounce, val -> {
            store.updateSettings(st -> st.carVoiceAnnounce = val);
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Night-Dim Low-Glare Car Dash", s.carNightDim, val -> {
            store.updateSettings(st -> st.carNightDim = val);
        });
        DrawerPanels.addSettingSwitch(ctx, swCard, "Speed-sensitive EQ & volume boost in Car Mode (GPS)", s.carSpeedSensitiveEq, val -> {
            store.updateSettings(st -> st.carSpeedSensitiveEq = val);
            if (!val) {
                EqEngine eng = EqEngine.get(ctx);
                eng.setSpeedCompStrength(0f);
                if (eng.isEngineActive()) eng.applyCurrent();
            } else {
                boolean hasLoc = ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                        == android.content.pm.PackageManager.PERMISSION_GRANTED
                        || ctx.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)
                        == android.content.pm.PackageManager.PERMISSION_GRANTED;
                KokerStatus.showLong(ctx, hasLoc
                        ? "Speed-sensitive EQ enabled: smoothly boosts bass, vocals & gain from 30–110 km/h in Car Mode"
                        : "Speed-sensitive EQ enabled: tap GPS in Car Mode to allow location for speed tracking");
            }
            host.onStateMutated();
        });
        wrap.addView(swCard);

        // Visualizer Peak Decay Speed Card
        LinearLayout vizCfgCard = DrawerPanels.makeCard(ctx, UiStyle.BORDER_SUBTLE);
        TextView vdLbl = new TextView(ctx);
        vdLbl.setText("Visualizer Peak-Decay Speed");
        vdLbl.setTextColor(UiStyle.TEXT_PRIMARY);
        vdLbl.setTextSize(14f);
        vdLbl.setTypeface(null, android.graphics.Typeface.BOLD);
        vdLbl.setPadding(0, 0, 0, UiStyle.dp(ctx, 8));
        vizCfgCard.addView(vdLbl);
        LinearLayout vdRow = new LinearLayout(ctx);
        vdRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] vdNames = new String[]{"Slow", "Medium", "Fast"};
        for (int i = 0; i < 3; i++) {
            final int sp = i;
            TextView b = UiStyle.makePill(ctx, vdNames[i], s.vizDecaySpeed == i, accent);
            b.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                store.updateSettings(st -> st.vizDecaySpeed = sp);
                host.onStateMutated();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 2) lp.rightMargin = UiStyle.dp(ctx, 6);
            vdRow.addView(b, lp);
        }
        vizCfgCard.addView(vdRow);
        wrap.addView(vizCfgCard);

        // Unlimited Visuals Style Picker & Procedural Remix Card
        LinearLayout vizStyleCard = DrawerPanels.makeCard(ctx, UiStyle.BORDER_SUBTLE);
        TextView vsLbl = new TextView(ctx);
        vsLbl.setText("Visualizer Style (14 Modes + ∞ Unlimited Remix)");
        vsLbl.setTextColor(UiStyle.TEXT_PRIMARY);
        vsLbl.setTextSize(14f);
        vsLbl.setTypeface(null, android.graphics.Typeface.BOLD);
        vizStyleCard.addView(vsLbl);

        TextView vsSub = new TextView(ctx);
        vsSub.setText(s.visualizerMode == EqStore.VIZ_INFINITE
                ? ("Active: " + EqStore.describeInfiniteVisual(s.vizSeed))
                : ("Active: " + EqStore.vizModeLabel(s.visualizerMode) + " — pick any style or remix ∞ Infinite"));
        vsSub.setTextColor(UiStyle.TEXT_MUTED);
        vsSub.setTextSize(11.5f);
        vsSub.setPadding(0, UiStyle.dp(ctx, 2), 0, UiStyle.dp(ctx, 8));
        vizStyleCard.addView(vsSub);

        android.widget.HorizontalScrollView vsScroll = new android.widget.HorizontalScrollView(ctx);
        vsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout vsRow = new LinearLayout(ctx);
        vsRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < EqStore.VIZ_MODE_COUNT; i++) {
            final int modeIdx = i;
            TextView pill = UiStyle.makePill(ctx, EqStore.VIZ_MODE_LABELS[i], s.visualizerMode == i, accent);
            pill.setTextSize(11f);
            pill.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                store.updateSettings(st -> st.visualizerMode = modeIdx);
                host.onStateMutated();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = UiStyle.dp(ctx, 6);
            vsRow.addView(pill, lp);
        }
        vsScroll.addView(vsRow);
        vizStyleCard.addView(vsScroll);

        TextView genBtn = UiStyle.makePill(ctx, "🎲 Generate New ∞ Infinite Visual", s.visualizerMode == EqStore.VIZ_INFINITE, accent);
        genBtn.setTextSize(12f);
        genBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            int curSeed = store.getSettingsSnapshot().vizSeed;
            int nextSeed = new java.util.Random().nextInt(1_000_000) + 1;
            if (nextSeed == curSeed) nextSeed += 7919;
            final int chosen = nextSeed;
            store.updateSettings(st -> {
                st.visualizerMode = EqStore.VIZ_INFINITE;
                st.vizSeed = chosen;
            });
            host.onStateMutated();
            KokerStatus.show(ctx, EqStore.describeInfiniteVisual(chosen));
        });
        LinearLayout.LayoutParams gbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gbLp.topMargin = UiStyle.dp(ctx, 10);
        vizStyleCard.addView(genBtn, gbLp);

        TextView fsBtn = UiStyle.makePill(ctx, "⛶ Open Full-Screen Visualizer", false, accent);
        fsBtn.setTextSize(12f);
        fsBtn.setOnClickListener(v -> {
            UiStyle.hapticTick(v, ctx);
            try {
                ctx.startActivity(new Intent(ctx, FullscreenVizActivity.class));
            } catch (Throwable t) {
                KokerLog.w("RoutingAndSettings", "fullscreen visualizer launch failed", t);
            }
        });
        LinearLayout.LayoutParams fsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fsLp.topMargin = UiStyle.dp(ctx, 8);
        vizStyleCard.addView(fsBtn, fsLp);

        // Visualizer Color Palette selector (9 palettes)
        TextView palLbl = new TextView(ctx);
        palLbl.setText("Visualizer Color Palette:");
        palLbl.setTextColor(UiStyle.TEXT_MUTED);
        palLbl.setTextSize(11.5f);
        palLbl.setPadding(0, UiStyle.dp(ctx, 12), 0, UiStyle.dp(ctx, 5));
        vizStyleCard.addView(palLbl);

        android.widget.HorizontalScrollView palScroll = new android.widget.HorizontalScrollView(ctx);
        palScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout palRow = new LinearLayout(ctx);
        palRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < EqStore.VIZ_PALETTE_COUNT; i++) {
            final int pi = i;
            int previewCol = EqStore.vizPaletteColors(i, accent)[0];
            TextView pill = UiStyle.makePill(ctx, EqStore.VIZ_PALETTE_LABELS[i], s.vizPalette == i, previewCol);
            pill.setTextSize(10.5f);
            pill.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                store.updateSettings(st -> st.vizPalette = pi);
                host.onStateMutated();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = UiStyle.dp(ctx, 6);
            palRow.addView(pill, lp);
        }
        palScroll.addView(palRow);
        vizStyleCard.addView(palScroll);

        // Visualizer Glow Intensity
        TextView glowLbl = new TextView(ctx);
        glowLbl.setText("Visualizer Glow Intensity:");
        glowLbl.setTextColor(UiStyle.TEXT_MUTED);
        glowLbl.setTextSize(11.5f);
        glowLbl.setPadding(0, UiStyle.dp(ctx, 10), 0, UiStyle.dp(ctx, 5));
        vizStyleCard.addView(glowLbl);

        LinearLayout glowRow = new LinearLayout(ctx);
        glowRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] glowNames = new String[]{"Subtle", "Normal", "Hyper"};
        for (int i = 0; i < 3; i++) {
            final int gi = i;
            TextView b = UiStyle.makePill(ctx, glowNames[i], s.vizGlowIntensity == i, accent);
            b.setTextSize(11f);
            b.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                store.updateSettings(st -> st.vizGlowIntensity = gi);
                host.onStateMutated();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 2) lp.rightMargin = UiStyle.dp(ctx, 6);
            glowRow.addView(b, lp);
        }
        vizStyleCard.addView(glowRow);

        // Visualizer Particle Density
        TextView densLbl = new TextView(ctx);
        densLbl.setText("Visualizer Particle Density:");
        densLbl.setTextColor(UiStyle.TEXT_MUTED);
        densLbl.setTextSize(11.5f);
        densLbl.setPadding(0, UiStyle.dp(ctx, 10), 0, UiStyle.dp(ctx, 5));
        vizStyleCard.addView(densLbl);

        LinearLayout densRow = new LinearLayout(ctx);
        densRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] densNames = new String[]{"Light", "Normal", "Dense"};
        for (int i = 0; i < 3; i++) {
            final int di = i;
            TextView b = UiStyle.makePill(ctx, densNames[i], s.vizParticleDensity == i, accent);
            b.setTextSize(11f);
            b.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                store.updateSettings(st -> st.vizParticleDensity = di);
                host.onStateMutated();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 2) lp.rightMargin = UiStyle.dp(ctx, 6);
            densRow.addView(b, lp);
        }
        vizStyleCard.addView(densRow);

        wrap.addView(vizStyleCard);

        // Floating 3D Crystal Orb Settings Card
        LinearLayout orbCard = DrawerPanels.makeCard(ctx, accent);
        TextView oTitle = new TextView(ctx);
        oTitle.setText("🫧 Floating 3D Crystal Orb Settings");
        oTitle.setTextColor(accent);
        oTitle.setTextSize(14.5f);
        oTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        oTitle.setPadding(0, 0, 0, UiStyle.dp(ctx, 6));
        orbCard.addView(oTitle);

        Switch bubbleSw = new Switch(ctx);
        bubbleSw.setText("Floating Bubble Companion (over all apps)");
        bubbleSw.setTextColor(UiStyle.TEXT_PRIMARY);
        bubbleSw.setTextSize(13.5f);
        bubbleSw.setChecked(s.bubbleEnabled && BubbleOverlayManager.canDraw(ctx));
        bubbleSw.setPadding(0, UiStyle.dp(ctx, 8), 0, UiStyle.dp(ctx, 8));
        final boolean[] revertingBubble = new boolean[]{false};
        bubbleSw.setOnCheckedChangeListener((b, val) -> {
            if (revertingBubble[0]) return;
            if (val && !BubbleOverlayManager.canDraw(ctx)) {
                revertingBubble[0] = true;
                bubbleSw.setChecked(false);
                revertingBubble[0] = false;
                try {
                    ctx.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + ctx.getPackageName())));
                    KokerStatus.showLong(ctx, R.string.status_allow_overlay);
                } catch (Throwable t) {
                    KokerLog.w("RoutingAndSettings", "overlay permission launch failed", t);
                    KokerStatus.showLong(ctx, R.string.status_overlay_enable);
                }
                return;
            }
            store.updateSettings(st -> st.bubbleEnabled = val);
            EqService.startOrRefresh(ctx);
            host.onStateMutated();
        });
        orbCard.addView(bubbleSw);

        DrawerPanels.addSettingSwitch(ctx, orbCard, "Auto-Show Floating Bubble on Bluetooth Connect", s.bubbleAutoOnBt, val -> {
            store.updateSettings(st -> st.bubbleAutoOnBt = val);
        });
        DrawerPanels.addSettingSwitch(ctx, orbCard, "Beat-Reactive Aura & Stardust Pulse", s.orbBeatReactive, val -> {
            store.updateSettings(st -> st.orbBeatReactive = val);
            EqService.startOrRefresh(ctx);
        });
        DrawerPanels.addSettingSwitch(ctx, orbCard, "Auto-Fade Orb to 45% Opacity When Idle", s.orbAutoFade, val -> {
            store.updateSettings(st -> st.orbAutoFade = val);
            EqService.startOrRefresh(ctx);
        });
        DrawerPanels.addSettingSwitch(ctx, orbCard, "Auto-Tuck Slim Edge Tab in Landscape Fullscreen", s.orbAutoTuckLandscape, val -> {
            store.updateSettings(st -> st.orbAutoTuckLandscape = val);
            EqService.startOrRefresh(ctx);
        });
        DrawerPanels.addSettingSwitch(ctx, orbCard, "Orb Flick Gestures (quick flick = track/EQ action)", s.orbFlickEnabled, val -> {
            store.updateSettings(st -> st.orbFlickEnabled = val);
            EqService.startOrRefresh(ctx);
            host.onStateMutated();
            if (val) KokerStatus.show(ctx, "Orb flick gestures enabled (quick flick left/right/up/down; slow drag still moves the orb)");
        });
        DrawerPanels.addSettingSwitch(ctx, orbCard, "Orb Long-Press Shortcut (hold orb 0.6s)", s.orbLongPressEnabled, val -> {
            store.updateSettings(st -> st.orbLongPressEnabled = val);
            EqService.startOrRefresh(ctx);
            host.onStateMutated();
            if (val) KokerStatus.show(ctx, "Orb long-press shortcut enabled (hold orb still for 0.6s)");
        });

        // Orb Glow Theme selector (8 crystal themes including Aurora & Preset-matched)
        TextView thLbl = new TextView(ctx);
        thLbl.setText("3D Orb Glow Theme:");
        thLbl.setTextColor(UiStyle.TEXT_MUTED);
        thLbl.setTextSize(11.5f);
        thLbl.setPadding(0, UiStyle.dp(ctx, 8), 0, UiStyle.dp(ctx, 4));
        orbCard.addView(thLbl);
        android.widget.HorizontalScrollView thScroll = new android.widget.HorizontalScrollView(ctx);
        thScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout thRow = new LinearLayout(ctx);
        thRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < EqStore.ORB_THEME_COUNT; i++) {
            final int tm = i;
            int pillCol = EqStore.orbThemeColor(i, accent);
            TextView b = UiStyle.makePill(ctx, EqStore.ORB_THEME_LABELS[i], s.orbTheme == i, pillCol);
            b.setTextSize(10.5f);
            b.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                store.updateSettings(st -> st.orbTheme = tm);
                EqService.startOrRefresh(ctx);
                host.onStateMutated();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = UiStyle.dp(ctx, 5);
            thRow.addView(b, lp);
        }
        thScroll.addView(thRow);
        orbCard.addView(thScroll);

        // Orb Flick Horizontal & Vertical action selectors (shown when flick is enabled)
        if (s.orbFlickEnabled) {
            TextView fhLbl = new TextView(ctx);
            fhLbl.setText("Orb Flick Right / Left:");
            fhLbl.setTextColor(UiStyle.TEXT_MUTED);
            fhLbl.setTextSize(11.5f);
            fhLbl.setPadding(0, UiStyle.dp(ctx, 8), 0, UiStyle.dp(ctx, 4));
            orbCard.addView(fhLbl);
            LinearLayout fhRow = new LinearLayout(ctx);
            fhRow.setOrientation(LinearLayout.HORIZONTAL);
            String[] fhNames = new String[]{"Next / Prev", "Preset ±", "Vol ±"};
            for (int i = 0; i < 3; i++) {
                final int fm = i;
                TextView b = UiStyle.makePill(ctx, fhNames[i], s.orbFlickHorizMode == i, accent);
                b.setTextSize(10.5f);
                b.setOnClickListener(v -> {
                    UiStyle.hapticTick(v, ctx);
                    store.updateSettings(st -> st.orbFlickHorizMode = fm);
                    host.onStateMutated();
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if (i < 2) lp.rightMargin = UiStyle.dp(ctx, 5);
                fhRow.addView(b, lp);
            }
            orbCard.addView(fhRow);

            TextView fvLbl = new TextView(ctx);
            fvLbl.setText("Orb Flick Up / Down:");
            fvLbl.setTextColor(UiStyle.TEXT_MUTED);
            fvLbl.setTextSize(11.5f);
            fvLbl.setPadding(0, UiStyle.dp(ctx, 8), 0, UiStyle.dp(ctx, 4));
            orbCard.addView(fvLbl);
            LinearLayout fvRow = new LinearLayout(ctx);
            fvRow.setOrientation(LinearLayout.HORIZONTAL);
            String[] fvNames = new String[]{"Play / EQ", "Bass / HWY", "Car / App"};
            for (int i = 0; i < 3; i++) {
                final int fm = i;
                TextView b = UiStyle.makePill(ctx, fvNames[i], s.orbFlickVertMode == i, accent);
                b.setTextSize(10.5f);
                b.setOnClickListener(v -> {
                    UiStyle.hapticTick(v, ctx);
                    store.updateSettings(st -> st.orbFlickVertMode = fm);
                    host.onStateMutated();
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if (i < 2) lp.rightMargin = UiStyle.dp(ctx, 5);
                fvRow.addView(b, lp);
            }
            orbCard.addView(fvRow);
        }

        // Orb Long-Press Action selector (shown when long-press is enabled)
        if (s.orbLongPressEnabled) {
            TextView lpLbl = new TextView(ctx);
            lpLbl.setText("Orb Long-Press Action:");
            lpLbl.setTextColor(UiStyle.TEXT_MUTED);
            lpLbl.setTextSize(11.5f);
            lpLbl.setPadding(0, UiStyle.dp(ctx, 8), 0, UiStyle.dp(ctx, 4));
            orbCard.addView(lpLbl);
            android.widget.HorizontalScrollView lpScroll = new android.widget.HorizontalScrollView(ctx);
            lpScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout lpRow = new LinearLayout(ctx);
            lpRow.setOrientation(LinearLayout.HORIZONTAL);
            String[] lpNames = new String[]{"Play/Pause", "Toggle EQ", "Next Preset", "🚗 Car", "Bass Boost"};
            for (int i = 0; i < lpNames.length; i++) {
                final int la = i;
                TextView b = UiStyle.makePill(ctx, lpNames[i], s.orbLongPressAction == i, accent);
                b.setTextSize(10.5f);
                b.setOnClickListener(v -> {
                    UiStyle.hapticTick(v, ctx);
                    store.updateSettings(st -> st.orbLongPressAction = la);
                    host.onStateMutated();
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                if (i > 0) lp.leftMargin = UiStyle.dp(ctx, 5);
                lpRow.addView(b, lp);
            }
            lpScroll.addView(lpRow);
            orbCard.addView(lpScroll);
        }

        // Orb Size selector
        TextView szLbl = new TextView(ctx);
        szLbl.setText("Orb Size:");
        szLbl.setTextColor(UiStyle.TEXT_MUTED);
        szLbl.setTextSize(11.5f);
        szLbl.setPadding(0, UiStyle.dp(ctx, 8), 0, UiStyle.dp(ctx, 4));
        orbCard.addView(szLbl);
        LinearLayout szRow = new LinearLayout(ctx);
        szRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] szNames = new String[]{"Small", "Medium", "Large"};
        for (int i = 0; i < 3; i++) {
            final int sm = i;
            TextView b = UiStyle.makePill(ctx, szNames[i], s.orbSizeMode == i, accent);
            b.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                store.updateSettings(st -> st.orbSizeMode = sm);
                EqService.startOrRefresh(ctx);
                host.onStateMutated();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 2) lp.rightMargin = UiStyle.dp(ctx, 6);
            szRow.addView(b, lp);
        }
        orbCard.addView(szRow);

        // Orb Double-Tap Shortcut selector
        TextView dtLbl = new TextView(ctx);
        dtLbl.setText("Double-Tap Orb Shortcut:");
        dtLbl.setTextColor(UiStyle.TEXT_MUTED);
        dtLbl.setTextSize(11.5f);
        dtLbl.setPadding(0, UiStyle.dp(ctx, 10), 0, UiStyle.dp(ctx, 4));
        orbCard.addView(dtLbl);
        LinearLayout dtRow = new LinearLayout(ctx);
        dtRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] dtNames = new String[]{"Popup", "Next ⏭", "Toggle EQ", "🚗 Car"};
        for (int i = 0; i < 4; i++) {
            final int act = i;
            TextView b = UiStyle.makePill(ctx, dtNames[i], s.orbDoubleTapAction == i, accent);
            b.setTextSize(10f);
            b.setPadding(UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 5), UiStyle.dp(ctx, 6), UiStyle.dp(ctx, 5));
            b.setOnClickListener(v -> {
                UiStyle.hapticTick(v, ctx);
                store.updateSettings(st -> st.orbDoubleTapAction = act);
                host.onStateMutated();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 3) lp.rightMargin = UiStyle.dp(ctx, 4);
            dtRow.addView(b, lp);
        }
        orbCard.addView(dtRow);

        // Custom Monogram Letter inside the Orb
        LinearLayout letRow = new LinearLayout(ctx);
        letRow.setOrientation(LinearLayout.HORIZONTAL);
        letRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lrLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lrLp.topMargin = UiStyle.dp(ctx, 10);
        TextView letLbl = new TextView(ctx);
        letLbl.setText("Stardust Monogram inside Orb:  " + (s.orbLetter != null ? s.orbLetter : "K"));
        letLbl.setTextColor(UiStyle.TEXT_PRIMARY);
        letLbl.setTextSize(13f);
        letRow.addView(letLbl, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView changeLetBtn = UiStyle.makePill(ctx, "Change Letter", false, accent);
        changeLetBtn.setOnClickListener(v -> {
            EditText et = new EditText(ctx);
            et.setText(s.orbLetter != null ? s.orbLetter : "K");
            et.setHint(R.string.dialog_monogram_hint);
            et.setTextColor(UiStyle.TEXT_PRIMARY);
            et.setHintTextColor(UiStyle.TEXT_MUTED);
            int pad = UiStyle.dp(ctx, 16);
            et.setPadding(pad, pad, pad, pad);
            new AlertDialog.Builder(ctx)
                    .setTitle(R.string.dialog_monogram_title)
                    .setView(et)
                    .setPositiveButton(R.string.dialog_apply, (d, w) -> {
                        String raw = et.getText().toString().trim();
                        store.updateSettings(st -> st.orbLetter = EqStore.firstCodePoint(raw, "K"));
                        EqService.startOrRefresh(ctx);
                        KokerMiniWidgetProvider.updateAll(ctx);
                        host.onStateMutated();
                    })
                    .setNegativeButton(R.string.dialog_cancel, null)
                    .show();
        });
        letRow.addView(changeLetBtn);
        orbCard.addView(letRow, lrLp);
        wrap.addView(orbCard);

        return wrap;
    }
}
