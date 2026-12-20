package com.melvin.galeria;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Lienzo de edición: muestra (opcionalmente) un bitmap base y encima la capa {@link Overlay}.
 * Modos: dibujar, borrar trazos, textos (mover/escalar) y recorte con proporción.
 */
public class EditCanvasView extends View {
    public static final int NONE = 0, DRAW = 1, ERASE = 2, TEXT = 3, CROP = 4;

    public interface Listener {
        void onAddTextAt(float nx, float ny);
        void onTextSelected(Overlay.Text t);
        void onChanged(Object historyEntry);
        void onTextEdit(Overlay.Text t);
    }

    public Overlay overlay = new Overlay();
    private Bitmap base;
    private ColorMatrix colorMatrix;
    private boolean fillView;      // modo vídeo: el contenido ocupa toda la vista
    private float contentAspect = 1f;
    private final RectF content = new RectF();
    private int mode = NONE;
    private Listener listener;

    // pincel
    public int brushColor = 0xFFFF3B30;
    public float brushWidthDp = 8;
    public boolean highlighter;

    // recorte (normalizado)
    public final RectF crop = new RectF(0, 0, 1, 1);
    private float cropRatio = 0; // ancho/alto en píxeles reales; 0 = libre
    private int dragHandle = -1;
    private float lastX, lastY;

    private Overlay.Stroke curStroke;
    private Overlay.Text selText;
    private boolean movedText;
    private final ScaleGestureDetector sgd;

    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint shade = new Paint();
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dash = new Paint(Paint.ANTI_ALIAS_FLAG);

    public EditCanvasView(Context c) { this(c, null); }

    public EditCanvasView(Context c, AttributeSet a) {
        super(c, a);
        shade.setColor(0x99000000);
        line.setStyle(Paint.Style.STROKE);
        line.setColor(0xFFFFFFFF);
        line.setStrokeWidth(Util.dp(c, 1.5f));
        handle.setColor(0xFFFFFFFF);
        handle.setStrokeWidth(Util.dp(c, 4));
        handle.setStrokeCap(Paint.Cap.ROUND);
        dash.setStyle(Paint.Style.STROKE);
        dash.setColor(0xFFFFFFFF);
        dash.setStrokeWidth(Util.dp(c, 1.5f));
        dash.setPathEffect(new DashPathEffect(new float[]{Util.dp(c, 6), Util.dp(c, 4)}, 0));
        dash.setShadowLayer(2, 0, 0, 0xFF000000);
        sgd = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                if (mode == TEXT && selText != null) {
                    selText.size = Math.max(0.01f, Math.min(0.6f, selText.size * d.getScaleFactor()));
                    movedText = true;
                    invalidate();
                    return true;
                }
                return false;
            }
        });
    }

    public void setListener(Listener l) { listener = l; }

    public void setBase(Bitmap b) {
        base = b;
        if (b != null) contentAspect = b.getWidth() / (float) b.getHeight();
        requestLayout();
        computeContent();
        invalidate();
    }

    public Bitmap getBase() { return base; }

    /** Modo vídeo: sin bitmap, el contenido ocupa toda la vista y tiene la proporción indicada. */
    public void setFillView(float aspect) {
        fillView = true;
        contentAspect = aspect;
        computeContent();
        invalidate();
    }

    public void setColorMatrix(ColorMatrix cm) {
        colorMatrix = cm;
        bmpPaint.setColorFilter(cm == null ? null : new ColorMatrixColorFilter(cm));
        invalidate();
    }

    public void setMode(int m) {
        mode = m;
        if (m != TEXT) selText = null;
        invalidate();
    }

    public int getMode() { return mode; }

    public Overlay.Text getSelectedText() { return selText; }

    public void selectText(Overlay.Text t) { selText = t; invalidate(); }

    public RectF contentRect() { return content; }

    public void setCropRatio(float r) {
        cropRatio = r;
        if (r > 0) {
            // ajusta el recorte centrado a la proporción (en píxeles reales)
            float cw = content.width(), ch = content.height();
            float w = cw, h = cw / r;
            if (h > ch) { h = ch; w = ch * r; }
            float nw = w / cw, nh = h / ch;
            crop.set(0.5f - nw / 2, 0.5f - nh / 2, 0.5f + nw / 2, 0.5f + nh / 2);
        }
        invalidate();
    }

    public void resetCrop() { crop.set(0, 0, 1, 1); cropRatio = 0; invalidate(); }

    public boolean hasCrop() { return crop.left > 0.002f || crop.top > 0.002f || crop.right < 0.998f || crop.bottom < 0.998f; }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        computeContent();
    }

    private void computeContent() {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        if (fillView) { content.set(0, 0, w, h); return; }
        float pad = Util.dp(getContext(), 16);
        float aw = w - 2 * pad, ah = h - 2 * pad;
        float cw = aw, ch = aw / contentAspect;
        if (ch > ah) { ch = ah; cw = ah * contentAspect; }
        content.set((w - cw) / 2, (h - ch) / 2, (w + cw) / 2, (h + ch) / 2);
    }

    @Override protected void onDraw(Canvas c) {
        if (base != null && !base.isRecycled()) c.drawBitmap(base, null, content, bmpPaint);
        c.save();
        c.clipRect(content);
        overlay.draw(c, content.left, content.top, content.width(), content.height());
        if (curStroke != null) Overlay.drawStroke(c, curStroke, content.left, content.top, content.width(), content.height());
        c.restore();
        if (mode == TEXT && selText != null) {
            RectF r = Overlay.textBounds(selText, content.left, content.top, content.width(), content.height());
            c.save();
            c.rotate(selText.rotation, r.centerX(), r.centerY());
            c.drawRect(r, dash);
            c.restore();
        }
        if (mode == CROP) drawCrop(c);
        else if (fillView && hasCrop()) {
            // vídeo: el recorte sigue visible (sombreado) aunque se use otra herramienta
            RectF r = cropPx();
            c.drawRect(content.left, content.top, content.right, r.top, shade);
            c.drawRect(content.left, r.bottom, content.right, content.bottom, shade);
            c.drawRect(content.left, r.top, r.left, r.bottom, shade);
            c.drawRect(r.right, r.top, content.right, r.bottom, shade);
        }
    }

    private RectF cropPx() {
        return new RectF(content.left + crop.left * content.width(), content.top + crop.top * content.height(),
                content.left + crop.right * content.width(), content.top + crop.bottom * content.height());
    }

    private void drawCrop(Canvas c) {
        RectF r = cropPx();
        c.drawRect(content.left, content.top, content.right, r.top, shade);
        c.drawRect(content.left, r.bottom, content.right, content.bottom, shade);
        c.drawRect(content.left, r.top, r.left, r.bottom, shade);
        c.drawRect(r.right, r.top, content.right, r.bottom, shade);
        c.drawRect(r, line);
        line.setAlpha(110);
        for (int i = 1; i <= 2; i++) {
            float x = r.left + r.width() * i / 3f, y = r.top + r.height() * i / 3f;
            c.drawLine(x, r.top, x, r.bottom, line);
            c.drawLine(r.left, y, r.right, y, line);
        }
        line.setAlpha(255);
        float L = Util.dp(getContext(), 18);
        float[][] corners = {{r.left, r.top, 1, 1}, {r.right, r.top, -1, 1}, {r.left, r.bottom, 1, -1}, {r.right, r.bottom, -1, -1}};
        for (float[] k : corners) {
            c.drawLine(k[0], k[1], k[0] + L * k[2], k[1], handle);
            c.drawLine(k[0], k[1], k[0], k[1] + L * k[3], handle);
        }
        if (cropRatio == 0) {
            float cx = r.centerX(), cy = r.centerY(), s = L / 2;
            c.drawLine(cx - s, r.top, cx + s, r.top, handle);
            c.drawLine(cx - s, r.bottom, cx + s, r.bottom, handle);
            c.drawLine(r.left, cy - s, r.left, cy + s, handle);
            c.drawLine(r.right, cy - s, r.right, cy + s, handle);
        }
    }

    private float nx(float x) { return (x - content.left) / content.width(); }
    private float ny(float y) { return (y - content.top) / content.height(); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (content.width() <= 0) return false;
        switch (mode) {
            case DRAW: return touchDraw(e);
            case ERASE: return touchErase(e);
            case TEXT: return touchText(e);
            case CROP: return touchCrop(e);
        }
        return false;
    }

    private boolean touchDraw(MotionEvent e) {
        float x = Math.max(0, Math.min(1, nx(e.getX()))), y = Math.max(0, Math.min(1, ny(e.getY())));
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                curStroke = new Overlay.Stroke();
                curStroke.color = brushColor;
                curStroke.highlighter = highlighter;
                curStroke.width = Util.dp(getContext(), brushWidthDp) / content.width();
                curStroke.pts.add(new float[]{x, y});
                getParent().requestDisallowInterceptTouchEvent(true);
                break;
            case MotionEvent.ACTION_MOVE:
                if (curStroke != null) {
                    for (int i = 0; i < e.getHistorySize(); i++)
                        curStroke.pts.add(new float[]{Math.max(0, Math.min(1, nx(e.getHistoricalX(i)))), Math.max(0, Math.min(1, ny(e.getHistoricalY(i))))});
                    curStroke.pts.add(new float[]{x, y});
                }
                break;
            case MotionEvent.ACTION_UP:
                if (curStroke != null) {
                    overlay.strokes.add(curStroke);
                    if (listener != null) listener.onChanged(curStroke);
                    curStroke = null;
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                curStroke = null;
                break;
        }
        invalidate();
        return true;
    }

    /** Borrador: elimina los trazos que toca. */
    private boolean touchErase(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
        float x = e.getX(), y = e.getY();
        float tol = Util.dp(getContext(), 14);
        List<Overlay.Stroke> rm = new ArrayList<>();
        for (Overlay.Stroke s : overlay.strokes) {
            float half = s.width * content.width() / 2 + tol;
            for (float[] p : s.pts) {
                float px = content.left + p[0] * content.width(), py = content.top + p[1] * content.height();
                if (Math.hypot(px - x, py - y) < half) { rm.add(s); break; }
            }
        }
        for (Overlay.Stroke s : rm) {
            int idx = overlay.strokes.indexOf(s);
            overlay.strokes.remove(s);
            if (listener != null) listener.onChanged(new Object[]{"erase", s, idx});
        }
        if (!rm.isEmpty()) invalidate();
        return true;
    }

    private Overlay.Text hitText(float x, float y) {
        for (int i = overlay.texts.size() - 1; i >= 0; i--) {
            Overlay.Text t = overlay.texts.get(i);
            RectF r = Overlay.textBounds(t, content.left, content.top, content.width(), content.height());
            r.inset(-Util.dp(getContext(), 8), -Util.dp(getContext(), 8));
            if (r.contains(x, y)) return t;
        }
        return null;
    }

    private float[] moveStart;

    private boolean touchText(MotionEvent e) {
        sgd.onTouchEvent(e);
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                getParent().requestDisallowInterceptTouchEvent(true);
                Overlay.Text hit = hitText(x, y);
                boolean wasSelected = hit != null && hit == selText;
                selText = hit;
                movedText = false;
                lastX = x; lastY = y;
                if (hit != null) moveStart = new float[]{hit.cx, hit.cy, hit.size, wasSelected ? 1 : 0};
                if (listener != null) listener.onTextSelected(hit);
                break;
            }
            case MotionEvent.ACTION_MOVE:
                if (selText != null && e.getPointerCount() == 1) {
                    float dx = (x - lastX) / content.width(), dy = (y - lastY) / content.height();
                    if (Math.abs(x - lastX) + Math.abs(y - lastY) > 1) movedText = true;
                    selText.cx = Math.max(0, Math.min(1, selText.cx + dx));
                    selText.cy = Math.max(0, Math.min(1, selText.cy + dy));
                }
                lastX = x; lastY = y;
                break;
            case MotionEvent.ACTION_UP:
                if (selText == null) {
                    if (content.contains(x, y) && listener != null) listener.onAddTextAt(nx(x), ny(y));
                } else if (movedText && moveStart != null) {
                    if (listener != null) listener.onChanged(new Object[]{"textmove", selText, moveStart[0], moveStart[1], moveStart[2]});
                } else if (moveStart != null && moveStart[3] == 1 && listener != null) {
                    listener.onTextEdit(selText); // segundo toque sobre el texto seleccionado: editar
                }
                break;
        }
        invalidate();
        return true;
    }

    private boolean touchCrop(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        RectF r = cropPx();
        float tol = Util.dp(getContext(), 28);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                dragHandle = -1;
                boolean l = Math.abs(x - r.left) < tol, rr = Math.abs(x - r.right) < tol;
                boolean t = Math.abs(y - r.top) < tol, b = Math.abs(y - r.bottom) < tol;
                if (l && t) dragHandle = 0; else if (rr && t) dragHandle = 1;
                else if (l && b) dragHandle = 2; else if (rr && b) dragHandle = 3;
                else if (cropRatio == 0 && t && x > r.left && x < r.right) dragHandle = 4;
                else if (cropRatio == 0 && b && x > r.left && x < r.right) dragHandle = 5;
                else if (cropRatio == 0 && l && y > r.top && y < r.bottom) dragHandle = 6;
                else if (cropRatio == 0 && rr && y > r.top && y < r.bottom) dragHandle = 7;
                else if (r.contains(x, y)) dragHandle = 8;
                lastX = x; lastY = y;
                break;
            case MotionEvent.ACTION_MOVE:
                if (dragHandle < 0) break;
                float dx = (x - lastX) / content.width(), dy = (y - lastY) / content.height();
                lastX = x; lastY = y;
                float min = Util.dp(getContext(), 48);
                float mnx = min / content.width(), mny = min / content.height();
                RectF c = new RectF(crop);
                if (dragHandle == 8) {
                    dx = Math.max(-c.left, Math.min(1 - c.right, dx));
                    dy = Math.max(-c.top, Math.min(1 - c.bottom, dy));
                    c.offset(dx, dy);
                } else {
                    if (dragHandle == 0 || dragHandle == 2 || dragHandle == 6) c.left = Math.max(0, Math.min(c.right - mnx, c.left + dx));
                    if (dragHandle == 1 || dragHandle == 3 || dragHandle == 7) c.right = Math.min(1, Math.max(c.left + mnx, c.right + dx));
                    if (dragHandle == 0 || dragHandle == 1 || dragHandle == 4) c.top = Math.max(0, Math.min(c.bottom - mny, c.top + dy));
                    if (dragHandle == 2 || dragHandle == 3 || dragHandle == 5) c.bottom = Math.min(1, Math.max(c.top + mny, c.bottom + dy));
                    if (cropRatio > 0 && dragHandle <= 3) enforceRatio(c, dragHandle);
                }
                crop.set(c);
                invalidate();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragHandle = -1;
                break;
        }
        return true;
    }

    /** Mantiene la proporción fijando la esquina opuesta. */
    private void enforceRatio(RectF c, int h) {
        float cw = content.width(), ch = content.height();
        float wpx = c.width() * cw, hpx = c.height() * ch;
        // usa el lado dominante
        if (wpx / hpx > cropRatio) wpx = hpx * cropRatio; else hpx = wpx / cropRatio;
        float nw = wpx / cw, nh = hpx / ch;
        float ax = (h == 0 || h == 2) ? c.right : c.left;
        float ay = (h == 0 || h == 1) ? c.bottom : c.top;
        float left = (h == 0 || h == 2) ? ax - nw : ax;
        float top = (h == 0 || h == 1) ? ay - nh : ay;
        // limita a [0,1]
        if (left < 0) { nw += left; left = 0; nh = nw * cw / cropRatio / ch; if (h == 0 || h == 1) top = ay - nh; }
        if (left + nw > 1) { nw = 1 - left; nh = nw * cw / cropRatio / ch; if (h == 0 || h == 1) top = ay - nh; }
        if (top < 0) { nh += top; top = 0; nw = nh * ch * cropRatio / cw; if (h == 0 || h == 2) left = ax - nw; }
        if (top + nh > 1) { nh = 1 - top; nw = nh * ch * cropRatio / cw; if (h == 0 || h == 2) left = ax - nw; }
        c.set(left, top, left + nw, top + nh);
    }

    /** Pinta la imagen final (base + ajustes + capa) a resolución completa. */
    public Bitmap renderFull() {
        if (base == null) return null;
        Bitmap out = Bitmap.createBitmap(base.getWidth(), base.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        if (colorMatrix != null) p.setColorFilter(new ColorMatrixColorFilter(colorMatrix));
        c.drawBitmap(base, 0, 0, p);
        overlay.draw(c, 0, 0, out.getWidth(), out.getHeight());
        return out;
    }
}
