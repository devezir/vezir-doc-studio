package com.vezir.docstudio.engine;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * Tesseract dil paketlerini (tessdata_fast) yonetir:
 * - Gomulu tur + eng paketlerini assets icinden filesDir/tessdata altina cikarir.
 * - Ek dillerin (deu, fra, spa, ara, rus vb.) kurulum durumunu denetler ve onay sonrasi indirir.
 */
public final class TessdataManager {

    private static final String[] BUNDLED_LANGS = new String[]{"tur", "eng"};
    private static final String[] OPTIONAL_LANGS = new String[]{"deu", "spa", "fra", "ara", "rus"};
    private static final String BASE_URL = "https://github.com/tesseract-ocr/tessdata_fast/raw/main/";

    private TessdataManager() {
    }

    public static String[] getBundledLanguages() {
        return BUNDLED_LANGS.clone();
    }

    public static String[] getOptionalLanguages() {
        return OPTIONAL_LANGS.clone();
    }

    public static boolean isLanguageInstalled(Context ctx, String langCode) {
        if (langCode == null || langCode.trim().isEmpty()) return false;
        String code = langCode.trim();
        if (isBundled(code)) return true;
        File f = new File(getTessdataDir(ctx), code + ".traineddata");
        return TessdataIntegrity.verifyTrainedDataFile(f);
    }

    public static long getLanguageSizeBytes(Context ctx, String langCode) {
        if (langCode == null || langCode.trim().isEmpty()) return 0L;
        File f = new File(getTessdataDir(ctx), langCode.trim() + ".traineddata");
        return f.exists() ? f.length() : 0L;
    }

    public static boolean deleteLanguage(Context ctx, String langCode) {
        if (langCode == null || langCode.trim().isEmpty()) return false;
        String code = langCode.trim();
        if (isBundled(code)) return false;
        File f = new File(getTessdataDir(ctx), code + ".traineddata");
        return f.exists() && f.delete();
    }

    public static File getBaseDataDir(Context ctx) {
        return ctx.getFilesDir();
    }

    public static File getTessdataDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "tessdata");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    public static void ensureBundledLanguages(Context ctx) throws IOException {
        File dir = getTessdataDir(ctx);
        for (String lang : BUNDLED_LANGS) {
            File target = new File(dir, lang + ".traineddata");
            if (target.exists() && target.length() > 100_000L) {
                continue;
            }
            File tmp = new File(dir, lang + ".traineddata.tmp");
            try (InputStream is = ctx.getAssets().open("tessdata/" + lang + ".traineddata");
                 FileOutputStream fos = new FileOutputStream(tmp)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = is.read(buf)) != -1) {
                    fos.write(buf, 0, n);
                }
            }
            if (!tmp.renameTo(target)) {
                throw new IOException("Could not finalize bundled tessdata: " + lang);
            }
        }
    }

    public static List<String> getMissingLanguages(Context ctx, String langSpec) {
        List<String> missing = new ArrayList<>();
        File dir = getTessdataDir(ctx);
        if (langSpec == null || langSpec.trim().isEmpty()) return missing;
        for (String raw : langSpec.split("\\+")) {
            String code = raw.trim();
            if (code.isEmpty() || isBundled(code)) continue;
            File f = new File(dir, code + ".traineddata");
            if (!f.exists() || f.length() < 100_000L) {
                missing.add(code);
            }
        }
        return missing;
    }

    private static boolean isBundled(String code) {
        for (String b : BUNDLED_LANGS) {
            if (b.equals(code)) return true;
        }
        return false;
    }

    /**
     * Kullanici onayladiktan sonra resmi tessdata_fast deposundan atomik olarak indirir.
     */
    public static void downloadLanguage(Context ctx, String langCode) throws IOException {
        File dir = getTessdataDir(ctx);
        File target = new File(dir, langCode + ".traineddata");
        File tmp = new File(dir, langCode + ".traineddata.tmp");
        URL url = new URL(BASE_URL + langCode + ".traineddata");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        try {
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code + " for " + langCode);
            }
            try (InputStream is = conn.getInputStream();
                 FileOutputStream fos = new FileOutputStream(tmp)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = is.read(buf)) != -1) {
                    fos.write(buf, 0, n);
                }
            }
            if (!TessdataIntegrity.verifyTrainedDataFile(tmp)) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                throw new IOException("Invalid tessdata archive for " + langCode);
            }
            if (!tmp.renameTo(target)) {
                throw new IOException("Could not move downloaded tessdata for " + langCode);
            }
        } finally {
            conn.disconnect();
        }
    }
}
