package com.vezir.docstudio.engine;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException;
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode;
import com.tom_roush.pdfbox.rendering.PDFRenderer;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;
import com.vezir.docstudio.model.OcrWord;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.SourceFile;
import com.vezir.docstudio.model.TextLayerKind;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * PDF analiz (PdfBox-Android) ve gercek 300 DPI bitmap rasterlestirme (PdfRenderer) motoru.
 * Sayfa boyutlari (PDF rotasyonu dahil), metin katmani turu (yok / gorunmez OCR / dijital metin)
 * ve normalize kelime kutusu cikarma desteklenir.
 */
public final class PdfRenderEngine {

    /**
     * ~16 MP tavan (ARGB_8888'de ~64 MB). A4 300 DPI (2480x3508 = 8.7 MP) tam 300 DPI cizilir;
     * cok buyuk paftalarda 256 MB heap sinirinda OOM onlemek icin guvenli ust sinira oranlanir.
     */
    private static final long MAX_RENDER_PIXELS = 16_000_000L;
    public static final int EAGER_TEXT_SCAN_LIMIT = 30;
    private static volatile boolean pdfBoxInitialized = false;

    public static final class RenderedPage {
        public final Bitmap bitmap;
        public final float pageWidthPt;
        public final float pageHeightPt;
        public final int effectiveDpi;

        public RenderedPage(Bitmap bitmap, float pageWidthPt, float pageHeightPt, int effectiveDpi) {
            this.bitmap = bitmap;
            this.pageWidthPt = pageWidthPt;
            this.pageHeightPt = pageHeightPt;
            this.effectiveDpi = effectiveDpi;
        }
    }

    private PdfRenderEngine() {
    }

    public static void ensurePdfBoxInit(Context context) {
        if (!pdfBoxInitialized) {
            synchronized (PdfRenderEngine.class) {
                if (!pdfBoxInitialized) {
                    PDFBoxResourceLoader.init(context.getApplicationContext());
                    pdfBoxInitialized = true;
                }
            }
        }
    }

    /**
     * PDF dosyasinin sayfa sayisini, her sayfanin gorsel boyutunu (pt) ve metin katmani turunu analiz eder.
     */
    public static void analyzePdfMetadata(Context context, SourceFile sf) {
        ensurePdfBoxInit(context);
        sf.status = SourceFile.Status.ANALYZING;
        sf.textLayerPages.clear();
        sf.pageSizesPt.clear();
        sf.pageTextKinds.clear();
        Uri uri = Uri.parse(sf.uriString);

        PDDocument doc = null;
        try {
            String pwd = sf.pdfPassword != null ? sf.pdfPassword : "";
            if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getPath() != null) {
                File f = new File(uri.getPath());
                if (f.exists() && f.length() > 0) {
                    doc = PDDocument.load(f, pwd);
                }
            }
            if (doc == null) {
                try (InputStream is = context.getContentResolver().openInputStream(uri)) {
                    if (is == null) {
                        sf.status = SourceFile.Status.ERROR;
                        sf.errorMessage = "Cannot open input stream";
                        return;
                    }
                    doc = PDDocument.load(is, pwd);
                }
            }
            sf.passwordRequired = false;

            int count = doc.getNumberOfPages();
            sf.pageCount = count;
            boolean eagerScan = (count <= EAGER_TEXT_SCAN_LIMIT);

            for (int i = 0; i < count; i++) {
                PDPage page = doc.getPage(i);
                PDRectangle box = page.getCropBox() != null ? page.getCropBox() : page.getMediaBox();
                int rot = ((page.getRotation() % 360) + 360) % 360;
                float pw = box != null ? box.getWidth() : 595.28f;
                float ph = box != null ? box.getHeight() : 841.89f;
                if (rot == 90 || rot == 270) {
                    sf.pageSizesPt.add(new float[]{ph, pw});
                } else {
                    sf.pageSizesPt.add(new float[]{pw, ph});
                }

                if (eagerScan) {
                    TextLayerKind kind = detectPageTextKind(doc, i + 1);
                    sf.pageTextKinds.add(kind);
                    if (kind != TextLayerKind.NONE) {
                        sf.textLayerPages.add(i + 1);
                    }
                } else {
                    sf.pageTextKinds.add(TextLayerKind.NONE);
                }
            }
            sf.textAnalysisComplete = eagerScan;
            sf.status = SourceFile.Status.READY;
        } catch (InvalidPasswordException e) {
            sf.passwordRequired = true;
            sf.status = SourceFile.Status.ERROR;
            sf.errorMessage = e.getMessage();
        } catch (Exception e) {
            sf.status = SourceFile.Status.ERROR;
            sf.errorMessage = e.getMessage();
        } finally {
            if (doc != null) {
                try {
                    doc.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    /**
     * Buyuk PDF'lerde ilk ice aktarmada atlanan metin katmani taramasini arka planda tamamlar.
     */
    public static void analyzeRemainingTextLayers(Context context, SourceFile sf) {
        if (sf == null || !sf.isPdf || sf.textAnalysisComplete || sf.status != SourceFile.Status.READY) {
            return;
        }
        ensurePdfBoxInit(context);
        Uri uri = Uri.parse(sf.uriString);
        PDDocument doc = null;
        try {
            doc = loadDocument(context, uri, sf.pdfPassword);
            int count = doc.getNumberOfPages();
            List<TextLayerKind> kinds = new ArrayList<>(count);
            List<Integer> pagesWithText = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                TextLayerKind kind = detectPageTextKind(doc, i + 1);
                kinds.add(kind);
                if (kind != TextLayerKind.NONE) {
                    pagesWithText.add(i + 1);
                }
            }
            synchronized (sf) {
                sf.pageTextKinds.clear();
                sf.pageTextKinds.addAll(kinds);
                sf.textLayerPages.clear();
                sf.textLayerPages.addAll(pagesWithText);
                sf.textAnalysisComplete = true;
            }
        } catch (Exception ignored) {
        } finally {
            if (doc != null) {
                try {
                    doc.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    /**
     * Arka plan taramasi bitmeden disa aktarma baslarsa ilgili sayfanin metin turunu aninda cozumler.
     */
    public static TextLayerKind ensurePageTextKindAnalyzed(PDDocument openDoc, SourceFile sf, PageItem page) {
        if (sf == null || page == null || !sf.isPdf || sf.textAnalysisComplete || openDoc == null) {
            return page != null ? page.textLayerKind : TextLayerKind.NONE;
        }
        TextLayerKind kind = detectPageTextKind(openDoc, page.pageIndex1Based);
        page.textLayerKind = kind;
        int idx0 = page.pageIndex1Based - 1;
        synchronized (sf) {
            if (idx0 >= 0 && idx0 < sf.pageTextKinds.size()) {
                sf.pageTextKinds.set(idx0, kind);
            }
            if (kind != TextLayerKind.NONE && !sf.textLayerPages.contains(page.pageIndex1Based)) {
                sf.textLayerPages.add(page.pageIndex1Based);
            }
        }
        return kind;
    }

    private static TextLayerKind detectPageTextKind(PDDocument doc, int page1Based) {
        try {
            final int[] counts = new int[2]; // [0] = invisible chars, [1] = visible chars
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void processTextPosition(TextPosition text) {
                    String u = text.getUnicode();
                    if (u != null) {
                        String trimmed = u.trim();
                        if (!trimmed.isEmpty()) {
                            RenderingMode rm = getGraphicsState().getTextState().getRenderingMode();
                            if (rm == RenderingMode.NEITHER || rm == RenderingMode.NEITHER_CLIP) {
                                counts[0] += trimmed.length();
                            } else {
                                counts[1] += trimmed.length();
                            }
                        }
                    }
                    super.processTextPosition(text);
                }
            };
            stripper.setStartPage(page1Based);
            stripper.setEndPage(page1Based);
            stripper.getText(doc);

            int total = counts[0] + counts[1];
            if (total < 10) {
                return TextLayerKind.NONE;
            }
            if ((float) counts[0] / (float) total >= 0.70f) {
                return TextLayerKind.INVISIBLE_OCR;
            }
            return TextLayerKind.DIGITAL_TEXT;
        } catch (Exception e) {
            return TextLayerKind.NONE;
        }
    }

    /**
     * Belirtilen PDF sayfasindaki kelimeleri [0..1] normalize gorsel koordinatlariyla cikarir.
     * Filtre/boyut degisiminde mevcut metin katmanini tasimak ve .txt ciktisi icin kullanilir.
     */
    public static List<OcrWord> extractPageWords(PDDocument doc, int pageIndex0Based) {
        final List<OcrWord> words = new ArrayList<>();
        try {
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void writeString(String text, List<TextPosition> textPositions) throws IOException {
                    if (textPositions == null || textPositions.isEmpty()) return;
                    StringBuilder wb = new StringBuilder();
                    float minX = Float.MAX_VALUE;
                    float minY = Float.MAX_VALUE;
                    float maxX = -Float.MAX_VALUE;
                    float maxY = -Float.MAX_VALUE;
                    float pageW = 0f;
                    float pageH = 0f;

                    for (TextPosition tp : textPositions) {
                        String u = tp.getUnicode();
                        if (u == null || u.isEmpty()) continue;
                        if (Character.isWhitespace(u.charAt(0))) {
                            flushWord(wb, minX, minY, maxX, maxY, pageW, pageH, words);
                            wb.setLength(0);
                            minX = Float.MAX_VALUE;
                            minY = Float.MAX_VALUE;
                            maxX = -Float.MAX_VALUE;
                            maxY = -Float.MAX_VALUE;
                            continue;
                        }
                        if (pageW <= 0f) pageW = tp.getPageWidth();
                        if (pageH <= 0f) pageH = tp.getPageHeight();
                        float x = tp.getXDirAdj();
                        float yBottom = tp.getYDirAdj();
                        float h = Math.max(1f, tp.getHeightDir());
                        float w = Math.max(0.5f, tp.getWidthDirAdj());
                        wb.append(u);
                        if (x < minX) minX = x;
                        if (yBottom - h < minY) minY = yBottom - h;
                        if (x + w > maxX) maxX = x + w;
                        if (yBottom > maxY) maxY = yBottom;
                    }
                    flushWord(wb, minX, minY, maxX, maxY, pageW, pageH, words);
                }
            };
            stripper.setStartPage(pageIndex0Based + 1);
            stripper.setEndPage(pageIndex0Based + 1);
            stripper.getText(doc);
        } catch (Exception ignored) {
        }
        return words;
    }

    private static void flushWord(StringBuilder wb, float minX, float minY, float maxX, float maxY,
                                  float pageW, float pageH, List<OcrWord> out) {
        String s = wb.toString().trim();
        if (s.isEmpty() || pageW <= 0f || pageH <= 0f || minX > maxX || minY > maxY) {
            return;
        }
        float x0 = clamp01(minX / pageW);
        float y0 = clamp01(minY / pageH);
        float x1 = clamp01(maxX / pageW);
        float y1 = clamp01(maxY / pageH);
        if (x1 > x0 && y1 > y0) {
            out.add(new OcrWord(s, x0, y0, x1, y1));
        }
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    /**
     * Belirtilen PDF sayfasini hedef DPI'da (varsayilan 300 DPI) beyaz zemin uzerine cizer.
     */
    public static RenderedPage renderPageAtDpi(Context context, Uri uri, int pageIndex0Based, int targetDpi)
            throws IOException {
        return renderPageAtDpi(context, uri, pageIndex0Based, targetDpi, null);
    }

    public static RenderedPage renderPageAtDpi(Context context, Uri uri, int pageIndex0Based,
                                               int targetDpi, String password) throws IOException {
        if (password != null && !password.isEmpty()) {
            return renderEncryptedPageWithPdfBox(context, uri, pageIndex0Based, targetDpi, password);
        }
        try (ParcelFileDescriptor pfd = context.getContentResolver().openFileDescriptor(uri, "r")) {
            if (pfd == null) {
                throw new IOException("Cannot open PDF file descriptor");
            }
            try (PdfRenderer renderer = new PdfRenderer(pfd);
                 PdfRenderer.Page page = renderer.openPage(pageIndex0Based)) {

                float widthPt = page.getWidth();
                float heightPt = page.getHeight();
                double scale = targetDpi / 72.0;

                long rawW = Math.round(widthPt * scale);
                long rawH = Math.round(heightPt * scale);
                long totalPixels = rawW * rawH;

                int effectiveDpi = targetDpi;
                if (totalPixels > MAX_RENDER_PIXELS && totalPixels > 0) {
                    double downRatio = Math.sqrt((double) MAX_RENDER_PIXELS / totalPixels);
                    scale *= downRatio;
                    effectiveDpi = (int) Math.max(72, Math.round(targetDpi * downRatio));
                }

                int bmpW = Math.max(1, (int) Math.round(widthPt * scale));
                int bmpH = Math.max(1, (int) Math.round(heightPt * scale));

                Bitmap bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888);
                bmp.eraseColor(Color.WHITE);
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                return new RenderedPage(bmp, widthPt, heightPt, effectiveDpi);
            } catch (SecurityException se) {
                // PdfRenderer sifreli/kisitli PDF'lerde SecurityException firlatir;
                // PdfBox uzerinden gercek InvalidPasswordException uretilir.
                return renderEncryptedPageWithPdfBox(context, uri, pageIndex0Based, targetDpi, "");
            }
        }
    }

    private static RenderedPage renderEncryptedPageWithPdfBox(Context context, Uri uri,
                                                              int pageIndex0Based, int targetDpi,
                                                              String password) throws IOException {
        ensurePdfBoxInit(context);
        PDDocument doc = loadDocument(context, uri, password);
        try {
            PDPage page = doc.getPage(pageIndex0Based);
            PDRectangle box = page.getCropBox() != null ? page.getCropBox() : page.getMediaBox();
            int rot = ((page.getRotation() % 360) + 360) % 360;
            float pw = box != null ? box.getWidth() : 595.28f;
            float ph = box != null ? box.getHeight() : 841.89f;
            float visW = (rot == 90 || rot == 270) ? ph : pw;
            float visH = (rot == 90 || rot == 270) ? pw : ph;

            double scale = targetDpi / 72.0;
            long totalPixels = Math.round(visW * scale) * Math.round(visH * scale);
            int effectiveDpi = targetDpi;
            if (totalPixels > MAX_RENDER_PIXELS && totalPixels > 0) {
                double downRatio = Math.sqrt((double) MAX_RENDER_PIXELS / totalPixels);
                effectiveDpi = (int) Math.max(72, Math.round(targetDpi * downRatio));
            }
            PDFRenderer renderer = new PDFRenderer(doc);
            Bitmap bmp = renderer.renderImageWithDPI(pageIndex0Based, effectiveDpi);
            return new RenderedPage(bmp, visW, visH, effectiveDpi);
        } finally {
            try {
                doc.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static PDDocument loadDocument(Context context, Uri uri, String password) throws IOException {
        String pwd = password != null ? password : "";
        if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getPath() != null) {
            File f = new File(uri.getPath());
            if (f.exists() && f.length() > 0) {
                return PDDocument.load(f, pwd);
            }
        }
        try (InputStream is = context.getContentResolver().openInputStream(uri)) {
            if (is == null) throw new IOException("Cannot open PDF stream");
            return PDDocument.load(is, pwd);
        }
    }

    public static Bitmap renderThumbnail(Context context, Uri uri, int pageIndex0Based, int maxWidthPx)
            throws IOException {
        return renderThumbnail(context, uri, pageIndex0Based, maxWidthPx, null);
    }

    public static Bitmap renderThumbnail(Context context, Uri uri, int pageIndex0Based,
                                         int maxWidthPx, String password) throws IOException {
        if (password != null && !password.isEmpty()) {
            RenderedPage rp = renderEncryptedPageWithPdfBox(context, uri, pageIndex0Based, 72, password);
            if (rp.bitmap.getWidth() > maxWidthPx && maxWidthPx > 0) {
                int newH = Math.max(1, Math.round(rp.bitmap.getHeight() * ((float) maxWidthPx / rp.bitmap.getWidth())));
                Bitmap scaled = Bitmap.createScaledBitmap(rp.bitmap, maxWidthPx, newH, true);
                if (scaled != rp.bitmap) rp.bitmap.recycle();
                return scaled;
            }
            return rp.bitmap;
        }
        try (ParcelFileDescriptor pfd = context.getContentResolver().openFileDescriptor(uri, "r")) {
            if (pfd == null) {
                throw new IOException("Cannot open PDF file descriptor");
            }
            try (PdfRenderer renderer = new PdfRenderer(pfd);
                 PdfRenderer.Page page = renderer.openPage(pageIndex0Based)) {
                int pw = Math.max(1, page.getWidth());
                int ph = Math.max(1, page.getHeight());
                float ratio = (float) maxWidthPx / pw;
                int bmpW = Math.max(1, maxWidthPx);
                int bmpH = Math.max(1, Math.round(ph * ratio));
                Bitmap bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888);
                bmp.eraseColor(Color.WHITE);
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                return bmp;
            }
        }
    }
}
