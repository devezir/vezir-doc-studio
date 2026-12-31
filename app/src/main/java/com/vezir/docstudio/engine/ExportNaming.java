package com.vezir.docstudio.engine;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Set;

/**
 * Saf Java toplu disa aktarma dosya adi temizleme, onek/tarih ekleme ve tekillestirme yardimcisi.
 */
public final class ExportNaming {

    private ExportNaming() {
    }

    public static String todayDateTag() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    public static String sanitizeSegment(String value) {
        if (value == null) return "";
        return value.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
    }

    public static String buildUniqueBaseName(String displayName, int fallbackIndex, Set<String> usedLower) {
        return buildUniqueBaseName(displayName, fallbackIndex, usedLower, null, null);
    }

    public static String buildUniqueBaseName(String displayName, int fallbackIndex, Set<String> usedLower,
                                             String prefix, String dateTag) {
        String base = displayName != null ? displayName.trim() : "";
        int dot = base.lastIndexOf('.');
        if (dot > 0) {
            base = base.substring(0, dot);
        }
        base = sanitizeSegment(base);
        if (base.isEmpty()) {
            base = String.format(Locale.US, "document_%03d", fallbackIndex);
        }

        StringBuilder sb = new StringBuilder();
        String cleanPrefix = sanitizeSegment(prefix);
        if (!cleanPrefix.isEmpty()) {
            sb.append(cleanPrefix).append('_');
        }
        String cleanDate = sanitizeSegment(dateTag);
        if (!cleanDate.isEmpty()) {
            sb.append(cleanDate).append('_');
        }
        sb.append(base);

        String fullBase = sb.toString();
        String candidate = fullBase;
        int suffix = 2;
        while (!usedLower.add(candidate.toLowerCase(Locale.US))) {
            candidate = fullBase + "_" + suffix;
            suffix++;
        }
        return candidate;
    }
}
