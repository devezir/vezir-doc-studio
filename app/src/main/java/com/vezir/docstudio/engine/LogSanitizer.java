package com.vezir.docstudio.engine;

import java.util.regex.Pattern;

/**
 * Saf Java hata kaydi temizleyicisi (Android bagimsiz).
 * Yerel dosya yollarini ve URI'leri gizlilik icin maskeler; Java stack trace satirlarini korur.
 */
public final class LogSanitizer {

    private static final Pattern URI_PATTERN = Pattern.compile("(?:file|content)://[^\\s\"')\\]]+");
    private static final Pattern ANDROID_PATH_PATTERN = Pattern.compile(
            "(?<![A-Za-z0-9_])/(?:data|storage|sdcard|cache|mnt|proc|system)/[^\\s\"')\\]:,]+");

    private LogSanitizer() {
    }

    public static String sanitizePaths(String text) {
        if (text == null || text.isEmpty()) {
            return text == null ? "" : "";
        }
        String out = URI_PATTERN.matcher(text).replaceAll("<redacted_path>");
        out = ANDROID_PATH_PATTERN.matcher(out).replaceAll("<redacted_path>");
        return out;
    }
}
