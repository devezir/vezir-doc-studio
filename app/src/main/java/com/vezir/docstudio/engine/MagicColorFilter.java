package com.vezir.docstudio.engine;

/**
 * Sihirli Renk filtresi: kontrast artirir ve acik gri kagit arka planini beyaza temizler.
 */
public final class MagicColorFilter {

    private MagicColorFilter() {
    }

    public static void applyInPlace(int[] argbPixels, int width, int height) {
        if (width <= 0 || height <= 0 || argbPixels == null || argbPixels.length < width * height) {
            throw new IllegalArgumentException("Invalid image buffer");
        }
        int total = width * height;
        for (int i = 0; i < total; i++) {
            int c = argbPixels[i];
            int a = c & 0xFF000000;
            int r = (c >> 16) & 0xFF;
            int g = (c >> 8) & 0xFF;
            int b = c & 0xFF;

            r = clamp((int) ((r - 128) * 1.35 + 148));
            g = clamp((int) ((g - 128) * 1.35 + 148));
            b = clamp((int) ((b - 128) * 1.35 + 148));
            if (r > 190 && g > 190 && b > 190) {
                r = 255;
                g = 255;
                b = 255;
            }
            argbPixels[i] = a | (r << 16) | (g << 8) | b;
        }
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : (Math.min(255, v));
    }
}
