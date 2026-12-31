package com.vezir.docstudio.data;

import android.content.Context;
import android.net.Uri;
import android.provider.DocumentsContract;
import com.vezir.docstudio.data.export.ExportCancelledException;
import com.vezir.docstudio.data.export.ExportOptions;
import com.vezir.docstudio.data.export.ExportResources;
import com.vezir.docstudio.data.export.ImageFolderExporter;
import com.vezir.docstudio.data.export.PdfExporter;
import com.vezir.docstudio.data.export.ProgressListener;
import com.vezir.docstudio.data.export.TiffExporter;
import com.vezir.docstudio.data.export.TxtExporter;
import com.vezir.docstudio.engine.ExportNaming;
import com.vezir.docstudio.model.ExportFormat;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.SourceFile;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Disa aktarma yonlendiricisi (facade).
 * Tek yonlu bagimlilik: ExportOrchestrator -> data.export.* -> engine/model.
 */
public final class ExportOrchestrator {

    private ExportOrchestrator() {
    }

    public static void exportSingleTarget(Context ctx, List<PageItem> pages,
                                          ExportFormat format, ExportOptions opts,
                                          Uri targetUri, ProgressListener listener) throws IOException {
        if (format == ExportFormat.TIFF_MULTIPAGE_G4) {
            TiffExporter.exportMultiPage(ctx, pages, opts, targetUri, listener);
            return;
        }
        if (format == ExportFormat.TXT_SINGLE) {
            TxtExporter.exportSingle(ctx, pages, opts, targetUri, listener, null);
            return;
        }
        PdfExporter.exportSingle(ctx, pages, opts, targetUri, listener, null);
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
        String dateTag = opts.addDatePrefix ? ExportNaming.todayDateTag() : null;
        Set<String> usedPageNames = new HashSet<>();
        try (ExportResources res = new ExportResources()) {
            for (int i = 0; i < total; i++) {
                if (opts.isCancelled()) {
                    throw new ExportCancelledException();
                }
                PageItem page = pages.get(i);
                String rawPageName = String.format(Locale.US, "page_%03d", i + 1);
                String baseName = (opts.fileNamePrefix != null || dateTag != null)
                        ? ExportNaming.buildUniqueBaseName(rawPageName, i + 1, usedPageNames, opts.fileNamePrefix, dateTag)
                        : rawPageName;

                if (format == ExportFormat.PDF_PER_PAGE) {
                    if (listener != null) listener.onProgress(i + 1, total, false);
                    Uri fileUri = DocumentsContract.createDocument(
                            ctx.getContentResolver(), parentUri, "application/pdf", baseName + ".pdf");
                    if (fileUri == null) throw new IOException("Could not create PDF file");
                    List<PageItem> single = new ArrayList<>(1);
                    single.add(page);
                    PdfExporter.exportSingle(ctx, single, opts, fileUri, null, res);
                } else if (format == ExportFormat.TXT_PER_PAGE) {
                    if (listener != null) listener.onProgress(i + 1, total, true);
                    Uri fileUri = DocumentsContract.createDocument(
                            ctx.getContentResolver(), parentUri, "text/plain", baseName + ".txt");
                    if (fileUri == null) throw new IOException("Could not create TXT file");
                    String text = TxtExporter.extractPageText(ctx, res, page, opts);
                    try (OutputStream os = ctx.getContentResolver().openOutputStream(fileUri)) {
                        if (os == null) throw new IOException("Cannot open TXT output");
                        os.write(text.getBytes(StandardCharsets.UTF_8));
                    }
                } else {
                    if (listener != null) listener.onProgress(i + 1, total, false);
                    boolean isPng = (format == ExportFormat.PNG_FOLDER);
                    String mime = isPng ? "image/png" : "image/jpeg";
                    String ext = isPng ? ".png" : ".jpg";
                    Uri fileUri = DocumentsContract.createDocument(
                            ctx.getContentResolver(), parentUri, mime, baseName + ext);
                    if (fileUri == null) throw new IOException("Could not create image file");
                    ImageFolderExporter.exportPage(ctx, page, opts, fileUri, isPng);
                }
            }
        }
    }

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

        try (ExportResources res = new ExportResources()) {
            for (int i = 0; i < totalFiles; i++) {
                if (opts.isCancelled()) {
                    throw new ExportCancelledException();
                }
                Map.Entry<String, List<PageItem>> entry = nonEmpty.get(i);
                final int pageOffset = processedPages;
                final int grandTotal = Math.max(1, totalPagesAll);
                ProgressListener pageProgress = (listener == null) ? null
                        : (cur, subTotal, isOcr) -> listener.onProgress(pageOffset + cur, grandTotal, isOcr);

                SourceFile sf = StudioSession.get().findFileById(entry.getKey());
                String dateTag = opts.addDatePrefix ? ExportNaming.todayDateTag() : null;
                String base = ExportNaming.buildUniqueBaseName(
                        sf != null ? sf.displayName : null, i + 1, usedNames, opts.fileNamePrefix, dateTag);
                String fileName = base + ext;

                Uri fileUri = DocumentsContract.createDocument(
                        ctx.getContentResolver(), parentUri, mime, fileName);
                if (fileUri == null) {
                    throw new IOException("Could not create batch output file: " + fileName);
                }
                if (isTiff) {
                    TiffExporter.exportMultiPage(ctx, entry.getValue(), opts, fileUri, pageProgress);
                } else if (isTxt) {
                    TxtExporter.exportSingle(ctx, entry.getValue(), opts, fileUri, pageProgress, res);
                } else {
                    PdfExporter.exportSingle(ctx, entry.getValue(), opts, fileUri, pageProgress, res);
                }
                processedPages += entry.getValue().size();
            }
        }
    }
}
