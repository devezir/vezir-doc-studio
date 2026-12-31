package com.vezir.docstudio.engine;

import android.graphics.Bitmap;
import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.RotatedRect;
import org.opencv.core.Scalar;
import org.opencv.imgproc.Imgproc;

/**
 * OpenCV minAreaRect tabanli hafif egrilik duzeltme (Auto-Deskew) motoru.
 * [-15, +15] derece araligindaki kucuk tarama egimlerini beyaz arka planla duzeltir.
 */
public final class DeskewEngine {

    private static final double MIN_ANGLE_DEG = 0.5;
    private static final double MAX_ANGLE_DEG = 15.0;

    private DeskewEngine() {
    }

    /**
     * Giris bitmapini duzeltmeye calisir; anlamli egim bulunamazsa veya OpenCV yoksa
     * ayni bitmap referansini dondurur.
     */
    public static Bitmap deskew(Bitmap src) {
        if (src == null || src.isRecycled()) return src;
        if (!OpenCvBootstrap.ensureInitialized()) return src;

        Mat rgba = new Mat();
        Mat gray = new Mat();
        Mat bin = new Mat();
        Mat nonZero = new Mat();
        Mat rotMat = null;
        Mat dst = null;
        try {
            Utils.bitmapToMat(src, rgba);
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY);
            Imgproc.threshold(gray, bin, 0, 255, Imgproc.THRESH_BINARY_INV | Imgproc.THRESH_OTSU);

            Core.findNonZero(bin, nonZero);
            if (nonZero.empty() || nonZero.rows() < 200) {
                return src;
            }

            MatOfPoint2f pts = new MatOfPoint2f();
            nonZero.convertTo(pts, CvType.CV_32F);
            RotatedRect rect = Imgproc.minAreaRect(pts);
            pts.release();

            double angle = rect.angle;
            if (angle < -45.0) {
                angle += 90.0;
            } else if (angle > 45.0) {
                angle -= 90.0;
            }

            if (Math.abs(angle) < MIN_ANGLE_DEG || Math.abs(angle) > MAX_ANGLE_DEG) {
                return src;
            }

            Point center = new Point(rgba.cols() * 0.5, rgba.rows() * 0.5);
            rotMat = Imgproc.getRotationMatrix2D(center, angle, 1.0);
            dst = new Mat();
            Imgproc.warpAffine(rgba, dst, rotMat, rgba.size(),
                    Imgproc.INTER_CUBIC, Core.BORDER_CONSTANT, new Scalar(255, 255, 255, 255));

            Bitmap out = Bitmap.createBitmap(dst.cols(), dst.rows(), Bitmap.Config.ARGB_8888);
            Utils.matToBitmap(dst, out);
            return out;
        } catch (Throwable t) {
            return src;
        } finally {
            rgba.release();
            gray.release();
            bin.release();
            nonZero.release();
            if (rotMat != null) rotMat.release();
            if (dst != null) dst.release();
        }
    }
}
