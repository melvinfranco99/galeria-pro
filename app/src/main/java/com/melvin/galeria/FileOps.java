package com.melvin.galeria;

import android.app.Activity;
import android.app.RecoverableSecurityException;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Mover, copiar, eliminar y guardar archivos (sin límite de tamaño: copia por bloques). */
public final class FileOps {
    private FileOps() {}

    public static final ExecutorService io = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());

    public interface Done { void run(int ok, int fail); }

    /** Pide "Acceso a todos los archivos" si hace falta. Devuelve true si ya se puede escribir. */
    public static boolean ensureWrite(Activity a) {
        if (Util.canWriteFiles(a)) return true;
        if (Build.VERSION.SDK_INT >= 30) {
            new MaterialAlertDialogBuilder(a)
                    .setTitle("Permiso necesario")
                    .setMessage("Para mover, copiar, eliminar y guardar archivos en cualquier álbum, Galería Pro necesita «Acceso a todos los archivos».")
                    .setPositiveButton("Conceder", (d, w) -> {
                        try {
                            a.startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:" + a.getPackageName())));
                        } catch (Exception e) {
                            a.startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                        }
                    })
                    .setNegativeButton("Cancelar", null).show();
        } else {
            a.requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    android.Manifest.permission.READ_EXTERNAL_STORAGE}, 7);
        }
        return false;
    }

    public static File unique(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        String base = name, ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) { base = name.substring(0, dot); ext = name.substring(dot); }
        for (int i = 1; ; i++) {
            f = new File(dir, base + " (" + i + ")" + ext);
            if (!f.exists()) return f;
        }
    }

    /** Diálogo de progreso reutilizable. */
    public static final class Progress {
        final AlertDialog dlg;
        final LinearProgressIndicator bar;
        final TextView txt;
        final AtomicBoolean cancelled = new AtomicBoolean();

        public Progress(Activity a, String title) {
            android.widget.LinearLayout l = new android.widget.LinearLayout(a);
            l.setOrientation(android.widget.LinearLayout.VERTICAL);
            int p = Util.dp(a, 22);
            l.setPadding(p, p / 2, p, 0);
            txt = new TextView(a);
            bar = new LinearProgressIndicator(a);
            bar.setMax(1000);
            l.addView(txt);
            l.addView(bar);
            dlg = new MaterialAlertDialogBuilder(a).setTitle(title).setView(l).setCancelable(false)
                    .setNegativeButton("Cancelar", (d, w) -> cancelled.set(true)).show();
        }

        public void update(String t, long done, long total) {
            main.post(() -> {
                txt.setText(t);
                bar.setProgressCompat(total <= 0 ? 0 : (int) (done * 1000 / total), true);
            });
        }

        public void dismiss() { main.post(() -> { try { dlg.dismiss(); } catch (Exception ignored) {} }); }
    }

    /** Mueve o copia una lista de archivos a la carpeta destino. */
    public static void transfer(Activity a, List<Media> items, File destDir, boolean move, Done done) {
        if (!ensureWrite(a)) return;
        Progress pr = new Progress(a, move ? "Moviendo…" : "Copiando…");
        long total = 0;
        for (Media m : items) total += Math.max(1, m.size);
        final long tot = total;
        io.execute(() -> {
            int ok = 0, fail = 0;
            long[] doneBytes = {0};
            List<String> scan = new ArrayList<>();
            if (!destDir.exists()) destDir.mkdirs();
            for (Media m : items) {
                if (pr.cancelled.get()) break;
                try {
                    File src = new File(m.path);
                    if (destDir.getAbsolutePath().equals(src.getParent())) {
                        if (!move) {
                            File dst = unique(destDir, src.getName());
                            copy(src, dst, pr, doneBytes, tot, m.name);
                            scan.add(dst.getAbsolutePath());
                        }
                        ok++;
                        continue;
                    }
                    File dst = unique(destDir, src.getName());
                    pr.update(m.name, doneBytes[0], tot);
                    if (move && src.renameTo(dst)) {
                        doneBytes[0] += m.size;
                    } else {
                        copy(src, dst, pr, doneBytes, tot, m.name);
                        if (move && !src.delete()) throw new IOException("No se pudo borrar el original");
                    }
                    if (move) {
                        // En Android 11+ el renombrado ya actualiza MediaStore (la fila apunta a la ruta nueva).
                        // Solo se elimina la fila si sigue apuntando a la ruta antigua, que ya no existe.
                        removeStaleRow(a, m.uri, src);
                        scan.add(src.getAbsolutePath());
                    }
                    scan.add(dst.getAbsolutePath());
                    ok++;
                } catch (Exception e) {
                    e.printStackTrace();
                    fail++;
                }
            }
            final int fo = ok, ff = fail;
            scanAll(a, scan, () -> {
                pr.dismiss();
                if (done != null) done.run(fo, ff);
            });
        });
    }

    @SuppressWarnings("deprecation")
    private static void removeStaleRow(Context c, Uri uri, File oldFile) {
        if (oldFile.exists()) return;
        try (android.database.Cursor cur = c.getContentResolver().query(uri,
                new String[]{MediaStore.MediaColumns.DATA}, null, null, null)) {
            if (cur == null || !cur.moveToFirst()) return;
            String p = cur.getString(0);
            if (p != null && p.equals(oldFile.getAbsolutePath())) c.getContentResolver().delete(uri, null, null);
        } catch (Exception ignored) {}
    }

    private static void copy(File src, File dst, Progress pr, long[] doneBytes, long total, String label) throws IOException {
        byte[] buf = new byte[1 << 20];
        boolean ok = false;
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dst)) {
            int n;
            long last = 0;
            while ((n = in.read(buf)) > 0) {
                if (pr != null && pr.cancelled.get()) throw new IOException("cancelado");
                out.write(buf, 0, n);
                doneBytes[0] += n;
                if (pr != null && doneBytes[0] - last > (4 << 20)) { last = doneBytes[0]; pr.update(label, doneBytes[0], total); }
            }
            ok = true;
        } finally {
            if (!ok) dst.delete();
        }
        dst.setLastModified(src.lastModified());
    }

    public static void delete(Activity a, List<Media> items, Done done) {
        if (!ensureWrite(a)) return;
        io.execute(() -> {
            int ok = 0, fail = 0;
            List<String> scan = new ArrayList<>();
            for (Media m : items) {
                boolean deleted = false;
                try {
                    if (m.path != null) {
                        File f = new File(m.path);
                        deleted = f.delete() || !f.exists();
                        scan.add(m.path);
                    }
                    try { a.getContentResolver().delete(m.uri, null, null); deleted = true; } catch (Exception ignored) {}
                } catch (Exception e) { e.printStackTrace(); }
                if (deleted) ok++; else fail++;
            }
            int fo = ok, ff = fail;
            scanAll(a, scan, () -> { if (done != null) done.run(fo, ff); });
        });
    }

    public static void scanAll(Context c, List<String> paths, Runnable after) {
        if (paths.isEmpty()) { main.post(after); return; }
        int[] left = {paths.size()};
        MediaScannerConnection.scanFile(c.getApplicationContext(), paths.toArray(new String[0]), null, (p, u) -> {
            synchronized (left) {
                if (--left[0] == 0) main.post(after);
            }
        });
    }

    public static void scan(Context c, String path, Runnable after) {
        List<String> l = new ArrayList<>();
        l.add(path);
        scanAll(c, l, after == null ? () -> {} : after);
    }

    /** Carpeta por defecto para nuevos álbumes y exportaciones. */
    public static File baseDir(int type) {
        String d = type == Media.IMAGE ? Environment.DIRECTORY_PICTURES
                : type == Media.VIDEO ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_MUSIC;
        return Environment.getExternalStoragePublicDirectory(d);
    }

    /** Elige dónde guardar una creación: junto al original si se puede escribir; si no, en la carpeta pública. */
    public static File outputFile(Context c, String srcFolder, int type, String name) {
        File dir = null;
        if (Util.canWriteFiles(c) && srcFolder != null) {
            File d = new File(srcFolder);
            if (d.isDirectory() && d.canWrite()) dir = d;
        }
        if (dir == null && Util.canWriteFiles(c)) {
            dir = new File(baseDir(type), "Galería Pro");
            dir.mkdirs();
        }
        if (dir == null) {
            dir = c.getExternalFilesDir(type == Media.IMAGE ? Environment.DIRECTORY_PICTURES : Environment.DIRECTORY_MOVIES);
        }
        return unique(dir, name);
    }

    /**
     * Si el archivo quedó en la carpeta privada de la app (sin permiso de escritura global),
     * lo publica en MediaStore. Devuelve la ruta/uri final como texto.
     */
    public static Uri publish(Context c, File f, String mime, int type) throws IOException {
        File priv = c.getExternalFilesDir(null);
        if (priv != null && f.getAbsolutePath().startsWith(priv.getParentFile().getAbsolutePath()) && Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, f.getName());
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, (type == Media.IMAGE ? Environment.DIRECTORY_PICTURES : Environment.DIRECTORY_MOVIES) + "/Galería Pro");
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri u = c.getContentResolver().insert(MediaRepo.collection(type), v);
            if (u == null) throw new IOException("No se pudo crear el archivo");
            try (InputStream in = new FileInputStream(f); OutputStream out = c.getContentResolver().openOutputStream(u)) {
                byte[] buf = new byte[1 << 20];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            v.clear();
            v.put(MediaStore.MediaColumns.IS_PENDING, 0);
            c.getContentResolver().update(u, v, null, null);
            f.delete();
            return u;
        }
        scan(c, f.getAbsolutePath(), null);
        return Uri.fromFile(f);
    }

    public static void toast(Context c, String s) {
        main.post(() -> Toast.makeText(c, s, Toast.LENGTH_SHORT).show());
    }

    public static void share(Activity a, List<Media> items) {
        if (items.isEmpty()) return;
        Intent i;
        if (items.size() == 1) {
            i = new Intent(Intent.ACTION_SEND);
            i.putExtra(Intent.EXTRA_STREAM, items.get(0).uri);
            i.setType(items.get(0).mime != null ? items.get(0).mime : "*/*");
        } else {
            i = new Intent(Intent.ACTION_SEND_MULTIPLE);
            ArrayList<Uri> uris = new ArrayList<>();
            for (Media m : items) uris.add(m.uri);
            i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
            i.setType("*/*");
        }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        a.startActivity(Intent.createChooser(i, "Compartir"));
    }

    static boolean isRecoverable(Exception e) {
        return Build.VERSION.SDK_INT >= 29 && e instanceof RecoverableSecurityException;
    }
}
