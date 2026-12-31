package com.vezir.docstudio.engine;

import com.vezir.docstudio.model.OcrWord;
import java.util.ArrayList;
import java.util.List;

/**
 * Saf Java sayfa sigdirma, dondurme ve OCR kelime koordinat donusumu yardimcisi.
 */
public final class PageGeometry {

    public static final class FitRect {
        public final float x;
        public final float y;
        public final float w;
        public final float h;
        public final float scale;

        public FitRect(float x, float y, float w, float h, float scale) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.scale = scale;
        }
    }

    public static final class PdfWordRect {
        public final float x;
        public final float baselineY;
        public final float width;
        public final float height;

        public PdfWordRect(float x, float baselineY, float width, float height) {
            this.x = x;
            this.baselineY = baselineY;
            this.width = width;
            this.height = height;
        }
    }

    private PageGeometry() {
    }

    /**
     * Kaynak dikdortgeni hedef dikdortgene orani bozmadan sigdirir ve ortalar (beyaz kenar boslugu).
     * Donen x, y degerleri sol-alt / sol-ust simetrik merkezleme ofsetleridir.
     */
    public static FitRect computeFit(float srcW, float srcH, float dstW, float dstH) {
        if (srcW <= 0f || srcH <= 0f || dstW <= 0f || dstH <= 0f) {
            throw new IllegalArgumentException("Dimensions must be positive");
        }
        float scale = Math.min(dstW / srcW, dstH / srcH);
        float w = srcW * scale;
        float h = srcH * scale;
        float x = (dstW - w) * 0.5f;
        float y = (dstH - h) * 0.5f;
        return new FitRect(x, y, w, h, scale);
    }

    /**
     * Sol-ust baslangicli [0..1] normalize kutuyu saat yonunde 0/90/180/270 derece dondurur.
     */
    public static OcrWord transformNormalizedBox(OcrWord word, int extraRotDeg) {
        int deg = ((extraRotDeg % 360) + 360) % 360;
        float x0 = word.x0;
        float y0 = word.y0;
        float x1 = word.x1;
        float y1 = word.y1;

        float nx0, ny0, nx1, ny1;
        if (deg == 90) {
            nx0 = 1f - y1;
            ny0 = x0;
            nx1 = 1f - y0;
            ny1 = x1;
        } else if (deg == 180) {
            nx0 = 1f - x1;
            ny0 = 1f - y1;
            nx1 = 1f - x0;
            ny1 = 1f - y0;
        } else if (deg == 270) {
            nx0 = y0;
            ny0 = 1f - x1;
            nx1 = y1;
            ny1 = 1f - x0;
        } else {
            return word;
        }
        return new OcrWord(word.text,
                clamp01(Math.min(nx0, nx1)),
                clamp01(Math.min(ny0, ny1)),
                clamp01(Math.max(nx0, nx1)),
                clamp01(Math.max(ny0, ny1)));
    }

    /**
     * Sol-ust normalize [0..1] kutuyu PDF sol-alt koordinat sistemine (FitRect icinde) cevirir.
     */
    public static PdfWordRect mapBoxToPdfRect(OcrWord word, FitRect fit, float dstPageH) {
        float x = fit.x + word.x0 * fit.w;
        float w = Math.max(1f, (word.x1 - word.x0) * fit.w);
        float h = Math.max(1f, (word.y1 - word.y0) * fit.h);
        // Ustten mesafe = fit.y + word.y1 * fit.h -> PDF y = dstPageH - alttan_ust_mesafe
        float pdfBottomY = dstPageH - (fit.y + word.y1 * fit.h);
        float baselineY = pdfBottomY + h * 0.15f;
        return new PdfWordRect(x, baselineY, w, h);
    }

    /**
     * N-Up yerlesim icin hedef yaprak boyutunu dondurur (2-up: yatay, 4-up: dikey).
     */
    public static float[] resolveNupSheetSizePt(int nupMode, float baseW, float baseH) {
        if (baseW <= 0f || baseH <= 0f) {
            throw new IllegalArgumentException("Sheet dimensions must be positive");
        }
        if (nupMode == 2) {
            return new float[]{Math.max(baseW, baseH), Math.min(baseW, baseH)};
        }
        if (nupMode == 4) {
            return new float[]{Math.min(baseW, baseH), Math.max(baseW, baseH)};
        }
        return new float[]{baseW, baseH};
    }

    /**
     * Sol-ust koordinat sisteminde N-Up yuva dikdortgenlerini hesaplar.
     */
    public static List<FitRect> computeNupSlots(int nupMode, float sheetW, float sheetH,
                                                float marginPt, float gapPt) {
        if (sheetW <= 0f || sheetH <= 0f) {
            throw new IllegalArgumentException("Sheet dimensions must be positive");
        }
        if (marginPt < 0f || gapPt < 0f) {
            throw new IllegalArgumentException("Margin and gap must be non-negative");
        }
        List<FitRect> slots = new ArrayList<>();
        if (nupMode == 2) {
            float slotW = (sheetW - 2f * marginPt - gapPt) * 0.5f;
            float slotH = sheetH - 2f * marginPt;
            if (slotW <= 0f || slotH <= 0f) {
                throw new IllegalArgumentException("Sheet too small for 2-up margins");
            }
            slots.add(new FitRect(marginPt, marginPt, slotW, slotH, 1f));
            slots.add(new FitRect(marginPt + slotW + gapPt, marginPt, slotW, slotH, 1f));
            return slots;
        }
        if (nupMode == 4) {
            float slotW = (sheetW - 2f * marginPt - gapPt) * 0.5f;
            float slotH = (sheetH - 2f * marginPt - gapPt) * 0.5f;
            if (slotW <= 0f || slotH <= 0f) {
                throw new IllegalArgumentException("Sheet too small for 4-up margins");
            }
            slots.add(new FitRect(marginPt, marginPt, slotW, slotH, 1f));
            slots.add(new FitRect(marginPt + slotW + gapPt, marginPt, slotW, slotH, 1f));
            slots.add(new FitRect(marginPt, marginPt + slotH + gapPt, slotW, slotH, 1f));
            slots.add(new FitRect(marginPt + slotW + gapPt, marginPt + slotH + gapPt, slotW, slotH, 1f));
            return slots;
        }
        float singleW = sheetW - 2f * marginPt;
        float singleH = sheetH - 2f * marginPt;
        if (singleW <= 0f || singleH <= 0f) {
            throw new IllegalArgumentException("Sheet too small for margins");
        }
        slots.add(new FitRect(marginPt, marginPt, singleW, singleH, 1f));
        return slots;
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }
}
