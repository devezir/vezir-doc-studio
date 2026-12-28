package com.vezir.docstudio.model;

import java.util.Locale;

/**
 * Hedef sayfa boyutu tanimi (hazir kagit veya ozel cm).
 * Saf Java — Android bagimliligi yoktur.
 */
public final class PageSizeSpec {

    public final PaperSize preset;
    public final float widthCm;
    public final float heightCm;

    public PageSizeSpec(PaperSize preset, float widthCm, float heightCm) {
        if (preset == null) {
            throw new IllegalArgumentException("preset cannot be null");
        }
        if (preset == PaperSize.CUSTOM) {
            if (widthCm <= 0f || heightCm <= 0f) {
                throw new IllegalArgumentException("Custom dimensions must be positive");
            }
            this.preset = PaperSize.CUSTOM;
            this.widthCm = widthCm;
            this.heightCm = heightCm;
        } else {
            this.preset = preset;
            this.widthCm = preset.widthCm;
            this.heightCm = preset.heightCm;
        }
    }

    public static PageSizeSpec ofPreset(PaperSize preset) {
        return new PageSizeSpec(preset, preset.widthCm, preset.heightCm);
    }

    public static PageSizeSpec ofCustomCm(float widthCm, float heightCm) {
        return new PageSizeSpec(PaperSize.CUSTOM, widthCm, heightCm);
    }

    /**
     * Hedef boyutu PDF point {widthPt, heightPt} olarak dondurur.
     * Hazir boyutlarda sayfanin yonu (yatay/dikey) otomatik eslesir; ozel boyutta girilen deger aynen uygulanir.
     */
    public float[] resolveForOrientation(boolean landscape) {
        float wPt = PaperSize.cmToPt(widthCm);
        float hPt = PaperSize.cmToPt(heightCm);
        if (preset != PaperSize.CUSTOM) {
            float shortSide = Math.min(wPt, hPt);
            float longSide = Math.max(wPt, hPt);
            return landscape ? new float[]{longSide, shortSide} : new float[]{shortSide, longSide};
        }
        return new float[]{wPt, hPt};
    }

    public String getShortLabel() {
        if (preset != PaperSize.CUSTOM) {
            return preset.label;
        }
        return String.format(Locale.US, "%.1f×%.1f cm", widthCm, heightCm);
    }
}
