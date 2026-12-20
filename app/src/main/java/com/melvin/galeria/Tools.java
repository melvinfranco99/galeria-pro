package com.melvin.galeria;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.slider.Slider;

import java.util.ArrayList;
import java.util.List;

/** Piezas de interfaz compartidas por los editores (colores, deslizadores, chips, diálogos). */
public final class Tools {
    private Tools() {}

    public interface IntCb { void on(int v); }
    public interface FloatCb { void on(float v); }
    public interface StrCb { void on(String s); }

    public static final int[] COLORS = {0xFFFFFFFF, 0xFF000000, 0xFFFF3B30, 0xFFFF9500, 0xFFFFCC00, 0xFF34C759,
            0xFF00C7BE, 0xFF0A84FF, 0xFF5856D6, 0xFFAF52DE, 0xFFFF2D55, 0xFFA2845E, 0xFF8E8E93, 0xFF6C5CE7};

    public static int text(Context c) { return c.getColor(R.color.text); }

    public static View colorRow(Context c, int selected, IntCb cb) {
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(c);
        row.setPadding(Util.dp(c, 8), Util.dp(c, 4), Util.dp(c, 8), Util.dp(c, 4));
        hs.addView(row);
        List<View> sw = new ArrayList<>();
        int size = Util.dp(c, 34), m = Util.dp(c, 5);
        for (int col : COLORS) {
            View v = new View(c);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(col);
            g.setStroke(Util.dp(c, col == selected ? 3 : 1), col == selected ? c.getColor(R.color.accent) : 0x55888888);
            v.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMargins(m, 0, m, 0);
            row.addView(v, lp);
            sw.add(v);
            v.setOnClickListener(x -> {
                for (int i = 0; i < sw.size(); i++) {
                    GradientDrawable gd = (GradientDrawable) sw.get(i).getBackground();
                    boolean on = sw.get(i) == x;
                    gd.setStroke(Util.dp(c, on ? 3 : 1), on ? c.getColor(R.color.accent) : 0x55888888);
                }
                cb.on(col);
            });
        }
        return hs;
    }

    public static View slider(Context c, String label, float from, float to, float value, float step, FloatCb onChange, Runnable onStop) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(Util.dp(c, 14), 0, Util.dp(c, 8), 0);
        TextView t = new TextView(c);
        t.setText(label);
        t.setTextColor(text(c));
        t.setTextSize(13);
        l.addView(t, new LinearLayout.LayoutParams(Util.dp(c, 92), -2));
        Slider s = new Slider(c);
        s.setValueFrom(from);
        s.setValueTo(to);
        if (step > 0) s.setStepSize(step);
        s.setValue(Math.max(from, Math.min(to, value)));
        s.addOnChangeListener((sl, v, user) -> { if (user) onChange.on(v); });
        s.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override public void onStartTrackingTouch(Slider sl) {}
            @Override public void onStopTrackingTouch(Slider sl) { if (onStop != null) onStop.run(); }
        });
        l.addView(s, new LinearLayout.LayoutParams(0, -2, 1));
        l.setTag(s);
        return l;
    }

    public static ChipGroup chips(Context c, String[] labels, int checked, IntCb cb) {
        ChipGroup g = new ChipGroup(c);
        g.setSingleSelection(true);
        g.setSelectionRequired(true);
        g.setChipSpacingHorizontal(Util.dp(c, 6));
        for (int i = 0; i < labels.length; i++) {
            Chip ch = new Chip(c);
            ch.setText(labels[i]);
            ch.setCheckable(true);
            ch.setId(View.generateViewId());
            final int idx = i;
            ch.setOnClickListener(v -> cb.on(idx));
            g.addView(ch);
            if (i == checked) ch.setChecked(true);
        }
        return g;
    }

    public static View scrollChips(Context c, ChipGroup g) {
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        g.setSingleLine(true);
        g.setPadding(Util.dp(c, 10), 0, Util.dp(c, 10), 0);
        hs.addView(g);
        return hs;
    }

    public static MaterialButton button(Context c, String label, int icon, View.OnClickListener l) {
        MaterialButton b = new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(label);
        if (icon != 0) b.setIconResource(icon);
        b.setOnClickListener(l);
        b.setTextSize(12);
        b.setMaxLines(1);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setIconPadding(Util.dp(c, 4));
        b.setPadding(Util.dp(c, 8), 0, Util.dp(c, 8), 0);
        return b;
    }

    public static LinearLayout row(Context c, View... views) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER);
        l.setPadding(Util.dp(c, 8), 0, Util.dp(c, 8), 0);
        for (View v : views) {
            if (views.length >= 4 && v instanceof MaterialButton) ((MaterialButton) v).setIcon(null);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(Util.dp(c, 3), 0, Util.dp(c, 3), 0);
            l.addView(v, lp);
        }
        return l;
    }

    public static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(0, Util.dp(c, 6), 0, Util.dp(c, 6));
        return l;
    }

    public static void askText(Context c, String title, String initial, StrCb cb) {
        EditText et = new EditText(c);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        et.setMinLines(2);
        et.setText(initial);
        et.setSelection(et.getText().length());
        FrameLayout fl = new FrameLayout(c);
        int p = Util.dp(c, 22);
        fl.setPadding(p, Util.dp(c, 8), p, 0);
        fl.addView(et, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        androidx.appcompat.app.AlertDialog d = new MaterialAlertDialogBuilder(c).setTitle(title).setView(fl)
                .setPositiveButton("Aceptar", (x, w) -> cb.on(et.getText().toString()))
                .setNegativeButton("Cancelar", null).create();
        d.setOnShowListener(x -> {
            et.requestFocus();
            d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        });
        d.show();
    }

    public static void tint(MaterialButton b, boolean on, Context c) {
        b.setBackgroundTintList(ColorStateList.valueOf(on ? c.getColor(R.color.select) : 0));
    }

    /** Panel de pincel compartido. */
    public static View brushPanel(Context c, EditCanvasView cv, Runnable onModeChange) {
        LinearLayout col = column(c);
        ChipGroup kinds = chips(c, new String[]{"Pincel", "Resaltador", "Borrar trazos"},
                cv.getMode() == EditCanvasView.ERASE ? 2 : cv.highlighter ? 1 : 0, i -> {
                    cv.highlighter = i == 1;
                    cv.setMode(i == 2 ? EditCanvasView.ERASE : EditCanvasView.DRAW);
                    if (onModeChange != null) onModeChange.run();
                });
        col.addView(scrollChips(c, kinds));
        col.addView(colorRow(c, cv.brushColor, v -> {
            cv.brushColor = v;
            if (cv.getMode() == EditCanvasView.ERASE) cv.setMode(EditCanvasView.DRAW);
        }));
        col.addView(slider(c, "Grosor", 1, 80, cv.brushWidthDp, 1, v -> cv.brushWidthDp = v, null));
        return col;
    }

    /** Panel de texto compartido. */
    public static View textPanel(Context c, EditCanvasView cv, Runnable addText, Runnable editText, Runnable deleteText, Runnable changed) {
        LinearLayout col = column(c);
        col.addView(row(c, button(c, "Añadir", R.drawable.ic_add, v -> addText.run()),
                button(c, "Editar", R.drawable.ic_edit, v -> editText.run()),
                button(c, "Quitar", R.drawable.ic_delete, v -> deleteText.run())));
        col.addView(colorRow(c, 0xFFFFFFFF, v -> {
            Overlay.Text t = cv.getSelectedText();
            if (t != null) { t.color = v; cv.invalidate(); changed.run(); }
            lastTextColor = v;
        }));
        col.addView(scrollChips(c, chips(c, new String[]{"Sin fondo", "Fondo oscuro", "Fondo claro", "Fondo de color"}, 0, i -> {
            Overlay.Text t = cv.getSelectedText();
            lastBg = i == 0 ? 0 : i == 1 ? 0xB3000000 : i == 2 ? 0xE6FFFFFF : 0xFF6C5CE7;
            if (t != null) {
                t.bg = lastBg;
                if (i == 2 && t.color == 0xFFFFFFFF) t.color = 0xFF000000;
                cv.invalidate(); changed.run();
            }
        })));
        col.addView(slider(c, "Tamaño", 2, 40, 7, 0, v -> {
            Overlay.Text t = cv.getSelectedText();
            if (t != null) { t.size = v / 100f; cv.invalidate(); }
            lastSize = v / 100f;
        }, changed));
        col.addView(slider(c, "Giro", -180, 180, 0, 1, v -> {
            Overlay.Text t = cv.getSelectedText();
            if (t != null) { t.rotation = v; cv.invalidate(); }
        }, changed));
        return col;
    }

    public static int lastTextColor = 0xFFFFFFFF, lastBg = 0;
    public static float lastSize = 0.07f;

    public static Overlay.Text newText(String s, float nx, float ny) {
        Overlay.Text t = new Overlay.Text();
        t.text = s;
        t.cx = nx;
        t.cy = ny;
        t.color = lastTextColor;
        t.bg = lastBg;
        t.size = lastSize;
        return t;
    }
}
