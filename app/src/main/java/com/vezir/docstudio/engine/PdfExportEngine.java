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

    private PdfExportEngine() {
    }

    /**
     * Kaynak PDF'ten bir sayfayi kayipsiz vektor olarak hedef dokumana kopyalar.
     * Opsiyonel olarak yeniden boyutlandirir, gorunmez OCR katmanini siler ve yeni OCR kelimeleri ekler.
     */
    public static void appendVectorPage(PDDocument targetDoc, PDDocument sourceDoc,
                                        int pageIndex0Based, int extraRotationDegrees,
                                        float targetWpt, float targetHpt,
                                        boolean resizeNeeded, boolean stripInvisibleOcr,
                                        List<OcrWord> extraOcrWords, FontCache fonts) throws IOException {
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
            }
        } else {
            if (extraRotationDegrees != 0) {
                int cur = imported.getRotation();
                imported.setRotation(((cur + extraRotationDegrees) % 360 + 360) % 360);
            }
            if (extraOcrWords != null && !extraOcrWords.isEmpty() && fonts != null) {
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
                        // Gorunur koordinat sistemini ham sayfa koordinatina hizala
                        Matrix inv = new Matrix();
                        inv.translate(llx + bw * 0.5f, lly + bh * 0.5f);
                        inv.rotate(Math.toRadians(rot));
                        inv.translate(-visW * 0.5f, -visH * 0.5f);
                        post.transform(inv);
                    } else if (llx != 0f || lly != 0f) {
                        post.transform(Matrix.getTranslateInstance(llx, lly));
                    }
                    PageGeometry.FitRect fit = new PageGeometry.FitRect(0f, 0f, visW, visH, 1f);
                    drawInvisibleWords(post, fonts, extraOcrWords, fit, visH);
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
        PDRectangle rect = new PDRectangle(pageWidthPt, pageHeightPt);
        PDPage page = new PDPage(rect);
        doc.addPage(page);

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
        }
    }

    /**
     * Raster (Orijinal, Sihirli Renk, Uyarlamali S/B veya duzenlenmis) Bitmap'i PDF sayfasina ekler
     * ve varsa kelime konumlu gorunmez OCR metin katmanini gomer.
     */
    public static void appendRasterPageWithWords(PDDocument doc, Bitmap bitmap,
                                                 float pageWidthPt, float pageHeightPt,
                                                 float jpegQuality,
                                                 List<OcrWord> ocrWords, PageGeometry.FitRect fit,
                                                 FontCache fonts) throws IOException {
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
