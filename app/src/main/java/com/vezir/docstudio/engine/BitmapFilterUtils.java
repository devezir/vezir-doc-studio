package com.vezir.docstudio.engine;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.PaperSize;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/**
 * Android Bitmap uzerinde EXIF-uyumlu olcekli okuma, sigdirma, filtre, dondurme ve CCITT G4 koprusu.
 */
public final class BitmapFilterUtils {

    public static final long DEFAULT_MAX_PIXELS = 16_000_000L;

    public static final class FittedBitmap {
        public final Bitmap bitmap;
        public final int effectiveDpi;
        public final PageGeometry.FitRect fitNorm;

        public FittedBitmap(Bitmap bitmap, int effectiveDpi, PageGeometry.FitRect fitNorm) {
            this.bitmap = bitmap;
            this.effectiveDpi = effectiveDpi;
            this.fitNorm = fitNorm;
        }
    }

    private BitmapFilterUtils() {
    }

    /**
     * Gorsel boyutunu (EXIF donusu uygulanmis sekilde) Bitmap acmadan hizlica okur.
     */
    public static int[] probeImageDimensions(Context ctx, Uri uri) {
        int outW = 0;
        int outH = 0;
        int orientation = ExifInterface.ORIENTATION_NORMAL;
        try {
            if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getPath() != null) {
                File f = new File(uri.getPath());
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
                outW = opts.outWidth;
                outH = opts.outHeight;
                orientation = readExifOrientationFile(f);
            } else {
                try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
                    if (is != null) {
                        BitmapFactory.Options opts = new BitmapFactory.Options();
                        opts.inJustDecodeBounds = true;
                        BitmapFactory.decodeStream(is, null, opts);
                        outW = opts.outWidth;
                        outH = opts.outHeight;
                    }
                }
                orientation = readExifOrientationUri(ctx, uri);
            }
        } catch (Exception ignored) {
        }
        if (orientation == ExifInterface.ORIENTATION_ROTATE_90
                || orientation == ExifInterface.ORIENTATION_ROTATE_270
                || orientation == ExifInterface.ORIENTATION_TRANSPOSE
                || orientation == ExifInterface.ORIENTATION_TRANSVERSE) {
            return new int[]{outH, outW};
        }
        return new int[]{outW, outH};
    }

    /**
     * URI'den cozunurluk tavanli ve EXIF yonu duzeltilmis Bitmap okur.
     */
    public static Bitmap decodeSampledBitmap(Context ctx, Uri uri, long maxPixels) throws IOException {
        if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getPath() != null) {
            File f = new File(uri.getPath());
            if (f.exists() && f.length() > 0) {
                return decodeSampledFile(f, maxPixels);
            }
        }
        int outW;
        int outH;
        try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
            if (is == null) return null;
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(is, null, bounds);
            outW = bounds.outWidth;
            outH = bounds.outHeight;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = computeInSampleSize(outW, outH, maxPixels);
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap decoded;
        try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
            if (is == null) return null;
            decoded = BitmapFactory.decodeStream(is, null, opts);
        }
        if (decoded == null) return null;
        int orientation = readExifOrientationUri(ctx, uri);
        return applyExifOrientation(decoded, orientation);
    }

    /**
     * Yerel dosyadan cozunurluk tavanli ve EXIF yonu duzeltilmis Bitmap okur.
     */
    public static Bitmap decodeSampledFile(File file, long maxPixels) {
        if (file == null || !file.exists()) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxPixels);
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap decoded = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        if (decoded == null) return null;
        int orientation = readExifOrientationFile(file);
        return applyExifOrientation(decoded, orientation);
    }

    public static int computeInSampleSize(int width, int height, long maxPixels) {
        int sample = 1;
        if (width <= 0 || height <= 0 || maxPixels <= 0) return sample;
        long w = width;
        long h = height;
        while ((w / sample) * (h / sample) > maxPixels) {
            sample *= 2;
        }
        return sample;
    }

    private static int readExifOrientationFile(File file) {
        try {
            ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            return exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception e) {
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    private static int readExifOrientationUri(Context ctx, Uri uri) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
                if (is != null) {
                    ExifInterface exif = new ExifInterface(is);
                    return exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                }
            } catch (Exception ignored) {
            }
        }
        return ExifInterface.ORIENTATION_NORMAL;
    }

    private static Bitmap applyExifOrientation(Bitmap src, int orientation) {
        Matrix m = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_ROTATE_90:
                m.postRotate(90);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                m.postRotate(180);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                m.postRotate(270);
                break;
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                m.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                m.postScale(1, -1);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                m.postRotate(90);
                m.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                m.postRotate(270);
                m.postScale(-1, 1);
                break;
            default:
                return src;
        }
        Bitmap transformed = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
        if (transformed != src) {
            src.recycle();
        }
        return transformed;
    }

    /**
     * Kaynak Bitmap'i hedef fiziksel boyuta (pt) ve DPI'a (tavan maxPixels) orani bozmadan
     * beyaz zemin uzerine ortalayarak sigdirir.
     */
    public static FittedBitmap fitBitmapToTarget(Bitmap src, float dstWpt, float dstHpt,
                                                 int targetDpi, long maxPixels) {
        double scale = targetDpi / (double) PaperSize.PT_PER_INCH;
        long rawW = Math.max(1L, Math.round(dstWpt * scale));
        long rawH = Math.max(1L, Math.round(dstHpt * scale));
        int effectiveDpi = targetDpi;
        if (maxPixels > 0 && rawW * rawH > maxPixels) {
            double down = Math.sqrt((double) maxPixels / (double) (rawW * rawH));
            scale *= down;
            effectiveDpi = Math.max(72, (int) Math.round(targetDpi * down));
        }
        int outW = Math.max(1, (int) Math.round(dstWpt * scale));
        int outH = Math.max(1, (int) Math.round(dstHpt * scale));

        PageGeometry.FitRect fit = PageGeometry.computeFit(src.getWidth(), src.getHeight(), outW, outH);
        Bitmap out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        out.eraseColor(Color.WHITE);
        Canvas c = new Canvas(out);
        c.drawBitmap(src, null, new RectF(fit.x, fit.y, fit.x + fit.w, fit.y + fit.h), null);

        PageGeometry.FitRect fitNorm = PageGeometry.computeFit(src.getWidth(), src.getHeight(), dstWpt, dstHpt);
        return new FittedBitmap(out, effectiveDpi, fitNorm);
    }

    public static Bitmap rotateIfNeeded(Bitmap src, int rotationDegrees) {
        int deg = ((rotationDegrees % 360) + 360) % 360;
        if (deg == 0 || src == null) {
            return src;
        }
        Matrix m = new Matrix();
        m.postRotate(deg);
        return Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
    }

    public static Bitmap applyFilterCopy(Bitmap src, FilterMode mode) {
        if (src == null) return null;
        if (mode == null || mode == FilterMode.ORIGINAL) {
            return src.copy(Bitmap.Config.ARGB_8888, true);
        }
        int w = src.getWidth();
        int h = src.getHeight();
        int[] pixels = new int[w * h];
        src.getPixels(pixels, 0, w, 0, 0, w, h);

        if (mode == FilterMode.MAGIC_COLOR) {
            MagicColorFilter.applyInPlace(pixels, w, h);
        } else if (mode == FilterMode.BW_ADAPTIVE) {
            AdaptiveThreshold.applyInPlace(pixels, w, h, 0.15, true, 0);
        } else if (mode == FilterMode.FAX_300DPI_G4) {
            AdaptiveThreshold.applyInPlace(pixels, w, h, 0.15, false, 0);
        }

        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(pixels, 0, w, 0, 0, w, h);
        return out;
    }

    /**
     * Bitmap'i satir satir okuyarak dusuk bellekli Bradley-Roth uyarlamali esikleme ile
     * 1-bit CCITT Group 4 bayt akisina donusturur.
     */
    public static byte[] encodeBitmapToCcittG4(Bitmap src) {
        int w = src.getWidth();
        int h = src.getHeight();
        byte[] gray = new byte[w * h];
        int[] rowBuf = new int[w];
        for (int y = 0; y < h; y++) {
            src.getPixels(rowBuf, 0, w, 0, y, w, 1);
            int dstOff = y * w;
            for (int x = 0; x < w; x++) {
                int c = rowBuf[x];
                int r = (c >> 16) & 0xFF;
                int g = (c >> 8) & 0xFF;
                int b = c & 0xFF;
                gray[dstOff + x] = (byte) ((r * 299 + g * 587 + b * 114) / 1000);
            }
        }
        byte[] packed = AdaptiveThreshold.toPackedBinaryFromGray(gray, w, h, 0.15);
        return CcittG4Encoder.encode(packed, w, h);
    }
}
