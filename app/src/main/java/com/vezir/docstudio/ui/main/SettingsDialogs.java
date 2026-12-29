package com.vezir.docstudio.ui.main;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.widget.ScrollView;
import android.widget.TextView;
import com.vezir.docstudio.BuildConfig;
import com.vezir.docstudio.R;
import com.vezir.docstudio.data.AppPrefs;
import com.vezir.docstudio.data.ErrorLogStore;
import com.vezir.docstudio.data.ThemeHelper;
import com.vezir.docstudio.ui.UiKit;

/**
 * Ana ekrandaki Ayarlar menusu ve alt diyaloglari (Tema, Hata Denetim Merkezi, Hakkinda).
 */
public final class SettingsDialogs {

    public interface StatusCallback {
        void onStatus(String message);
    }

    private SettingsDialogs() {
    }

    public static void showSettings(final Activity activity, final StatusCallback statusCb) {
        final String[] items = new String[]{
                activity.getString(R.string.theme_label),
                activity.getString(R.string.error_log_title),
                activity.getString(R.string.settings_about)
        };
        new AlertDialog.Builder(activity)
                .setTitle(R.string.settings_title)
                .setItems(items, (dialog, which) -> {
                    if (which == 0) {
                        showTheme(activity);
                    } else if (which == 1) {
                        showErrorLog(activity, statusCb);
                    } else {
                        showAbout(activity);
                    }
                })
                .setNegativeButton(R.string.btn_close, null)
                .show();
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
