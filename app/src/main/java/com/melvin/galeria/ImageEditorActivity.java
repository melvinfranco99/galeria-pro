package com.melvin.galeria;

import android.graphics.Bitmap;
import android.graphics.ColorMatrix;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.slider.Slider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ImageEditorActivity extends AppCompatActivity implements EditCanvasView.Listener {
    private EditCanvasView cv;
    private FrameLayout panel;
    private TextView hint;
    private MaterialToolbar toolbar;
    private MaterialButtonToggleGroup tools;
    private Uri uri;
    private String folder, name, mime;
    private final List<Object> history = new ArrayList<>();
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private boolean dirty;
    private int snapCounter;

    // ajustes: brillo, contraste, saturación, calidez, viñeta-no, filtro
    private float bright, contrast, sat, warm;
    private int filter;

    private static class Snapshot {
        File file; int w, h; Overlay overlay; float[] adj;
    }

    @Override protected void onCreate(Bundle b) {
        Util.applyTheme(this);
        super.onCreate(b);
        setContentView(R.layout.activity_image_editor);
        cv = findViewById(R.id.canvas);
        panel = findViewById(R.id.panel);
        hint = findViewById(R.id.hint);
        toolbar = findViewById(R.id.toolbar);
        tools = findViewById(R.id.tools);
        cv.setListener(this);
        uri = getIntent().getData();
        folder = getIntent().getStringExtra("folder");
        name = getIntent().getStringExtra("name");
        mime = getIntent().getStringExtra("mime");
        if (uri == null) { finish(); return; }
        if (mime == null) mime = getContentResolver().getType(uri);
        if (name == null) name = "imagen.jpg";

        Menu m = toolbar.getMenu();
        m.add(0, 1, 0, "Deshacer").setIcon(R.drawable.ic_undo).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        m.add(0, 2, 0, "Guardar").setIcon(R.drawable.ic_save).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        for (int i = 0; i < m.size(); i++) m.getItem(i).getIcon().setTint(getColor(R.color.text));
        toolbar.getNavigationIcon().setTint(getColor(R.color.text));
        toolbar.setOnMenuItemClickListener(it -> {
            if (it.getItemId() == 1) undo(); else saveDialog();
            return true;
        });
        toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (!dirty && history.isEmpty()) { finish(); return; }
                new MaterialAlertDialogBuilder(ImageEditorActivity.this).setTitle("¿Descartar cambios?")
                        .setPositiveButton("Descartar", (d, w) -> finish())
                        .setNegativeButton("Seguir editando", null).show();
            }
        });
        tools.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) { if (g.getCheckedButtonId() == View.NO_ID) showTool(View.NO_ID); return; }
            showTool(id);
        });

        long maxMem = Runtime.getRuntime().maxMemory();
        int maxSide = maxMem >= 400L * 1024 * 1024 ? 6000 : maxMem >= 250L * 1024 * 1024 ? 4096 : 3000;
        exec.execute(() -> {
            try {
                Bitmap bm = ImageIO.decode(this, uri, maxSide, true);
                runOnUiThread(() -> {
                    findViewById(R.id.loading).setVisibility(View.GONE);
                    cv.setBase(bm);
                    toolbar.setSubtitle(bm.getWidth() + " × " + bm.getHeight());
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    FileOps.toast(this, "No se pudo abrir la imagen: " + t.getMessage());
                    finish();
                });
            }
        });
    }

    private void showHint(String s) {
        hint.setVisibility(s == null ? View.GONE : View.VISIBLE);
        hint.setText(s);
    }

    private void showTool(int id) {
        panel.removeAllViews();
        if (cv.getMode() == EditCanvasView.CROP && id != R.id.tCrop) cv.resetCrop();
        cv.setMode(EditCanvasView.NONE);
        showHint(null);
        if (id == R.id.tCrop) {
            cv.setMode(EditCanvasView.CROP);
            cv.resetCrop();
            Bitmap base = cv.getBase();
            float orig = base == null ? 1 : base.getWidth() / (float) base.getHeight();
            float[] ratios = {0, orig, 1, 4 / 3f, 3 / 4f, 16 / 9f, 9 / 16f, 3 / 2f, 2 / 3f};
            LinearLayout2 col = new LinearLayout2(this);
            col.addView(Tools.scrollChips(this, Tools.chips(this,
                    new String[]{"Libre", "Original", "1:1", "4:3", "3:4", "16:9", "9:16", "3:2", "2:3"}, 0,
                    i -> cv.setCropRatio(ratios[i]))));
            col.addView(Tools.row(this,
                    Tools.button(this, "Restablecer", R.drawable.ic_undo, v -> cv.resetCrop()),
                    Tools.button(this, "Aplicar recorte", R.drawable.ic_check, v -> applyCrop())));
            panel.addView(col);
            showHint("Arrastra las esquinas o los bordes");
        } else if (id == R.id.tRotate) {
            panel.addView(Tools.row(this,
                    Tools.button(this, "−90°", R.drawable.ic_undo, v -> transform(-90, false, false)),
                    Tools.button(this, "+90°", R.drawable.ic_redo, v -> transform(90, false, false)),
                    Tools.button(this, "Voltear H", R.drawable.ic_flip, v -> transform(0, true, false)),
                    Tools.button(this, "Voltear V", R.drawable.ic_flip, v -> transform(0, false, true))));
        } else if (id == R.id.tDraw) {
            cv.setMode(EditCanvasView.DRAW);
            panel.addView(Tools.brushPanel(this, cv, null));
        } else if (id == R.id.tText) {
            cv.setMode(EditCanvasView.TEXT);
            panel.addView(Tools.textPanel(this, cv,
                    () -> onAddTextAt(0.5f, 0.5f),
                    () -> { if (cv.getSelectedText() != null) onTextEdit(cv.getSelectedText()); else FileOps.toast(this, "Toca un texto para seleccionarlo"); },
                    this::deleteText, () -> dirty = true));
            showHint("Toca para añadir texto · arrastra para mover · pellizca para escalar");
        } else if (id == R.id.tAdjust) {
            panel.addView(adjustPanel());
        }
    }

    /** LinearLayout vertical simple. */
    static class LinearLayout2 extends android.widget.LinearLayout {
        LinearLayout2(android.content.Context c) { super(c); setOrientation(VERTICAL); setPadding(0, Util.dp(c, 6), 0, Util.dp(c, 6)); }
    }

    // ---------- Ajustes ----------
    private float[] adjVals() { return new float[]{bright, contrast, sat, warm, filter}; }

    private void setAdj(float[] a) {
        bright = a[0]; contrast = a[1]; sat = a[2]; warm = a[3]; filter = (int) a[4];
        applyAdjust();
    }

    private float[] adjStart;

    private View adjustPanel() {
        LinearLayout2 col = new LinearLayout2(this);
        Runnable start = () -> { if (adjStart == null) adjStart = adjVals(); };
        Runnable stop = () -> {
            if (adjStart != null) { history.add(new Object[]{"adjust", adjStart}); adjStart = null; dirty = true; }
        };
        col.addView(Tools.scrollChips(this, Tools.chips(this,
                new String[]{"Original", "B/N", "Sepia", "Vívido", "Frío", "Cálido", "Vintage", "Dramático"}, filter, i -> {
                    history.add(new Object[]{"adjust", adjVals()});
                    filter = i;
                    applyAdjust();
                    dirty = true;
                })));
        col.addView(Tools.slider(this, "Brillo", -100, 100, bright, 1, v -> { start.run(); bright = v; applyAdjust(); }, stop));
        col.addView(Tools.slider(this, "Contraste", -100, 100, contrast, 1, v -> { start.run(); contrast = v; applyAdjust(); }, stop));
        col.addView(Tools.slider(this, "Saturación", -100, 100, sat, 1, v -> { start.run(); sat = v; applyAdjust(); }, stop));
        col.addView(Tools.slider(this, "Calidez", -100, 100, warm, 1, v -> { start.run(); warm = v; applyAdjust(); }, stop));
        return col;
    }

    private ColorMatrix buildMatrix() {
        if (bright == 0 && contrast == 0 && sat == 0 && warm == 0 && filter == 0) return null;
        ColorMatrix cm = new ColorMatrix();
        switch (filter) {
            case 1: cm.setSaturation(0); break;
            case 2: cm.setSaturation(0); cm.postConcat(new ColorMatrix(new float[]{
                    1, 0, 0, 0, 40, 0, 1, 0, 0, 20, 0, 0, 1, 0, -20, 0, 0, 0, 1, 0})); break;
            case 3: cm.setSaturation(1.5f); break;
            case 4: cm.set(new float[]{0.9f, 0, 0, 0, 0, 0, 1, 0, 0, 5, 0, 0, 1.15f, 0, 20, 0, 0, 0, 1, 0}); break;
            case 5: cm.set(new float[]{1.12f, 0, 0, 0, 15, 0, 1.02f, 0, 0, 5, 0, 0, 0.85f, 0, -10, 0, 0, 0, 1, 0}); break;
            case 6: cm.setSaturation(0.6f); cm.postConcat(new ColorMatrix(new float[]{
                    0.9f, 0, 0, 0, 30, 0, 0.85f, 0, 0, 25, 0, 0, 0.7f, 0, 20, 0, 0, 0, 1, 0})); break;
            case 7: cm.setSaturation(1.2f); cm.postConcat(contrastM(1.35f)); break;
        }
        ColorMatrix s = new ColorMatrix();
        s.setSaturation(1 + sat / 100f);
        cm.postConcat(s);
        cm.postConcat(contrastM(1 + contrast / 100f));
        float bb = bright * 1.2f;
        cm.postConcat(new ColorMatrix(new float[]{1, 0, 0, 0, bb + warm * 0.25f, 0, 1, 0, 0, bb, 0, 0, 1, 0, bb - warm * 0.25f, 0, 0, 0, 1, 0}));
        return cm;
    }

    private static ColorMatrix contrastM(float c) {
        float t = 128 * (1 - c);
        return new ColorMatrix(new float[]{c, 0, 0, 0, t, 0, c, 0, 0, t, 0, 0, c, 0, t, 0, 0, 0, 1, 0});
    }

    private void applyAdjust() { cv.setColorMatrix(buildMatrix()); }

    // ---------- Texto ----------
    @Override public void onAddTextAt(float nx, float ny) {
        Tools.askText(this, "Añadir texto", "", s -> {
            if (s.trim().isEmpty()) return;
            Overlay.Text t = Tools.newText(s, nx, ny);
            cv.overlay.texts.add(t);
            cv.selectText(t);
            history.add(t);
            dirty = true;
        });
    }

    @Override public void onTextEdit(Overlay.Text t) {
        Tools.askText(this, "Editar texto", t.text, s -> {
            history.add(new Object[]{"textedit", t, t.copy()});
            t.text = s;
            cv.invalidate();
        });
    }

    private void deleteText() {
        Overlay.Text t = cv.getSelectedText();
        if (t == null) { FileOps.toast(this, "Toca un texto para seleccionarlo"); return; }
        int idx = cv.overlay.texts.indexOf(t);
        cv.overlay.texts.remove(t);
        history.add(new Object[]{"textdel", t, idx});
        cv.selectText(null);
    }

    @Override public void onTextSelected(Overlay.Text t) {}

    @Override public void onChanged(Object entry) {
        history.add(entry);
        dirty = true;
    }

    // ---------- Operaciones destructivas ----------
    private Snapshot snapshot() throws Exception {
        Bitmap b = cv.getBase();
        Snapshot s = new Snapshot();
        s.w = b.getWidth(); s.h = b.getHeight();
        s.overlay = cv.overlay.copy();
        s.adj = adjVals();
        s.file = new File(getCacheDir(), "snap" + (snapCounter++) + ".raw");
        try (RandomAccessFile raf = new RandomAccessFile(s.file, "rw"); FileChannel ch = raf.getChannel()) {
            ByteBuffer buf = ByteBuffer.allocateDirect(b.getByteCount());
            b.copyPixelsToBuffer(buf);
            buf.rewind();
            ch.write(buf);
        }
        return s;
    }

    private Bitmap restore(Snapshot s) throws Exception {
        Bitmap b = Bitmap.createBitmap(s.w, s.h, Bitmap.Config.ARGB_8888);
        try (RandomAccessFile raf = new RandomAccessFile(s.file, "r"); FileChannel ch = raf.getChannel()) {
            ByteBuffer buf = ch.map(FileChannel.MapMode.READ_ONLY, 0, ch.size());
            b.copyPixelsFromBuffer(buf);
        }
        s.file.delete();
        return b;
    }

    private interface BitmapOp { Bitmap apply(Bitmap flat); }

    /** Aplana (ajustes + dibujos + textos) y aplica una operación, guardando una instantánea para deshacer. */
    private void destructive(BitmapOp op) {
        if (cv.getBase() == null) return;
        findViewById(R.id.loading).setVisibility(View.VISIBLE);
        exec.execute(() -> {
            try {
                Snapshot s = snapshot();
                Bitmap flat = cv.renderFull();
                Bitmap res = op.apply(flat);
                if (res != flat) flat.recycle();
                runOnUiThread(() -> {
                    Bitmap old = cv.getBase();
                    List<Object> keep = new ArrayList<>();
                    for (Object o : history) if (o instanceof Snapshot) keep.add(o);
                    history.clear();
                    history.addAll(keep);
                    history.add(s);
                    cv.overlay.clear();
                    cv.selectText(null);
                    bright = contrast = sat = warm = 0; filter = 0;
                    applyAdjust();
                    cv.setBase(res);
                    if (old != null && old != res) old.recycle();
                    toolbar.setSubtitle(res.getWidth() + " × " + res.getHeight());
                    findViewById(R.id.loading).setVisibility(View.GONE);
                    dirty = true;
                    if (tools.getCheckedButtonId() == R.id.tAdjust) showTool(R.id.tAdjust);
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    findViewById(R.id.loading).setVisibility(View.GONE);
                    FileOps.toast(this, "Error: " + t.getMessage());
                });
            }
        });
    }

    private void applyCrop() {
        if (!cv.hasCrop()) { FileOps.toast(this, "Ajusta el marco de recorte primero"); return; }
        android.graphics.RectF c = new android.graphics.RectF(cv.crop);
        destructive(flat -> {
            int x = Math.round(c.left * flat.getWidth()), y = Math.round(c.top * flat.getHeight());
            int w = Math.max(1, Math.min(flat.getWidth() - x, Math.round(c.width() * flat.getWidth())));
            int h = Math.max(1, Math.min(flat.getHeight() - y, Math.round(c.height() * flat.getHeight())));
            return Bitmap.createBitmap(flat, x, y, w, h).copy(Bitmap.Config.ARGB_8888, true);
        });
        cv.resetCrop();
    }

    private void transform(int deg, boolean flipH, boolean flipV) {
        destructive(flat -> {
            Matrix m = new Matrix();
            if (deg != 0) m.postRotate(deg);
            if (flipH) m.postScale(-1, 1);
            if (flipV) m.postScale(1, -1);
            return Bitmap.createBitmap(flat, 0, 0, flat.getWidth(), flat.getHeight(), m, true).copy(Bitmap.Config.ARGB_8888, true);
        });
    }

    // ---------- Deshacer ----------
    private void undo() {
        if (history.isEmpty()) { FileOps.toast(this, "Nada que deshacer"); return; }
        Object e = history.remove(history.size() - 1);
        if (e instanceof Overlay.Stroke) cv.overlay.strokes.remove(e);
        else if (e instanceof Overlay.Text) { cv.overlay.texts.remove(e); cv.selectText(null); }
        else if (e instanceof Snapshot) {
            Snapshot s = (Snapshot) e;
            try {
                Bitmap b = restore(s);
                Bitmap old = cv.getBase();
                cv.overlay.clear();
                cv.overlay.strokes.addAll(s.overlay.strokes);
                cv.overlay.texts.addAll(s.overlay.texts);
                // las entradas de historial anteriores apuntan a objetos antiguos: sustituye por copias
                remapHistory(s.overlay);
                setAdj(s.adj);
                cv.setBase(b);
                if (old != null) old.recycle();
                toolbar.setSubtitle(b.getWidth() + " × " + b.getHeight());
            } catch (Exception ex) { FileOps.toast(this, "No se pudo deshacer"); }
        } else if (e instanceof Object[]) {
            Object[] a = (Object[]) e;
            switch ((String) a[0]) {
                case "erase": cv.overlay.strokes.add(Math.min((int) a[2], cv.overlay.strokes.size()), (Overlay.Stroke) a[1]); break;
                case "textmove": { Overlay.Text t = (Overlay.Text) a[1]; t.cx = (float) a[2]; t.cy = (float) a[3]; t.size = (float) a[4]; break; }
                case "textedit": { Overlay.Text t = (Overlay.Text) a[1], o = (Overlay.Text) a[2]; t.text = o.text; t.color = o.color; t.bg = o.bg; break; }
                case "textdel": cv.overlay.texts.add(Math.min((int) a[2], cv.overlay.texts.size()), (Overlay.Text) a[1]); break;
                case "adjust": setAdj((float[]) a[1]); if (tools.getCheckedButtonId() == R.id.tAdjust) showTool(R.id.tAdjust); break;
            }
        }
        cv.invalidate();
    }

    /** Tras restaurar una instantánea, las entradas del historial deben apuntar a las copias restauradas. */
    private void remapHistory(Overlay restored) {
        // Las copias conservan el orden: se emparejan por índice con las originales del historial.
        // Simplificación segura: se descartan entradas de trazos/textos previos (ya están en la capa restaurada).
        List<Object> keep = new ArrayList<>();
        for (Object o : history) if (o instanceof Snapshot) keep.add(o);
        history.clear();
        history.addAll(keep);
    }

    // ---------- Guardar ----------
    private void saveDialog() {
        if (cv.getBase() == null) return;
        String[] opts = {"Guardar como copia", "Sobrescribir el original"};
        new MaterialAlertDialogBuilder(this).setTitle("Guardar")
                .setItems(opts, (d, w) -> save(w == 1)).show();
    }

    private void save(boolean overwrite) {
        if (overwrite && !FileOps.ensureWrite(this)) return;
        findViewById(R.id.loading).setVisibility(View.VISIBLE);
        exec.execute(() -> {
            try {
                Bitmap out = cv.renderFull();
                String m = mime == null ? "image/jpeg" : mime;
                Bitmap.CompressFormat fmt;
                String ext;
                if (m.equals("image/png")) { fmt = Bitmap.CompressFormat.PNG; ext = ".png"; }
                else if (m.equals("image/webp")) { fmt = Bitmap.CompressFormat.WEBP; ext = ".webp"; }
                else { fmt = Bitmap.CompressFormat.JPEG; ext = ".jpg"; m = "image/jpeg"; }
                String base = name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : name;
                String result;
                if (overwrite) {
                    File f = new File(folder, name);
                    if (!ext.equalsIgnoreCase(name.substring(name.lastIndexOf('.') < 0 ? name.length() : name.lastIndexOf('.'))) && !(ext.equals(".jpg") && name.toLowerCase().endsWith(".jpeg"))) {
                        // formato distinto (p. ej. HEIC): se guarda como copia junto al original
                        f = FileOps.unique(new File(folder), base + ext);
                    }
                    File tmp = new File(f.getParentFile(), "." + f.getName() + ".tmp");
                    try (OutputStream os = new FileOutputStream(tmp)) { out.compress(fmt, 95, os); }
                    if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) throw new Exception("No se pudo reemplazar"); }
                    FileOps.scan(this, f.getAbsolutePath(), null);
                    result = f.getName();
                } else {
                    String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
                    File f = FileOps.outputFile(this, folder, Media.IMAGE, base + "_edit_" + stamp + ext);
                    try (OutputStream os = new FileOutputStream(f)) { out.compress(fmt, 95, os); }
                    FileOps.publish(this, f, m, Media.IMAGE);
                    result = f.getName();
                }
                out.recycle();
                Session.dirty = true;
                runOnUiThread(() -> {
                    findViewById(R.id.loading).setVisibility(View.GONE);
                    FileOps.toast(this, "Guardado: " + result);
                    dirty = false;
                    history.clear();
                    finish();
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    findViewById(R.id.loading).setVisibility(View.GONE);
                    new MaterialAlertDialogBuilder(this).setTitle("No se pudo guardar")
                            .setMessage(String.valueOf(t.getMessage())).setPositiveButton("OK", null).show();
                });
            }
        });
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        exec.shutdown();
        for (Object o : history) if (o instanceof Snapshot) ((Snapshot) o).file.delete();
    }
}
