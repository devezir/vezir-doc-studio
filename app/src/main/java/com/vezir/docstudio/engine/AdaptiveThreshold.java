package com.vezir.docstudio.engine;

/**
 * Bradley-Roth yerel uyarlamali esikleme (kayan pencere sutun toplami tabanli).
 * Tam 2B integral dizisi (8 bayt/piksel) yerine yalnizca tek satir genisliginde long[] sutun
 * toplami kullanir; 300 DPI ve cok yuksek cozunurluklu gorsellerde OOM olusmasini onler.
 */
public final class AdaptiveThreshold {

    private AdaptiveThreshold() {
    }

    /**
     * ARGB piksel dizisini yerinde uyarlamali siyah-beyaz (veya yumusak gri) hale getirir.
     */
    public static void applyInPlace(int[] argbPixels, int width, int height,
                                    double darknessRatio, boolean smoothEdges, int customWindowSize) {
        if (width <= 0 || height <= 0 || argbPixels == null || argbPixels.length < width * height) {
            throw new IllegalArgumentException("Invalid image buffer");
        }
        int windowSize = customWindowSize > 0
                ? customWindowSize
                : Math.max(15, Math.round(width / 12.0f));
        int half = windowSize / 2;

        int totalPixels = width * height;
        byte[] gray = new byte[totalPixels];
        for (int i = 0; i < totalPixels; i++) {
            int c = argbPixels[i];
            int r = (c >> 16) & 0xFF;
            int g = (c >> 8) & 0xFF;
            int b = c & 0xFF;
            gray[i] = (byte) ((r * 299 + g * 587 + b * 114) / 1000);
        }

        double factor = 1.0 - darknessRatio;
        long[] colSum = new long[width];
        int initY2 = Math.min(height - 1, half);
        for (int y = 0; y <= initY2; y++) {
            int off = y * width;
            for (int x = 0; x < width; x++) {
                colSum[x] += gray[off + x] & 0xFF;
            }
        }
        int curY1 = 0;
        int curY2 = initY2;

        for (int y = 0; y < height; y++) {
            int targetY1 = Math.max(0, y - half);
            int targetY2 = Math.min(height - 1, y + half);
            while (curY2 < targetY2) {
                curY2++;
                int off = curY2 * width;
                for (int x = 0; x < width; x++) {
                    colSum[x] += gray[off + x] & 0xFF;
                }
            }
            while (curY1 < targetY1) {
                int off = curY1 * width;
                for (int x = 0; x < width; x++) {
                    colSum[x] -= gray[off + x] & 0xFF;
                }
                curY1++;
            }
            int rowHeight = targetY2 - targetY1 + 1;

            int initX2 = Math.min(width - 1, half);
            long winSum = 0;
            for (int x = 0; x <= initX2; x++) {
                winSum += colSum[x];
            }
            int curX1 = 0;
            int curX2 = initX2;
            int rowOffset = y * width;

            for (int x = 0; x < width; x++) {
                int targetX1 = Math.max(0, x - half);
                int targetX2 = Math.min(width - 1, x + half);
                while (curX2 < targetX2) {
                    curX2++;
                    winSum += colSum[curX2];
                }
                while (curX1 < targetX1) {
                    winSum -= colSum[curX1];
                    curX1++;
                }
                int count = rowHeight * (targetX2 - targetX1 + 1);
                double localMean = (double) winSum / count;
                int currentPixel = gray[rowOffset + x] & 0xFF;
                int val;
                if (smoothEdges) {
                    double diff = currentPixel - (localMean * factor);
                    if (diff < -15.0) {
                        val = 0;
                    } else if (diff > 15.0) {
                        val = 255;
                    } else {
                        val = (int) Math.round(((diff + 15.0) / 30.0) * 255.0);
                    }
                } else {
                    val = (currentPixel < localMean * factor) ? 0 : 255;
                }
                int alpha = argbPixels[rowOffset + x] & 0xFF000000;
                argbPixels[rowOffset + x] = alpha | (val << 16) | (val << 8) | val;
            }
        }
    }

    /**
     * 0 (siyah) / 255 (beyaz) ikili piksel dizisi uretir (birim testleri ve genel kullanim icin).
     */
    public static byte[] toBinaryArray(int[] argbPixels, int width, int height, double darknessRatio) {
        if (width <= 0 || height <= 0 || argbPixels == null || argbPixels.length < width * height) {
            throw new IllegalArgumentException("Invalid image buffer");
        }
        int totalPixels = width * height;
        byte[] gray = new byte[totalPixels];
        for (int i = 0; i < totalPixels; i++) {
            int c = argbPixels[i];
            int r = (c >> 16) & 0xFF;
            int g = (c >> 8) & 0xFF;
            int b = c & 0xFF;
            gray[i] = (byte) ((r * 299 + g * 587 + b * 114) / 1000);
        }
        byte[] packed = toPackedBinaryFromGray(gray, width, height, darknessRatio);
        int rowBytes = (width + 7) >> 3;
        byte[] out = new byte[totalPixels];
        for (int y = 0; y < height; y++) {
            int dstRow = y * width;
            int srcRow = y * rowBytes;
            for (int x = 0; x < width; x++) {
                int bit = (packed[srcRow + (x >> 3)] >> (7 - (x & 7))) & 1;
                out[dstRow + x] = (bit != 0) ? (byte) 255 : (byte) 0;
            }
        }
        return out;
    }

    /**
     * 1-bayt/piksel gri diziyi dogrudan 1-bit MSB-first paketli CCITT G4 girdisine donusturur.
     * Bit 1 = beyaz, Bit 0 = siyah. Orijinal gray dizisini bozmaz.
     */
    public static byte[] toPackedBinaryFromGray(byte[] gray, int width, int height, double darknessRatio) {
        if (width <= 0 || height <= 0 || gray == null || gray.length < width * height) {
            throw new IllegalArgumentException("Invalid gray buffer");
        }
        int windowSize = Math.max(15, Math.round(width / 12.0f));
        int half = windowSize / 2;
        double factor = 1.0 - darknessRatio;

        int rowBytes = (width + 7) >> 3;
        byte[] packed = new byte[rowBytes * height];
        long[] colSum = new long[width];

        int initY2 = Math.min(height - 1, half);
        for (int y = 0; y <= initY2; y++) {
            int off = y * width;
            for (int x = 0; x < width; x++) {
                colSum[x] += gray[off + x] & 0xFF;
            }
        }
        int curY1 = 0;
        int curY2 = initY2;

        for (int y = 0; y < height; y++) {
            int targetY1 = Math.max(0, y - half);
            int targetY2 = Math.min(height - 1, y + half);
            while (curY2 < targetY2) {
                curY2++;
                int off = curY2 * width;
                for (int x = 0; x < width; x++) {
                    colSum[x] += gray[off + x] & 0xFF;
                }
            }
            while (curY1 < targetY1) {
                int off = curY1 * width;
                for (int x = 0; x < width; x++) {
                    colSum[x] -= gray[off + x] & 0xFF;
                }
                curY1++;
            }
            int rowHeight = targetY2 - targetY1 + 1;

            int initX2 = Math.min(width - 1, half);
            long winSum = 0;
            for (int x = 0; x <= initX2; x++) {
                winSum += colSum[x];
            }
            int curX1 = 0;
            int curX2 = initX2;
            int rowOffset = y * width;
            int dstRow = y * rowBytes;

            int byteVal = 0;
            int bitCount = 0;
            int byteIdx = dstRow;

            for (int x = 0; x < width; x++) {
                int targetX1 = Math.max(0, x - half);
                int targetX2 = Math.min(width - 1, x + half);
                while (curX2 < targetX2) {
                    curX2++;
                    winSum += colSum[curX2];
                }
                while (curX1 < targetX1) {
                    winSum -= colSum[curX1];
                    curX1++;
                }
                int count = rowHeight * (targetX2 - targetX1 + 1);
                double localMean = (double) winSum / count;
                int currentPixel = gray[rowOffset + x] & 0xFF;
                if (currentPixel >= localMean * factor) {
                    byteVal |= (1 << (7 - bitCount));
                }
                bitCount++;
                if (bitCount == 8) {
                    packed[byteIdx++] = (byte) byteVal;
                    byteVal = 0;
                    bitCount = 0;
                }
            }
            if (bitCount > 0) {
                packed[byteIdx] = (byte) byteVal;
            }
        }
        return packed;
    }
}
