package com.buddyapps.kokerqualizer;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 1x1 Compact Neon Green Orb Home Widget (#40):
 * Tap to toggle EQ power; displays active status & custom monogram letter.
 */
public class KokerMiniWidgetProvider extends AppWidgetProvider {
    public static final String ACTION_MINI_TOGGLE = "com.buddyapps.kokerqualizer.MINI_WIDGET_TOGGLE";

    /** Last state actually pushed, per widget instance (audit P5-1); ConcurrentHashMap for cross-thread updateAll. */
    private static final ConcurrentHashMap<Integer, String> LAST_STATE = new ConcurrentHashMap<>();

    public static void updateAll(Context ctx) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, KokerMiniWidgetProvider.class));
            if (ids != null && ids.length > 0) {
                for (int id : ids) updateSingle(ctx, mgr, id, false);
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        for (int id : appWidgetIds) updateSingle(context, appWidgetManager, id, true);
    }

    @Override
    public void onDeleted(Context context, int[] appWidgetIds) {
        for (int id : appWidgetIds) LAST_STATE.remove(id);
        super.onDeleted(context, appWidgetIds);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent != null && ACTION_MINI_TOGGLE.equals(intent.getAction())) {
            if (!WidgetActionAuth.isAuthorized(context, intent)) return;
            EqStore store = EqStore.get(context);
            store.updateSettings(s -> s.eqEnabled = !s.eqEnabled);
            EqService.startOrRefresh(context);
            updateAll(context);
            KokerWidgetProvider.updateAll(context);
        }
    }

    private static void updateSingle(Context ctx, AppWidgetManager mgr, int widgetId, boolean force) {
        EqStore store = EqStore.get(ctx);
        EqStore.Settings s = store.getSettings();
        boolean on = s.eqEnabled;
        UiStyle.applyTheme(s.appTheme);
        EqStore.EqPreset p = store.getActivePreset();
        int accent = UiStyle.resolveAccent(s, p);
        String letter = EqStore.firstCodePoint(s.orbLetter, ctx.getString(R.string.widget_mini_letter));
        int onColor = on ? accent : 0xFF94A3B8;

        String signature = s.appTheme + "|" + on + "|" + letter + "|" + accent;
        String prev = LAST_STATE.get(widgetId);
        if (!force && signature.equals(prev)) return;

        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_koker_mini);
        rv.setTextViewText(R.id.mini_letter, letter);
        rv.setTextColor(R.id.mini_letter, onColor);
        rv.setTextViewText(R.id.mini_state,
                ctx.getString(on ? R.string.widget_mini_on : R.string.widget_mini_off));
        rv.setTextColor(R.id.mini_state, onColor);
        rv.setContentDescription(R.id.mini_root, on ? "Equalizer on" : "Equalizer off");

        Intent i = new Intent(ctx, KokerMiniWidgetProvider.class);
        i.setAction(ACTION_MINI_TOGGLE);
        i.putExtra(WidgetActionAuth.EXTRA, WidgetActionAuth.token(ctx));
        PendingIntent pi = PendingIntent.getBroadcast(ctx, 21, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        rv.setOnClickPendingIntent(R.id.mini_root, pi);
        try {
            mgr.updateAppWidget(widgetId, rv);
            LAST_STATE.put(widgetId, signature);
        } catch (Throwable t) {
            KokerLog.w("KokerMiniWidget", "widget update failed", t);
        }
    }
}
