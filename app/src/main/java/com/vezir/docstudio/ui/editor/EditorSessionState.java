package com.vezir.docstudio.ui.editor;

/**
 * Saf Java editor kayit ve dondurme durum kurallari (Android bagimsiz).
 */
public final class EditorSessionState {

    private EditorSessionState() {
    }

    public static boolean needsRasterSave(boolean rasterDirty, boolean cornersModified) {
        return rasterDirty || cornersModified;
    }

    public static int normalizeDegrees(int degrees) {
        return ((degrees % 360) + 360) % 360;
    }

    public static int applyNonRasterRotation(int currentPageRotation, int editorRotatedDeg) {
        return normalizeDegrees(currentPageRotation + editorRotatedDeg);
    }

    public static int applyBakedRotation(int currentBaked, int currentPageRotation, int editorRotatedDeg) {
        return normalizeDegrees(currentBaked + currentPageRotation + editorRotatedDeg);
    }

    /**
     * Editor'de raster kaydi yapildiginda yeni fiziksel sayfa boyutunu (pt) hesaplar.
     * 90/270 dondurmede en/boy takasi yapilir; kirpma varsa yeni bitmap oranina gore yukseklik hesaplanir.
     */
    public static float[] computeBakedDimensions(float prevW, float prevH,
                                                 int editorRotatedDeg, boolean geometryChanged,
                                                 int bmpW, int bmpH) {
        boolean swappedInEditor = (normalizeDegrees(editorRotatedDeg) % 180) == 90;
        float effW = swappedInEditor ? prevH : prevW;
        float effH = swappedInEditor ? prevW : prevH;
        if (!geometryChanged || bmpW <= 0 || bmpH <= 0) {
            return new float[]{effW, effH};
        }
        return new float[]{effW, effW * ((float) bmpH / (float) bmpW)};
    }
}
