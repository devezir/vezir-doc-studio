package com.vezir.docstudio.engine;

import android.graphics.Bitmap;

/**
 * Dusuk koyu piksel oranina gore bos (arka yuz / bos yaprak) sayfalari tespit eder.
 */
public final class BlankPageDetector {

    public static final float DEFAULT_MAX_DARK_RATIO = 0.003f;
    private static final int DARK_LUMA_THRESHOLD = 220;

    private BlankPageDetector() {
    }

    /**
     * Saf Java piksel kontrolu (JVM birim testleri icin).
     * Orneklenen pikseller arasinda koyu (luma < 220) oran maxDarkRatio altindaysa bos sayilir.
     */
    public static boolean isBlankPixels(int[] argb, int width, int height, float maxDarkRatio) {
        if (argb == null || width <= 0 || height <= 0 || argb.length < width * height) {
            return true;
        }
        int step = Math.max(1, Math.min(width, height) / 256);
        long total = 0;
        long dark = 0;
        for (int y = 0; y < height; y += step) {
            int row = y * width;
            for (int x = 0; x < width; x += step) {
                int c = argb[row + x];
                int r = (c >> 16) & 0xFF;
                int g = (c >> 8) & 0xFF;
                int b = c & 0xFF;
                int luma = (77 * r + 150 * g + 29 * b) >> 8;
                total++;
                if (luma < DARK_LUMA_THRESHOLD) {
                    dark++;
                }
            }
        }
        if (total == 0) return true;
        return ((float) dark / (float) total) < maxDarkRatio;
    }

    public static boolean isBlankBitmap(Bitmap bitmap) {
        return isBlankBitmap(bitmap, DEFAULT_MAX_DARK_RATIO);
    }

    public static boolean isBlankBitmap(Bitmap bitmap, float maxDarkRatio) {
        if (bitmap == null || bitmap.isRecycled()) return true;
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        if (w <= 0 || h <= 0) return true;
        // Satir tamponlu ornekleme: buyuk bitmaplerde ek dizi yukunu dusuk tutar
        int step = Math.max(1, Math.min(w, h) / 256);
        int[] rowBuf = new int[w];
        long total = 0;
        long dark = 0;
        for (int y = 0; y < h; y += step) {
            bitmap.getPixels(rowBuf, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x += step) {
                int c = rowBuf[x];
                int r = (c >> 16) & 0xFF;
                int g = (c >> 8) & 0xFF;
                int b = c & 0xFF;
                int luma = (77 * r + 150 * g + 29 * b) >> 8;
                total++;
                if (luma < DARK_LUMA_THRESHOLD) {
                    dark++;
                }
            }
        }
        if (total == 0) return true;
        return ((float) dark / (float) total) < maxDarkRatio;
    }
}
