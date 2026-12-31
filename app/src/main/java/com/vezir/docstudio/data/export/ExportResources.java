package com.vezir.docstudio.data.export;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.engine.BitmapFilterUtils;
import com.vezir.docstudio.engine.OcrEngine;
import com.vezir.docstudio.engine.PageGeometry;
import com.vezir.docstudio.engine.PdfRenderEngine;
import com.vezir.docstudio.engine.TiffReader;
import com.vezir.docstudio.model.OcrWord;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.SourceFile;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Disa aktarma sirasinda acik PDF kaynak dokumanlarini ve paylasimli Tesseract
 * OCR oturumunu tek bir yasam dongusu altinda yonetir.
 */
public final class ExportResources implements Closeable {

    private final Map<String, PDDocument> pdfCache = new HashMap<>();
    private OcrEngine.Session ocrSession;

    public PDDocument getOrOpenPdf(Context ctx, SourceFile sf) throws IOException {
        PDDocument existing = pdfCache.get(sf.id);
        if (existing != null) return existing;
        Uri uri = Uri.parse(sf.uriString);
        String pwd = sf.pdfPassword != null ? sf.pdfPassword : "";
        if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getPath() != null) {
            File localFile = new File(uri.getPath());
            if (localFile.exists() && localFile.length() > 0) {
                try {
                    PDDocument loaded = PDDocument.load(localFile, pwd);
                    pdfCache.put(sf.id, loaded);
                    return loaded;
                } catch (InvalidPasswordException e) {
                    throw new SourcePasswordRequiredException(sf.id, sf.displayName, e);
                }
            }
        }
        try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
            if (is == null) throw new IOException("Cannot open PDF stream");
            PDDocument loaded = PDDocument.load(is, pwd);
            pdfCache.put(sf.id, loaded);
            return loaded;
        } catch (InvalidPasswordException e) {
            throw new SourcePasswordRequiredException(sf.id, sf.displayName, e);
        }
    }

    public OcrEngine.Session getOrOpenOcr(Context ctx, String langSpec) throws IOException {
        if (ocrSession == null) {
            ocrSession = new OcrEngine.Session(ctx, langSpec);
        }
        return ocrSession;
    }

    public static Bitmap loadBaseBitmap(Context ctx, SourceFile sf, PageItem page) throws IOException {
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
            try {
                PdfRenderEngine.RenderedPage rp = PdfRenderEngine.renderPageAtDpi(
                        ctx, uri, Math.max(0, page.pageIndex1Based - 1), 300, sf.pdfPassword);
                Bitmap rot = BitmapFilterUtils.rotateIfNeeded(rp.bitmap, page.rotationDegrees);
                if (rot != rp.bitmap) rp.bitmap.recycle();
                return rot;
            } catch (InvalidPasswordException e) {
                throw new SourcePasswordRequiredException(sf.id, sf.displayName, e);
            }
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

    public static List<OcrWord> rotateWords(List<OcrWord> words, int extraRotDeg) {
        if (words == null || words.isEmpty() || (extraRotDeg % 360) == 0) {
            return words;
        }
        List<OcrWord> out = new ArrayList<>(words.size());
        for (OcrWord w : words) {
            out.add(PageGeometry.transformNormalizedBox(w, extraRotDeg));
        }
        return out;
    }

    @Override
    public void close() {
        if (ocrSession != null) {
            try {
                ocrSession.close();
            } catch (Exception ignored) {
            }
            ocrSession = null;
        }
        for (PDDocument d : pdfCache.values()) {
            try {
                d.close();
            } catch (IOException ignored) {
            }
        }
        pdfCache.clear();
    }
}
