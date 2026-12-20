package com.melvin.galeria;

import android.app.Activity;
import android.os.Environment;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Selector de álbum destino: todos los álbumes de imágenes, vídeos y audios + "Nuevo álbum". */
public final class AlbumPicker {
    public interface OnPick { void pick(File dir); }

    private AlbumPicker() {}

    public static void show(Activity a, String title, int preferredType, String excludeFolder, OnPick cb) {
        Map<String, Integer> folders = new LinkedHashMap<>();
        int[] order = {preferredType, Media.IMAGE, Media.VIDEO, Media.AUDIO};
        java.util.Set<Integer> done = new java.util.HashSet<>();
        for (int t : order) {
            if (!done.add(t)) continue;
            List<Media> l = MediaRepo.cached(t);
            if (l.isEmpty()) l = MediaRepo.query(a, t);
            for (Media m : l) {
                Integer n = folders.get(m.folder);
                folders.put(m.folder, n == null ? 1 : n + 1);
            }
        }
        List<String> paths = new ArrayList<>();
        for (String f : folders.keySet()) if (!f.equals(excludeFolder)) paths.add(f);
        List<String> labels = new ArrayList<>();
        labels.add("＋  Nuevo álbum…");
        for (String p : paths) labels.add(p);

        ListView lv = new ListView(a);
        AlertDialog[] dlg = new AlertDialog[1];
        lv.setAdapter(new ArrayAdapter<String>(a, 0, labels) {
            @Override public View getView(int pos, View cv, ViewGroup parent) {
                LinearLayout row = (LinearLayout) cv;
                if (row == null) {
                    row = new LinearLayout(a);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    int p = Util.dp(a, 12);
                    row.setPadding(Util.dp(a, 20), p, Util.dp(a, 20), p);
                    ImageView iv = new ImageView(a);
                    iv.setImageResource(R.drawable.ic_folder);
                    iv.setImageTintList(android.content.res.ColorStateList.valueOf(a.getColor(R.color.accent)));
                    row.addView(iv, Util.dp(a, 24), Util.dp(a, 24));
                    LinearLayout col = new LinearLayout(a);
                    col.setOrientation(LinearLayout.VERTICAL);
                    col.setPadding(Util.dp(a, 16), 0, 0, 0);
                    TextView t1 = new TextView(a);
                    t1.setTextSize(16);
                    t1.setTextColor(a.getColor(R.color.text));
                    TextView t2 = new TextView(a);
                    t2.setTextSize(12);
                    t2.setTextColor(a.getColor(R.color.text2));
                    col.addView(t1);
                    col.addView(t2);
                    row.addView(col);
                }
                LinearLayout col = (LinearLayout) row.getChildAt(1);
                TextView t1 = (TextView) col.getChildAt(0), t2 = (TextView) col.getChildAt(1);
                if (pos == 0) {
                    t1.setText("Nuevo álbum…");
                    t2.setText("Crear una carpeta nueva");
                    ((ImageView) row.getChildAt(0)).setImageResource(R.drawable.ic_add);
                } else {
                    String p = paths.get(pos - 1);
                    t1.setText(new File(p).getName());
                    t2.setText(MediaRepo.pretty(p) + " · " + folders.get(p));
                    ((ImageView) row.getChildAt(0)).setImageResource(R.drawable.ic_folder);
                }
                return row;
            }
        });
        lv.setOnItemClickListener((parent, view, pos, id) -> {
            dlg[0].dismiss();
            if (pos == 0) newAlbum(a, preferredType, cb);
            else cb.pick(new File(paths.get(pos - 1)));
        });
        dlg[0] = new MaterialAlertDialogBuilder(a).setTitle(title).setView(lv)
                .setNegativeButton("Cancelar", null).show();
    }

    public static void newAlbum(Activity a, int type, OnPick cb) {
        EditText et = new EditText(a);
        et.setHint("Nombre del álbum");
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        String[] bases = {"Pictures", "DCIM", "Movies", "Music", "Download", "Documents"};
        int def = type == Media.IMAGE ? 0 : type == Media.VIDEO ? 2 : 3;
        android.widget.Spinner sp = new android.widget.Spinner(a);
        android.widget.ArrayAdapter<String> ad = new android.widget.ArrayAdapter<>(a, android.R.layout.simple_spinner_dropdown_item, bases);
        sp.setAdapter(ad);
        sp.setSelection(def);
        TextView lbl = new TextView(a);
        lbl.setText("Dentro de la carpeta:");
        lbl.setTextColor(a.getColor(R.color.text2));
        lbl.setPadding(0, Util.dp(a, 14), 0, 0);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Util.dp(a, 22);
        box.setPadding(p, Util.dp(a, 8), p, 0);
        box.addView(et);
        box.addView(lbl);
        box.addView(sp);
        new MaterialAlertDialogBuilder(a).setTitle("Nuevo álbum")
                .setView(box)
                .setPositiveButton("Crear", (d, w) -> {
                    String name = et.getText().toString().trim().replaceAll("[\\\\/:*?\"<>|]", "_");
                    if (name.isEmpty()) return;
                    File dir = new File(Environment.getExternalStoragePublicDirectory(bases[sp.getSelectedItemPosition()]), name);
                    if (!dir.exists() && !dir.mkdirs()) { FileOps.toast(a, "No se pudo crear el álbum"); return; }
                    cb.pick(dir);
                })
                .setNegativeButton("Cancelar", null).show();
    }
}
