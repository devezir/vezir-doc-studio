package com.vezir.docstudio.engine;

import java.util.Arrays;

/**
 * Saf Java ITU-T T.6 (CCITT Group 4) 1-bit faks kodlayici.
 * Dis kutuphane gerektirmez; hem PDF (CCITTFaxDecode) hem TIFF (Compression=4) icin uretim yapar.
 */
public final class CcittG4Encoder {

    private static final int[][] W_TERM = {
            {0x35, 8}, {0x7, 6}, {0x7, 4}, {0x8, 4}, {0xb, 4}, {0xc, 4}, {0xe, 4}, {0xf, 4},
            {0x13, 5}, {0x14, 5}, {0x7, 5}, {0x8, 5}, {0x8, 6}, {0x3, 6}, {0x34, 6}, {0x35, 6},
            {0x2a, 6}, {0x2b, 6}, {0x27, 7}, {0xc, 7}, {0x8, 7}, {0x17, 7}, {0x3, 7}, {0x4, 7},
            {0x28, 7}, {0x2b, 7}, {0x13, 7}, {0x24, 7}, {0x18, 7}, {0x2, 8}, {0x3, 8}, {0x1a, 8},
            {0x1b, 8}, {0x12, 8}, {0x13, 8}, {0x14, 8}, {0x15, 8}, {0x16, 8}, {0x17, 8}, {0x28, 8},
            {0x29, 8}, {0x2a, 8}, {0x2b, 8}, {0x2c, 8}, {0x2d, 8}, {0x4, 8}, {0x5, 8}, {0xa, 8},
            {0xb, 8}, {0x52, 8}, {0x53, 8}, {0x54, 8}, {0x55, 8}, {0x24, 8}, {0x25, 8}, {0x58, 8},
            {0x59, 8}, {0x5a, 8}, {0x5b, 8}, {0x4a, 8}, {0x4b, 8}, {0x32, 8}, {0x33, 8}, {0x34, 8}
    };

    private static final int[][] EXT_MAKE = {
            {0x08, 11}, {0x0c, 11}, {0x0d, 11}, {0x12, 12}, {0x13, 12}, {0x14, 12},
            {0x15, 12}, {0x16, 12}, {0x17, 12}, {0x1c, 12}, {0x1d, 12}, {0x1e, 12}, {0x1f, 12}
    };

    private static final int[][] W_MAKE = concat(new int[][]{
            {0x1b, 5}, {0x12, 5}, {0x17, 6}, {0x37, 7}, {0x36, 8}, {0x37, 8}, {0x64, 8}, {0x65, 8},
            {0x68, 8}, {0x67, 8}, {0xcc, 9}, {0xcd, 9}, {0xd2, 9}, {0xd3, 9}, {0xd4, 9}, {0xd5, 9},
            {0xd6, 9}, {0xd7, 9}, {0xd8, 9}, {0xd9, 9}, {0xda, 9}, {0xdb, 9}, {0x98, 9}, {0x99, 9},
            {0x9a, 9}, {0x18, 6}, {0x9b, 9}
    }, EXT_MAKE);

    private static final int[][] B_TERM = {
            {0x37, 10}, {0x2, 3}, {0x3, 2}, {0x2, 2}, {0x3, 3}, {0x3, 4}, {0x2, 4}, {0x3, 5},
            {0x5, 6}, {0x4, 6}, {0x4, 7}, {0x5, 7}, {0x7, 7}, {0x4, 8}, {0x7, 8}, {0x18, 9},
            {0x17, 10}, {0x18, 10}, {0x8, 10}, {0x67, 11}, {0x68, 11}, {0x6c, 11}, {0x37, 11}, {0x28, 11},
            {0x17, 11}, {0x18, 11}, {0xca, 12}, {0xcb, 12}, {0xcc, 12}, {0xcd, 12}, {0x68, 12}, {0x69, 12},
            {0x6a, 12}, {0x6b, 12}, {0xd2, 12}, {0xd3, 12}, {0xd4, 12}, {0xd5, 12}, {0xd6, 12}, {0xd7, 12},
            {0x6c, 12}, {0x6d, 12}, {0xda, 12}, {0xdb, 12}, {0x54, 12}, {0x55, 12}, {0x56, 12}, {0x57, 12},
            {0x64, 12}, {0x65, 12}, {0x52, 12}, {0x53, 12}, {0x24, 12}, {0x37, 12}, {0x38, 12}, {0x27, 12},
            {0x28, 12}, {0x58, 12}, {0x59, 12}, {0x2b, 12}, {0x2c, 12}, {0x5a, 12}, {0x66, 12}, {0x67, 12}
    };

    private static final int[][] B_MAKE = concat(new int[][]{
            {0xf, 10}, {0xc8, 12}, {0xc9, 12}, {0x5b, 12}, {0x33, 12}, {0x34, 12}, {0x35, 12}, {0x6c, 13},
            {0x6d, 13}, {0x4a, 13}, {0x4b, 13}, {0x4c, 13}, {0x4d, 13}, {0x72, 13}, {0x73, 13}, {0x74, 13},
            {0x75, 13}, {0x76, 13}, {0x77, 13}, {0x52, 13}, {0x53, 13}, {0x54, 13}, {0x55, 13}, {0x5a, 13},
            {0x5b, 13}, {0x64, 13}, {0x65, 13}
    }, EXT_MAKE);

    private CcittG4Encoder() {
    }

    private static int[][] concat(int[][] a, int[][] b) {
        int[][] out = new int[a.length + b.length][];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /**
     * 0 (siyah) / 255 (beyaz) piksel dizisini 1-bit MSB-first paketli satirlara donusturur.
     * Bit 1 = beyaz, Bit 0 = siyah.
     */
    public static byte[] packBinaryPixels(byte[] binaryWhite255Black0, int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Invalid dimensions: " + width + "x" + height);
        }
        if (binaryWhite255Black0 == null || binaryWhite255Black0.length < width * height) {
            throw new IllegalArgumentException("Insufficient pixel buffer");
        }
        int rowBytes = (width + 7) >> 3;
        byte[] packed = new byte[rowBytes * height];
        for (int y = 0; y < height; y++) {
            int srcRow = y * width;
            int dstRow = y * rowBytes;
            int byteVal = 0;
            int bitCount = 0;
            int byteIdx = dstRow;
            for (int x = 0; x < width; x++) {
                int v = binaryWhite255Black0[srcRow + x] & 0xFF;
                if (v >= 128) {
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

    /**
     * Paketlenmis 1-bit veriyi (bit 1 = beyaz, bit 0 = siyah) CCITT Group 4 bayt akisina kodlar.
     */
    public static byte[] encode(byte[] bitData, int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Invalid dimensions: " + width + "x" + height);
        }
        int rowBytesLen = (width + 7) >> 3;
        if (bitData == null || bitData.length < rowBytesLen * height) {
            throw new IllegalArgumentException("Insufficient bitData length");
        }

        BitWriter bw = new BitWriter(Math.max(4096, (width * height) / 16));
        int[] refTransitions = new int[]{width};
        int refLen = 1;

        int[] curTransitions = new int[width + 1];

        for (int y = 0; y < height; y++) {
            int rowOffset = y * rowBytesLen;
            int curLen = extractTransitions(bitData, rowOffset, width, curTransitions);

            int a0 = -1;
            int a0Color = 1; // 1 = beyaz, 0 = siyah
            int curIdx = 0;

            while (a0 < width) {
                while (curIdx < curLen && curTransitions[curIdx] <= a0) {
                    curIdx++;
                }
                int a1 = (curIdx < curLen) ? curTransitions[curIdx] : width;
                int a2 = (curIdx + 1 < curLen) ? curTransitions[curIdx + 1] : width;

                int targetColor = (a0Color == 1) ? 0 : 1;
                int b1 = width;
                int b2 = width;
                int b1Idx = -1;
                for (int i = 0; i < refLen; i++) {
                    int pos = refTransitions[i];
                    int col = (i % 2 == 0) ? 0 : 1;
                    if (pos > a0 && col == targetColor) {
                        b1 = pos;
                        b1Idx = i;
                        break;
                    }
                }
                if (b1Idx != -1 && b1Idx + 1 < refLen) {
                    b2 = refTransitions[b1Idx + 1];
                }

                if (b2 < a1) {
                    // Pass mode
                    bw.writeBits(0x0001, 4);
                    a0 = b2;
                } else {
                    int diff = a1 - b1;
                    if (diff >= -3 && diff <= 3) {
                        if (diff == 0) bw.writeBits(1, 1);
                        else if (diff == 1) bw.writeBits(0x3, 3);
                        else if (diff == 2) bw.writeBits(0x3, 6);
                        else if (diff == 3) bw.writeBits(0x3, 7);
                        else if (diff == -1) bw.writeBits(0x2, 3);
                        else if (diff == -2) bw.writeBits(0x2, 6);
                        else bw.writeBits(0x2, 7);

                        a0 = a1;
                        a0Color = (a0Color == 1) ? 0 : 1;
                    } else {
                        // Horizontal mode
                        bw.writeBits(0x1, 3);
                        int start = (a0 == -1) ? 0 : a0;
                        encodeRun(bw, a1 - start, a0Color == 1);
                        encodeRun(bw, a2 - a1, a0Color == 0);
                        a0 = a2;
                    }
                }
            }

            if (refTransitions.length < curLen) {
                refTransitions = new int[curLen];
            }
            System.arraycopy(curTransitions, 0, refTransitions, 0, curLen);
            refLen = curLen;
        }

        // EOFB (End of Facsimile Block)
        bw.writeBits(0x001, 12);
        bw.writeBits(0x001, 12);
        return bw.toByteArray();
    }

    private static int extractTransitions(byte[] bitData, int rowOffset, int width, int[] out) {
        int count = 0;
        int prevColor = 1;
        for (int x = 0; x < width; x++) {
            int byteIdx = rowOffset + (x >> 3);
            int bitIdx = 7 - (x & 7);
            int color = (bitData[byteIdx] >> bitIdx) & 1;
            if (color != prevColor) {
                out[count++] = x;
                prevColor = color;
            }
        }
        out[count++] = width;
        return count;
    }

    private static void encodeRun(BitWriter bw, int length, boolean isWhite) {
        int[][] termTable = isWhite ? W_TERM : B_TERM;
        int[][] makeTable = isWhite ? W_MAKE : B_MAKE;
        while (length >= 2560) {
            bw.writeBits(0x1F, 12);
            length -= 2560;
        }
        if (length >= 64) {
            int makeupIdx = (length / 64) - 1;
            int[] entry = makeTable[makeupIdx];
            bw.writeBits(entry[0], entry[1]);
            length %= 64;
        }
        int[] termEntry = termTable[length];
        bw.writeBits(termEntry[0], termEntry[1]);
    }

    private static final class BitWriter {
        private byte[] buf;
        private int bytePos;
        private int bitPos;

        BitWriter(int initialCapacity) {
            this.buf = new byte[Math.max(256, initialCapacity)];
        }

        void writeBits(int code, int len) {
            if (bytePos + 4 >= buf.length) {
                buf = Arrays.copyOf(buf, buf.length * 2);
            }
            for (int i = len - 1; i >= 0; i--) {
                int bit = (code >>> i) & 1;
                if (bit != 0) {
                    buf[bytePos] |= (byte) (1 << (7 - bitPos));
                }
                bitPos++;
                if (bitPos == 8) {
                    bitPos = 0;
                    bytePos++;
                }
            }
        }

        byte[] toByteArray() {
            int len = bytePos + (bitPos > 0 ? 1 : 0);
            return Arrays.copyOf(buf, len);
        }
    }
}
