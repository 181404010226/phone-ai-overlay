package com.phoneaioverlay.app;

import android.content.Context;
import android.content.SharedPreferences;

public final class Prefs {
    public static final int APP_VERSION_CODE = 7;
    public static final String APP_VERSION_NAME = "1.4.2";

    private static final String NAME = "phone_ai_overlay_prefs";
    private static final String KEY_URL = "gateway_url";
    private static final String KEY_MODEL = "agy_model_v5";
    private static final String KEY_USE_HOT_HUD = "use_hot_hud";

    public static final String DEFAULT_URL = "http://192.168.1.100:18765";
    public static final String MODEL_FAST = "gemini-4-neon-medium";
    public static final String MODEL_DEEP = "gemini-4-neon-xhigh";

    private Prefs() {}

    public static String getGatewayUrl(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE);
        String u = sp.getString(KEY_URL, DEFAULT_URL);
        if (u == null || u.trim().isEmpty()) return DEFAULT_URL;
        u = u.trim();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    public static void setGatewayUrl(Context ctx, String url) {
        String clean = (url == null ? DEFAULT_URL : url.trim());
        while (clean.endsWith("/")) clean = clean.substring(0, clean.length() - 1);
        if (clean.isEmpty()) clean = DEFAULT_URL;
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit().putString(KEY_URL, clean).apply();
    }

    public static String getModel(Context ctx) {
        String m = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE).getString(KEY_MODEL, MODEL_FAST);
        if (m != null && (m.contains("xhigh") || m.contains("high"))) return MODEL_DEEP;
        return MODEL_FAST;
    }

    public static void setModel(Context ctx, String model) {
        String clean = (model != null && (model.contains("xhigh") || model.contains("high"))) ? MODEL_DEEP : MODEL_FAST;
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit().putString(KEY_MODEL, clean).apply();
    }

    public static boolean isDeepMode(Context ctx) {
        return MODEL_DEEP.equals(getModel(ctx));
    }

    public static String getModeShortLabel(Context ctx) {
        return isDeepMode(ctx) ? "深度" : "极速";
    }

    public static String cycleMode(Context ctx) {
        String next = isDeepMode(ctx) ? MODEL_FAST : MODEL_DEEP;
        setModel(ctx, next);
        return next;
    }

    public static boolean useHotHud(Context ctx) {
        return ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE).getBoolean(KEY_USE_HOT_HUD, true);
    }

    public static void setUseHotHud(Context ctx, boolean enable) {
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_USE_HOT_HUD, enable).apply();
    }
}
