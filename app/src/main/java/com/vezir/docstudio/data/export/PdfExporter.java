package com.vezir.docstudio.data.export;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation;
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission;
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException;
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.engine.BitmapFilterUtils;
import com.vezir.docstudio.engine.OcrEngine;
import com.vezir.docstudio.engine.OcrPolicy;
import com.vezir.docstudio.engine.PageGeometry;
import com.vezir.docstudio.engine.PdfExportEngine;
import com.vezir.docstudio.engine.PdfRenderEngine;
import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.OcrWord;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.PaperSize;
import com.vezir.docstudio.model.SourceFile;
import com.vezir.docstudio.model.TextLayerKind;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * PDF disa aktarma motoru: vektor kopyalama/boyutlandirma, raster filtreleme,
 * 300 DPI CCITT Group 4 gomme, N-Up (2'li/4'lu) yerlesim, katmanli OCR yerlesimi
 * ve istege bagli parola korumasi / meta veri temizleme.
 */
public final class PdfExporter {

    private PdfExporter() {
    }

    public static void exportSingle(Context ctx, List<PageItem> pages,
                                    ExportOptions opts, Uri targetUri,
                                    ProgressListener listener,
                                    ExportResources sharedResources) throws IOException {
        PdfExportEngine.init(ctx);
        boolean owns = (sharedResources == null);
        ExportResources res = owns ? new ExportResources() : sharedResources;
        try (PDDocument outDoc = new PDDocument()) {
            PdfExportEngine.FontCache fonts = new PdfExportEngine.FontCache(ctx, outDoc);
            if ((opts.nupMode == 2 || opts.nupMode == 4) && !pages.isEmpty()) {
                exportNup(ctx, outDoc, fonts, res, pages, opts, listener);
            } else {
                exportStandard(ctx, outDoc, fonts, res, pages, opts, listener);
            }
            if (opts.isCancelled()) {
                throw new ExportCancelledException();
            }
            finalizeAndSavePdf(ctx, outDoc, opts, targetUri);
        } finally {
            if (owns) {
                res.close();
            }
        }
    }

    private static void exportStandard(Context ctx, PDDocument outDoc,
                                       PdfExportEngine.FontCache fonts, ExportResources res,
                                       List<PageItem> pages, ExportOptions opts,
                                       ProgressListener listener) throws IOException {
        int total = pages.size();
        boolean usePrefetch = shouldPrefetchForOcr(pages, opts);
        ExecutorService prefetchExec = usePrefetch ? Executors.newSingleThreadExecutor() : null;
        int prefetchedIndex = -1;
        Future<Bitmap> prefetchedFuture = null;
        float jpegQ = Math.max(0.45f, Math.min(0.95f, opts.jpegQuality / 100f));

        try {
            for (int i = 0; i < total; i++) {
                if (opts.isCancelled()) {
                    throw new ExportCancelledException();
                }
                PageItem page = pages.get(i);
                SourceFile sf = StudioSession.get().findFileById(page.sourceFileId);
                if (sf == null) continue;

                if (sf.isPdf && !sf.textAnalysisComplete) {
                    PDDocument srcDoc = res.getOrOpenPdf(ctx, sf);
                    PdfRenderEngine.ensurePageTextKindAnalyzed(srcDoc, sf, page);
                }

                FilterMode mode = opts.overrideFilter != null ? opts.overrideFilter : page.filterMode;
                OcrAction ocrAct = OcrPolicy.resolveEffectiveOcr(
                        page.textLayerKind, page.ocrAction, opts.overrideOcr,
                        opts.skipDigitalTextOnOcr, page.geometryModified);

                float[] targetPt = page.resolveTargetSizePt(opts.overrideSize, opts.pageResizeEnabled);
                float targetW = targetPt[0];
                float targetH = targetPt[1];
                boolean sizeChanged = opts.pageResizeEnabled
                        && (opts.overrideSize != null || page.targetSize != null);
                PdfExportEngine.OverlaySpec overlay = new PdfExportEngine.OverlaySpec(
                        opts.watermarkText, i + 1, total, opts.addPageNumbers);

                // Vektor PDF yolu: duzenlenmemis PDF sayfasi + Orijinal filtre
                if (sf.isPdf && !page.isEditedRaster() && mode == FilterMode.ORIGINAL) {
                    discardPrefetched(prefetchedFuture);
                    prefetchedFuture = null;
                    prefetchedIndex = -1;

                    PDDocument srcDoc = res.getOrOpenPdf(ctx, sf);
                    int idx0 = Math.max(0, page.pageIndex1Based - 1);
                    boolean stripInvisible = (ocrAct == OcrAction.REMOVE_OCR || ocrAct == OcrAction.RE_OCR);
                    List<OcrWord> newWords = null;

                    if (ocrAct == OcrAction.RE_OCR) {
                        if (listener != null) listener.onProgress(i + 1, total, true);
                        int ocrDpi = Math.max(200, opts.targetDpi);
                        PdfRenderEngine.RenderedPage rp;
                        try {
                            rp = PdfRenderEngine.renderPageAtDpi(
                                    ctx, Uri.parse(sf.uriString), idx0, ocrDpi, sf.pdfPassword);
                        } catch (InvalidPasswordException e) {
                            throw new SourcePasswordRequiredException(sf.id, sf.displayName, e);
                        }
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
                            targetW, targetH, sizeChanged, stripInvisible, newWords, fonts, overlay);
                    continue;
                }

                // Raster PDF yolu (filtreli, duzenlenmis, gorsel veya TIFF)
                if (listener != null) listener.onProgress(i + 1, total, false);
                Bitmap raw;
                if (prefetchedIndex == i && prefetchedFuture != null) {
                    try {
                        raw = prefetchedFuture.get();
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new ExportCancelledException();
                    } catch (ExecutionException ee) {
                        Throwable cause = ee.getCause();
                        if (cause instanceof SourcePasswordRequiredException) {
                            throw (SourcePasswordRequiredException) cause;
                        }
                        if (cause instanceof IOException) {
                            throw (IOException) cause;
                        }
                        throw new IOException("Prefetch failed", cause);
                    } finally {
                        prefetchedFuture = null;
                        prefetchedIndex = -1;
                    }
                } else {
                    discardPrefetched(prefetchedFuture);
                    prefetchedFuture = null;
                    prefetchedIndex = -1;
                    raw = ExportResources.loadBaseBitmap(ctx, sf, page);
                }

                // Sonraki raster sayfayi mevcut OCR islemiyle eszamanli hazirla (1 sayfa kuyruk)
                if (prefetchExec != null && i + 1 < total) {
                    final PageItem nextPage = pages.get(i + 1);
                    final SourceFile nextSf = StudioSession.get().findFileById(nextPage.sourceFileId);
                    if (nextSf != null) {
                        FilterMode nextMode = opts.overrideFilter != null ? opts.overrideFilter : nextPage.filterMode;
                        boolean nextIsVector = nextSf.isPdf && !nextPage.isEditedRaster() && nextMode == FilterMode.ORIGINAL;
                        if (!nextIsVector) {
                            prefetchedIndex = i + 1;
                            prefetchedFuture = prefetchExec.submit(
                                    () -> ExportResources.loadBaseBitmap(ctx, nextSf, nextPage));
                        }
                    }
                }

                if (raw == null) continue;

                Bitmap fittedBmp = raw;
                PageGeometry.FitRect fitPt = PageGeometry.computeFit(
                        raw.getWidth(), raw.getHeight(), targetW, targetH);
                try {
                    if (sizeChanged || !sf.isPdf || page.isEditedRaster() || opts.targetDpi != 300) {
                        BitmapFilterUtils.FittedBitmap fitted = BitmapFilterUtils.fitBitmapToTarget(
                                raw, targetW, targetH, opts.targetDpi, BitmapFilterUtils.DEFAULT_MAX_PIXELS);
                        fittedBmp = fitted.bitmap;
                        fitPt = new PageGeometry.FitRect(0f, 0f, targetW, targetH, 1f);
                    }

                    List<OcrWord> words = resolveRasterWords(ctx, res, sf, page, ocrAct, opts, fittedBmp, i + 1, total, listener);
                    if (ocrAct == OcrAction.KEEP && sf.isPdf && !page.geometryModified
                            && page.textLayerKind != TextLayerKind.NONE && sizeChanged) {
                        fitPt = PageGeometry.computeFit(
                                page.getEffectiveSourceWidthPt(), page.getEffectiveSourceHeightPt(),
                                targetW, targetH);
                    }

                    if (mode == FilterMode.FAX_300DPI_G4) {
                        byte[] g4 = BitmapFilterUtils.encodeBitmapToCcittG4(fittedBmp);
                        PdfExportEngine.appendCcittG4Page(outDoc, g4,
                                fittedBmp.getWidth(), fittedBmp.getHeight(),
                                targetW, targetH, words, fitPt, fonts, overlay);
                    } else if (mode == FilterMode.MAGIC_COLOR || mode == FilterMode.BW_ADAPTIVE) {
                        Bitmap filtered = BitmapFilterUtils.applyFilterCopy(fittedBmp, mode);
                        try {
                            PdfExportEngine.appendRasterPageWithWords(
                                    outDoc, filtered, targetW, targetH, jpegQ, words, fitPt, fonts, overlay);
                        } finally {
                            filtered.recycle();
                        }
                    } else {
                        PdfExportEngine.appendRasterPageWithWords(
                                outDoc, fittedBmp, targetW, targetH, jpegQ, words, fitPt, fonts, overlay);
                    }
                } finally {
                    if (fittedBmp != raw) fittedBmp.recycle();
                    raw.recycle();
                }
            }
        } finally {
            discardPrefetched(prefetchedFuture);
            if (prefetchExec != null) {
                prefetchExec.shutdownNow();
            }
        }
    }

    private static boolean shouldPrefetchForOcr(List<PageItem> pages, ExportOptions opts) {
        if (pages == null || pages.size() < 3) return false;
        if (opts.overrideOcr == OcrAction.RE_OCR) return true;
        for (PageItem p : pages) {
            if (p.ocrAction == OcrAction.RE_OCR) return true;
        }
        return false;
    }

    private static void discardPrefetched(Future<Bitmap> future) {
        if (future == null) return;
        if (future.isDone()) {
            try {
                Bitmap b = future.get();
                if (b != null && !b.isRecycled()) {
                    b.recycle();
                }
            } catch (Exception ignored) {
            }
        } else {
            future.cancel(true);
        }
    }

    private static void exportNup(Context ctx, PDDocument outDoc,
                                  PdfExportEngine.FontCache fonts, ExportResources res,
                                  List<PageItem> pages, ExportOptions opts,
                                  ProgressListener listener) throws IOException {
        int nup = opts.nupMode;
        float[] base = (opts.pageResizeEnabled && opts.overrideSize != null)
                ? opts.overrideSize.resolveForOrientation(false)
                : new float[]{PaperSize.A4.widthPt(), PaperSize.A4.heightPt()};
        float[] sheet = PageGeometry.resolveNupSheetSizePt(nup, base[0], base[1]);
        float sheetW = sheet[0];
        float sheetH = sheet[1];
        List<PageGeometry.FitRect> slots = PageGeometry.computeNupSlots(nup, sheetW, sheetH, 18f, 12f);

        int total = pages.size();
        int totalSheets = (total + nup - 1) / nup;

        for (int s = 0; s < totalSheets; s++) {
            if (opts.isCancelled()) {
                throw new ExportCancelledException();
            }
            int start = s * nup;
            int end = Math.min(total, start + nup);
            List<PdfExportEngine.NupSlotEntry> entries = new ArrayList<>(end - start);

            for (int i = start; i < end; i++) {
                if (opts.isCancelled()) {
                    throw new ExportCancelledException();
                }
                PageItem page = pages.get(i);
                SourceFile sf = StudioSession.get().findFileById(page.sourceFileId);
                if (sf == null) continue;

                if (sf.isPdf && !sf.textAnalysisComplete) {
                    PDDocument srcDoc = res.getOrOpenPdf(ctx, sf);
                    PdfRenderEngine.ensurePageTextKindAnalyzed(srcDoc, sf, page);
                }

                FilterMode mode = opts.overrideFilter != null ? opts.overrideFilter : page.filterMode;
                OcrAction ocrAct = OcrPolicy.resolveEffectiveOcr(
                        page.textLayerKind, page.ocrAction, opts.overrideOcr,
                        opts.skipDigitalTextOnOcr, page.geometryModified);

                if (listener != null) listener.onProgress(i + 1, total, false);
                Bitmap raw = ExportResources.loadBaseBitmap(ctx, sf, page);
                if (raw == null) continue;

                PageGeometry.FitRect slot = slots.get(i - start);
                PageGeometry.FitRect subFit = PageGeometry.computeFit(
                        raw.getWidth(), raw.getHeight(), slot.w, slot.h);
                PageGeometry.FitRect innerFit = new PageGeometry.FitRect(
                        slot.x + subFit.x, slot.y + subFit.y, subFit.w, subFit.h, subFit.scale);

                Bitmap slotBmp = raw;
                try {
                    BitmapFilterUtils.FittedBitmap fitted = BitmapFilterUtils.fitBitmapToTarget(
                            raw, innerFit.w, innerFit.h, opts.targetDpi, BitmapFilterUtils.DEFAULT_MAX_PIXELS);
                    slotBmp = fitted.bitmap;

                    List<OcrWord> words = resolveRasterWords(ctx, res, sf, page, ocrAct, opts, slotBmp, i + 1, total, listener);
                    PDImageXObject imgObj = PdfExportEngine.createImageXObject(
                            outDoc, slotBmp, mode, opts.targetDpi, opts.jpegQuality);
                    entries.add(new PdfExportEngine.NupSlotEntry(imgObj, innerFit, words));
                } finally {
                    if (slotBmp != raw) slotBmp.recycle();
                    raw.recycle();
                }
            }

            if (!entries.isEmpty()) {
                PdfExportEngine.OverlaySpec overlay = new PdfExportEngine.OverlaySpec(
                        opts.watermarkText, s + 1, totalSheets, opts.addPageNumbers);
                PdfExportEngine.appendNupSheetPage(outDoc, sheetW, sheetH, entries, fonts, overlay);
            }
        }
    }

    private static List<OcrWord> resolveRasterWords(Context ctx, ExportResources res, SourceFile sf,
                                                    PageItem page, OcrAction ocrAct, ExportOptions opts,
                                                    Bitmap bmp, int cur, int total,
                                                    ProgressListener listener) throws IOException {
        if (ocrAct == OcrAction.RE_OCR) {
            if (listener != null) listener.onProgress(cur, total, true);
            OcrEngine.Session ocr = res.getOrOpenOcr(ctx, opts.ocrLangSpec);
            return ocr.recognizeWords(bmp);
        }
        if (ocrAct == OcrAction.KEEP && sf.isPdf && !page.geometryModified
                && page.textLayerKind != TextLayerKind.NONE) {
            PDDocument srcDoc = res.getOrOpenPdf(ctx, sf);
            int idx0 = Math.max(0, page.pageIndex1Based - 1);
            List<OcrWord> extracted = PdfRenderEngine.extractPageWords(srcDoc, idx0);
            int totalTextRot = (page.bakedRotationDegrees + page.rotationDegrees) % 360;
            return ExportResources.rotateWords(extracted, totalTextRot);
        }
        return null;
    }

    private static void finalizeAndSavePdf(Context ctx, PDDocument outDoc,
                                           ExportOptions opts, Uri targetUri) throws IOException {
        if (opts.stripMetadata) {
            PDDocumentInformation info = new PDDocumentInformation();
            info.setAuthor(null);
            info.setCreator(null);
            info.setProducer(null);
            info.setTitle(null);
            info.setSubject(null);
            info.setKeywords(null);
            info.setCreationDate(null);
            info.setModificationDate(null);
            outDoc.setDocumentInformation(info);
            outDoc.getDocumentCatalog().setMetadata(null);
        }

        if (opts.pdfPassword != null && !opts.pdfPassword.isEmpty()) {
            AccessPermission ap = new AccessPermission();
            StandardProtectionPolicy spp = new StandardProtectionPolicy(opts.pdfPassword, opts.pdfPassword, ap);
            spp.setEncryptionKeyLength(128);
            spp.setPermissions(ap);
            outDoc.protect(spp);
        }

        try (OutputStream os = ctx.getContentResolver().openOutputStream(targetUri)) {
            if (os == null) throw new IOException("Cannot open output stream");
            PdfExportEngine.save(outDoc, os);
        }
    }
}
