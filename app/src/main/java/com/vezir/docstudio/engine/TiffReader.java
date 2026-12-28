package com.vezir.docstudio.engine;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import com.vezir.docstudio.model.PaperSize;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;
import org.opencv.android.Utils;
import org.opencv.core.Mat;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

/**
 * TIFF okuyucu:
 * - Saf Java hafif IFD okuyucu ile aninda sayfa sayisi, piksel boyutu ve DPI okur.
 * - OpenCV (libtiff) ile tek ve cok sayfali TIFF sayfalarini Bitmap olarak acar.
 */
public final class TiffReader {

    public static final class TiffPageInfo {
        public final int widthPx;
        public final int heightPx;
        public final float dpiX;
        public final float dpiY;

        public TiffPageInfo(int widthPx, int heightPx, float dpiX, float dpiY) {
            this.widthPx = widthPx;
            this.heightPx = heightPx;
            this.dpiX = dpiX > 0f ? dpiX : 300f;
            this.dpiY = dpiY > 0f ? dpiY : 300f;
        }

        public float widthPt() {
            return (widthPx > 0 ? widthPx : 2480) * PaperSize.PT_PER_INCH / dpiX;
        }

        public float heightPt() {
            return (heightPx > 0 ? heightPx : 3508) * PaperSize.PT_PER_INCH / dpiY;
        }
    }

    private TiffReader() {
    }

    /**
     * TIFF IFD zincirini saf Java ile okuyup tum sayfalarin boyut ve DPI bilgilerini dondurur.
     * BigTIFF veya gecersiz baslik durumunda bos liste doner (cagiran OpenCV fallback kullanabilir).
     */
    public static List<TiffPageInfo> readPageInfos(Context context, Uri uri) {
        File localFile = null;
        boolean tempCreated = false;
        try {
            if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getPath() != null) {
                File f = new File(uri.getPath());
                if (f.exists() && f.length() > 8) {
                    localFile = f;
                }
            }
            if (localFile == null) {
                localFile = copyUriToTempFile(context, uri);
                tempCreated = true;
            }
            return readPageInfosFromFile(localFile);
        } catch (Exception e) {
            return new ArrayList<>();
        } finally {
            if (tempCreated && localFile != null) {
                //noinspection ResultOfMethodCallIgnored
                localFile.delete();
            }
        }
    }

    public static List<TiffPageInfo> readPageInfosFromFile(File file) throws IOException {
        List<TiffPageInfo> infos = new ArrayList<>();
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long fileLen = raf.length();
            if (fileLen < 8) return infos;

            int b0 = raf.readUnsignedByte();
            int b1 = raf.readUnsignedByte();
            boolean littleEndian;
            if (b0 == 'I' && b1 == 'I') {
                littleEndian = true;
            } else if (b0 == 'M' && b1 == 'M') {
                littleEndian = false;
            } else {
                return infos;
            }

            int magic = readU16(raf, littleEndian);
            if (magic != 42) {
                return infos; // BigTIFF veya desteklenmeyen TIFF
            }

            long ifdOffset = readU32(raf, littleEndian);
            int maxPages = 2000;
            while (ifdOffset > 0 && ifdOffset + 2 <= fileLen && infos.size() < maxPages) {
                raf.seek(ifdOffset);
                int entryCount = readU16(raf, littleEndian);
                long entriesEnd = ifdOffset + 2 + (long) entryCount * 12L + 4L;
                if (entriesEnd > fileLen) break;

                int width = 0;
                int height = 0;
                float xRes = 0f;
                float yRes = 0f;
                int resUnit = 2; // varsayilan inch

                for (int i = 0; i < entryCount; i++) {
                    long entryPos = ifdOffset + 2 + (long) i * 12L;
                    raf.seek(entryPos);
                    int tag = readU16(raf, littleEndian);
                    int type = readU16(raf, littleEndian);
                    long count = readU32(raf, littleEndian);

                    if (tag == 256) {
                        width = (int) readScalarValue(raf, type, count, littleEndian);
                    } else if (tag == 257) {
                        height = (int) readScalarValue(raf, type, count, littleEndian);
                    } else if (tag == 296) {
                        int u = (int) readScalarValue(raf, type, count, littleEndian);
                        if (u == 2 || u == 3 || u == 1) {
                            resUnit = u;
                        }
                    } else if (tag == 282 && type == 5 && count >= 1) {
                        long off = readU32(raf, littleEndian);
                        xRes = readRational(raf, off, fileLen, littleEndian);
                    } else if (tag == 283 && type == 5 && count >= 1) {
                        long off = readU32(raf, littleEndian);
                        yRes = readRational(raf, off, fileLen, littleEndian);
                    }
                }

                float dpiX = normalizeDpi(xRes, resUnit);
                float dpiY = normalizeDpi(yRes, resUnit);
                infos.add(new TiffPageInfo(width, height, dpiX, dpiY));

                raf.seek(ifdOffset + 2 + (long) entryCount * 12L);
                long nextIfd = readU32(raf, littleEndian);
                if (nextIfd == ifdOffset) break; // dongu korumasi
                ifdOffset = nextIfd;
            }
        }
        return infos;
    }

    private static float normalizeDpi(float rawRes, int unit) {
        if (rawRes <= 0f || Float.isNaN(rawRes) || Float.isInfinite(rawRes)) {
            return 300f;
        }
        if (unit == 3) {
            // cm basina piksel -> inch basina piksel
            return rawRes * PaperSize.CM_PER_INCH;
        }
        if (unit == 2) {
            return rawRes;
        }
        return 300f;
    }

    private static long readScalarValue(RandomAccessFile raf, int type, long count, boolean le) throws IOException {
        if (count < 1) return 0;
        if (type == 3) {
            return readU16(raf, le); // SHORT
        }
        if (type == 4) {
            return readU32(raf, le); // LONG
        }
        if (type == 1) {
            return raf.readUnsignedByte(); // BYTE
        }
        return readU32(raf, le);
    }

    private static float readRational(RandomAccessFile raf, long offset, long fileLen, boolean le) throws IOException {
        if (offset <= 0 || offset + 8 > fileLen) return 0f;
        long saved = raf.getFilePointer();
        try {
            raf.seek(offset);
            long num = readU32(raf, le);
            long den = readU32(raf, le);
            if (den == 0) return 0f;
            return (float) ((double) num / (double) den);
        } finally {
            raf.seek(saved);
        }
    }

    private static int readU16(RandomAccessFile raf, boolean le) throws IOException {
        int a = raf.readUnsignedByte();
        int b = raf.readUnsignedByte();
        return le ? (a | (b << 8)) : ((a << 8) | b);
    }

    private static long readU32(RandomAccessFile raf, boolean le) throws IOException {
        long a = raf.readUnsignedByte();
        long b = raf.readUnsignedByte();
        long c = raf.readUnsignedByte();
        long d = raf.readUnsignedByte();
        return le
                ? (a | (b << 8) | (c << 16) | (d << 24))
                : ((a << 24) | (b << 16) | (c << 8) | d);
    }

    public static int getPageCount(Context context, Uri uri) throws IOException {
        List<TiffPageInfo> infos = readPageInfos(context, uri);
        if (!infos.isEmpty()) {
            return infos.size();
        }
        // Fallback: OpenCV (orn. BigTIFF)
        List<Bitmap> pages = readAllPages(context, uri, 16);
        int count = pages.size();
        for (Bitmap b : pages) {
            b.recycle();
        }
        return count;
    }

    /**
     * Cok sayfali TIFF dosyasindaki tum sayfalari Bitmap listesi olarak okur.
     */
    public static List<Bitmap> readAllPages(Context context, Uri uri, int maxDimPx) throws IOException {
        if (!OpenCvBootstrap.ensureInitialized()) {
            throw new IOException("OpenCV initialization failed");
        }
        File temp = null;
        boolean tempCreated = false;
        if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getPath() != null) {
            File f = new File(uri.getPath());
            if (f.exists() && f.length() > 0) {
                temp = f;
            }
        }
        if (temp == null) {
            temp = copyUriToTempFile(context, uri);
            tempCreated = true;
        }
        try {
            List<Mat> mats = new ArrayList<>();
            boolean ok = Imgcodecs.imreadmulti(temp.getAbsolutePath(), mats, Imgcodecs.IMREAD_UNCHANGED);
            if (!ok || mats.isEmpty()) {
                Mat single = Imgcodecs.imread(temp.getAbsolutePath(), Imgcodecs.IMREAD_UNCHANGED);
                if (single != null && !single.empty()) {
                    mats.add(single);
                }
            }
            List<Bitmap> result = new ArrayList<>(mats.size());
            for (Mat m : mats) {
                try {
                    Bitmap bmp = matToBitmapScaled(m, maxDimPx);
                    if (bmp != null) {
                        result.add(bmp);
                    }
                } finally {
                    m.release();
                }
            }
            return result;
        } finally {
            if (tempCreated && temp != null) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
        }
    }

    public static Bitmap readSinglePage(Context context, Uri uri, int pageIndex0Based) throws IOException {
        if (!OpenCvBootstrap.ensureInitialized()) {
            throw new IOException("OpenCV initialization failed");
        }
        File temp = null;
        boolean tempCreated = false;
        if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getPath() != null) {
            File f = new File(uri.getPath());
            if (f.exists() && f.length() > 0) {
                temp = f;
            }
        }
        if (temp == null) {
            temp = copyUriToTempFile(context, uri);
            tempCreated = true;
        }
        try {
            List<Mat> mats = new ArrayList<>();
            Imgcodecs.imreadmulti(temp.getAbsolutePath(), mats, Imgcodecs.IMREAD_UNCHANGED);
            if (mats.isEmpty()) {
                Mat single = Imgcodecs.imread(temp.getAbsolutePath(), Imgcodecs.IMREAD_UNCHANGED);
                if (single != null && !single.empty()) {
                    mats.add(single);
                }
            }
            Bitmap chosen = null;
            for (int i = 0; i < mats.size(); i++) {
                Mat m = mats.get(i);
                try {
                    if (i == pageIndex0Based) {
                        chosen = matToBitmapScaled(m, 0);
                    }
                } finally {
                    m.release();
                }
            }
            return chosen;
        } finally {
            if (tempCreated && temp != null) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
        }
    }

    private static Bitmap matToBitmapScaled(Mat src, int maxDimPx) {
        if (src == null || src.empty()) return null;
        Mat rgba = new Mat();
        try {
            int ch = src.channels();
            if (ch == 1) {
                Imgproc.cvtColor(src, rgba, Imgproc.COLOR_GRAY2RGBA);
            } else if (ch == 3) {
                Imgproc.cvtColor(src, rgba, Imgproc.COLOR_BGR2RGBA);
            } else if (ch == 4) {
                Imgproc.cvtColor(src, rgba, Imgproc.COLOR_BGRA2RGBA);
            } else {
                src.copyTo(rgba);
            }
            Bitmap bmp = Bitmap.createBitmap(rgba.cols(), rgba.rows(), Bitmap.Config.ARGB_8888);
            Utils.matToBitmap(rgba, bmp);
            if (maxDimPx > 0 && (bmp.getWidth() > maxDimPx || bmp.getHeight() > maxDimPx)) {
                float scale = Math.min((float) maxDimPx / bmp.getWidth(), (float) maxDimPx / bmp.getHeight());
                int nw = Math.max(1, Math.round(bmp.getWidth() * scale));
                int nh = Math.max(1, Math.round(bmp.getHeight() * scale));
                Bitmap scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true);
                if (scaled != bmp) bmp.recycle();
                return scaled;
            }
            return bmp;
        } finally {
            rgba.release();
        }
    }

    private static File copyUriToTempFile(Context context, Uri uri) throws IOException {
        File tmp = File.createTempFile("vezir_tiff_", ".tif", context.getCacheDir());
        try (InputStream is = context.getContentResolver().openInputStream(uri);
             FileOutputStream fos = new FileOutputStream(tmp)) {
            if (is == null) throw new IOException("Cannot open TIFF stream");
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) != -1) {
                fos.write(buf, 0, n);
            }
        }
        return tmp;
    }
}
