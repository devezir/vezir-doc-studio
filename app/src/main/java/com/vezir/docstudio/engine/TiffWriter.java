package com.vezir.docstudio.engine;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.List;

/**
 * Cok sayfali CCITT Group 4 TIFF yazici (Little-Endian TIFF 6.0).
 * 300 DPI etiketlerini ve Group 4 sikistirmasini harici kutuphanesiz yazar.
 */
public final class TiffWriter {

    private static final int TYPE_SHORT = 3;
    private static final int TYPE_LONG = 4;
    private static final int TYPE_RATIONAL = 5;

    public static final class Page {
        public final byte[] g4Data;
        public final int width;
        public final int height;
        public final int dpiX;
        public final int dpiY;

        public Page(byte[] g4Data, int width, int height, int dpiX, int dpiY) {
            if (g4Data == null || g4Data.length == 0) {
                throw new IllegalArgumentException("g4Data cannot be empty");
            }
            if (width <= 0 || height <= 0 || dpiX <= 0 || dpiY <= 0) {
                throw new IllegalArgumentException("Invalid TIFF page dimensions or DPI");
            }
            this.g4Data = g4Data;
            this.width = width;
            this.height = height;
            this.dpiX = dpiX;
            this.dpiY = dpiY;
        }
    }

    private TiffWriter() {
    }

    public static byte[] writeMultiPage(List<Page> pages) {
        if (pages == null || pages.isEmpty()) {
            throw new IllegalArgumentException("pages cannot be empty");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            writeMultiPage(pages, out);
        } catch (IOException ignored) {
            // ByteArrayOutputStream IOException firlatmaz.
        }
        return out.toByteArray();
    }

    public static void writeMultiPage(List<Page> pages, OutputStream out) throws IOException {
        if (pages == null || pages.isEmpty()) {
            throw new IllegalArgumentException("pages cannot be empty");
        }
        // TIFF Header (8 byte): "II" (little-endian), 42, First IFD Offset = 8
        out.write('I');
        out.write('I');
        writeShortLE(out, 42);
        writeIntLE(out, 8);

        int currentOffset = 8;
        int pageCount = pages.size();

        for (int i = 0; i < pageCount; i++) {
            Page p = pages.get(i);
            final int entryCount = 13;
            int ifdSize = 2 + entryCount * 12 + 4; // count(2) + entries + nextIfd(4)
            int xResOffset = currentOffset + ifdSize;
            int yResOffset = xResOffset + 8;
            int stripOffset = yResOffset + 8;
            int nextIfdOffset = (i + 1 < pageCount) ? (stripOffset + p.g4Data.length) : 0;

            writeShortLE(out, entryCount);
            writeTag(out, 254, TYPE_LONG, 1, 0);               // NewSubfileType
            writeTag(out, 256, TYPE_LONG, 1, p.width);         // ImageWidth
            writeTag(out, 257, TYPE_LONG, 1, p.height);        // ImageLength
            writeTag(out, 258, TYPE_SHORT, 1, 1);              // BitsPerSample
            writeTag(out, 259, TYPE_SHORT, 1, 4);              // Compression = CCITT Group 4
            writeTag(out, 262, TYPE_SHORT, 1, 0);              // PhotometricInterpretation = WhiteIsZero
            writeTag(out, 273, TYPE_LONG, 1, stripOffset);     // StripOffsets
            writeTag(out, 277, TYPE_SHORT, 1, 1);              // SamplesPerPixel
            writeTag(out, 278, TYPE_LONG, 1, p.height);        // RowsPerStrip
            writeTag(out, 279, TYPE_LONG, 1, p.g4Data.length); // StripByteCounts
            writeTag(out, 282, TYPE_RATIONAL, 1, xResOffset);  // XResolution
            writeTag(out, 283, TYPE_RATIONAL, 1, yResOffset);  // YResolution
            writeTag(out, 296, TYPE_SHORT, 1, 2);              // ResolutionUnit = Inch

            writeIntLE(out, nextIfdOffset);

            // XResolution & YResolution RATIONAL (numerator, denominator)
            writeIntLE(out, p.dpiX);
            writeIntLE(out, 1);
            writeIntLE(out, p.dpiY);
            writeIntLE(out, 1);

            out.write(p.g4Data);
            currentOffset = nextIfdOffset;
        }
    }

    private static void writeTag(OutputStream out, int tag, int type, int count, int valueOrOffset) throws IOException {
        writeShortLE(out, tag);
        writeShortLE(out, type);
        writeIntLE(out, count);
        if (type == TYPE_SHORT && count == 1) {
            writeShortLE(out, valueOrOffset);
            writeShortLE(out, 0);
        } else {
            writeIntLE(out, valueOrOffset);
        }
    }

    private static void writeShortLE(OutputStream out, int v) throws IOException {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
    }

    private static void writeIntLE(OutputStream out, int v) throws IOException {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
        out.write((v >>> 16) & 0xFF);
        out.write((v >>> 24) & 0xFF);
    }

    /**
     * Bellek dostu (O(1) RAM) akisli cok sayfali CCITT Group 4 TIFF yazici.
     * Her sayfa dogrudan dosyaya yazilir; onceki sayfanin nextIfdOffset alani geri yamalanir.
     */
    public static final class StreamingWriter implements Closeable {
        private final RandomAccessFile raf;
        private long lastNextIfdPos = -1L;
        private long currentOffset = 8L;
        private int pageCount = 0;

        public StreamingWriter(File targetFile) throws IOException {
            this.raf = new RandomAccessFile(targetFile, "rw");
            this.raf.setLength(0L);
            // TIFF Header (8 byte): "II", 42, First IFD = 8 (sayfa eklenirse gecerli)
            byte[] header = new byte[]{'I', 'I', 42, 0, 8, 0, 0, 0};
            this.raf.write(header);
        }

        public void addPage(Page p) throws IOException {
            long ifdOffset = currentOffset;
            if (lastNextIfdPos >= 0L) {
                raf.seek(lastNextIfdPos);
                writeIntLEBuf(raf, (int) ifdOffset);
                raf.seek(ifdOffset);
            }

            final int entryCount = 13;
            int ifdSize = 2 + entryCount * 12 + 4;
            int xResOffset = (int) (ifdOffset + ifdSize);
            int yResOffset = xResOffset + 8;
            int stripOffset = yResOffset + 8;

            ByteArrayOutputStream buf = new ByteArrayOutputStream(ifdSize + 16);
            writeShortLE(buf, entryCount);
            writeTag(buf, 254, TYPE_LONG, 1, 0);
            writeTag(buf, 256, TYPE_LONG, 1, p.width);
            writeTag(buf, 257, TYPE_LONG, 1, p.height);
            writeTag(buf, 258, TYPE_SHORT, 1, 1);
            writeTag(buf, 259, TYPE_SHORT, 1, 4);
            writeTag(buf, 262, TYPE_SHORT, 1, 0);
            writeTag(buf, 273, TYPE_LONG, 1, stripOffset);
            writeTag(buf, 277, TYPE_SHORT, 1, 1);
            writeTag(buf, 278, TYPE_LONG, 1, p.height);
            writeTag(buf, 279, TYPE_LONG, 1, p.g4Data.length);
            writeTag(buf, 282, TYPE_RATIONAL, 1, xResOffset);
            writeTag(buf, 283, TYPE_RATIONAL, 1, yResOffset);
            writeTag(buf, 296, TYPE_SHORT, 1, 2);
            writeIntLE(buf, 0); // nextIfdOffset (sonraki sayfa eklenirse yamalanir)
            writeIntLE(buf, p.dpiX);
            writeIntLE(buf, 1);
            writeIntLE(buf, p.dpiY);
            writeIntLE(buf, 1);

            raf.write(buf.toByteArray());
            raf.write(p.g4Data);

            lastNextIfdPos = ifdOffset + 2 + entryCount * 12;
            currentOffset = stripOffset + (long) p.g4Data.length;
            pageCount++;
        }

        public int getPageCount() {
            return pageCount;
        }

        @Override
        public void close() throws IOException {
            raf.close();
        }

        private static void writeIntLEBuf(RandomAccessFile r, int v) throws IOException {
            r.writeByte(v & 0xFF);
            r.writeByte((v >>> 8) & 0xFF);
            r.writeByte((v >>> 16) & 0xFF);
            r.writeByte((v >>> 24) & 0xFF);
        }
    }
}
