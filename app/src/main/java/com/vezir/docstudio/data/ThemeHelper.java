package com.vezir.docstudio.data;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;
import com.vezir.docstudio.R;

/**
 * Acik / Koyu / Sistem tema uygulayicisi ve renk cozumleyicisi.
 */
public final class ThemeHelper {

    private ThemeHelper() {
    }

    public static void applyTheme(Activity activity) {
        if (isDarkTheme(activity)) {
            activity.setTheme(R.style.AppTheme_Dark);
        } else {
            activity.setTheme(R.style.AppTheme_Light);
        }
        applySystemBarAppearance(activity);
    }

    public static boolean isDarkTheme(Context ctx) {
        int mode = AppPrefs.getThemeMode(ctx);
        if (mode == AppPrefs.THEME_DARK) return true;
        if (mode == AppPrefs.THEME_LIGHT) return false;
        int night = ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * Acik temada koyu sistem cubugu ikonlari, koyu temada acik ikonlar ayarlar.
     * Android 15/16 (API 35+) zorunlu edge-to-edge modunda da guvenle calisir.
     */
    @SuppressWarnings("deprecation")
    public static void applySystemBarAppearance(Activity activity) {
        Window window = activity.getWindow();
        if (window == null) return;
        boolean dark = isDarkTheme(activity);
        View decor = window.getDecorView();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(dark ? 0 : mask, mask);
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            int flags = decor.getSystemUiVisibility();
            if (dark) {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            } else {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (dark) {
                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                } else {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
            }
            decor.setSystemUiVisibility(flags);
        }
    }

    public static int resolveColor(Context ctx, int attrResId) {
        TypedValue tv = new TypedValue();
        ctx.getTheme().resolveAttribute(attrResId, tv, true);
        return tv.data;
    }

    public static int dp(Context ctx, int dpVal) {
        return Math.round(dpVal * ctx.getResources().getDisplayMetrics().density);
    }
}
