package com.vezir.docstudio.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import com.vezir.docstudio.data.ThemeHelper;

/**
 * Kullanicinin parmagiyla serbest el yazisi imza cizmesi icin saf Android View.
 * Hazir resmi damga icermez; yalnizca kullanicinin kendi cizimini seffaf PNG/Bitmap uretir.
 */
public final class SignaturePadView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF bounds = new RectF();
    private boolean hasStrokes = false;
    private float lastX = 0f;
    private float lastY = 0f;

    public SignaturePadView(Context ctx) {
        super(ctx);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(ThemeHelper.dp(ctx, 3));
        paint.setColor(Color.BLACK);
        setBackgroundColor(Color.WHITE);
    }

    public void setInkColor(int color) {
        paint.setColor(color);
        invalidate();
    }

    public void clear() {
        path.reset();
        bounds.setEmpty();
        hasStrokes = false;
        invalidate();
    }

    public boolean hasStrokes() {
        return hasStrokes;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX();
        float y = event.getY();
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                path.moveTo(x, y);
                lastX = x;
                lastY = y;
                hasStrokes = true;
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                float mx = (x + lastX) * 0.5f;
                float my = (y + lastY) * 0.5f;
                path.quadTo(lastX, lastY, mx, my);
                lastX = x;
                lastY = y;
                hasStrokes = true;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                path.lineTo(x, y);
                invalidate();
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (hasStrokes) {
            canvas.drawPath(path, paint);
        }
    }

    /**
     * Cizilen imzayi kenar bosluklarini kirparak seffaf Bitmap olarak dondurur.
     */
    public Bitmap renderCroppedBitmap() {
        if (!hasStrokes) return null;
        path.computeBounds(bounds, true);
        if (bounds.width() < 2f && bounds.height() < 2f) return null;
        float pad = Math.max(8f, paint.getStrokeWidth() * 2f);
        int left = Math.max(0, (int) Math.floor(bounds.left - pad));
        int top = Math.max(0, (int) Math.floor(bounds.top - pad));
        int right = Math.max(left + 1, (int) Math.ceil(bounds.right + pad));
        int bottom = Math.max(top + 1, (int) Math.ceil(bounds.bottom + pad));
        if (getWidth() > 0) right = Math.min(getWidth(), right);
        if (getHeight() > 0) bottom = Math.min(getHeight(), bottom);
        int w = Math.max(1, right - left);
        int h = Math.max(1, bottom - top);

        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.translate(-left, -top);
        c.drawPath(path, paint);
        return out;
    }
}
