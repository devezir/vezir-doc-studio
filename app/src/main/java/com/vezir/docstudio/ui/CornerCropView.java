package com.vezir.docstudio.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import com.vezir.docstudio.model.CornerPoint;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Ozel Canvas editor bileseni:
 * - 4 kose + 4 kenar ortasi surukleme + parmak ustunde 2.5x Buyutec (Loupe)
 * - Leke silici firca (beyaz) + Undo yigini
 */
public class CornerCropView extends View {

    private static final int HANDLE_NONE = -1;
    private static final int MAX_UNDO_STEPS = 6;
    // 0..3: koseler (TL, TR, BR, BL), 4..7: kenar ortalari (ust, sag, alt, sol)

    private Bitmap displayBitmap;
    private CornerPoint[] corners = new CornerPoint[4]; // bitmap piksel koordinatlari
    private final Matrix drawMatrix = new Matrix();
    private final Matrix invMatrix = new Matrix();
    private final RectF imageBounds = new RectF();

    private int activeHandleIndex = HANDLE_NONE;
    private float dragStartBmpX, dragStartBmpY;
    private float edgeStartAX, edgeStartAY, edgeStartBX, edgeStartBY;

    private boolean eraserMode = false;
    private float brushRadiusPx = 30f;
    private final Deque<Bitmap> undoStack = new ArrayDeque<>();
    private Runnable onEraseListener;

    private float touchX, touchY;
    private boolean isDragging = false;
    private float lastEraseX = -1, lastEraseY = -1;

    private final float density;
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgeHandleFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgeHandleStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint loupeBorder = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint erasePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public CornerCropView(Context context) {
        super(context);
        this.density = context.getResources().getDisplayMetrics().density;

        linePaint.setColor(Color.parseColor("#38BDF8"));
        linePaint.setStrokeWidth(dp(2f));
        linePaint.setStyle(Paint.Style.STROKE);

        handleFill.setColor(Color.parseColor("#38BDF8"));
        handleFill.setStyle(Paint.Style.FILL);

        edgeHandleFill.setColor(Color.WHITE);
        edgeHandleFill.setStyle(Paint.Style.FILL);

        handleStroke.setColor(Color.WHITE);
        handleStroke.setStrokeWidth(dp(2f));
        handleStroke.setStyle(Paint.Style.STROKE);

        edgeHandleStroke.setColor(Color.parseColor("#38BDF8"));
        edgeHandleStroke.setStrokeWidth(dp(2.5f));
        edgeHandleStroke.setStyle(Paint.Style.STROKE);

        loupeBorder.setColor(Color.parseColor("#38BDF8"));
        loupeBorder.setStrokeWidth(dp(2.5f));
        loupeBorder.setStyle(Paint.Style.STROKE);

        erasePaint.setColor(Color.WHITE);
        erasePaint.setStrokeCap(Paint.Cap.ROUND);
        erasePaint.setStrokeJoin(Paint.Join.ROUND);
        erasePaint.setStyle(Paint.Style.STROKE);
    }

    private float dp(float val) {
        return val * density;
    }

    public void setBitmap(Bitmap bmp, CornerPoint[] initialCorners) {
        if (this.displayBitmap != null && !this.displayBitmap.isRecycled()) {
            this.displayBitmap.recycle();
        }
        clearUndoStack();
        this.displayBitmap = bmp != null ? bmp.copy(Bitmap.Config.ARGB_8888, true) : null;
        if (this.displayBitmap != null) {
            if (initialCorners != null && initialCorners.length == 4) {
                for (int i = 0; i < 4; i++) corners[i] = initialCorners[i].copy();
            } else {
                resetCorners();
            }
        }
        invalidate();
    }

    private void clearUndoStack() {
        while (!undoStack.isEmpty()) {
            Bitmap b = undoStack.pop();
            if (b != null && !b.isRecycled()) {
                b.recycle();
            }
        }
    }

    public Bitmap getBitmap() {
        return displayBitmap;
    }

    public CornerPoint[] getCorners() {
        if (corners[0] == null) return null;
        CornerPoint[] copy = new CornerPoint[4];
        for (int i = 0; i < 4; i++) copy[i] = corners[i].copy();
        return copy;
    }

    public void setCorners(CornerPoint[] newCorners) {
        if (newCorners == null || newCorners.length != 4) return;
        for (int i = 0; i < 4; i++) corners[i] = newCorners[i].copy();
        invalidate();
    }

    public void resetCorners() {
        if (displayBitmap == null) return;
        float w = displayBitmap.getWidth();
        float h = displayBitmap.getHeight();
        corners[0] = new CornerPoint(0, 0);
        corners[1] = new CornerPoint(w, 0);
        corners[2] = new CornerPoint(w, h);
        corners[3] = new CornerPoint(0, h);
        invalidate();
    }

    /**
     * Koseler tam dis sinirdan (0,0 .. w,h) anlamli olcude oynatildiysa true doner.
     */
    public boolean hasModifiedCorners() {
        if (displayBitmap == null || corners[0] == null) return false;
        float w = displayBitmap.getWidth();
        float h = displayBitmap.getHeight();
        float tol = Math.max(4f, Math.min(w, h) * 0.005f);
        return Math.abs(corners[0].x) > tol || Math.abs(corners[0].y) > tol
                || Math.abs(corners[1].x - w) > tol || Math.abs(corners[1].y) > tol
                || Math.abs(corners[2].x - w) > tol || Math.abs(corners[2].y - h) > tol
                || Math.abs(corners[3].x) > tol || Math.abs(corners[3].y - h) > tol;
    }

    /**
     * Filtre onizlemesini mevcut kose ve undo yiginini bozmadan gunceller.
     */
    public void replacePreviewBitmapPreserveState(Bitmap bmp) {
        if (this.displayBitmap != null && !this.displayBitmap.isRecycled()) {
            this.displayBitmap.recycle();
        }
        this.displayBitmap = bmp != null ? bmp.copy(Bitmap.Config.ARGB_8888, true) : null;
        invalidate();
    }

    public void release() {
        if (this.displayBitmap != null && !this.displayBitmap.isRecycled()) {
            this.displayBitmap.recycle();
            this.displayBitmap = null;
        }
        clearUndoStack();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        release();
    }

    public void setEraserMode(boolean enabled) {
        this.eraserMode = enabled;
        this.activeHandleIndex = HANDLE_NONE;
        invalidate();
    }

    public boolean isEraserMode() {
        return eraserMode;
    }

    public void setBrushSize(float radiusPx) {
        this.brushRadiusPx = Math.max(8f, radiusPx);
    }

    public boolean undo() {
        if (undoStack.isEmpty()) return false;
        Bitmap prev = undoStack.pop();
        if (displayBitmap != null) displayBitmap.recycle();
        displayBitmap = prev;
        invalidate();
        return true;
    }

    private void pushUndo() {
        if (displayBitmap == null) return;
        if (undoStack.size() >= MAX_UNDO_STEPS) {
            Bitmap oldest = undoStack.removeLast();
            if (oldest != null) oldest.recycle();
        }
        undoStack.push(displayBitmap.copy(Bitmap.Config.ARGB_8888, true));
    }

    private void computeMatrix() {
        if (displayBitmap == null || getWidth() == 0 || getHeight() == 0) return;
        float bw = displayBitmap.getWidth();
        float bh = displayBitmap.getHeight();
        float vw = getWidth() - 40f;
        float vh = getHeight() - 40f;
        float scale = Math.min(vw / bw, vh / bh);
        float dx = (getWidth() - bw * scale) / 2f;
        float dy = (getHeight() - bh * scale) / 2f;
        drawMatrix.reset();
        drawMatrix.postScale(scale, scale);
        drawMatrix.postTranslate(dx, dy);
        drawMatrix.invert(invMatrix);
        imageBounds.set(dx, dy, dx + bw * scale, dy + bh * scale);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (displayBitmap == null) return;
        computeMatrix();
        canvas.drawBitmap(displayBitmap, drawMatrix, null);

        if (!eraserMode && corners[0] != null) {
            float[] pts = new float[8];
            for (int i = 0; i < 4; i++) {
                pts[i * 2] = corners[i].x;
                pts[i * 2 + 1] = corners[i].y;
            }
            drawMatrix.mapPoints(pts);

            Path path = new Path();
            path.moveTo(pts[0], pts[1]);
            path.lineTo(pts[2], pts[3]);
            path.lineTo(pts[4], pts[5]);
            path.lineTo(pts[6], pts[7]);
            path.close();
            canvas.drawPath(path, linePaint);

            float cornerRadius = dp(9f);
            for (int i = 0; i < 4; i++) {
                canvas.drawCircle(pts[i * 2], pts[i * 2 + 1], cornerRadius, handleFill);
                canvas.drawCircle(pts[i * 2], pts[i * 2 + 1], cornerRadius, handleStroke);
            }

            // 4 kenar ortasi tutamaci (beyaz dolgulu, mavi cerceveli kucuk daireler)
            float edgeRadius = dp(6.5f);
            for (int e = 0; e < 4; e++) {
                int next = (e + 1) % 4;
                float mx = (pts[e * 2] + pts[next * 2]) * 0.5f;
                float my = (pts[e * 2 + 1] + pts[next * 2 + 1]) * 0.5f;
                canvas.drawCircle(mx, my, edgeRadius, edgeHandleFill);
                canvas.drawCircle(mx, my, edgeRadius, edgeHandleStroke);
            }

            // 2.5x Buyutec (Loupe)
            if (isDragging && activeHandleIndex != HANDLE_NONE) {
                float bmpX, bmpY, scrX, scrY;
                if (activeHandleIndex < 4) {
                    bmpX = corners[activeHandleIndex].x;
                    bmpY = corners[activeHandleIndex].y;
                    scrX = pts[activeHandleIndex * 2];
                    scrY = pts[activeHandleIndex * 2 + 1];
                } else {
                    int a = activeHandleIndex - 4;
                    int b = (a + 1) % 4;
                    bmpX = (corners[a].x + corners[b].x) * 0.5f;
                    bmpY = (corners[a].y + corners[b].y) * 0.5f;
                    scrX = (pts[a * 2] + pts[b * 2]) * 0.5f;
                    scrY = (pts[a * 2 + 1] + pts[b * 2 + 1]) * 0.5f;
                }
                drawLoupe(canvas, bmpX, bmpY, scrX, scrY);
            }
        }
    }

    private void drawLoupe(Canvas canvas, float bmpX, float bmpY, float screenX, float screenY) {
        float radius = dp(46f);
        float offset = dp(82f);
        float cx = screenX;
        float cy = screenY - offset;
        if (cy - radius < dp(10f)) cy = screenY + offset;
        cx = Math.max(radius + dp(8f), Math.min(getWidth() - radius - dp(8f), cx));

        canvas.save();
        Path clip = new Path();
        clip.addCircle(cx, cy, radius, Path.Direction.CW);
        canvas.clipPath(clip);
        canvas.drawColor(Color.WHITE);

        float zoom = 2.5f;
        Matrix m = new Matrix();
        m.postTranslate(-bmpX, -bmpY);
        m.postScale(zoom, zoom);
        m.postTranslate(cx, cy);
        canvas.drawBitmap(displayBitmap, m, null);

        // Nişangah (Crosshair)
        float cross = dp(8f);
        canvas.drawLine(cx - cross, cy, cx + cross, cy, linePaint);
        canvas.drawLine(cx, cy - cross, cx, cy + cross, linePaint);
        canvas.restore();

        canvas.drawCircle(cx, cy, radius, loupeBorder);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (displayBitmap == null) return false;
        computeMatrix();
        touchX = event.getX();
        touchY = event.getY();

        if (eraserMode) {
            float[] mapped = new float[]{touchX, touchY};
            invMatrix.mapPoints(mapped);
            float bx = mapped[0];
            float by = mapped[1];

            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    pushUndo();
                    lastEraseX = bx;
                    lastEraseY = by;
                    eraseStroke(bx, by, bx, by);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    eraseStroke(lastEraseX, lastEraseY, bx, by);
                    lastEraseX = bx;
                    lastEraseY = by;
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    lastEraseX = -1;
                    lastEraseY = -1;
                    return true;
            }
            return false;
        }

        // Kose ve kenar ortasi tutma modu
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                activeHandleIndex = findNearestHandle(touchX, touchY);
                isDragging = (activeHandleIndex != HANDLE_NONE);
                if (activeHandleIndex >= 4) {
                    float[] mapped = new float[]{touchX, touchY};
                    invMatrix.mapPoints(mapped);
                    dragStartBmpX = mapped[0];
                    dragStartBmpY = mapped[1];
                    int a = activeHandleIndex - 4;
                    int b = (a + 1) % 4;
                    edgeStartAX = corners[a].x;
                    edgeStartAY = corners[a].y;
                    edgeStartBX = corners[b].x;
                    edgeStartBY = corners[b].y;
                }
                invalidate();
                return isDragging;
            case MotionEvent.ACTION_MOVE:
                if (activeHandleIndex != HANDLE_NONE) {
                    float[] mapped = new float[]{touchX, touchY};
                    invMatrix.mapPoints(mapped);
                    float bw = displayBitmap.getWidth();
                    float bh = displayBitmap.getHeight();
                    if (activeHandleIndex < 4) {
                        corners[activeHandleIndex].x = clamp(mapped[0], 0f, bw);
                        corners[activeHandleIndex].y = clamp(mapped[1], 0f, bh);
                    } else {
                        int a = activeHandleIndex - 4;
                        int b = (a + 1) % 4;
                        float dx = mapped[0] - dragStartBmpX;
                        float dy = mapped[1] - dragStartBmpY;
                        float minDx = Math.max(-edgeStartAX, -edgeStartBX);
                        float maxDx = Math.min(bw - edgeStartAX, bw - edgeStartBX);
                        float minDy = Math.max(-edgeStartAY, -edgeStartBY);
                        float maxDy = Math.min(bh - edgeStartAY, bh - edgeStartBY);
                        dx = clamp(dx, minDx, maxDx);
                        dy = clamp(dy, minDy, maxDy);
                        corners[a].x = edgeStartAX + dx;
                        corners[a].y = edgeStartAY + dy;
                        corners[b].x = edgeStartBX + dx;
                        corners[b].y = edgeStartBY + dy;
                    }
                    invalidate();
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                activeHandleIndex = HANDLE_NONE;
                isDragging = false;
                invalidate();
                return true;
        }
        return false;
    }

    public void setOnEraseListener(Runnable listener) {
        this.onEraseListener = listener;
    }

    private void eraseStroke(float x1, float y1, float x2, float y2) {
        Canvas c = new Canvas(displayBitmap);
        erasePaint.setStrokeWidth(brushRadiusPx * 2f);
        if (x1 == x2 && y1 == y2) {
            c.drawCircle(x1, y1, brushRadiusPx, erasePaint);
        } else {
            c.drawLine(x1, y1, x2, y2, erasePaint);
        }
        if (onEraseListener != null) {
            onEraseListener.run();
        }
        invalidate();
    }

    private int findNearestHandle(float sx, float sy) {
        float[] pts = new float[8];
        for (int i = 0; i < 4; i++) {
            pts[i * 2] = corners[i].x;
            pts[i * 2 + 1] = corners[i].y;
        }
        drawMatrix.mapPoints(pts);

        float maxDist = dp(38f);
        int best = HANDLE_NONE;
        float bestDist = maxDist;

        // Once 4 koseye oncelik ver
        for (int i = 0; i < 4; i++) {
            float dx = pts[i * 2] - sx;
            float dy = pts[i * 2 + 1] - sy;
            float d = (float) Math.hypot(dx, dy);
            if (d < bestDist) {
                bestDist = d;
                best = i;
            }
        }
        if (best != HANDLE_NONE) {
            return best;
        }

        // Kose yakalanmadiysa 4 kenar ortasini kontrol et
        bestDist = maxDist;
        for (int e = 0; e < 4; e++) {
            int next = (e + 1) % 4;
            float mx = (pts[e * 2] + pts[next * 2]) * 0.5f;
            float my = (pts[e * 2 + 1] + pts[next * 2 + 1]) * 0.5f;
            float d = (float) Math.hypot(mx - sx, my - sy);
            if (d < bestDist) {
                bestDist = d;
                best = 4 + e;
            }
        }
        return best;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
