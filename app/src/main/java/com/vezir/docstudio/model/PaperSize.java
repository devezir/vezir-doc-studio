package com.vezir.docstudio.model;

/**
 * Standart kagit boyutlari (dikey/portrait tabanli cm ve PDF point degerleri).
 * Saf Java — Android bagimliligi yoktur.
 */
public enum PaperSize {
    A5("A5", 14.8f, 21.0f),
    A4("A4", 21.0f, 29.7f),
    A3("A3", 29.7f, 42.0f),
    A2("A2", 42.0f, 59.4f),
    A1("A1", 59.4f, 84.1f),
    A0("A0", 84.1f, 118.9f),
    LETTER("Letter", 21.59f, 27.94f),
    LEGAL("Legal", 21.59f, 35.56f),
    CUSTOM("Custom", 0f, 0f);

    public static final float PT_PER_INCH = 72.0f;
    public static final float CM_PER_INCH = 2.54f;
    public static final float PT_PER_CM = PT_PER_INCH / CM_PER_INCH;

    public final String label;
    public final float widthCm;
    public final float heightCm;

    PaperSize(String label, float widthCm, float heightCm) {
        this.label = label;
        this.widthCm = widthCm;
        this.heightCm = heightCm;
    }

    public static float cmToPt(float cm) {
        return cm * PT_PER_CM;
    }

    public static float ptToCm(float pt) {
        return pt / PT_PER_CM;
    }

    public float widthPt() {
        return cmToPt(widthCm);
    }

    public float heightPt() {
        return cmToPt(heightCm);
    }

    /**
     * Verilen point boyutuna (+/- %3 toleransla) eslesen hazir kagit adini dondurur.
     * Dikey veya yatay olmasi fark etmez. Eslesme yoksa null doner.
     */
    public static PaperSize matchPreset(float wPt, float hPt) {
        float shortSide = Math.min(wPt, hPt);
        float longSide = Math.max(wPt, hPt);
        if (shortSide <= 0f || longSide <= 0f) return null;

        PaperSize best = null;
        float bestErr = 0.03f;
        for (PaperSize p : values()) {
            if (p == CUSTOM) continue;
            float ps = p.widthPt();
            float pl = p.heightPt();
            float errS = Math.abs(shortSide - ps) / ps;
            float errL = Math.abs(longSide - pl) / pl;
            float err = Math.max(errS, errL);
            if (err <= bestErr) {
                bestErr = err;
                best = p;
            }
        }
        return best;
    }

    public static String matchPresetName(float wPt, float hPt) {
        PaperSize p = matchPreset(wPt, hPt);
        return p != null ? p.label : null;
    }
}
