package com.buddyapps.kokerqualizer;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Owns the 2D morph pad card (audit P5-7).
 *
 * <p>A drag is always applied to a snapshot taken when the gesture starts ({@code baseSnapshot}), so
 * returning to the centre restores the preset instead of accumulating offsets. The card also resets
 * its base whenever the active preset changes, which is why {@link #sync} tracks the last preset id.
 */
class MainMorphPadController {
    interface Host {
        /** Push the morphed values into the deck, the spectrum overlay, the rack and the telemetry. */
        void onMorphFrame(EqStore.EqPreset p);

        /** Gesture ended: commit the undo entry, persist the preset and restart the service. */
        void onMorphCommitted();

        void showLockedToast();
    }

    private final Activity act;
    private final EqStore store;
    private final EqEngine engine;
    private final MainUndoController undoCtrl;
    private final Host host;

    private LinearLayout morphCard;
    private SoundMorphPadView pad;
    private EqStore.EqPreset baseSnapshot;
    private String lastPresetId;

    MainMorphPadController(Activity act, EqStore store, EqEngine engine,
                           MainUndoController undoCtrl, Host host) {
        this.act = act;
        this.store = store;
        this.engine = engine;
        this.undoCtrl = undoCtrl;
        this.host = host;
    }

    View build() {
        morphCard = new LinearLayout(act);
        morphCard.setOrientation(LinearLayout.VERTICAL);
        morphCard.setBackground(UiStyle.roundRect(UiStyle.SURFACE_CARD, UiStyle.BORDER_SUBTLE,
                UiStyle.dp(act, 1), UiStyle.dp(act, 22)));
        morphCard.setPadding(UiStyle.dp(act, 12), UiStyle.dp(act, 10),
                UiStyle.dp(act, 12), UiStyle.dp(act, 10));

        LinearLayout hdr = new LinearLayout(act);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView lbl = new TextView(act);
        lbl.setText("✨ 2D X/Y SOUND MORPH PAD  (double-tap to center)");
        lbl.setTextColor(UiStyle.TEXT_MUTED);
        lbl.setTextSize(10.5f);
        lbl.setTypeface(null, android.graphics.Typeface.BOLD);
        hdr.addView(lbl, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        morphCard.addView(hdr);

        pad = new SoundMorphPadView(act);
        pad.setListener(new SoundMorphPadView.Listener() {
            @Override
            public void onMorphChanging(float xNorm, float yNorm) {
                EqStore.EqPreset p = store.getActivePreset();
                if (p == null) return;
                if (baseSnapshot == null) {
                    baseSnapshot = p.copy(p.id, p.name, p.builtIn);
                }
                undoCtrl.beginDrag(p);
                for (int i = 0; i < 10; i++) {
                    float f = i / 9f;
                    float subDelta = (-yNorm) * (1f - f) * 6.5f;
                    float vocDelta = (yNorm) * (float) Math.sin(f * Math.PI) * 5.0f;
                    float tiltDelta = xNorm * (f - 0.45f) * 6.5f;
                    p.bands10[i] = EqStore.clamp(
                            Math.round((baseSnapshot.bands10[i] + subDelta + vocDelta + tiltDelta) * 2f) / 2f,
                            -EqStore.MAX_GAIN_DB, EqStore.MAX_GAIN_DB);
                }
                for (int i = 0; i < 15; i++) {
                    float f = i / 14f;
                    float subDelta = (-yNorm) * (1f - f) * 6.5f;
                    float vocDelta = (yNorm) * (float) Math.sin(f * Math.PI) * 5.0f;
                    float tiltDelta = xNorm * (f - 0.45f) * 6.5f;
                    p.bands15[i] = EqStore.clamp(
                            Math.round((baseSnapshot.bands15[i] + subDelta + vocDelta + tiltDelta) * 2f) / 2f,
                            -EqStore.MAX_GAIN_DB, EqStore.MAX_GAIN_DB);
                }
                p.bassBoost = EqStore.clamp(baseSnapshot.bassBoost + (-yNorm) * 25f, 0f, 100f);
                p.punchMbc = EqStore.clamp(baseSnapshot.punchMbc + xNorm * 22f, 0f, 100f);

                engine.applyCurrent();
                host.onMorphFrame(p);
            }

            @Override
            public void onMorphFinished(float xNorm, float yNorm) {
                undoCtrl.commitDrag();
                host.onMorphCommitted();
            }

            @Override
            public void onLockedTouch() {
                host.showLockedToast();
            }
        });
        LinearLayout.LayoutParams mpLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiStyle.dp(act, 168));
        mpLp.topMargin = UiStyle.dp(act, 6);
        morphCard.addView(pad, mpLp);

        LinearLayout.LayoutParams mcLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mcLp.bottomMargin = UiStyle.dp(act, 12);
        morphCard.setLayoutParams(mcLp);
        return morphCard;
    }

    View getView() {
        return morphCard;
    }

    /** Visibility, styling and the preset-change reset that used to run at the top of refreshAllUi. */
    void sync(EqStore.Settings s, EqStore.EqPreset p, boolean active) {
        if (lastPresetId != null && !lastPresetId.equals(p.id)) {
            resetBase();
        }
        lastPresetId = p.id;
        if (morphCard != null) {
            morphCard.setVisibility(s.morphPadVisible ? View.VISIBLE : View.GONE);
            pad.setStyle(p.accentColor, active, s.presetLocked);
        }
    }

    /** Drop the drag snapshot and recentre the puck; every preset switch and gesture commit does this. */
    void resetBase() {
        baseSnapshot = null;
        if (pad != null) pad.setCoords(0f, 0f);
    }
}
