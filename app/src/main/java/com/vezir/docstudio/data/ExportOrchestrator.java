package com.vezir.docstudio.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.provider.DocumentsContract;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.vezir.docstudio.R;
import com.vezir.docstudio.engine.BitmapFilterUtils;
import com.vezir.docstudio.engine.OcrEngine;
import com.vezir.docstudio.engine.PageGeometry;
import com.vezir.docstudio.engine.PdfExportEngine;
import com.vezir.docstudio.engine.PdfRenderEngine;
import com.vezir.docstudio.engine.TiffReader;
import com.vezir.docstudio.engine.TiffWriter;
import com.vezir.docstudio.model.ExportFormat;
import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.OcrWord;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.PageSizeSpec;
import com.vezir.docstudio.model.SourceFile;
import com.vezir.docstudio.model.TextLayerKind;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Secili/mevcut sayfalari PDF (vektor / yeniden boyutlandirma / filtre / 300 DPI G4 / katmanli OCR),
 * cok sayfali 300 DPI G4 TIFF, TXT veya klasor ici ayri dosyalara disa aktarir.
 */
public final class ExportOrchestrator {

    public interface ProgressListener {
        void onProgress(int current, int total, boolean isOcrStage);
    }

    public static final class ExportOptions {
        public final FilterMode overrideFilter;
        public final PageSizeSpec overrideSize;
        public final OcrAction overrideOcr;
        public final boolean skipDigitalTextOnOcr;
        public final String ocrLangSpec;

        public ExportOptions(FilterMode overrideFilter, PageSizeSpec overrideSize,
                             OcrAction overrideOcr, boolean skipDigitalTextOnOcr,
                             String ocrLangSpec) {
            this.overrideFilter = overrideFilter;
            this.overrideSize = overrideSize;
            this.overrideOcr = overrideOcr;
            this.skipDigitalTextOnOcr = skipDigitalTextOnOcr;
            this.ocrLangSpec = (ocrLangSpec == null || ocrLangSpec.trim().isEmpty())
                    ? "tur+eng" : ocrLangSpec.trim();
        }
    }

    private ExportOrchestrator() {
    }

    /**
     * Bir sayfa icin gercekte uygulanacak OCR islemini belirler:
     * - Dijital metin silinmez.
     * - skipDigitalTextOnOcr aciksa dijital metinde yeniden OCR atlanir.
     * - Kirpilmis/duzenlenmis sayfada eski metin katmani varsa otomatik yeniden OCR yapilir.
     */
    public static OcrAction resolveEffectiveOcr(PageItem page, ExportOptions opts) {
        OcrAction action = (opts.overrideOcr != null) ? opts.overrideOcr : page.ocrAction;
        if (page.textLayerKind == TextLayerKind.DIGITAL_TEXT) {
            if (action == OcrAction.REMOVE_OCR) {
                return OcrAction.KEEP;
            }
            if (action == OcrAction.RE_OCR && opts.skipDigitalTextOnOcr) {
                return OcrAction.KEEP;
            }
        }
        if (page.geometryModified && action == OcrAction.KEEP && page.textLayerKind != TextLayerKind.NONE) {
            return OcrAction.RE_OCR;
        }
        return action;
    }

    public static void exportSingleTarget(Context ctx, List<PageItem> pages,
                                          ExportFormat format, ExportOptions opts,
                                          Uri targetUri, ProgressListener listener) throws IOException {
        if (format == ExportFormat.TIFF_MULTIPAGE_G4) {
            exportMultiPageTiff(ctx, pages, opts, targetUri, listener);
            return;
        }
        if (format == ExportFormat.TXT_SINGLE) {
            exportSingleTxt(ctx, pages, opts, targetUri, listener);
            return;
        }
        exportSinglePdf(ctx, pages, opts, targetUri, listener);
    }

    public static void exportToFolder(Context ctx, List<PageItem> pages,
                                      ExportFormat format, ExportOptions opts,
                                      Uri treeUri, ProgressListener listener) throws IOException {
        String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
        Uri parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId);

        if (format == ExportFormat.PDF_PER_FILE
                || format == ExportFormat.TIFF_PER_FILE
                || format == ExportFormat.TXT_PER_FILE) {
            exportBatchByFile(ctx, pages, format, opts, parentUri, listener);
            return;
        }

        int total = pages.size();
        OcrEngine.Session[] sharedOcr = new OcrEngine.Session[1];
        Map<String, PDDocument> srcCache = new HashMap<>();
        try {
            for (int i = 0; i < total; i++) {
                PageItem page = pages.get(i);
                String baseName = String.format(Locale.US, "page_%03d", i + 1);

                if (format == ExportFormat.PDF_PER_PAGE) {
                    if (listener != null) listener.onProgress(i + 1, total, false);
                    Uri fileUri = DocumentsContract.createDocument(
                            ctx.getContentResolver(), parentUri, "application/pdf", baseName + ".pdf");
                    if (fileUri == null) throw new IOException("Could not create PDF file");
                    List<PageItem> single = new ArrayList<>(1);
                    single.add(page);
                    exportSinglePdf(ctx, single, opts, fileUri, null, sharedOcr);
                } else if (format == ExportFormat.TXT_PER_PAGE) {
                    if (listener != null) listener.onProgress(i + 1, total, true);
                    Uri fileUri = DocumentsContract.createDocument(
                            ctx.getContentResolver(), parentUri, "text/plain", baseName + ".txt");
                    if (fileUri == null) throw new IOException("Could not create TXT file");
                    OcrResultHolder holder = ensureOcrForTxt(ctx, sharedOcr[0], srcCache, page, opts);
                    sharedOcr[0] = holder.session;
                    try (OutputStream os = ctx.getContentResolver().openOutputStream(fileUri)) {
                        if (os == null) throw new IOException("Cannot open TXT output");
                        os.write(holder.text.getBytes(StandardCharsets.UTF_8));
                    }
                } else {
                    if (listener != null) listener.onProgress(i + 1, total, false);
                    boolean isPng = (format == ExportFormat.PNG_FOLDER);
                    String mime = isPng ? "image/png" : "image/jpeg";
                    String ext = isPng ? ".png" : ".jpg";
                    Uri fileUri = DocumentsContract.createDocument(
                            ctx.getContentResolver(), parentUri, mime, baseName + ext);
                    if (fileUri == null) throw new IOException("Could not create image file");

                    Bitmap raw = StudioSession.loadFullBitmap(ctx, page);
                    if (raw == null) continue;
                    Bitmap work = raw;
                    try {
                        PageSizeSpec sizeSpec = opts.overrideSize != null ? opts.overrideSize : page.targetSize;
                        if (sizeSpec != null) {
                            float[] dst = page.resolveTargetSizePt(opts.overrideSize);
                            BitmapFilterUtils.FittedBitmap fitted = BitmapFilterUtils.fitBitmapToTarget(
                                    work, dst[0], dst[1], 300, BitmapFilterUtils.DEFAULT_MAX_PIXELS);
                            work = fitted.bitmap;
                        }
                        FilterMode mode = opts.overrideFilter != null ? opts.overrideFilter : page.filterMode;
                        Bitmap out = (mode == FilterMode.ORIGINAL)
                                ? work : BitmapFilterUtils.applyFilterCopy(work, mode);
                        try (OutputStream os = ctx.getContentResolver().openOutputStream(fileUri)) {
                            if (os == null) throw new IOException("Cannot open image output");
                            out.compress(isPng ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 92, os);
                        } finally {
                            if (out != work) out.recycle();
                        }
                    } finally {
                        if (work != raw) work.recycle();
                        raw.recycle();
                    }
                }
            }
        } finally {
            closeSession(sharedOcr[0]);
            closePdfCache(srcCache);
        }
    }

    private static void exportSinglePdf(Context ctx, List<PageItem> pages,
                                        ExportOptions opts, Uri targetUri,
                                        ProgressListener listener) throws IOException {
        exportSinglePdf(ctx, pages, opts, targetUri, listener, null);
    }

    private static void exportSinglePdf(Context ctx, List<PageItem> pages,
                                        ExportOptions opts, Uri targetUri,
                                        ProgressListener listener,
                                        OcrEngine.Session[] sharedOcrHolder) throws IOException {
        PdfExportEngine.init(ctx);
        Map<String, PDDocument> srcCache = new HashMap<>();
        boolean ownsOcr = (sharedOcrHolder == null);
        OcrEngine.Session[] ocrHolder = ownsOcr ? new OcrEngine.Session[1] : sharedOcrHolder;
        try (PDDocument outDoc = new PDDocument()) {
            PdfExportEngine.FontCache fonts = new PdfExportEngine.FontCache(ctx, outDoc);
            int total = pages.size();
            for (int i = 0; i < total; i++) {
                PageItem page = pages.get(i);
                FilterMode mode = opts.overrideFilter != null ? opts.overrideFilter : page.filterMode;
                OcrAction ocrAct = resolveEffectiveOcr(page, opts);
                SourceFile sf = StudioSession.get().findFileById(page.sourceFileId);
                if (sf == null) continue;

                float[] targetPt = page.resolveTargetSizePt(opts.overrideSize);
                float targetW = targetPt[0];
                float targetH = targetPt[1];
                boolean sizeChanged = (opts.overrideSize != null || page.targetSize != null);

                // Vektor PDF yolu: duzenlenmemis PDF sayfasi + Orijinal filtre
                if (sf.isPdf && !page.isEditedRaster() && mode == FilterMode.ORIGINAL) {
                    PDDocument srcDoc = getOrOpenPdf(ctx, sf, srcCache);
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
                            if (ocrHolder[0] == null) {
                                ocrHolder[0] = new OcrEngine.Session(ctx, opts.ocrLangSpec);
                            }
                            newWords = ocrHolder[0].recognizeWords(ocrBmp);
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
                Bitmap raw = loadBaseBitmapForExport(ctx, sf, page);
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

                    // Metin katmani (tasima veya yeniden OCR)
                    List<OcrWord> words = null;
                    if (ocrAct == OcrAction.RE_OCR) {
                        if (listener != null) listener.onProgress(i + 1, total, true);
                        if (ocrHolder[0] == null) {
                            ocrHolder[0] = new OcrEngine.Session(ctx, opts.ocrLangSpec);
                        }
                        words = ocrHolder[0].recognizeWords(fittedBmp);
                    } else if (ocrAct == OcrAction.KEEP
                            && sf.isPdf && !page.geometryModified
                            && page.textLayerKind != TextLayerKind.NONE) {
                        PDDocument srcDoc = getOrOpenPdf(ctx, sf, srcCache);
                        int idx0 = Math.max(0, page.pageIndex1Based - 1);
                        List<OcrWord> extracted = PdfRenderEngine.extractPageWords(srcDoc, idx0);
                        int totalTextRot = (page.bakedRotationDegrees + page.rotationDegrees) % 360;
                        words = rotateWords(extracted, totalTextRot);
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
            if (ownsOcr) {
                closeSession(ocrHolder[0]);
            }
            closePdfCache(srcCache);
        }
    }

    private static Bitmap loadBaseBitmapForExport(Context ctx, SourceFile sf, PageItem page) throws IOException {
        if (page.isEditedRaster()) {
            Bitmap b = BitmapFilterUtils.decodeSampledFile(
                    new File(page.editedImagePath), BitmapFilterUtils.DEFAULT_MAX_PIXELS);
            if (b != null) {
                Bitmap rot = BitmapFilterUtils.rotateIfNeeded(b, page.rotationDegrees);
                if (rot != b) b.recycle();
                return rot;
            }
            return null;
        }
        Uri uri = Uri.parse(sf.uriString);
        if (sf.isPdf) {
            PdfRenderEngine.RenderedPage rp = PdfRenderEngine.renderPageAtDpi(
                    ctx, uri, Math.max(0, page.pageIndex1Based - 1), 300);
            Bitmap rot = BitmapFilterUtils.rotateIfNeeded(rp.bitmap, page.rotationDegrees);
            if (rot != rp.bitmap) rp.bitmap.recycle();
            return rot;
        }
        if (sf.isTiff) {
            Bitmap raw = TiffReader.readSinglePage(ctx, uri, Math.max(0, page.pageIndex1Based - 1));
            if (raw == null) return null;
            Bitmap rot = BitmapFilterUtils.rotateIfNeeded(raw, page.rotationDegrees);
            if (rot != raw) raw.recycle();
            return rot;
        }
        Bitmap raw = BitmapFilterUtils.decodeSampledBitmap(ctx, uri, BitmapFilterUtils.DEFAULT_MAX_PIXELS);
        if (raw == null) return null;
        Bitmap rot = BitmapFilterUtils.rotateIfNeeded(raw, page.rotationDegrees);
        if (rot != raw) raw.recycle();
        return rot;
    }

    private static void exportMultiPageTiff(Context ctx, List<PageItem> pages,
                                            ExportOptions opts, Uri targetUri,
                                            ProgressListener listener) throws IOException {
        List<TiffWriter.Page> tiffPages = new ArrayList<>();
        int total = pages.size();
        for (int i = 0; i < total; i++) {
            if (listener != null) listener.onProgress(i + 1, total, false);
            PageItem page = pages.get(i);
            Bitmap raw = StudioSession.loadFullBitmap(ctx, page);
            if (raw == null) continue;
            Bitmap targetBmp = raw;
            int effDpi = 300;
            try {
                float[] dstPt = page.resolveTargetSizePt(opts.overrideSize);
                BitmapFilterUtils.FittedBitmap fitted = BitmapFilterUtils.fitBitmapToTarget(
                        raw, dstPt[0], dstPt[1], 300, BitmapFilterUtils.DEFAULT_MAX_PIXELS);
                targetBmp = fitted.bitmap;
                effDpi = fitted.effectiveDpi;

                byte[] g4 = BitmapFilterUtils.encodeBitmapToCcittG4(targetBmp);
                tiffPages.add(new TiffWriter.Page(g4, targetBmp.getWidth(), targetBmp.getHeight(), effDpi, effDpi));
            } finally {
                if (targetBmp != raw) targetBmp.recycle();
                raw.recycle();
            }
        }
        if (tiffPages.isEmpty()) {
            throw new IOException("No pages to export");
        }
        try (OutputStream os = ctx.getContentResolver().openOutputStream(targetUri)) {
            if (os == null) throw new IOException("Cannot open TIFF output stream");
            TiffWriter.writeMultiPage(tiffPages, os);
        }
    }

    private static final class OcrResultHolder {
        final OcrEngine.Session session;
        final String text;

        OcrResultHolder(OcrEngine.Session session, String text) {
            this.session = session;
            this.text = text;
        }
    }

    private static OcrResultHolder ensureOcrForTxt(Context ctx, OcrEngine.Session ocrSession,
                                                   Map<String, PDDocument> srcCache,
                                                   PageItem page, ExportOptions opts) throws IOException {
        SourceFile sf = StudioSession.get().findFileById(page.sourceFileId);
        if (sf == null) return new OcrResultHolder(ocrSession, "");

        OcrAction act = resolveEffectiveOcr(page, opts);
        if (act == OcrAction.REMOVE_OCR) {
            return new OcrResultHolder(ocrSession, "");
        }
        if (act == OcrAction.KEEP && sf.isPdf && !page.geometryModified
                && page.textLayerKind != TextLayerKind.NONE) {
            PDDocument srcDoc = getOrOpenPdf(ctx, sf, srcCache);
            List<OcrWord> words = PdfRenderEngine.extractPageWords(srcDoc, Math.max(0, page.pageIndex1Based - 1));
            return new OcrResultHolder(ocrSession, OcrEngine.wordsToPlainText(words));
        }

        // Metin yoksa veya yeniden OCR isteniyorsa Tesseract ile tani
        Bitmap bmp = loadBaseBitmapForExport(ctx, sf, page);
        if (bmp == null) return new OcrResultHolder(ocrSession, "");
        try {
            if (ocrSession == null) {
                ocrSession = new OcrEngine.Session(ctx, opts.ocrLangSpec);
            }
            List<OcrWord> words = ocrSession.recognizeWords(bmp);
            return new OcrResultHolder(ocrSession, OcrEngine.wordsToPlainText(words));
        } finally {
            bmp.recycle();
        }
    }

    private static void exportSingleTxt(Context ctx, List<PageItem> pages,
                                        ExportOptions opts, Uri targetUri,
                                        ProgressListener listener) throws IOException {
        exportSingleTxt(ctx, pages, opts, targetUri, listener, null);
    }

    private static void exportSingleTxt(Context ctx, List<PageItem> pages,
                                        ExportOptions opts, Uri targetUri,
                                        ProgressListener listener,
                                        OcrEngine.Session[] sharedOcrHolder) throws IOException {
        PdfExportEngine.init(ctx);
        Map<String, PDDocument> srcCache = new HashMap<>();
        boolean ownsOcr = (sharedOcrHolder == null);
        OcrEngine.Session[] ocrHolder = ownsOcr ? new OcrEngine.Session[1] : sharedOcrHolder;
        StringBuilder out = new StringBuilder();
        try {
            int total = pages.size();
            for (int i = 0; i < total; i++) {
                if (listener != null) listener.onProgress(i + 1, total, true);
                PageItem page = pages.get(i);
                OcrResultHolder holder = ensureOcrForTxt(ctx, ocrHolder[0], srcCache, page, opts);
                ocrHolder[0] = holder.session;
                if (i > 0) out.append("\n\n");
                out.append("--- ").append(ctx.getString(R.string.page_card_label, i + 1)).append(" ---\n");
                if (!holder.text.isEmpty()) {
                    out.append(holder.text);
                }
            }
            try (OutputStream os = ctx.getContentResolver().openOutputStream(targetUri)) {
                if (os == null) throw new IOException("Cannot open TXT output stream");
                os.write(out.toString().getBytes(StandardCharsets.UTF_8));
            }
        } finally {
            if (ownsOcr) {
                closeSession(ocrHolder[0]);
            }
            closePdfCache(srcCache);
        }
    }

    /**
     * Dosya bazli toplu disa aktarma (Batch): her kaynak dosya kendi sayfalari korunarak ayri dosya olur.
     */
    private static void exportBatchByFile(Context ctx, List<PageItem> pages,
                                          ExportFormat format, ExportOptions opts,
                                          Uri parentUri, ProgressListener listener) throws IOException {
        Map<String, List<PageItem>> grouped = new LinkedHashMap<>();
        for (SourceFile sf : StudioSession.get().getFiles()) {
            grouped.put(sf.id, new ArrayList<PageItem>());
        }
        for (PageItem p : pages) {
            List<PageItem> list = grouped.get(p.sourceFileId);
            if (list == null) {
                list = new ArrayList<>();
                grouped.put(p.sourceFileId, list);
            }
            list.add(p);
        }

        List<Map.Entry<String, List<PageItem>>> nonEmpty = new ArrayList<>();
        for (Map.Entry<String, List<PageItem>> e : grouped.entrySet()) {
            if (!e.getValue().isEmpty()) {
                nonEmpty.add(e);
            }
        }
        if (nonEmpty.isEmpty()) {
            throw new IOException("No files to export");
        }

        boolean isTiff = (format == ExportFormat.TIFF_PER_FILE);
        boolean isTxt = (format == ExportFormat.TXT_PER_FILE);
        String mime = isTiff ? "image/tiff" : (isTxt ? "text/plain" : "application/pdf");
        String ext = isTiff ? ".tif" : (isTxt ? ".txt" : ".pdf");
        Set<String> usedNames = new HashSet<>();
        int totalFiles = nonEmpty.size();
        int totalPagesAll = 0;
        for (Map.Entry<String, List<PageItem>> e : nonEmpty) {
            totalPagesAll += e.getValue().size();
        }
        int processedPages = 0;
        OcrEngine.Session[] sharedOcr = new OcrEngine.Session[1];

        try {
            for (int i = 0; i < totalFiles; i++) {
                Map.Entry<String, List<PageItem>> entry = nonEmpty.get(i);
                final int pageOffset = processedPages;
                final int grandTotal = Math.max(1, totalPagesAll);
                ProgressListener pageProgress = (listener == null) ? null
                        : (cur, subTotal, isOcr) -> listener.onProgress(pageOffset + cur, grandTotal, isOcr);

                SourceFile sf = StudioSession.get().findFileById(entry.getKey());
                String base = buildUniqueBaseName(sf != null ? sf.displayName : null, i + 1, usedNames);
                String fileName = base + ext;

                Uri fileUri = DocumentsContract.createDocument(
                        ctx.getContentResolver(), parentUri, mime, fileName);
                if (fileUri == null) {
                    throw new IOException("Could not create batch output file: " + fileName);
                }
                if (isTiff) {
                    exportMultiPageTiff(ctx, entry.getValue(), opts, fileUri, pageProgress);
                } else if (isTxt) {
                    exportSingleTxt(ctx, entry.getValue(), opts, fileUri, pageProgress, sharedOcr);
                } else {
                    exportSinglePdf(ctx, entry.getValue(), opts, fileUri, pageProgress, sharedOcr);
                }
                processedPages += entry.getValue().size();
            }
        } finally {
            closeSession(sharedOcr[0]);
        }
    }

    private static List<OcrWord> rotateWords(List<OcrWord> words, int extraRotDeg) {
        if (words == null || words.isEmpty() || (extraRotDeg % 360) == 0) {
            return words;
        }
        List<OcrWord> out = new ArrayList<>(words.size());
        for (OcrWord w : words) {
            out.add(PageGeometry.transformNormalizedBox(w, extraRotDeg));
        }
        return out;
    }

    private static String buildUniqueBaseName(String displayName, int fallbackIndex, Set<String> usedLower) {
        String base = displayName != null ? displayName.trim() : "";
        int dot = base.lastIndexOf('.');
        if (dot > 0) {
            base = base.substring(0, dot);
        }
        base = base.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        if (base.isEmpty()) {
            base = String.format(Locale.US, "document_%03d", fallbackIndex);
        }
        String candidate = base;
        int suffix = 2;
        while (!usedLower.add(candidate.toLowerCase(Locale.US))) {
            candidate = base + "_" + suffix;
            suffix++;
        }
        return candidate;
    }

    private static PDDocument getOrOpenPdf(Context ctx, SourceFile sf, Map<String, PDDocument> cache) throws IOException {
        PDDocument existing = cache.get(sf.id);
        if (existing != null) return existing;
        Uri uri = Uri.parse(sf.uriString);
        if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getPath() != null) {
            File localFile = new File(uri.getPath());
            if (localFile.exists() && localFile.length() > 0) {
                PDDocument loaded = PDDocument.load(localFile);
                cache.put(sf.id, loaded);
                return loaded;
            }
        }
        try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
            if (is == null) throw new IOException("Cannot open PDF stream");
            PDDocument loaded = PDDocument.load(is);
            cache.put(sf.id, loaded);
            return loaded;
        }
    }

    private static void closeSession(OcrEngine.Session session) {
        if (session != null) {
            try {
                session.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void closePdfCache(Map<String, PDDocument> cache) {
        for (PDDocument d : cache.values()) {
            try {
                d.close();
            } catch (IOException ignored) {
            }
        }
        cache.clear();
    }
}
