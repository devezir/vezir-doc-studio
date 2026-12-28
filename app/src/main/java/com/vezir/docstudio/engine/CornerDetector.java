package com.vezir.docstudio.engine;

import android.graphics.Bitmap;
import com.vezir.docstudio.model.CornerPoint;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.opencv.android.Utils;
import org.opencv.core.Mat;
import org.opencv.core.MatOfInt;
import org.opencv.core.MatOfPoint;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

/**
 * Gelismis OpenCV tabanli otomatik belge kose tespiti (TL, TR, BR, BL):
 * - Coklu kenar/maske hatti (Gri Canny, Dusuk-Kontrast Canny, Uyarlamali Esik, HSV Doygunluk/Otsu)
 * - ConvexHull ile parmak/golge kesintilerini onarma
 * - Coklu approxPolyDP epsilon denemesi
 * - Aci (dikdortgenlik), alan orani ve kenar yapismasi skorlamasi
 */
public final class CornerDetector {

    private static final double[] APPROX_EPSILONS = new double[]{0.02, 0.03, 0.04, 0.05};

    private CornerDetector() {
    }

    public static CornerPoint[] detectDocumentCorners(Bitmap bitmap) {
        if (bitmap == null) return null;
        int origW = bitmap.getWidth();
        int origH = bitmap.getHeight();
        if (!OpenCvBootstrap.ensureInitialized()) {
            return defaultCorners(origW, origH);
        }

        float scale = Math.min(800f / origW, 800f / origH);
        if (scale > 1f) scale = 1f;
        int sw = Math.max(1, Math.round(origW * scale));
        int sh = Math.max(1, Math.round(origH * scale));
        double imgArea = sw * (double) sh;

        Bitmap scaledBmp = (scale < 1f) ? Bitmap.createScaledBitmap(bitmap, sw, sh, true) : bitmap;
        Mat rgba = new Mat();
        Mat bgr = new Mat();
        Mat gray = new Mat();
        Mat blurred = new Mat();
        Mat closeKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(7, 7));
        Mat dilateKernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(3, 3));

        double bestScore = -1.0;
        CornerPoint[] bestCorners = null;

        try {
            Utils.bitmapToMat(scaledBmp, rgba);
            Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR);
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY);
            Imgproc.GaussianBlur(gray, blurred, new Size(5, 5), 0);

            List<Mat> candidates = new ArrayList<>(4);

            // Hat A: Klasik Canny (yuksek/orta kontrast)
            Mat edgesA = new Mat();
            Imgproc.Canny(blurred, edgesA, 50, 150);
            Imgproc.dilate(edgesA, edgesA, dilateKernel);
            Imgproc.morphologyEx(edgesA, edgesA, Imgproc.MORPH_CLOSE, closeKernel);
            candidates.add(edgesA);

            // Hat B: Dusuk kontrast Canny (acik masa / golgeli kagit)
            Mat edgesB = new Mat();
            Imgproc.Canny(blurred, edgesB, 25, 75);
            Imgproc.dilate(edgesB, edgesB, dilateKernel);
            Imgproc.morphologyEx(edgesB, edgesB, Imgproc.MORPH_CLOSE, closeKernel);
            candidates.add(edgesB);

            // Hat C: Uyarlamali esikleme maskesi (duzensiz isik / golge)
            Mat adaptive = new Mat();
            Mat edgesC = new Mat();
            Imgproc.adaptiveThreshold(blurred, adaptive, 255,
                    Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY, 21, 5);
            Imgproc.morphologyEx(adaptive, adaptive, Imgproc.MORPH_CLOSE, closeKernel);
            Imgproc.Canny(adaptive, edgesC, 40, 120);
            Imgproc.dilate(edgesC, edgesC, dilateKernel);
            adaptive.release();
            candidates.add(edgesC);

            // Hat D: HSV doygunluk (beyaz kagit vs renkli/ahsap masa)
            Mat hsv = new Mat();
            List<Mat> hsvChannels = new ArrayList<>(3);
            Mat satBlur = new Mat();
            Mat satMask = new Mat();
            Mat edgesD = new Mat();
            Imgproc.cvtColor(bgr, hsv, Imgproc.COLOR_BGR2HSV);
            org.opencv.core.Core.split(hsv, hsvChannels);
            if (hsvChannels.size() >= 2) {
                Imgproc.GaussianBlur(hsvChannels.get(1), satBlur, new Size(5, 5), 0);
                Imgproc.threshold(satBlur, satMask, 0, 255,
                        Imgproc.THRESH_BINARY_INV | Imgproc.THRESH_OTSU);
                Imgproc.morphologyEx(satMask, satMask, Imgproc.MORPH_OPEN, dilateKernel);
                Imgproc.morphologyEx(satMask, satMask, Imgproc.MORPH_CLOSE, closeKernel);
                Imgproc.Canny(satMask, edgesD, 40, 120);
                Imgproc.dilate(edgesD, edgesD, dilateKernel);
                candidates.add(edgesD);
            } else {
                edgesD.release();
            }
            for (Mat ch : hsvChannels) ch.release();
            hsv.release();
            satBlur.release();
            satMask.release();

            float invScale = 1f / scale;
            for (Mat mask : candidates) {
                try {
                    QuadResult res = findBestQuadInMask(mask, sw, sh, imgArea);
                    if (res != null && res.score > bestScore) {
                        bestScore = res.score;
                        bestCorners = scaleCorners(res.ordered, invScale, origW, origH);
                    }
                } finally {
                    mask.release();
                }
            }

            return bestCorners != null ? bestCorners : defaultCorners(origW, origH);
        } finally {
            if (scaledBmp != bitmap) scaledBmp.recycle();
            rgba.release();
            bgr.release();
            gray.release();
            blurred.release();
            closeKernel.release();
            dilateKernel.release();
        }
    }

    private static final class QuadResult {
        final Point[] ordered;
        final double score;

        QuadResult(Point[] ordered, double score) {
            this.ordered = ordered;
            this.score = score;
        }
    }

    private static QuadResult findBestQuadInMask(Mat mask, int sw, int sh, double imgArea) {
        Mat hierarchy = new Mat();
        List<MatOfPoint> contours = new ArrayList<>();
        try {
            Imgproc.findContours(mask, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE);
            Collections.sort(contours, new Comparator<MatOfPoint>() {
                @Override
                public int compare(MatOfPoint a, MatOfPoint b) {
                    return Double.compare(Imgproc.contourArea(b), Imgproc.contourArea(a));
                }
            });

            double minArea = imgArea * 0.10;
            double maxArea = imgArea * 0.97;
            int limit = Math.min(10, contours.size());
            QuadResult best = null;

            for (int i = 0; i < limit; i++) {
                MatOfPoint c = contours.get(i);
                double rawArea = Imgproc.contourArea(c);
                if (rawArea < minArea) break;

                // Parmak/kivrim kaynakli girintileri koprule (convex hull)
                MatOfInt hullIdx = new MatOfInt();
                Imgproc.convexHull(c, hullIdx);
                Point[] cPts = c.toArray();
                int[] indices = hullIdx.toArray();
                hullIdx.release();
                if (indices.length < 4) continue;

                Point[] hullPts = new Point[indices.length];
                for (int k = 0; k < indices.length; k++) {
                    hullPts[k] = cPts[indices[k]];
                }
                MatOfPoint2f hull2f = new MatOfPoint2f(hullPts);
                double peri = Imgproc.arcLength(hull2f, true);

                try {
                    for (double eps : APPROX_EPSILONS) {
                        MatOfPoint2f approx = new MatOfPoint2f();
                        Imgproc.approxPolyDP(hull2f, approx, eps * peri, true);
                        Point[] pts = approx.toArray();
                        approx.release();

                        if (pts.length == 4) {
                            Point[] ordered = orderPoints(pts);
                            if (ordered == null) continue;
                            double quadArea = computeQuadArea(ordered);
                            if (quadArea < minArea || quadArea > maxArea) continue;

                            double score = scoreQuad(ordered, quadArea, imgArea, sw, sh);
                            if (score > 0 && (best == null || score > best.score)) {
                                best = new QuadResult(ordered, score);
                            }
                            break;
                        }
                    }
                } finally {
                    hull2f.release();
                }
            }
            return best;
        } finally {
            for (MatOfPoint c : contours) c.release();
            hierarchy.release();
        }
    }

    private static double scoreQuad(Point[] q, double area, double imgArea, int sw, int sh) {
        // 4 ic aci kontrolu (35..145 derece arasi olmali)
        double anglePenalty = 0.0;
        for (int i = 0; i < 4; i++) {
            Point prev = q[(i + 3) % 4];
            Point curr = q[i];
            Point next = q[(i + 1) % 4];
            double angle = angleDeg(prev, curr, next);
            if (angle < 35.0 || angle > 145.0) {
                return -1.0;
            }
            anglePenalty += Math.abs(90.0 - angle) / 90.0;
        }
        double rectangularity = Math.max(0.0, 1.0 - (anglePenalty / 4.0));
        double areaRatio = area / imgArea;

        // Dis cerceveye yapisan sahte dortgenleri hafifce cezalandir
        int borderTouch = 0;
        double margin = Math.min(sw, sh) * 0.015;
        for (Point p : q) {
            if (p.x <= margin || p.x >= sw - margin || p.y <= margin || p.y >= sh - margin) {
                borderTouch++;
            }
        }
        double borderFactor = (borderTouch >= 4) ? 0.80 : 1.0;

        return (areaRatio * 0.65 + rectangularity * 0.35) * borderFactor;
    }

    private static double angleDeg(Point a, Point b, Point c) {
        double v1x = a.x - b.x;
        double v1y = a.y - b.y;
        double v2x = c.x - b.x;
        double v2y = c.y - b.y;
        double mag1 = Math.hypot(v1x, v1y);
        double mag2 = Math.hypot(v2x, v2y);
        if (mag1 < 1e-6 || mag2 < 1e-6) return 0.0;
        double cos = (v1x * v2x + v1y * v2y) / (mag1 * mag2);
        cos = Math.max(-1.0, Math.min(1.0, cos));
        return Math.toDegrees(Math.acos(cos));
    }

    private static double computeQuadArea(Point[] p) {
        double sum = 0.0;
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            sum += (p[i].x * p[j].y) - (p[j].x * p[i].y);
        }
        return Math.abs(sum) * 0.5;
    }

    private static Point[] orderPoints(Point[] pts) {
        if (pts == null || pts.length != 4) return null;
        Point[] out = new Point[4]; // 0:TL, 1:TR, 2:BR, 3:BL
        double minSum = Double.MAX_VALUE, maxSum = -Double.MAX_VALUE;
        double minDiff = Double.MAX_VALUE, maxDiff = -Double.MAX_VALUE;

        for (Point p : pts) {
            double sum = p.x + p.y;
            double diff = p.y - p.x;
            if (sum < minSum) {
                minSum = sum;
                out[0] = p;
            }
            if (sum > maxSum) {
                maxSum = sum;
                out[2] = p;
            }
            if (diff < minDiff) {
                minDiff = diff;
                out[1] = p;
            }
            if (diff > maxDiff) {
                maxDiff = diff;
                out[3] = p;
            }
        }
        if (out[0] == null || out[1] == null || out[2] == null || out[3] == null) return null;
        // 4 noktanin da birbirinden farkli oldugunu dogrula
        for (int i = 0; i < 4; i++) {
            for (int j = i + 1; j < 4; j++) {
                if (out[i] == out[j]) return null;
            }
        }
        return out;
    }

    private static CornerPoint[] scaleCorners(Point[] pts, float invScale, int maxW, int maxH) {
        CornerPoint[] out = new CornerPoint[4];
        for (int i = 0; i < 4; i++) {
            float x = Math.max(0f, Math.min(maxW, (float) pts[i].x * invScale));
            float y = Math.max(0f, Math.min(maxH, (float) pts[i].y * invScale));
            out[i] = new CornerPoint(x, y);
        }
        return out;
    }

    public static CornerPoint[] defaultCorners(int w, int h) {
        float mx = w * 0.04f;
        float my = h * 0.04f;
        return new CornerPoint[]{
                new CornerPoint(mx, my),
                new CornerPoint(w - mx, my),
                new CornerPoint(w - mx, h - my),
                new CornerPoint(mx, h - my)
        };
    }
}
