package com.buddyapps.kokerqualizer;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

import java.util.concurrent.ConcurrentHashMap;

public class KokerWidgetProvider extends AppWidgetProvider {
    public static final String ACTION_TOGGLE = "com.buddyapps.kokerqualizer.WIDGET_TOGGLE";
    public static final String ACTION_PREV = "com.buddyapps.kokerqualizer.WIDGET_PREV";
    public static final String ACTION_NEXT = "com.buddyapps.kokerqualizer.WIDGET_NEXT";

    /** Last state actually pushed, per widget instance (audit P5-1); ConcurrentHashMap for cross-thread updateAll. */
    private static final ConcurrentHashMap<Integer, String> LAST_STATE = new ConcurrentHashMap<>();

    public static void updateAll(Context ctx) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, KokerWidgetProvider.class));
            if (ids != null && ids.length > 0) {
                for (int id : ids) {
                    updateSingle(ctx, mgr, id, false);
                }
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        for (int id : appWidgetIds) {
            updateSingle(context, appWidgetManager, id, true);
        }
    }

    @Override
    public void onDeleted(Context context, int[] appWidgetIds) {
        for (int id : appWidgetIds) LAST_STATE.remove(id);
        super.onDeleted(context, appWidgetIds);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent == null || intent.getAction() == null) return;
        String a = intent.getAction();
        if (!WidgetActionAuth.isAuthorized(context, intent)) return;
        EqStore store = EqStore.get(context);
        if (ACTION_TOGGLE.equals(a)) {
            store.updateSettings(s -> s.eqEnabled = !s.eqEnabled);
            EqService.startOrRefresh(context);
            updateAll(context);
            KokerMiniWidgetProvider.updateAll(context);
        } else if (ACTION_PREV.equals(a)) {
            store.cyclePreset(-1);
            EqEngine.get(context).setAbFlatCompare(false);
            EqService.startOrRefresh(context);
            updateAll(context);
            KokerMiniWidgetProvider.updateAll(context);
        } else if (ACTION_NEXT.equals(a)) {
            store.cyclePreset(1);
            EqEngine.get(context).setAbFlatCompare(false);
            EqService.startOrRefresh(context);
            updateAll(context);
            KokerMiniWidgetProvider.updateAll(context);
        }
    }

    private static void updateSingle(Context ctx, AppWidgetManager mgr, int widgetId, boolean force) {
        EqStore store = EqStore.get(ctx);
        EqStore.Settings s = store.getSettings();
        boolean on = s.eqEnabled;
        UiStyle.applyTheme(s.appTheme);
        EqStore.EqPreset p = store.getActivePreset();
        int accent = UiStyle.resolveAccent(s, p);
        String presetName = p != null && p.name != null && !p.name.isEmpty()
                ? p.name
                : ctx.getString(R.string.widget_preset_fallback);

        // Only re-inflate and push the remote view when something it shows changed.
        String signature = s.appTheme + "|" + on + "|" + presetName + "|" + accent;
        String prev = LAST_STATE.get(widgetId);
        if (!force && signature.equals(prev)) return;

        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_koker);
        rv.setTextViewText(R.id.widget_preset, presetName);
        rv.setTextViewText(R.id.widget_power,
                ctx.getString(on ? R.string.widget_state_on : R.string.widget_state_off));
        rv.setTextColor(R.id.widget_power, on ? accent : 0xFF94A3B8);
        rv.setContentDescription(R.id.widget_power, on
                ? "Equalizer on, " + presetName
                : "Equalizer off");
        rv.setContentDescription(R.id.widget_prev, "Previous preset");
        rv.setContentDescription(R.id.widget_next, "Next preset");
        rv.setContentDescription(R.id.widget_car, "Open Car Mode");

        Intent openMain = new Intent(ctx, MainActivity.class);
        openMain.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        rv.setOnClickPendingIntent(R.id.widget_preset,
                PendingIntent.getActivity(ctx, 10, openMain, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        rv.setOnClickPendingIntent(R.id.widget_title,
                PendingIntent.getActivity(ctx, 11, openMain, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        Intent openCar = new Intent(ctx, CarModeActivity.class);
        openCar.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        rv.setOnClickPendingIntent(R.id.widget_car,
                PendingIntent.getActivity(ctx, 12, openCar, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        rv.setOnClickPendingIntent(R.id.widget_power, broadcastPi(ctx, ACTION_TOGGLE, 13));
        rv.setOnClickPendingIntent(R.id.widget_prev, broadcastPi(ctx, ACTION_PREV, 14));
        rv.setOnClickPendingIntent(R.id.widget_next, broadcastPi(ctx, ACTION_NEXT, 15));

        try {
            mgr.updateAppWidget(widgetId, rv);
            LAST_STATE.put(widgetId, signature);
        } catch (Throwable t) {
            KokerLog.w("KokerWidget", "widget update failed", t);
        }
    }

    private static PendingIntent broadcastPi(Context ctx, String action, int req) {
        Intent i = new Intent(ctx, KokerWidgetProvider.class);
        i.setAction(action);
        i.putExtra(WidgetActionAuth.EXTRA, WidgetActionAuth.token(ctx));
        return PendingIntent.getBroadcast(ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
