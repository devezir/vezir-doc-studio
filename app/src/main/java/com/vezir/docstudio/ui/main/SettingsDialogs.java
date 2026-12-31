package com.vezir.docstudio.ui.main;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import com.vezir.docstudio.BuildConfig;
import com.vezir.docstudio.R;
import com.vezir.docstudio.data.AppPrefs;
import com.vezir.docstudio.data.ErrorLogStore;
import com.vezir.docstudio.data.ThemeHelper;
import com.vezir.docstudio.model.StudioModule;
import com.vezir.docstudio.ui.UiKit;

/**
 * Ana ekrandaki Ayarlar menusu ve alt diyaloglari (Moduller, Tema, Hata Denetim Merkezi, Hakkinda).
 */
public final class SettingsDialogs {

    public interface StatusCallback {
        void onStatus(String message);
    }

    private SettingsDialogs() {
    }

    public static void showSettings(final Activity activity,
                                    final StatusCallback statusCb,
                                    final Runnable onModulesChanged) {
        final String[] items = new String[]{
                activity.getString(R.string.settings_modules),
                activity.getString(R.string.theme_label),
                activity.getString(R.string.error_log_title),
                activity.getString(R.string.settings_about)
        };
        new AlertDialog.Builder(activity)
                .setTitle(R.string.settings_title)
                .setItems(items, (dialog, which) -> {
                    if (which == 0) {
                        showModules(activity, onModulesChanged);
                    } else if (which == 1) {
                        showTheme(activity);
                    } else if (which == 2) {
                        showErrorLog(activity, statusCb);
                    } else {
                        showAbout(activity);
                    }
                })
                .setNegativeButton(R.string.btn_close, null)
                .show();
    }

    public static void showModules(final Activity activity, final Runnable onModulesChanged) {
        ScrollView sv = new ScrollView(activity);
        int pad = ThemeHelper.dp(activity, 14);
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(pad, ThemeHelper.dp(activity, 8), pad, ThemeHelper.dp(activity, 8));

        TextView intro = UiKit.makeText(activity, activity.getString(R.string.modules_intro), 12f, true);
        intro.setPadding(0, 0, 0, ThemeHelper.dp(activity, 10));
        list.addView(intro);

        for (final StudioModule mod : StudioModule.values()) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, ThemeHelper.dp(activity, 6), 0, ThemeHelper.dp(activity, 6));

            LinearLayout textCol = new LinearLayout(activity);
            textCol.setOrientation(LinearLayout.VERTICAL);
            textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView title = UiKit.makeText(activity, activity.getString(moduleTitleRes(mod)), 14f, false);
            title.setTypeface(null, Typeface.BOLD);
            textCol.addView(title);

            TextView desc = UiKit.makeText(activity, activity.getString(moduleDescRes(mod)), 11.5f, true);
            desc.setPadding(0, ThemeHelper.dp(activity, 2), ThemeHelper.dp(activity, 8), 0);
            textCol.addView(desc);
            row.addView(textCol);

            Switch sw = new Switch(activity);
            sw.setChecked(AppPrefs.isModuleEnabled(activity, mod));
            sw.setOnCheckedChangeListener((buttonView, isChecked) -> {
                AppPrefs.setModuleEnabled(activity, mod, isChecked);
                if (onModulesChanged != null) onModulesChanged.run();
            });
            row.addView(sw);
            list.addView(row);
        }

        sv.addView(list);
        new AlertDialog.Builder(activity)
                .setTitle(R.string.settings_modules)
                .setView(sv)
                .setPositiveButton(R.string.btn_close, null)
                .setNeutralButton(R.string.btn_modules_enable_all, (d, w) -> {
                    AppPrefs.setAllModules(activity, true);
                    if (onModulesChanged != null) onModulesChanged.run();
                })
                .setNegativeButton(R.string.btn_modules_simple_mode, (d, w) -> {
                    AppPrefs.setAllModules(activity, false);
                    if (onModulesChanged != null) onModulesChanged.run();
                })
                .show();
    }

    private static int moduleTitleRes(StudioModule mod) {
        switch (mod) {
            case PAGE_RESIZE: return R.string.mod_page_resize_title;
            case DPI_CONTROL: return R.string.mod_dpi_title;
            case WATERMARK_PAGENUM: return R.string.mod_watermark_title;
            case PDF_PRIVACY: return R.string.mod_privacy_title;
            case BATCH_NAMING: return R.string.mod_batch_naming_title;
            case QUICK_PRESETS: return R.string.mod_presets_title;
            case ADVANCED_TOOLS: return R.string.mod_advanced_tools_title;
            case NUP_LAYOUT: return R.string.mod_nup_title;
            default: return R.string.settings_modules;
        }
    }

    private static int moduleDescRes(StudioModule mod) {
        switch (mod) {
            case PAGE_RESIZE: return R.string.mod_page_resize_desc;
            case DPI_CONTROL: return R.string.mod_dpi_desc;
            case WATERMARK_PAGENUM: return R.string.mod_watermark_desc;
            case PDF_PRIVACY: return R.string.mod_privacy_desc;
            case BATCH_NAMING: return R.string.mod_batch_naming_desc;
            case QUICK_PRESETS: return R.string.mod_presets_desc;
            case ADVANCED_TOOLS: return R.string.mod_advanced_tools_desc;
            case NUP_LAYOUT: return R.string.mod_nup_desc;
            default: return R.string.modules_intro;
        }
    }

    public static void showAbout(Activity activity) {
        String msg = activity.getString(R.string.about_message, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE);
        new AlertDialog.Builder(activity)
                .setTitle(R.string.settings_about)
                .setMessage(msg)
                .setPositiveButton(R.string.btn_close, null)
                .show();
    }

    public static void showErrorLog(final Activity activity, final StatusCallback statusCb) {
        String logs = ErrorLogStore.readAllFormatted(activity);
        if (logs.isEmpty()) {
            new AlertDialog.Builder(activity)
                    .setTitle(R.string.error_log_title)
                    .setMessage(R.string.error_log_empty)
                    .setPositiveButton(R.string.btn_close, null)
                    .show();
            return;
        }

        ScrollView sv = new ScrollView(activity);
        int p = ThemeHelper.dp(activity, 14);
        sv.setPadding(p, p, p, p);

        TextView tv = UiKit.makeText(activity, logs, 11.5f, false);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        sv.addView(tv);

        final String reportText = logs;
        new AlertDialog.Builder(activity)
                .setTitle(R.string.error_log_title)
                .setView(sv)
                .setPositiveButton(R.string.btn_send_email, (d, w) -> {
                    Intent mail = ErrorLogStore.buildEmailIntent(activity, reportText);
                    try {
                        activity.startActivity(Intent.createChooser(mail, activity.getString(R.string.btn_send_email)));
                    } catch (Exception e) {
                        statusCb.onStatus(activity.getString(R.string.status_email_unavailable));
                    }
                })
                .setNeutralButton(R.string.btn_copy, (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("Vezir Error Log", reportText));
                        statusCb.onStatus(activity.getString(R.string.status_copied));
                    }
                })
                .setNegativeButton(R.string.btn_clear_logs, (d, w) -> {
                    ErrorLogStore.clear(activity);
                    statusCb.onStatus(activity.getString(R.string.status_logs_cleared));
                })
                .show();
    }

    public static void showTheme(final Activity activity) {
        final String[] items = new String[]{
                activity.getString(R.string.theme_system),
                activity.getString(R.string.theme_dark),
                activity.getString(R.string.theme_light)
        };
        int cur = AppPrefs.getThemeMode(activity);
        new AlertDialog.Builder(activity)
                .setTitle(R.string.theme_label)
                .setSingleChoiceItems(items, cur, (dialog, which) -> {
                    AppPrefs.setThemeMode(activity, which);
                    dialog.dismiss();
                    activity.recreate();
                })
                .show();
    }
}
