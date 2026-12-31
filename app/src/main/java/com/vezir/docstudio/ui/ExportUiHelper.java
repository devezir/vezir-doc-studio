package com.vezir.docstudio.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.StatFs;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import com.vezir.docstudio.R;
import com.vezir.docstudio.data.AppPrefs;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.data.ThemeHelper;
import com.vezir.docstudio.data.export.ExportRunner;
import com.vezir.docstudio.engine.StorageEstimate;
import com.vezir.docstudio.model.ExportFormat;
import com.vezir.docstudio.model.SourceFile;

/**
 * MainActivity ve PagesActivity arasinda paylasilan disa aktarma diyaloglari
 * (Ac/Paylas, parola istemi ve Android 13+ bildirim izni).
 */
public final class ExportUiHelper {

    public interface StatusCallback {
        void onStatus(String message);
    }

    public interface PasswordCallback {
        void onSubmit(String password);
    }

    private static final int REQ_POST_NOTIFICATIONS = 401;

    private ExportUiHelper() {
    }

    public static void requestNotificationsIfNeeded(Activity activity) {
        if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        if (AppPrefs.hasRequestedNotifPerm(activity)) {
            return;
        }
        if (activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            AppPrefs.setRequestedNotifPerm(activity, true);
            activity.requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_POST_NOTIFICATIONS);
        }
    }

    public static void checkStorageBeforeExport(Activity activity, int pageCount, ExportFormat format,
                                                int dpi, int jpegQuality, final Runnable onProceed) {
        long available = -1L;
        try {
            StatFs sf = new StatFs(activity.getCacheDir().getAbsolutePath());
            available = sf.getAvailableBytes();
        } catch (Exception ignored) {
        }
        long required = StorageEstimate.estimateRequiredBytes(pageCount, format, dpi, jpegQuality);
        if (StorageEstimate.hasEnoughSpace(available, required)) {
            onProceed.run();
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.storage_low_title)
                .setMessage(activity.getString(R.string.storage_low_msg,
                        UiKit.formatSize(available), UiKit.formatSize(required)))
                .setPositiveButton(R.string.btn_continue_anyway, (d, w) -> onProceed.run())
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    public static void showExportDoneDialog(final Activity activity,
                                            final Uri fileUri,
                                            final ExportFormat format,
                                            final StatusCallback statusCb) {
        final String mime = (format == ExportFormat.TIFF_MULTIPAGE_G4)
                ? "image/tiff"
                : (format == ExportFormat.TXT_SINGLE ? "text/plain" : "application/pdf");
        new AlertDialog.Builder(activity)
                .setTitle(R.string.export_done_title)
                .setMessage(R.string.status_export_done)
                .setPositiveButton(R.string.btn_open_file, (d, w) -> {
                    Intent view = new Intent(Intent.ACTION_VIEW);
                    view.setDataAndType(fileUri, mime);
                    view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try {
                        activity.startActivity(view);
                    } catch (Exception e) {
                        if (statusCb != null) {
                            statusCb.onStatus(activity.getString(R.string.status_no_app_to_open));
                        }
                    }
                })
                .setNeutralButton(R.string.btn_share_file, (d, w) -> {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType(mime);
                    share.putExtra(Intent.EXTRA_STREAM, fileUri);
                    share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try {
                        activity.startActivity(Intent.createChooser(share, activity.getString(R.string.btn_share_file)));
                    } catch (Exception e) {
                        if (statusCb != null) {
                            statusCb.onStatus(activity.getString(R.string.status_no_app_to_open));
                        }
                    }
                })
                .setNegativeButton(R.string.btn_close, null)
                .show();
    }

    public static void showPasswordDialog(Activity activity,
                                          String message,
                                          String fallbackName,
                                          final PasswordCallback cb) {
        final EditText input = new EditText(activity);
        input.setHint(R.string.pdf_password_hint);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        int pad = ThemeHelper.dp(activity, 16);
        LinearLayout box = new LinearLayout(activity);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(activity)
                .setTitle(R.string.pdf_password_prompt_title)
                .setMessage(message != null ? message : fallbackName)
                .setView(box)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_apply, (d, w) -> cb.onSubmit(input.getText().toString()))
                .show();
    }

    public static void promptExportPassword(final Activity activity,
                                            final String sourceFileId,
                                            final String displayName,
                                            final Runnable onBeforeRetry,
                                            final StatusCallback statusCb) {
        final SourceFile sf = StudioSession.get().findFileById(sourceFileId);
        if (sf == null) {
            if (statusCb != null) {
                statusCb.onStatus(activity.getString(R.string.status_export_error, displayName));
            }
            return;
        }
        showPasswordDialog(
                activity,
                activity.getString(R.string.export_password_retry_msg, displayName),
                displayName,
                pwd -> {
                    sf.pdfPassword = pwd;
                    sf.passwordRequired = false;
                    if (onBeforeRetry != null) {
                        onBeforeRetry.run();
                    }
                    ExportRunner.get().retryLastExport(activity);
                });
    }
}
