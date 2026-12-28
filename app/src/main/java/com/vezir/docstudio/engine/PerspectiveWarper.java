package com.vezir.docstudio.engine;

import android.graphics.Bitmap;
import com.vezir.docstudio.model.CornerPoint;
import org.opencv.android.Utils;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

/**
 * OpenCV tabanli 4-kose perspektif duzeltme (Keystone Warp).
 */
public final class PerspectiveWarper {

    private PerspectiveWarper() {
    }

    public static Bitmap warp(Bitmap src, CornerPoint[] corners) {
        if (src == null || corners == null || corners.length != 4) return src;
        if (!OpenCvBootstrap.ensureInitialized()) {
            return src;
        }

        double widthTop = dist(corners[0], corners[1]);
        double widthBot = dist(corners[3], corners[2]);
        double heightLeft = dist(corners[0], corners[3]);
        double heightRight = dist(corners[1], corners[2]);

        int outW = Math.max(100, (int) Math.round(Math.max(widthTop, widthBot)));
        int outH = Math.max(100, (int) Math.round(Math.max(heightLeft, heightRight)));

        Mat srcMat = new Mat();
        Mat dstMat = new Mat();
        MatOfPoint2f srcPts = new MatOfPoint2f(
                new Point(corners[0].x, corners[0].y),
                new Point(corners[1].x, corners[1].y),
                new Point(corners[2].x, corners[2].y),
                new Point(corners[3].x, corners[3].y)
        );
        MatOfPoint2f dstPts = new MatOfPoint2f(
                new Point(0, 0),
                new Point(outW - 1, 0),
                new Point(outW - 1, outH - 1),
                new Point(0, outH - 1)
        );
        Mat transform = null;

        try {
            Utils.bitmapToMat(src, srcMat);
            transform = Imgproc.getPerspectiveTransform(srcPts, dstPts);
            Imgproc.warpPerspective(srcMat, dstMat, transform, new Size(outW, outH), Imgproc.INTER_CUBIC);
            Bitmap outBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
            Utils.matToBitmap(dstMat, outBmp);
            return outBmp;
        } finally {
            srcMat.release();
            dstMat.release();
            srcPts.release();
            dstPts.release();
            if (transform != null) transform.release();
        }
    }

    private static double dist(CornerPoint a, CornerPoint b) {
        double dx = a.x - b.x;
        double dy = a.y - b.y;
        return Math.sqrt(dx * dx + dy * dy);
    }
}
