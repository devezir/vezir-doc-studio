package com.vezir.docstudio.data;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Uygulama tercihleri (tema, varsayilan DPI/filtre vb.).
 */
public final class AppPrefs {

    public static final int THEME_SYSTEM = 0;
    public static final int THEME_DARK = 1;
    public static final int THEME_LIGHT = 2;

    private static final String PREFS_NAME = "vezir_docstudio_prefs";
    private static final String KEY_THEME = "theme_mode";

    private AppPrefs() {
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static int getThemeMode(Context ctx) {
        return prefs(ctx).getInt(KEY_THEME, THEME_DARK);
    }

    public static void setThemeMode(Context ctx, int mode) {
        prefs(ctx).edit().putInt(KEY_THEME, mode).apply();
    }
}
