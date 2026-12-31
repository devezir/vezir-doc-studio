package com.vezir.docstudio.data;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.util.Log;
import com.vezir.docstudio.BuildConfig;
import com.vezir.docstudio.engine.LogSanitizer;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Gizlilik dostu yerel hata kayit deposu.
 * Belge icerigi, dosya adi, URI veya OCR metni kaydetmez; yalnizca teknik hata ve cihaz bilgisi tutar.
 * Hatalar yalnizca kullanicinin kendi istegiyle e-posta veya pano uzerinden paylasilir.
 */
public final class ErrorLogStore {

    private static final String TAG = "VezirDocStudio";
    private static final String FILE_NAME = "error_logs.txt";
    private static final String ENTRY_SEP = "\n===ENTRY_SEP===\n";
    private static final int MAX_ENTRIES = 30;
    private static final int MAX_TRACE_CHARS = 3500;
    private static final int MAX_EMAIL_BODY_CHARS = 16000;
    public static final String SUPPORT_EMAIL = "devezir88@gmail.com";

    private static volatile boolean crashHandlerInstalled = false;

    private ErrorLogStore() {
    }

    public static void installCrashHandler(Context ctx) {
        if (crashHandlerInstalled || ctx == null) return;
        synchronized (ErrorLogStore.class) {
            if (crashHandlerInstalled) return;
            final Context appCtx = ctx.getApplicationContext();
            final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
                try {
                    record(appCtx, "UNCAUGHT_CRASH [" + thread.getName() + "]", throwable);
                } catch (Exception ignored) {
                }
                if (previous != null) {
                    previous.uncaughtException(thread, throwable);
                }
            });
            crashHandlerInstalled = true;
        }
    }

    public static String formatShortError(Throwable t) {
        if (t == null) return "Unknown error";
        String type = t.getClass().getSimpleName();
        String msg = t.getMessage();
        if (msg == null || msg.trim().isEmpty()) {
            return type;
        }
        return type + ": " + msg.trim();
    }

    public static synchronized void record(Context ctx, String operation, Throwable error) {
        if (ctx == null || error == null) return;
        Log.e(TAG, operation + " -> " + formatShortError(error), error);

        try {
            String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
            StringWriter sw = new StringWriter();
            error.printStackTrace(new PrintWriter(sw));
            String trace = LogSanitizer.sanitizePaths(sw.toString());
            if (trace.length() > MAX_TRACE_CHARS) {
                trace = trace.substring(0, MAX_TRACE_CHARS) + "\n... (truncated)";
            }

            String safeErr = LogSanitizer.sanitizePaths(formatShortError(error));
            String entry = "[" + time + "] " + operation + "\n"
                    + "App: " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")\n"
                    + "Device: " + Build.MANUFACTURER + " " + Build.MODEL
                    + " | Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")\n"
                    + "Error: " + safeErr + "\n"
                    + trace.trim();

            List<String> entries = loadEntries(ctx);
            entries.add(0, entry);
            while (entries.size() > MAX_ENTRIES) {
                entries.remove(entries.size() - 1);
            }
            saveEntries(ctx, entries);
        } catch (Exception ignored) {
            // Hata kaydederken yeni bir cokus olmasini engelle.
        }
    }

    public static synchronized boolean hasLogs(Context ctx) {
        if (ctx == null) return false;
        File f = new File(ctx.getFilesDir(), FILE_NAME);
        return f.exists() && f.length() > 0;
    }

    public static synchronized String readAllFormatted(Context ctx) {
        if (ctx == null) return "";
        List<String> entries = loadEntries(ctx);
        if (entries.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) {
                sb.append("\n\n----------------------------------------\n\n");
            }
            sb.append(entries.get(i));
        }
        return sb.toString();
    }

    public static synchronized void clear(Context ctx) {
        if (ctx == null) return;
        File f = new File(ctx.getFilesDir(), FILE_NAME);
        if (f.exists()) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    public static Intent buildEmailIntent(Context ctx, String logText) {
        String body = logText != null ? logText : "";
        if (body.length() > MAX_EMAIL_BODY_CHARS) {
            body = body.substring(0, MAX_EMAIL_BODY_CHARS) + "\n... (truncated)";
        }
        String subject = "[Vezir Evrak Stüdyosu v" + BuildConfig.VERSION_NAME + "] Hata Raporu";
        Intent intent = new Intent(Intent.ACTION_SENDTO);
        intent.setData(Uri.parse("mailto:"));
        intent.putExtra(Intent.EXTRA_EMAIL, new String[]{SUPPORT_EMAIL});
        intent.putExtra(Intent.EXTRA_SUBJECT, subject);
        intent.putExtra(Intent.EXTRA_TEXT, body);
        return intent;
    }

    private static List<String> loadEntries(Context ctx) {
        List<String> list = new ArrayList<>();
        File f = new File(ctx.getFilesDir(), FILE_NAME);
        if (!f.exists()) return list;
        StringBuilder raw = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                raw.append(line).append('\n');
            }
        } catch (Exception e) {
            return list;
        }
        String content = raw.toString().trim();
        if (content.isEmpty()) return list;
        String[] parts = content.split("===ENTRY_SEP===");
        for (String p : parts) {
            String trimmed = p.trim();
            if (!trimmed.isEmpty()) {
                list.add(trimmed);
            }
        }
        return list;
    }

    private static void saveEntries(Context ctx, List<String> entries) {
        File f = new File(ctx.getFilesDir(), FILE_NAME);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) sb.append(ENTRY_SEP);
            sb.append(entries.get(i));
        }
        try (FileOutputStream fos = new FileOutputStream(f, false)) {
            fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }
}
