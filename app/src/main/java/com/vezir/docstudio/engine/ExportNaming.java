package com.vezir.docstudio.engine;

import java.util.Locale;
import java.util.Set;

/**
 * Saf Java toplu disa aktarma dosya adi temizleme ve tekillestirme yardimcisi.
 */
public final class ExportNaming {

    private ExportNaming() {
    }

    public static String buildUniqueBaseName(String displayName, int fallbackIndex, Set<String> usedLower) {
        String base = displayName != null ? displayName.trim() : "";
        int dot = base.lastIndexOf('.');
        if (dot > 0) {
            base = base.substring(0, dot);
        }
        base = base.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        if (base.isEmpty()) {
            base = String.format(Locale.US, "document_%03d", fallbackIndex);
        }
        String candidate = base;
        int suffix = 2;
        while (!usedLower.add(candidate.toLowerCase(Locale.US))) {
            candidate = base + "_" + suffix;
            suffix++;
        }
        return candidate;
    }
}
