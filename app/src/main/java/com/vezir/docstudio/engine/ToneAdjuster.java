package com.vezir.docstudio.engine;

/**
 * Saf Java parlaklik / kontrast ince ayar motoru (Android bagimsiz).
 */
public final class ToneAdjuster {

    private ToneAdjuster() {
    }

    /**
     * ARGB piksel dizisine yerinde parlaklik ve hafif kontrast ayari uygular.
     * delta: [-40, +40], negatif koyulastirir, pozitif acar. Alfa kanali korunur.
     */
    public static void applyBrightnessContrastInPlace(int[] argbPixels, int width, int height, int delta) {
        if (argbPixels == null || width <= 0 || height <= 0 || argbPixels.length < width * height) {
            throw new IllegalArgumentException("Invalid image buffer");
        }
        int clamped = Math.max(-40, Math.min(40, delta));
        if (clamped == 0) {
            return;
        }
        float contrast = 1.0f + (Math.abs(clamped) * 0.008f);
        float brightness = clamped * 1.8f;
        int total = width * height;
        for (int i = 0; i < total; i++) {
            int c = argbPixels[i];
            int a = c & 0xFF000000;
            int r = adjustChannel((c >> 16) & 0xFF, contrast, brightness);
            int g = adjustChannel((c >> 8) & 0xFF, contrast, brightness);
            int b = adjustChannel(c & 0xFF, contrast, brightness);
            argbPixels[i] = a | (r << 16) | (g << 8) | b;
        }
    }

    private static int adjustChannel(int v, float contrast, float brightness) {
        int out = Math.round(((v - 128) * contrast) + 128f + brightness);
        if (out < 0) return 0;
        if (out > 255) return 255;
        return out;
    }
}
