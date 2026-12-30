package com.buddyapps.kokerqualizer;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

/**
 * The widget receivers must stay exported so the launcher can deliver APPWIDGET_UPDATE,
 * but their custom actions (power / preset / mini toggle) should only be accepted from
 * this app's own PendingIntents. A private, persistent random token gives that proof:
 * other apps cannot guess it, and it survives process restarts for existing widgets.
 */
final class WidgetActionAuth {
    static final String EXTRA = "koker_widget_auth";
    private static final String PREFS = "koker_widget_auth_prefs";
    private static final String KEY = "token";
    private static volatile String cachedToken;

    private WidgetActionAuth() {}

    static String token(Context ctx) {
        String token = cachedToken;
        if (token != null) return token;
        synchronized (WidgetActionAuth.class) {
            if (cachedToken == null) {
                SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                token = prefs.getString(KEY, null);
                if (token == null || token.isEmpty()) {
                    token = UUID.randomUUID().toString() + UUID.randomUUID().toString();
                    prefs.edit().putString(KEY, token).commit();
                }
                cachedToken = token;
            }
            return cachedToken;
        }
    }

    static boolean isAuthorized(Context ctx, Intent intent) {
        if (intent == null) return false;
        String supplied = intent.getStringExtra(EXTRA);
        if (supplied == null) return false;
        // Constant-time compare: token is a bearer proof for exported receivers.
        return MessageDigest.isEqual(
                token(ctx).getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8));
    }
}
