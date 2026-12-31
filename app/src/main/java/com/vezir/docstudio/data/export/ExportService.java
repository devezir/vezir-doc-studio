package com.vezir.docstudio.data.export;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import com.vezir.docstudio.R;

/**
 * Uzun suren disa aktarmalari Android 14-16 kisitlamalarina karsi koruyan hafif Foreground Service.
 * Bildirim izni kapaliysa veya OS servis baslatmayi reddederse disa aktarmayi bozmaz.
 */
public final class ExportService extends Service {

    private static final String CHANNEL_ID = "vezir_export_channel";
    private static final int NOTIF_ID = 4101;

    private static final String ACTION_START = "com.vezir.docstudio.action.EXPORT_START";
    private static final String ACTION_PROGRESS = "com.vezir.docstudio.action.EXPORT_PROGRESS";
    private static final String ACTION_STOP = "com.vezir.docstudio.action.EXPORT_STOP";
    private static final String ACTION_CANCEL_EXPORT = "com.vezir.docstudio.action.EXPORT_CANCEL";

    private static final String EXTRA_CUR = "cur";
    private static final String EXTRA_TOTAL = "total";
    private static final String EXTRA_OCR = "ocr";

    private static volatile boolean running = false;

    public static void start(Context ctx, int total) {
        if (ctx == null) return;
        try {
            Intent i = new Intent(ctx, ExportService.class);
            i.setAction(ACTION_START);
            i.putExtra(EXTRA_CUR, 0);
            i.putExtra(EXTRA_TOTAL, Math.max(1, total));
            i.putExtra(EXTRA_OCR, false);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(i);
            } else {
                ctx.startService(i);
            }
            running = true;
        } catch (Exception ignored) {
            running = false;
        }
    }

    public static void updateProgress(Context ctx, int cur, int total, boolean isOcr) {
        if (ctx == null || !running) return;
        try {
            Intent i = new Intent(ctx, ExportService.class);
            i.setAction(ACTION_PROGRESS);
            i.putExtra(EXTRA_CUR, cur);
            i.putExtra(EXTRA_TOTAL, Math.max(1, total));
            i.putExtra(EXTRA_OCR, isOcr);
            ctx.startService(i);
        } catch (Exception ignored) {
        }
    }

    public static void stop(Context ctx) {
        if (ctx == null) return;
        boolean wasRunning = running;
        running = false;
        if (!wasRunning) return;
        try {
            Intent i = new Intent(ctx, ExportService.class);
            i.setAction(ACTION_STOP);
            ctx.startService(i);
        } catch (Exception ignored) {
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_CANCEL_EXPORT.equals(action)) {
            ExportRunner.get().cancel();
            stopSelfClean();
            return START_NOT_STICKY;
        }
        if (ACTION_STOP.equals(action)) {
            stopSelfClean();
            return START_NOT_STICKY;
        }
        int cur = intent != null ? intent.getIntExtra(EXTRA_CUR, 0) : 0;
        int total = intent != null ? Math.max(1, intent.getIntExtra(EXTRA_TOTAL, 1)) : 1;
        boolean isOcr = intent != null && intent.getBooleanExtra(EXTRA_OCR, false);

        ensureChannel();
        Notification notif = buildNotification(cur, total, isOcr);

        if (ACTION_START.equals(action)) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
                } else {
                    startForeground(NOTIF_ID, notif);
                }
                running = true;
            } catch (Exception ignored) {
                running = false;
                stopSelf();
            }
        } else if (ACTION_PROGRESS.equals(action)) {
            try {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) {
                    nm.notify(NOTIF_ID, notif);
                }
            } catch (Exception ignored) {
            }
        }
        return START_NOT_STICKY;
    }

    private void stopSelfClean() {
        running = false;
        try {
            stopForeground(true);
        } catch (Exception ignored) {
        }
        stopSelf();
    }

    @Override
    public void onDestroy() {
        running = false;
        super.onDestroy();
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.notif_export_channel),
                        NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
        }
    }

    private Notification buildNotification(int cur, int total, boolean isOcr) {
        int safeTotal = Math.max(1, total);
        int safeCur = Math.max(0, Math.min(cur, safeTotal));
        String content = getString(
                isOcr ? R.string.notif_export_ocr_progress : R.string.notif_export_progress,
                safeCur, safeTotal);

        Intent cancelIntent = new Intent(this, ExportService.class);
        cancelIntent.setAction(ACTION_CANCEL_EXPORT);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent cancelPi = PendingIntent.getService(this, 0, cancelIntent, piFlags);

        Notification.Builder builder = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        builder.setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(getString(R.string.notif_export_title))
                .setContentText(content)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(safeTotal, safeCur, safeCur == 0);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH) {
            Notification.Action cancelAction = new Notification.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    getString(R.string.btn_cancel),
                    cancelPi).build();
            builder.addAction(cancelAction);
        }
        return builder.build();
    }
}
