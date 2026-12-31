package com.vezir.docstudio.data;

import android.content.Context;
import android.content.SharedPreferences;
import com.vezir.docstudio.model.StudioModule;

/**
 * Uygulama tercihleri (tema, son OCR dili, dijital metin koruma, son filtre/kapsam/format).
 */
public final class AppPrefs {

    public static final int THEME_SYSTEM = 0;
    public static final int THEME_DARK = 1;
    public static final int THEME_LIGHT = 2;

    private static final String PREFS_NAME = "vezir_docstudio_prefs";
    private static final String KEY_THEME = "theme_mode";
    private static final String KEY_OCR_LANG_INDEX = "ocr_lang_index";
    private static final String KEY_SKIP_DIGITAL = "skip_digital_ocr";
    private static final String KEY_LAST_FILTER = "last_filter_id";
    private static final String KEY_LAST_SCOPE = "last_scope_id";
    private static final String KEY_LAST_FORMAT = "last_format_id";
    private static final String KEY_EXPORT_DPI = "export_dpi";
    private static final String KEY_ADD_PAGE_NUMBERS = "add_page_numbers";
    private static final String KEY_ADD_DATE_PREFIX = "add_date_prefix";
    private static final String KEY_NUP_MODE = "export_nup_mode";
    private static final String KEY_NOTIF_PERM_ASKED = "notif_perm_asked";
    private static final String KEY_JPEG_QUALITY = "export_jpeg_quality";
    private static final String KEY_USER_PRESETS = "user_presets_v1";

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

    public static int getOcrLangIndex(Context ctx) {
        return prefs(ctx).getInt(KEY_OCR_LANG_INDEX, 0);
    }

    public static void setOcrLangIndex(Context ctx, int idx) {
        prefs(ctx).edit().putInt(KEY_OCR_LANG_INDEX, idx).apply();
    }

    public static boolean getSkipDigitalOcr(Context ctx) {
        return prefs(ctx).getBoolean(KEY_SKIP_DIGITAL, true);
    }

    public static void setSkipDigitalOcr(Context ctx, boolean value) {
        prefs(ctx).edit().putBoolean(KEY_SKIP_DIGITAL, value).apply();
    }

    public static int getLastFilterId(Context ctx, int defId) {
        return prefs(ctx).getInt(KEY_LAST_FILTER, defId);
    }

    public static void setLastFilterId(Context ctx, int id) {
        prefs(ctx).edit().putInt(KEY_LAST_FILTER, id).apply();
    }

    public static int getLastScopeId(Context ctx, int defId) {
        return prefs(ctx).getInt(KEY_LAST_SCOPE, defId);
    }

    public static void setLastScopeId(Context ctx, int id) {
        prefs(ctx).edit().putInt(KEY_LAST_SCOPE, id).apply();
    }

    public static int getLastFormatId(Context ctx, int defId) {
        return prefs(ctx).getInt(KEY_LAST_FORMAT, defId);
    }

    public static void setLastFormatId(Context ctx, int id) {
        prefs(ctx).edit().putInt(KEY_LAST_FORMAT, id).apply();
    }

    public static int getExportDpi(Context ctx) {
        return prefs(ctx).getInt(KEY_EXPORT_DPI, 300);
    }

    public static void setExportDpi(Context ctx, int dpi) {
        prefs(ctx).edit().putInt(KEY_EXPORT_DPI, dpi).apply();
    }

    public static boolean getAddPageNumbers(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ADD_PAGE_NUMBERS, false);
    }

    public static void setAddPageNumbers(Context ctx, boolean value) {
        prefs(ctx).edit().putBoolean(KEY_ADD_PAGE_NUMBERS, value).apply();
    }

    public static boolean getAddDatePrefix(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ADD_DATE_PREFIX, false);
    }

    public static void setAddDatePrefix(Context ctx, boolean value) {
        prefs(ctx).edit().putBoolean(KEY_ADD_DATE_PREFIX, value).apply();
    }

    public static int getNupMode(Context ctx) {
        int v = prefs(ctx).getInt(KEY_NUP_MODE, 1);
        return (v == 2 || v == 4) ? v : 1;
    }

    public static void setNupMode(Context ctx, int nup) {
        int safe = (nup == 2 || nup == 4) ? nup : 1;
        prefs(ctx).edit().putInt(KEY_NUP_MODE, safe).apply();
    }

    public static boolean hasRequestedNotifPerm(Context ctx) {
        return prefs(ctx).getBoolean(KEY_NOTIF_PERM_ASKED, false);
    }

    public static void setRequestedNotifPerm(Context ctx, boolean asked) {
        prefs(ctx).edit().putBoolean(KEY_NOTIF_PERM_ASKED, asked).apply();
    }

    public static int getJpegQuality(Context ctx) {
        int q = prefs(ctx).getInt(KEY_JPEG_QUALITY, 90);
        if (q <= 55) return 55;
        if (q <= 75) return 75;
        return 90;
    }

    public static void setJpegQuality(Context ctx, int quality) {
        int safe = (quality <= 55) ? 55 : (quality <= 75 ? 75 : 90);
        prefs(ctx).edit().putInt(KEY_JPEG_QUALITY, safe).apply();
    }

    public static String getUserPresetsRaw(Context ctx) {
        return prefs(ctx).getString(KEY_USER_PRESETS, "");
    }

    public static void setUserPresetsRaw(Context ctx, String raw) {
        prefs(ctx).edit().putString(KEY_USER_PRESETS, raw != null ? raw : "").apply();
    }

    public static boolean isModuleEnabled(Context ctx, StudioModule module) {
        return prefs(ctx).getBoolean(module.prefKey, module.defaultEnabled);
    }

    public static void setModuleEnabled(Context ctx, StudioModule module, boolean enabled) {
        prefs(ctx).edit().putBoolean(module.prefKey, enabled).apply();
    }

    public static void setAllModules(Context ctx, boolean enabled) {
        SharedPreferences.Editor ed = prefs(ctx).edit();
        for (StudioModule m : StudioModule.values()) {
            ed.putBoolean(m.prefKey, enabled);
        }
        ed.apply();
    }
}
