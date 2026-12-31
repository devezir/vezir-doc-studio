package com.vezir.docstudio.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Kullanicinin ekledigi kaynak dosya (PDF, gorsel veya TIFF).
 */
public final class SourceFile {
    public enum Status {
        ADDED,
        ANALYZING,
        READY,
        ERROR
    }

    public final String id;
    public volatile String uriString;
    public final String displayName;
    public volatile long sizeBytes;
    public final boolean isPdf;
    public final boolean isTiff;

    public int pageCount;
    public final List<Integer> textLayerPages = new ArrayList<>();
    public final List<float[]> pageSizesPt = new ArrayList<>();
    public final List<TextLayerKind> pageTextKinds = new ArrayList<>();
    public Status status = Status.ADDED;
    public String errorMessage;
    public volatile String pdfPassword;
    public volatile boolean passwordRequired;
    public volatile boolean textAnalysisComplete = true;

    public SourceFile(String id, String uriString, String displayName,
                      long sizeBytes, boolean isPdf, boolean isTiff) {
        this.id = id;
        this.uriString = uriString;
        this.displayName = displayName;
        this.sizeBytes = sizeBytes;
        this.isPdf = isPdf;
        this.isTiff = isTiff;
    }

    public boolean hasTextLayer() {
        return !textLayerPages.isEmpty();
    }

    public float[] getPageSizePt(int index0Based) {
        if (index0Based >= 0 && index0Based < pageSizesPt.size()) {
            return pageSizesPt.get(index0Based);
        }
        return new float[]{PaperSize.A4.widthPt(), PaperSize.A4.heightPt()};
    }

    public TextLayerKind getPageTextKind(int index0Based) {
        if (index0Based >= 0 && index0Based < pageTextKinds.size()) {
            return pageTextKinds.get(index0Based);
        }
        return TextLayerKind.NONE;
    }
}
