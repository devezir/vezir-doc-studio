package com.vezir.docstudio.engine;

import android.content.Context;
import android.graphics.Bitmap;
import com.tom_roush.harmony.awt.geom.AffineTransform;
import com.tom_roush.pdfbox.contentstream.operator.Operator;
import com.tom_roush.pdfbox.cos.COSDictionary;
import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.cos.COSNumber;
import com.tom_roush.pdfbox.cos.COSStream;
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser;
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.common.PDStream;
import com.tom_roush.pdfbox.pdmodel.font.PDFont;
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font;
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode;
import com.tom_roush.pdfbox.util.Matrix;
import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.OcrWord;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * PdfBox-Android tabanli PDF disa aktarma motoru:
 * - Kayipsiz vektor sayfa kopyalama, boyutlandirma (PREPEND + Matrix) ve gorunmez OCR silme
 * - Dogrudan 1-bit CCITT Group 4 (K=-1) ham akis gomme (+ opsiyonel OCR kelime katmani)
 * - Kelime konumlu gorunmez OCR katmani (gomulu OFL NotoSans + NotoSansArabic fontlari)
 */
public final class PdfExportEngine {

    /**
     * Dokuman basina gomulu OFL fontlari tek kez yukler ve onbellekte tutar.
     */
    public static final class FontCache {
        private final Context context;
        private final PDDocument doc;
        private PDFont latinFont;
        private PDFont arabicFont;
        private boolean latinTried;
        private boolean arabicTried;

        public FontCache(Context context, PDDocument doc) {
            this.context = context.getApplicationContext();
            this.doc = doc;
        }

        public PDFont getLatinFont() {
            if (!latinTried) {
                latinTried = true;
                try (InputStream is = context.getAssets().open("fonts/NotoSans-Regular.ttf")) {
                    latinFont = PDType0Font.load(doc, is, true);
                } catch (Exception e) {
                    try {
                        File roboto = new File("/system/fonts/Roboto-Regular.ttf");
                        if (roboto.exists()) {
                            latinFont = PDType0Font.load(doc, roboto);
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
            return latinFont;
        }

        public PDFont getArabicFont() {
            if (!arabicTried) {
                arabicTried = true;
                try (InputStream is = context.getAssets().open("fonts/NotoSansArabic-Regular.ttf")) {
                    arabicFont = PDType0Font.load(doc, is, true);
                } catch (Exception ignored) {
                }
            }
            return arabicFont != null ? arabicFont : getLatinFont();
        }
    }

    /**
     * Sayfa uzerine istege bagli serbest metin filigrani ve altbilgi sayfa numarasi tanimi.
     */
    public static final class OverlaySpec {
        public final String watermarkText;
        public final int pageNumber1Based;
        public final int totalPages;
        public final boolean addPageNumbers;

        public OverlaySpec(String watermarkText, int pageNumber1Based, int totalPages, boolean addPageNumbers) {
            this.watermarkText = (watermarkText != null && !watermarkText.trim().isEmpty())
                    ? watermarkText.trim() : null;
            this.pageNumber1Based = pageNumber1Based;
            this.totalPages = totalPages;
            this.addPageNumbers = addPageNumbers;
        }

        public boolean hasAny() {
            return watermarkText != null || (addPageNumbers && totalPages > 0);
        }
    }

    /**
     * N-Up sayfa yerlesiminde tek bir yuva icindeki hazir PDF gorsel nesnesi ve opsiyonel OCR kelimeleri.
     */
    public static final class NupSlotEntry {
        public final PDImageXObject image;
        public final PageGeometry.FitRect innerFitTopLeft;
        public final List<OcrWord> words;

        public NupSlotEntry(PDImageXObject image, PageGeometry.FitRect innerFitTopLeft, List<OcrWord> words) {
            this.image = image;
            this.innerFitTopLeft = innerFitTopLeft;
            this.words = words;
        }
    }

    private PdfExportEngine() {
    }

    /**
     * Kaynak PDF'ten bir sayfayi kayipsiz vektor olarak hedef dokumana kopyalar.
     * Opsiyonel olarak yeniden boyutlandirir, gorunmez OCR katmanini siler, yeni OCR kelimeleri ve filigran/sayfa no ekler.
     */
    public static void appendVectorPage(PDDocument targetDoc, PDDocument sourceDoc,
                                        int pageIndex0Based, int extraRotationDegrees,
                                        float targetWpt, float targetHpt,
                                        boolean resizeNeeded, boolean stripInvisibleOcr,
                                        List<OcrWord> extraOcrWords, FontCache fonts) throws IOException {
        appendVectorPage(targetDoc, sourceDoc, pageIndex0Based, extraRotationDegrees,
                targetWpt, targetHpt, resizeNeeded, stripInvisibleOcr, extraOcrWords, fonts, null);
    }

    public static void appendVectorPage(PDDocument targetDoc, PDDocument sourceDoc,
                                        int pageIndex0Based, int extraRotationDegrees,
                                        float targetWpt, float targetHpt,
                                        boolean resizeNeeded, boolean stripInvisibleOcr,
                                        List<OcrWord> extraOcrWords, FontCache fonts,
                                        OverlaySpec overlay) throws IOException {
        PDPage srcPage = sourceDoc.getPage(pageIndex0Based);
        PDPage imported = targetDoc.importPage(srcPage);

        if (stripInvisibleOcr) {
            stripInvisibleText(targetDoc, imported);
        }

        if (resizeNeeded) {
            PDRectangle box = imported.getCropBox() != null ? imported.getCropBox() : imported.getMediaBox();
            float llx = box != null ? box.getLowerLeftX() : 0f;
            float lly = box != null ? box.getLowerLeftY() : 0f;
            float boxW = box != null ? box.getWidth() : targetWpt;
            float boxH = box != null ? box.getHeight() : targetHpt;
            int totalRot = ((imported.getRotation() + extraRotationDegrees) % 360 + 360) % 360;

            float visW = (totalRot == 90 || totalRot == 270) ? boxH : boxW;
            float visH = (totalRot == 90 || totalRot == 270) ? boxW : boxH;
            PageGeometry.FitRect fit = PageGeometry.computeFit(visW, visH, targetWpt, targetHpt);

            float srcCX = llx + boxW * 0.5f;
            float srcCY = lly + boxH * 0.5f;
            Matrix m = new Matrix();
            m.translate(targetWpt * 0.5f, targetHpt * 0.5f);
            m.scale(fit.scale, fit.scale);
            if (totalRot != 0) {
                m.rotate(Math.toRadians(-totalRot));
            }
            m.translate(-srcCX, -srcCY);

            imported.setRotation(0);
            PDRectangle targetBox = new PDRectangle(targetWpt, targetHpt);
            imported.setMediaBox(targetBox);
            imported.setCropBox(targetBox);

            try (PDPageContentStream pre = new PDPageContentStream(
                    targetDoc, imported, PDPageContentStream.AppendMode.PREPEND, true, true)) {
                pre.saveGraphicsState();
                pre.transform(m);
            }
            try (PDPageContentStream post = new PDPageContentStream(
                    targetDoc, imported, PDPageContentStream.AppendMode.APPEND, true, true)) {
                post.restoreGraphicsState();
                if (extraOcrWords != null && !extraOcrWords.isEmpty() && fonts != null) {
                    drawInvisibleWords(post, fonts, extraOcrWords, fit, targetHpt);
                }
                if (overlay != null && overlay.hasAny() && fonts != null) {
                    drawOverlays(post, fonts, targetWpt, targetHpt, overlay);
                }
            }
        } else {
            if (extraRotationDegrees != 0) {
                int cur = imported.getRotation();
                imported.setRotation(((cur + extraRotationDegrees) % 360 + 360) % 360);
            }
            boolean hasWords = extraOcrWords != null && !extraOcrWords.isEmpty() && fonts != null;
            boolean hasOverlay = overlay != null && overlay.hasAny() && fonts != null;
            if (hasWords || hasOverlay) {
                PDRectangle box = imported.getCropBox() != null ? imported.getCropBox() : imported.getMediaBox();
                int rot = ((imported.getRotation() % 360) + 360) % 360;
                float llx = box != null ? box.getLowerLeftX() : 0f;
                float lly = box != null ? box.getLowerLeftY() : 0f;
                float bw = box != null ? box.getWidth() : targetWpt;
                float bh = box != null ? box.getHeight() : targetHpt;
                float visW = (rot == 90 || rot == 270) ? bh : bw;
                float visH = (rot == 90 || rot == 270) ? bw : bh;

                try (PDPageContentStream post = new PDPageContentStream(
                        targetDoc, imported, PDPageContentStream.AppendMode.APPEND, true, true)) {
                    post.saveGraphicsState();
                    if (rot != 0) {
                        Matrix inv = new Matrix();
                        inv.translate(llx + bw * 0.5f, lly + bh * 0.5f);
                        inv.rotate(Math.toRadians(rot));
                        inv.translate(-visW * 0.5f, -visH * 0.5f);
                        post.transform(inv);
                    } else if (llx != 0f || lly != 0f) {
                        post.transform(Matrix.getTranslateInstance(llx, lly));
                    }
                    if (hasWords) {
                        PageGeometry.FitRect fit = new PageGeometry.FitRect(0f, 0f, visW, visH, 1f);
                        drawInvisibleWords(post, fonts, extraOcrWords, fit, visH);
                    }
                    if (hasOverlay) {
                        drawOverlays(post, fonts, visW, visH, overlay);
                    }
                    post.restoreGraphicsState();
                }
            }
        }
    }

    /**
     * Sayfa icerik akisindan yalnizca gorunmez (renderingMode 3 / 7) metin operatorlerini temizler.
     * Gorunur dijital metin ve vektor cizimler oldugu gibi korunur.
     */
    public static void stripInvisibleText(PDDocument doc, PDPage page) {
        try {
            PDFStreamParser parser = new PDFStreamParser(page);
            parser.parse();
            List<Object> tokens = parser.getTokens();
            if (tokens == null || tokens.isEmpty()) return;

            List<Object> filtered = new ArrayList<>(tokens.size());
            List<Object> operands = new ArrayList<>();
            Deque<Integer> renderModeStack = new ArrayDeque<>();
            int renderMode = 0;
            boolean inText = false;
            boolean changed = false;

            for (Object token : tokens) {
                if (token instanceof Operator) {
                    String name = ((Operator) token).getName();
                    if ("q".equals(name)) {
                        renderModeStack.push(renderMode);
                        filtered.addAll(operands);
                        filtered.add(token);
                        operands.clear();
                    } else if ("Q".equals(name)) {
                        if (!renderModeStack.isEmpty()) {
                            renderMode = renderModeStack.pop();
                        }
                        filtered.addAll(operands);
                        filtered.add(token);
                        operands.clear();
                    } else if ("BT".equals(name)) {
                        inText = true;
                        filtered.addAll(operands);
                        filtered.add(token);
                        operands.clear();
                    } else if ("ET".equals(name)) {
                        inText = false;
                        filtered.addAll(operands);
                        filtered.add(token);
                        operands.clear();
                    } else if ("Tr".equals(name)) {
                        if (!operands.isEmpty() && operands.get(operands.size() - 1) instanceof COSNumber) {
                            renderMode = ((COSNumber) operands.get(operands.size() - 1)).intValue();
                        }
                        filtered.addAll(operands);
                        filtered.add(token);
                        operands.clear();
                    } else if (inText && (renderMode == 3 || renderMode == 7)
                            && ("Tj".equals(name) || "TJ".equals(name) || "'".equals(name) || "\"".equals(name))) {
                        // Gorunmez metin operatorunu ve operandlarini at
                        changed = true;
                        operands.clear();
                    } else {
                        filtered.addAll(operands);
                        filtered.add(token);
                        operands.clear();
                    }
                } else {
                    operands.add(token);
                }
            }
            if (!operands.isEmpty()) {
                filtered.addAll(operands);
            }
            if (changed) {
                PDStream newStream = new PDStream(doc);
                try (OutputStream out = newStream.createOutputStream(COSName.FLATE_DECODE)) {
                    ContentStreamWriter writer = new ContentStreamWriter(out);
                    writer.writeTokens(filtered);
                }
                page.setContents(newStream);
            }
        } catch (Exception ignored) {
            // Akis ayristirilamazsa sayfa bozulmadan korunur.
        }
    }

    /**
     * 1-bit CCITT Group 4 akisini yeniden sikistirmadan ham olarak dogrudan PDF sayfasina gomer.
     * Opsiyonel olarak kelime konumlu gorunmez OCR metin katmanini da ekler.
     */
    public static void appendCcittG4Page(PDDocument doc, byte[] g4Bytes,
                                         int imgWidthPx, int imgHeightPx,
                                         float pageWidthPt, float pageHeightPt,
                                         List<OcrWord> ocrWords, PageGeometry.FitRect fit,
                                         FontCache fonts) throws IOException {
        appendCcittG4Page(doc, g4Bytes, imgWidthPx, imgHeightPx, pageWidthPt, pageHeightPt,
                ocrWords, fit, fonts, null);
    }

    public static void appendCcittG4Page(PDDocument doc, byte[] g4Bytes,
                                         int imgWidthPx, int imgHeightPx,
                                         float pageWidthPt, float pageHeightPt,
                                         List<OcrWord> ocrWords, PageGeometry.FitRect fit,
                                         FontCache fonts, OverlaySpec overlay) throws IOException {
        PDRectangle rect = new PDRectangle(pageWidthPt, pageHeightPt);
        PDPage page = new PDPage(rect);
        doc.addPage(page);

        COSStream cosStream = createCcittG4Stream(doc, g4Bytes, imgWidthPx, imgHeightPx);
        PDStream pdStream = new PDStream(cosStream);
        PDImageXObject imageXObject = new PDImageXObject(pdStream, page.getResources());

        try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
            cs.drawImage(imageXObject, 0, 0, pageWidthPt, pageHeightPt);
            if (ocrWords != null && !ocrWords.isEmpty() && fonts != null) {
                PageGeometry.FitRect effectiveFit = fit != null
                        ? fit
                        : new PageGeometry.FitRect(0f, 0f, pageWidthPt, pageHeightPt, 1f);
                drawInvisibleWords(cs, fonts, ocrWords, effectiveFit, pageHeightPt);
            }
            if (overlay != null && overlay.hasAny() && fonts != null) {
                drawOverlays(cs, fonts, pageWidthPt, pageHeightPt, overlay);
            }
        }
    }

    private static COSStream createCcittG4Stream(PDDocument doc, byte[] g4Bytes,
                                                 int imgWidthPx, int imgHeightPx) throws IOException {
        COSStream cosStream = doc.getDocument().createCOSStream();
        try (OutputStream rawOut = cosStream.createRawOutputStream()) {
            rawOut.write(g4Bytes);
        }
        cosStream.setItem(COSName.FILTER, COSName.CCITTFAX_DECODE);
        cosStream.setItem(COSName.TYPE, COSName.XOBJECT);
        cosStream.setItem(COSName.SUBTYPE, COSName.IMAGE);
        cosStream.setInt(COSName.WIDTH, imgWidthPx);
        cosStream.setInt(COSName.HEIGHT, imgHeightPx);
        cosStream.setInt(COSName.BITS_PER_COMPONENT, 1);
        cosStream.setItem(COSName.COLORSPACE, COSName.DEVICEGRAY);

        COSDictionary decodeParms = new COSDictionary();
        decodeParms.setInt(COSName.K, -1);
        decodeParms.setInt(COSName.COLUMNS, imgWidthPx);
        decodeParms.setInt(COSName.ROWS, imgHeightPx);
        decodeParms.setBoolean(COSName.BLACK_IS_1, false);
        cosStream.setItem(COSName.DECODE_PARMS, decodeParms);
        return cosStream;
    }

    /**
     * N-Up sayfalari icin filtre uygulanmis gorseli dogrudan PDImageXObject olarak uretir.
     */
    public static PDImageXObject createImageXObject(PDDocument doc, Bitmap bmp,
                                                    FilterMode mode, int targetDpi) throws IOException {
        return createImageXObject(doc, bmp, mode, targetDpi, 90);
    }

    public static PDImageXObject createImageXObject(PDDocument doc, Bitmap bmp,
                                                    FilterMode mode, int targetDpi,
                                                    int jpegQuality) throws IOException {
        if (mode == FilterMode.FAX_300DPI_G4) {
            byte[] g4 = BitmapFilterUtils.encodeBitmapToCcittG4(bmp);
            COSStream cosStream = createCcittG4Stream(doc, g4, bmp.getWidth(), bmp.getHeight());
            return new PDImageXObject(new PDStream(cosStream), null);
        }
        float q = Math.max(0.45f, Math.min(0.95f, jpegQuality / 100f));
        if (mode == FilterMode.MAGIC_COLOR || mode == FilterMode.BW_ADAPTIVE) {
            Bitmap filtered = BitmapFilterUtils.applyFilterCopy(bmp, mode);
            try {
                return JPEGFactory.createFromImage(doc, filtered, q);
            } finally {
                filtered.recycle();
            }
        }
        return JPEGFactory.createFromImage(doc, bmp, q);
    }

    /**
     * Birden fazla yuva gorselini tek bir PDF yapragi uzerine (2-up veya 4-up) yerlestirir.
     */
    public static void appendNupSheetPage(PDDocument doc, float sheetW, float sheetH,
                                          List<NupSlotEntry> entries,
                                          FontCache fonts, OverlaySpec overlay) throws IOException {
        PDPage page = new PDPage(new PDRectangle(sheetW, sheetH));
        doc.addPage(page);
        try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
            for (NupSlotEntry entry : entries) {
                if (entry == null || entry.image == null || entry.innerFitTopLeft == null) continue;
                PageGeometry.FitRect r = entry.innerFitTopLeft;
                float pdfY = sheetH - r.y - r.h;
                cs.drawImage(entry.image, r.x, pdfY, r.w, r.h);
                if (entry.words != null && !entry.words.isEmpty() && fonts != null) {
                    drawInvisibleWords(cs, fonts, entry.words, r, sheetH);
                }
            }
            if (overlay != null && overlay.hasAny() && fonts != null) {
                drawOverlays(cs, fonts, sheetW, sheetH, overlay);
            }
        }
    }

    /**
     * Raster (Orijinal, Sihirli Renk, Uyarlamali S/B veya duzenlenmis) Bitmap'i PDF sayfasina ekler
     * ve varsa kelime konumlu gorunmez OCR metin katmanini ve filigran/sayfa numarasini gomer.
     */
    public static void appendRasterPageWithWords(PDDocument doc, Bitmap bitmap,
                                                 float pageWidthPt, float pageHeightPt,
                                                 float jpegQuality,
                                                 List<OcrWord> ocrWords, PageGeometry.FitRect fit,
                                                 FontCache fonts) throws IOException {
        appendRasterPageWithWords(doc, bitmap, pageWidthPt, pageHeightPt, jpegQuality,
                ocrWords, fit, fonts, null);
    }

    public static void appendRasterPageWithWords(PDDocument doc, Bitmap bitmap,
                                                 float pageWidthPt, float pageHeightPt,
                                                 float jpegQuality,
                                                 List<OcrWord> ocrWords, PageGeometry.FitRect fit,
                                                 FontCache fonts, OverlaySpec overlay) throws IOException {
        PDRectangle rect = new PDRectangle(pageWidthPt, pageHeightPt);
        PDPage page = new PDPage(rect);
        doc.addPage(page);

        PDImageXObject imageXObject = JPEGFactory.createFromImage(doc, bitmap, jpegQuality);
        try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
            cs.drawImage(imageXObject, 0, 0, pageWidthPt, pageHeightPt);
            if (ocrWords != null && !ocrWords.isEmpty() && fonts != null) {
                PageGeometry.FitRect effectiveFit = fit != null
                        ? fit
                        : new PageGeometry.FitRect(0f, 0f, pageWidthPt, pageHeightPt, 1f);
                drawInvisibleWords(cs, fonts, ocrWords, effectiveFit, pageHeightPt);
            }
            if (overlay != null && overlay.hasAny() && fonts != null) {
                drawOverlays(cs, fonts, pageWidthPt, pageHeightPt, overlay);
            }
        }
    }

    /**
     * Kullanicinin girdigi serbest filigran metnini ve/veya sayfa numarasini vektor metin olarak cizer.
     */
    public static void drawOverlays(PDPageContentStream cs, FontCache fonts,
                                    float pageW, float pageH, OverlaySpec overlay) {
        if (overlay == null || !overlay.hasAny() || fonts == null) return;
        PDFont latin = fonts.getLatinFont();
        if (latin == null) return;

        if (overlay.watermarkText != null) {
            try {
                boolean arabic = containsArabic(overlay.watermarkText);
                PDFont wmFont = arabic ? fonts.getArabicFont() : latin;
                String clean = stripUnsupportedChars(wmFont, overlay.watermarkText);
                if (!clean.isEmpty()) {
                    float fontSize = Math.max(18f, Math.min(54f, Math.min(pageW, pageH) * 0.08f));
                    float textW = (wmFont.getStringWidth(clean) / 1000f) * fontSize;
                    float maxSpan = Math.min(pageW, pageH) * 0.85f;
                    if (textW > maxSpan && textW > 1f) {
                        fontSize *= (maxSpan / textW);
                        textW = (wmFont.getStringWidth(clean) / 1000f) * fontSize;
                    }
                    cs.saveGraphicsState();
                    cs.setNonStrokingColor(195, 195, 195);
                    cs.beginText();
                    cs.setRenderingMode(RenderingMode.FILL);
                    cs.setFont(wmFont, fontSize);
                    Matrix m = new Matrix();
                    m.translate(pageW * 0.5f, pageH * 0.5f);
                    m.rotate(Math.toRadians(45.0));
                    m.translate(-textW * 0.5f, -fontSize * 0.35f);
                    cs.setTextMatrix(m);
                    cs.showText(clean);
                    cs.endText();
                    cs.restoreGraphicsState();
                }
            } catch (Exception ignored) {
            }
        }

        if (overlay.addPageNumbers && overlay.totalPages > 0) {
            try {
                String label = overlay.pageNumber1Based + " / " + overlay.totalPages;
                float fontSize = 9.5f;
                float textW = (latin.getStringWidth(label) / 1000f) * fontSize;
                float x = Math.max(12f, (pageW - textW) * 0.5f);
                float y = 18f;
                cs.saveGraphicsState();
                cs.setNonStrokingColor(90, 90, 90);
                cs.beginText();
                cs.setRenderingMode(RenderingMode.FILL);
                cs.setFont(latin, fontSize);
                cs.setTextMatrix(AffineTransform.getTranslateInstance(x, y));
                cs.showText(label);
                cs.endText();
                cs.restoreGraphicsState();
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * Kelime kutularini gomulu OFL fontlariyla gorunmez (RenderingMode.NEITHER) olarak tam konumlarina cizer.
     * Tek bir desteklenmeyen karakterin tum katmani dusurmemesi icin kelime bazinda korunur.
     */
    public static void drawInvisibleWords(PDPageContentStream cs, FontCache fonts,
                                          List<OcrWord> words, PageGeometry.FitRect fit,
                                          float dstPageH) {
        if (words == null || words.isEmpty() || fonts == null) return;
        PDFont latin = fonts.getLatinFont();
        if (latin == null) return;

        for (OcrWord word : words) {
            if (word == null || word.text == null) continue;
            String raw = word.text.trim();
            if (raw.isEmpty()) continue;

            boolean arabic = containsArabic(raw);
            PDFont font = arabic ? fonts.getArabicFont() : latin;
            if (font == null) continue;

            String clean = stripUnsupportedChars(font, raw);
            if (clean.isEmpty()) continue;

            try {
                PageGeometry.PdfWordRect r = PageGeometry.mapBoxToPdfRect(word, fit, dstPageH);
                float fontSize = Math.max(4f, r.height * 0.85f);
                float rawWidth = (font.getStringWidth(clean) / 1000f) * fontSize;
                float hScale = 100f;
                if (rawWidth > 0.1f) {
                    hScale = Math.max(10f, Math.min(400f, (r.width / rawWidth) * 100f));
                }

                cs.beginText();
                cs.setRenderingMode(RenderingMode.NEITHER);
                cs.setFont(font, fontSize);
                cs.setHorizontalScaling(hScale);
                cs.setTextMatrix(AffineTransform.getTranslateInstance(r.x, r.baselineY));
                cs.showText(clean);
                cs.endText();
            } catch (Exception ignored) {
                // Tekil sorunlu kelimeyi atla, diger kelimeleri koru.
            }
        }
    }

    private static boolean containsArabic(String s) {
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if ((ch >= 0x0600 && ch <= 0x06FF)
                    || (ch >= 0x0750 && ch <= 0x077F)
                    || (ch >= 0x08A0 && ch <= 0x08FF)
                    || (ch >= 0xFB50 && ch <= 0xFDFF)
                    || (ch >= 0xFE70 && ch <= 0xFEFF)) {
                return true;
            }
        }
        return false;
    }

    private static String stripUnsupportedChars(PDFont font, String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch < 0x20 && ch != '\t') continue;
            String s = String.valueOf(ch);
            try {
                font.encode(s);
                sb.append(ch);
            } catch (Exception ignored) {
                // Font glifinde yoksa sessizce atla
            }
        }
        return sb.toString().trim();
    }

    public static void init(Context context) {
        PdfRenderEngine.ensurePdfBoxInit(context);
    }

    public static void save(PDDocument doc, OutputStream out) throws IOException {
        doc.save(out);
    }
}
