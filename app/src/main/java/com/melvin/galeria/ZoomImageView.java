package com.melvin.galeria;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.ViewParent;

import androidx.appcompat.widget.AppCompatImageView;

/** ImageView con zoom por pellizco, doble toque y desplazamiento. */
public class ZoomImageView extends AppCompatImageView {
    private final Matrix m = new Matrix();
    private float baseScale = 1f;
    private final ScaleGestureDetector sgd;
    private final GestureDetector gd;
    private Runnable onTap;

    public ZoomImageView(Context c) { this(c, null); }

    public ZoomImageView(Context c, AttributeSet a) {
        super(c, a);
        setScaleType(ScaleType.MATRIX);
        sgd = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                float cur = scale();
                float f = d.getScaleFactor();
                float target = Math.max(baseScale * 0.8f, Math.min(cur * f, baseScale * 12f));
                f = target / cur;
                m.postScale(f, f, d.getFocusX(), d.getFocusY());
                fix(false);
                return true;
            }
            @Override public void onScaleEnd(ScaleGestureDetector d) {
                if (scale() < baseScale) fit();
            }
        });
        gd = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDoubleTap(MotionEvent e) {
                if (scale() > baseScale * 1.05f) fit();
                else {
                    float f = 2.5f;
                    m.postScale(f, f, e.getX(), e.getY());
                    fix(false);
                }
                return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                if (onTap != null) onTap.run();
                return true;
            }
            @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                if (scale() <= baseScale * 1.01f) return false;
                m.postTranslate(-dx, -dy);
                fix(false);
                return true;
            }
        });
    }

    public void setOnTap(Runnable r) { onTap = r; }

    public boolean isZoomed() { return scale() > baseScale * 1.01f; }

    private float scale() {
        float[] v = new float[9];
        m.getValues(v);
        return (float) Math.hypot(v[Matrix.MSCALE_X], v[Matrix.MSKEW_Y]);
    }

    @Override public void setImageDrawable(Drawable d) {
        super.setImageDrawable(d);
        post(this::fit);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        fit();
    }

    public void fit() {
        Drawable d = getDrawable();
        if (d == null || getWidth() == 0) return;
        float dw = d.getIntrinsicWidth(), dh = d.getIntrinsicHeight();
        if (dw <= 0 || dh <= 0) return;
        baseScale = Math.min(getWidth() / dw, getHeight() / dh);
        m.reset();
        m.postScale(baseScale, baseScale);
        m.postTranslate((getWidth() - dw * baseScale) / 2f, (getHeight() - dh * baseScale) / 2f);
        setImageMatrix(m);
    }

    private void fix(boolean unused) {
        Drawable d = getDrawable();
        if (d == null) return;
        RectF r = new RectF(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
        m.mapRect(r);
        float dx = 0, dy = 0, w = getWidth(), h = getHeight();
        if (r.width() <= w) dx = (w - r.width()) / 2f - r.left;
        else if (r.left > 0) dx = -r.left;
        else if (r.right < w) dx = w - r.right;
        if (r.height() <= h) dy = (h - r.height()) / 2f - r.top;
        else if (r.top > 0) dy = -r.top;
        else if (r.bottom < h) dy = h - r.bottom;
        m.postTranslate(dx, dy);
        setImageMatrix(m);
    }

    /** ¿Está la imagen tocando el borde en la dirección dx? (para dejar pasar el swipe al ViewPager) */
    private boolean atEdge(float dx) {
        Drawable d = getDrawable();
        if (d == null) return true;
        RectF r = new RectF(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
        m.mapRect(r);
        if (dx > 0) return r.left >= -1;
        return r.right <= getWidth() + 1;
    }

    private float lastX;

    @Override public boolean onTouchEvent(MotionEvent e) {
        ViewParent p = getParent();
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) lastX = e.getX();
        if (p != null) {
            boolean block = e.getPointerCount() > 1 || (isZoomed() && !(e.getActionMasked() == MotionEvent.ACTION_MOVE && atEdge(e.getX() - lastX)));
            p.requestDisallowInterceptTouchEvent(block);
        }
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE) lastX = e.getX();
        sgd.onTouchEvent(e);
        gd.onTouchEvent(e);
        return true;
    }
}
