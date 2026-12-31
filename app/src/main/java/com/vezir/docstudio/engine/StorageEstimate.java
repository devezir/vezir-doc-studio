package com.vezir.docstudio.engine;

import com.vezir.docstudio.model.ExportFormat;

/**
 * Saf Java disa aktarma oncesi tahmini depolama alani hesaplayicisi (Android bagimsiz).
 */
public final class StorageEstimate {

    private static final long MIN_REQUIRED_BYTES = 5L * 1024L * 1024L;

    private StorageEstimate() {
    }

    public static long estimateRequiredBytes(int pageCount, ExportFormat format, int dpi, int jpegQuality) {
        int pages = Math.max(1, pageCount);
        int safeDpi = (dpi == 150 || dpi == 200 || dpi == 300) ? dpi : 300;
        int safeQ = (jpegQuality <= 55) ? 55 : (jpegQuality <= 75 ? 75 : 90);

        long perPageBytes;
        if (format == ExportFormat.TXT_SINGLE
                || format == ExportFormat.TXT_PER_FILE
                || format == ExportFormat.TXT_PER_PAGE) {
            perPageBytes = 16L * 1024L;
        } else if (format == ExportFormat.TIFF_MULTIPAGE_G4 || format == ExportFormat.TIFF_PER_FILE) {
            double dpiScale = (safeDpi / 300.0) * (safeDpi / 300.0);
            perPageBytes = Math.max(32L * 1024L, Math.round(180L * 1024L * dpiScale));
        } else {
            double dpiScale = (safeDpi / 200.0) * (safeDpi / 200.0);
            double qScale = safeQ / 90.0;
            perPageBytes = Math.max(64L * 1024L, Math.round(600L * 1024L * dpiScale * qScale));
        }

        // Gecici + cikti dosyasi icin 2x guvenlik payi
        long estimate = pages * perPageBytes * 2L;
        return Math.max(MIN_REQUIRED_BYTES, estimate);
    }

    public static boolean hasEnoughSpace(long availableBytes, long requiredBytes) {
        if (availableBytes < 0L) return true;
        return availableBytes >= requiredBytes;
    }
}
