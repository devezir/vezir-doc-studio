package com.vezir.docstudio.engine;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Saf Java Tesseract .traineddata butunluk ve baslik dogrulayicisi (Android bagimsiz).
 */
public final class TessdataIntegrity {

    private static final long MIN_TRAINEDDATA_BYTES = 100_000L;

    private TessdataIntegrity() {
    }

    public static String computeSha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return toHex(md.digest(data != null ? data : new byte[0]));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static String computeSha256Hex(File file) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[16384];
            try (FileInputStream fis = new FileInputStream(file)) {
                int n;
                while ((n = fis.read(buf)) != -1) {
                    md.update(buf, 0, n);
                }
            }
            return toHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /**
     * Tesseract TessdataManager baslik bicimini dogrular (ilk 4 bayt little-endian bilesen sayisi).
     * HTML hata sayfasi veya JSON iceriklerini reddeder.
     */
    public static boolean isValidTrainedDataHeader(byte[] header) {
        if (header == null || header.length < 16) {
            return false;
        }
        int b0 = header[0] & 0xFF;
        if (b0 == '<' || b0 == '{' || b0 == '[') {
            return false;
        }
        int numComponents = (header[0] & 0xFF)
                | ((header[1] & 0xFF) << 8)
                | ((header[2] & 0xFF) << 16)
                | ((header[3] & 0xFF) << 24);
        return numComponents >= 1 && numComponents <= 64;
    }

    public static boolean verifyTrainedDataFile(File file) {
        if (file == null || !file.exists() || file.length() < MIN_TRAINEDDATA_BYTES) {
            return false;
        }
        byte[] header = new byte[16];
        try (FileInputStream fis = new FileInputStream(file)) {
            int read = 0;
            while (read < header.length) {
                int n = fis.read(header, read, header.length - read);
                if (n < 0) return false;
                read += n;
            }
        } catch (IOException e) {
            return false;
        }
        return isValidTrainedDataHeader(header);
    }

    private static String toHex(byte[] bytes) {
        char[] hex = new char[bytes.length * 2];
        final char[] digits = "0123456789abcdef".toCharArray();
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            hex[i * 2] = digits[v >>> 4];
            hex[i * 2 + 1] = digits[v & 0x0F];
        }
        return new String(hex);
    }
}
