package com.vezir.docstudio.data.export;

/**
 * Disa aktarma ilerleme bildirimi (sayfa/islem indeksi ve OCR asama bilgisi).
 */
public interface ProgressListener {
    void onProgress(int current, int total, boolean isOcrStage);
}
