package com.vezir.docstudio.data.export;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.vezir.docstudio.data.ExportOrchestrator;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.engine.BitmapFilterUtils;
import com.vezir.docstudio.engine.OcrEngine;
import com.vezir.docstudio.engine.PageGeometry;
import com.vezir.docstudio.engine.PdfExportEngine;
import com.vezir.docstudio.engine.PdfRenderEngine;
import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.OcrWord;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.SourceFile;
import com.vezir.docstudio.model.TextLayerKind;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

/**
 * PDF disa aktarma motoru: vektor kopyalama/boyutlandirma, raster filtreleme,
 * 300 DPI CCITT Group 4 gomme ve katmanli OCR yerlesimi.
 */
public final class PdfExporter {

    private PdfExporter() {
    }

    public static void exportSingle(Context ctx, List<PageItem> pages,
                                    ExportOrchestrator.ExportOptions opts, Uri targetUri,
                                    ExportOrchestrator.ProgressListener listener,
                                    ExportResources sharedResources) throws IOException {
        PdfExportEngine.init(ctx);
        boolean owns = (sharedResources == null);
        ExportResources res = owns ? new ExportResources() : sharedResources;
        try (PDDocument outDoc = new PDDocument()) {
            PdfExportEngine.FontCache fonts = new PdfExportEngine.FontCache(ctx, outDoc);
            int total = pages.size();
            for (int i = 0; i < total; i++) {
                PageItem page = pages.get(i);
                FilterMode mode = opts.overrideFilter != null ? opts.overrideFilter : page.filterMode;
                OcrAction ocrAct = ExportOrchestrator.resolveEffectiveOcr(page, opts);
                SourceFile sf = StudioSession.get().findFileById(page.sourceFileId);
                if (sf == null) continue;

                float[] targetPt = page.resolveTargetSizePt(opts.overrideSize);
                float targetW = targetPt[0];
                float targetH = targetPt[1];
                boolean sizeChanged = (opts.overrideSize != null || page.targetSize != null);

                // Vektor PDF yolu: duzenlenmemis PDF sayfasi + Orijinal filtre
                if (sf.isPdf && !page.isEditedRaster() && mode == FilterMode.ORIGINAL) {
                    PDDocument srcDoc = res.getOrOpenPdf(ctx, sf);
                    int idx0 = Math.max(0, page.pageIndex1Based - 1);
                    boolean stripInvisible = (ocrAct == OcrAction.REMOVE_OCR || ocrAct == OcrAction.RE_OCR);
                    List<OcrWord> newWords = null;

                    if (ocrAct == OcrAction.RE_OCR) {
                        if (listener != null) listener.onProgress(i + 1, total, true);
                        PdfRenderEngine.RenderedPage rp = PdfRenderEngine.renderPageAtDpi(
                                ctx, Uri.parse(sf.uriString), idx0, 300);
                        Bitmap ocrBmp = BitmapFilterUtils.rotateIfNeeded(rp.bitmap, page.rotationDegrees);
                        if (ocrBmp != rp.bitmap) rp.bitmap.recycle();
                        try {
                            OcrEngine.Session ocr = res.getOrOpenOcr(ctx, opts.ocrLangSpec);
                            newWords = ocr.recognizeWords(ocrBmp);
                        } finally {
                            ocrBmp.recycle();
                        }
                    } else {
                        if (listener != null) listener.onProgress(i + 1, total, false);
                    }

                    PdfExportEngine.appendVectorPage(outDoc, srcDoc, idx0, page.rotationDegrees,
                            targetW, targetH, sizeChanged, stripInvisible, newWords, fonts);
                    continue;
                }

                // Raster PDF yolu (filtreli, duzenlenmis, gorsel veya TIFF)
                if (listener != null) listener.onProgress(i + 1, total, false);
                Bitmap raw = ExportResources.loadBaseBitmap(ctx, sf, page);
                if (raw == null) continue;

                Bitmap fittedBmp = raw;
                PageGeometry.FitRect fitPt = PageGeometry.computeFit(
                        raw.getWidth(), raw.getHeight(), targetW, targetH);
                try {
                    if (sizeChanged || !sf.isPdf || page.isEditedRaster()) {
                        BitmapFilterUtils.FittedBitmap fitted = BitmapFilterUtils.fitBitmapToTarget(
                                raw, targetW, targetH, 300, BitmapFilterUtils.DEFAULT_MAX_PIXELS);
                        fittedBmp = fitted.bitmap;
                        fitPt = new PageGeometry.FitRect(0f, 0f, targetW, targetH, 1f);
                    }

                    List<OcrWord> words = null;
                    if (ocrAct == OcrAction.RE_OCR) {
                        if (listener != null) listener.onProgress(i + 1, total, true);
                        OcrEngine.Session ocr = res.getOrOpenOcr(ctx, opts.ocrLangSpec);
                        words = ocr.recognizeWords(fittedBmp);
                    } else if (ocrAct == OcrAction.KEEP
                            && sf.isPdf && !page.geometryModified
                            && page.textLayerKind != TextLayerKind.NONE) {
                        PDDocument srcDoc = res.getOrOpenPdf(ctx, sf);
                        int idx0 = Math.max(0, page.pageIndex1Based - 1);
                        List<OcrWord> extracted = PdfRenderEngine.extractPageWords(srcDoc, idx0);
                        int totalTextRot = (page.bakedRotationDegrees + page.rotationDegrees) % 360;
                        words = ExportResources.rotateWords(extracted, totalTextRot);
                        if (sizeChanged) {
                            fitPt = PageGeometry.computeFit(
                                    page.getEffectiveSourceWidthPt(), page.getEffectiveSourceHeightPt(),
                                    targetW, targetH);
                        }
                    }

                    if (mode == FilterMode.FAX_300DPI_G4) {
                        byte[] g4 = BitmapFilterUtils.encodeBitmapToCcittG4(fittedBmp);
                        PdfExportEngine.appendCcittG4Page(outDoc, g4,
                                fittedBmp.getWidth(), fittedBmp.getHeight(),
                                targetW, targetH, words, fitPt, fonts);
                    } else if (mode == FilterMode.MAGIC_COLOR || mode == FilterMode.BW_ADAPTIVE) {
                        Bitmap filtered = BitmapFilterUtils.applyFilterCopy(fittedBmp, mode);
                        try {
                            PdfExportEngine.appendRasterPageWithWords(
                                    outDoc, filtered, targetW, targetH, 0.90f, words, fitPt, fonts);
                        } finally {
                            filtered.recycle();
                        }
                    } else {
                        PdfExportEngine.appendRasterPageWithWords(
                                outDoc, fittedBmp, targetW, targetH, 0.92f, words, fitPt, fonts);
                    }
                } finally {
                    if (fittedBmp != raw) fittedBmp.recycle();
                    raw.recycle();
                }
            }

            try (OutputStream os = ctx.getContentResolver().openOutputStream(targetUri)) {
                if (os == null) throw new IOException("Cannot open output stream");
                PdfExportEngine.save(outDoc, os);
            }
        } finally {
            if (owns) {
                res.close();
            }
        }
    }
}
