package com.vezir.docstudio.data.export;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.vezir.docstudio.R;
import com.vezir.docstudio.data.ExportOrchestrator;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.engine.OcrEngine;
import com.vezir.docstudio.engine.PdfExportEngine;
import com.vezir.docstudio.engine.PdfRenderEngine;
import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.OcrWord;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.SourceFile;
import com.vezir.docstudio.model.TextLayerKind;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * PDF metin katmanini okuyarak veya Tesseract OCR calistirarak duz metin (.txt) disa aktarir.
 */
public final class TxtExporter {

    private TxtExporter() {
    }

    public static String extractPageText(Context ctx, ExportResources res,
                                         PageItem page, ExportOrchestrator.ExportOptions opts) throws IOException {
        SourceFile sf = StudioSession.get().findFileById(page.sourceFileId);
        if (sf == null) return "";

        OcrAction act = ExportOrchestrator.resolveEffectiveOcr(page, opts);
        if (act == OcrAction.REMOVE_OCR) {
            return "";
        }
        if (act == OcrAction.KEEP && sf.isPdf && !page.geometryModified
                && page.textLayerKind != TextLayerKind.NONE) {
            PDDocument srcDoc = res.getOrOpenPdf(ctx, sf);
            List<OcrWord> words = PdfRenderEngine.extractPageWords(srcDoc, Math.max(0, page.pageIndex1Based - 1));
            return OcrEngine.wordsToPlainText(words);
        }

        Bitmap bmp = ExportResources.loadBaseBitmap(ctx, sf, page);
        if (bmp == null) return "";
        try {
            OcrEngine.Session ocr = res.getOrOpenOcr(ctx, opts.ocrLangSpec);
            List<OcrWord> words = ocr.recognizeWords(bmp);
            return OcrEngine.wordsToPlainText(words);
        } finally {
            bmp.recycle();
        }
    }

    public static void exportSingle(Context ctx, List<PageItem> pages,
                                    ExportOrchestrator.ExportOptions opts, Uri targetUri,
                                    ExportOrchestrator.ProgressListener listener,
                                    ExportResources sharedResources) throws IOException {
        PdfExportEngine.init(ctx);
        boolean owns = (sharedResources == null);
        ExportResources res = owns ? new ExportResources() : sharedResources;
        StringBuilder out = new StringBuilder();
        try {
            int total = pages.size();
            for (int i = 0; i < total; i++) {
                if (listener != null) listener.onProgress(i + 1, total, true);
                String text = extractPageText(ctx, res, pages.get(i), opts);
                if (i > 0) out.append("\n\n");
                out.append("--- ").append(ctx.getString(R.string.page_card_label, i + 1)).append(" ---\n");
                if (!text.isEmpty()) {
                    out.append(text);
                }
            }
            try (OutputStream os = ctx.getContentResolver().openOutputStream(targetUri)) {
                if (os == null) throw new IOException("Cannot open TXT output stream");
                os.write(out.toString().getBytes(StandardCharsets.UTF_8));
            }
        } finally {
            if (owns) {
                res.close();
            }
        }
    }
}
