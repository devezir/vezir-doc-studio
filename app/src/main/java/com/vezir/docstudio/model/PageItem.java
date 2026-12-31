package com.vezir.docstudio.model;

/**
 * Studyo izgarasindaki ve editor icindeki tek bir sayfa ogesi.
 */
public final class PageItem {
    public final String id;
    public final String sourceFileId;
    public final int pageIndex1Based;

    public int rotationDegrees;
    public int bakedRotationDegrees;
    public FilterMode filterMode = FilterMode.ORIGINAL;
    public boolean selected = false;

    public float sourceWidthPt = PaperSize.A4.widthPt();
    public float sourceHeightPt = PaperSize.A4.heightPt();
    public PageSizeSpec targetSize; // null = kaynak boyutunu koru

    public TextLayerKind textLayerKind = TextLayerKind.NONE;
    public OcrAction ocrAction = OcrAction.KEEP;
    public boolean geometryModified = false;

    /**
     * Kullanici duzenleme yaptiysa (kirpma, silici firca vb.) gecici temiz/islenmis dosya yolu.
     * Null ise dogrudan kaynak dosyadan okunur (vektor PDF korumasi icin).
     */
    public String editedImagePath;
    public CornerPoint[] corners;

    public PageItem(String id, String sourceFileId, int pageIndex1Based) {
        this.id = id;
        this.sourceFileId = sourceFileId;
        this.pageIndex1Based = pageIndex1Based;
    }

    public boolean isEditedRaster() {
        return editedImagePath != null && !editedImagePath.isEmpty();
    }

    public float getEffectiveSourceWidthPt() {
        boolean swap = ((Math.abs(rotationDegrees) % 180) == 90);
        return swap ? sourceHeightPt : sourceWidthPt;
    }

    public float getEffectiveSourceHeightPt() {
        boolean swap = ((Math.abs(rotationDegrees) % 180) == 90);
        return swap ? sourceWidthPt : sourceHeightPt;
    }

    /**
     * Hedef boyut belirtilmemisse etkin kaynak boyutunu, belirtilmisse yonu eslestirilmis hedef boyutu dondurur.
     */
    public float[] resolveTargetSizePt(PageSizeSpec overrideSize) {
        return resolveTargetSizePt(overrideSize, true);
    }

    public float[] resolveTargetSizePt(PageSizeSpec overrideSize, boolean pageResizeEnabled) {
        float effW = getEffectiveSourceWidthPt();
        float effH = getEffectiveSourceHeightPt();
        if (!pageResizeEnabled) {
            return new float[]{effW, effH};
        }
        PageSizeSpec effective = overrideSize != null ? overrideSize : targetSize;
        if (effective == null) {
            return new float[]{effW, effH};
        }
        return effective.resolveForOrientation(effW > effH);
    }
}
