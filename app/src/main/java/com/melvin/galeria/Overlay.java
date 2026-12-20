package com.melvin.galeria;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.util.ArrayList;
import java.util.List;

/**
 * Capa de dibujo y textos en coordenadas normalizadas (0..1), independiente de la resolución:
 * se puede pintar en pantalla o a la resolución final de exportación.
 */
public class Overlay {
    public static class Stroke {
        public final List<float[]> pts = new ArrayList<>(); // x,y normalizados
        public int color;
        public float width;   // relativo al ancho del contenido
        public boolean highlighter;
        public Stroke copy() {
            Stroke s = new Stroke();
            s.pts.addAll(pts);
            s.color = color; s.width = width; s.highlighter = highlighter;
            return s;
        }
    }

    public static class Text {
        public String text = "";
        public float cx = 0.5f, cy = 0.5f; // centro normalizado
        public float size = 0.07f;          // altura de letra relativa al ancho
        public int color = 0xFFFFFFFF;
        public int bg = 0;                  // 0 = sin fondo
        public boolean bold = true, shadow = true;
        public float rotation;
        public Text copy() {
            Text t = new Text();
            t.text = text; t.cx = cx; t.cy = cy; t.size = size; t.color = color; t.bg = bg;
            t.bold = bold; t.shadow = shadow; t.rotation = rotation;
            return t;
        }
    }

    public final List<Stroke> strokes = new ArrayList<>();
    public final List<Text> texts = new ArrayList<>();

    public boolean isEmpty() { return strokes.isEmpty() && texts.isEmpty(); }

    public Overlay copy() {
        Overlay o = new Overlay();
        for (Stroke s : strokes) o.strokes.add(s.copy());
        for (Text t : texts) o.texts.add(t.copy());
        return o;
    }

    public void clear() { strokes.clear(); texts.clear(); }

    private static final Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);

    public static void drawStroke(Canvas c, Stroke s, float left, float top, float w, float h) {
        sp.setStyle(Paint.Style.STROKE);
        sp.setStrokeCap(s.highlighter ? Paint.Cap.SQUARE : Paint.Cap.ROUND);
        sp.setStrokeJoin(Paint.Join.ROUND);
        sp.setColor(s.color);
        if (s.highlighter) sp.setAlpha(Math.min(Color_alpha(s.color), 110));
        sp.setStrokeWidth(Math.max(1f, s.width * w));
        if (s.pts.size() == 1) {
            sp.setStyle(Paint.Style.FILL);
            float[] p = s.pts.get(0);
            c.drawCircle(left + p[0] * w, top + p[1] * h, Math.max(1f, s.width * w) / 2f, sp);
            return;
        }
        Path path = new Path();
        float[] p0 = s.pts.get(0);
        path.moveTo(left + p0[0] * w, top + p0[1] * h);
        for (int i = 1; i < s.pts.size(); i++) {
            float[] a = s.pts.get(i - 1), b = s.pts.get(i);
            float ax = left + a[0] * w, ay = top + a[1] * h, bx = left + b[0] * w, by = top + b[1] * h;
            path.quadTo(ax, ay, (ax + bx) / 2f, (ay + by) / 2f);
        }
        float[] pl = s.pts.get(s.pts.size() - 1);
        path.lineTo(left + pl[0] * w, top + pl[1] * h);
        c.drawPath(path, sp);
    }

    private static int Color_alpha(int c) { return c >>> 24; }

    public static StaticLayout layout(Text t, float w) {
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(Math.max(4f, t.size * w));
        tp.setColor(t.color);
        tp.setTypeface(t.bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        if (t.shadow && t.bg == 0) tp.setShadowLayer(tp.getTextSize() * 0.08f, 0, tp.getTextSize() * 0.04f, 0xAA000000);
        int maxW = (int) Math.max(10, w * 0.95f);
        int textW = 0;
        for (String line : t.text.split("\n", -1)) textW = Math.max(textW, (int) Math.ceil(tp.measureText(line)));
        int lw = Math.max(1, Math.min(maxW, textW));
        return StaticLayout.Builder.obtain(t.text, 0, t.text.length(), tp, lw)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).build();
    }

    /** Rectángulo (en px) que ocupa un texto, sin rotación. */
    public static RectF textBounds(Text t, float left, float top, float w, float h) {
        StaticLayout l = layout(t, w);
        float pad = t.size * w * 0.35f;
        float cx = left + t.cx * w, cy = top + t.cy * h;
        return new RectF(cx - l.getWidth() / 2f - pad, cy - l.getHeight() / 2f - pad * 0.6f,
                cx + l.getWidth() / 2f + pad, cy + l.getHeight() / 2f + pad * 0.6f);
    }

    public static void drawText(Canvas c, Text t, float left, float top, float w, float h) {
        if (t.text.isEmpty()) return;
        StaticLayout l = layout(t, w);
        RectF r = textBounds(t, left, top, w, h);
        c.save();
        c.rotate(t.rotation, r.centerX(), r.centerY());
        if (t.bg != 0) {
            sp.setStyle(Paint.Style.FILL);
            sp.setColor(t.bg);
            float rad = t.size * w * 0.3f;
            c.drawRoundRect(r, rad, rad, sp);
        }
        c.translate(r.centerX() - l.getWidth() / 2f, r.centerY() - l.getHeight() / 2f);
        l.draw(c);
        c.restore();
    }

    /** Pinta toda la capa sobre un área (left, top, w, h). */
    public void draw(Canvas c, float left, float top, float w, float h) {
        for (Stroke s : strokes) drawStroke(c, s, left, top, w, h);
        for (Text t : texts) drawText(c, t, left, top, w, h);
    }
}
