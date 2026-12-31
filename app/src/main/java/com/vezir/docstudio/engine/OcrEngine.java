package com.vezir.docstudio.engine;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import com.googlecode.tesseract.android.ResultIterator;
import com.googlecode.tesseract.android.TessBaseAPI;
import com.vezir.docstudio.model.OcrWord;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Tesseract4Android cevrimdisi OCR motoru sarmalayicisi.
 * Session API ile tek disa aktarma boyunca motor yalnizca bir kez baslatilir ve
 * ResultIterator uzerinden kelime bazli [0..1] normalize kutular dondurulur.
 */
public final class OcrEngine {

    public static final class Session implements AutoCloseable {
        private final TessBaseAPI api;

        public Session(Context ctx, String langSpec) throws IOException {
            TessdataManager.ensureBundledLanguages(ctx);
            String effectiveLang = (langSpec == null || langSpec.trim().isEmpty()) ? "tur+eng" : langSpec.trim();
            List<String> missing = TessdataManager.getMissingLanguages(ctx, effectiveLang);
            if (!missing.isEmpty()) {
                throw new IOException("Missing OCR language pack: " + missing.get(0));
            }
            this.api = new TessBaseAPI();
            boolean ok = this.api.init(TessdataManager.getBaseDataDir(ctx).getAbsolutePath(), effectiveLang);
            if (!ok) {
                this.api.recycle();
                throw new IOException("Tesseract init failed for: " + effectiveLang);
            }
            this.api.setVariable("user_defined_dpi", "300");
            this.api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO);
        }

        public List<OcrWord> recognizeWords(Bitmap bitmap) {
            List<OcrWord> words = new ArrayList<>();
            if (bitmap == null) return words;
            float w = bitmap.getWidth();
            float h = bitmap.getHeight();
            if (w <= 0f || h <= 0f) return words;

            api.setImage(bitmap);
            // Tanima islemini tetikle
            String fullText = api.getUTF8Text();
            if (fullText == null || fullText.trim().isEmpty()) {
                return words;
            }

            ResultIterator it = api.getResultIterator();
            if (it == null) {
                return words;
            }
            try {
                it.begin();
                do {
                    String word = it.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD);
                    Rect rect = it.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_WORD);
                    if (word != null && rect != null) {
                        String trimmed = word.trim();
                        if (!trimmed.isEmpty() && rect.right > rect.left && rect.bottom > rect.top) {
                            words.add(new OcrWord(
                                    trimmed,
                                    clamp01(rect.left / w),
                                    clamp01(rect.top / h),
                                    clamp01(rect.right / w),
                                    clamp01(rect.bottom / h)
                            ));
                        }
                    }
                } while (it.next(TessBaseAPI.PageIteratorLevel.RIL_WORD));
            } finally {
                it.delete();
            }
            return words;
        }

        @Override
        public void close() {
            api.recycle();
        }
    }

    private OcrEngine() {
    }

    public static String recognizeText(Context ctx, Bitmap bitmap, String langSpec) throws IOException {
        try (Session session = new Session(ctx, langSpec)) {
            List<OcrWord> words = session.recognizeWords(bitmap);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < words.size(); i++) {
                if (i > 0) sb.append(' ');
                sb.append(words.get(i).text);
            }
            return sb.toString().trim();
        }
    }

    public static String wordsToPlainText(List<OcrWord> words) {
        if (words == null || words.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        float lastY = -1f;
        float lastH = 0f;
        for (OcrWord w : words) {
            if (w == null || w.text == null || w.text.isEmpty()) continue;
            float cy = (w.y0 + w.y1) * 0.5f;
            float h = Math.max(0.005f, w.y1 - w.y0);
            if (lastY >= 0f) {
                float lineTol = Math.max(lastH, h) * 0.6f;
                if (Math.abs(cy - lastY) > lineTol) {
                    sb.append('\n');
                } else {
                    sb.append(' ');
                }
            }
            sb.append(w.text);
            lastY = cy;
            lastH = h;
        }
        return sb.toString().trim();
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }
}
