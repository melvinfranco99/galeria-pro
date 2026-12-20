package com.melvin.galeria;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {
    private int type = Media.IMAGE;
    private RecyclerView list;
    private TextView empty;
    private View loading, banner;
    private final List<Album> albums = new ArrayList<>();
    private AlbumAdapter adapter;
    private MaterialToolbar toolbar;
    private boolean asked;

    @Override protected void onCreate(Bundle b) {
        Util.applyTheme(this);
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        toolbar = findViewById(R.id.toolbar);
        list = findViewById(R.id.list);
        empty = findViewById(R.id.empty);
        loading = findViewById(R.id.loading);
        banner = findViewById(R.id.banner);
        findViewById(R.id.bannerBtn).setOnClickListener(v -> FileOps.ensureWrite(this));

        type = Util.prefs(this).getInt("tab", Media.IMAGE);
        int span = getResources().getConfiguration().screenWidthDp >= 600 ? 4 : 2;
        list.setLayoutManager(new GridLayoutManager(this, span));
        adapter = new AlbumAdapter();
        list.setAdapter(adapter);

        BottomNavigationView nav = findViewById(R.id.nav);
        nav.setSelectedItemId(type == Media.IMAGE ? R.id.nav_images : type == Media.VIDEO ? R.id.nav_videos : R.id.nav_audio);
        nav.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            type = id == R.id.nav_images ? Media.IMAGE : id == R.id.nav_videos ? Media.VIDEO : Media.AUDIO;
            Util.prefs(this).edit().putInt("tab", type).apply();
            reload();
            return true;
        });

        Menu m = toolbar.getMenu();
        MenuItem theme = m.add(0, 1, 0, "Tema");
        theme.setIcon(Util.themeIcon(this));
        theme.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        MenuItem newAlbum = m.add(0, 2, 0, "Nuevo álbum");
        newAlbum.setIcon(R.drawable.ic_add);
        newAlbum.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        m.add(0, 3, 0, "Actualizar");
        m.add(0, 4, 0, "Acerca de");
        toolbar.setOnMenuItemClickListener(it -> {
            switch (it.getItemId()) {
                case 1:
                    int mode = Util.cycleTheme(this);
                    FileOps.toast(this, Util.themeName(mode));
                    return true;
                case 2:
                    if (FileOps.ensureWrite(this)) AlbumPicker.newAlbum(this, type, dir ->
                            FileOps.toast(this, "Álbum creado. Mueve o copia archivos a «" + dir.getName() + "»"));
                    return true;
                case 3:
                    ThumbLoader.clear();
                    reload();
                    return true;
                case 4:
                    new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                            .setTitle("Galería Pro 1.0")
                            .setMessage("Galería con álbumes de imágenes, vídeos y audios, editor de fotos y editor de vídeo (recorte, unión, texto y dibujo).\n\nSin anuncios ni conexión a Internet.")
                            .setPositiveButton("OK", null).show();
                    return true;
            }
            return false;
        });
        requestPerms();
    }

    private void requestPerms() {
        List<String> need = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33) {
            need.add(android.Manifest.permission.READ_MEDIA_IMAGES);
            need.add(android.Manifest.permission.READ_MEDIA_VIDEO);
            need.add(android.Manifest.permission.READ_MEDIA_AUDIO);
            need.add(android.Manifest.permission.POST_NOTIFICATIONS);
        } else {
            need.add(android.Manifest.permission.READ_EXTERNAL_STORAGE);
            if (Build.VERSION.SDK_INT <= 29) need.add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
        }
        List<String> missing = new ArrayList<>();
        for (String p : need) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) missing.add(p);
        if (!missing.isEmpty() && !asked) {
            asked = true;
            requestPermissions(missing.toArray(new String[0]), 1);
        }
    }

    @Override public void onRequestPermissionsResult(int rc, @NonNull String[] p, @NonNull int[] r) {
        super.onRequestPermissionsResult(rc, p, r);
        reload();
    }

    @Override protected void onResume() {
        super.onResume();
        banner.setVisibility(Util.canWriteFiles(this) ? View.GONE : View.VISIBLE);
        reload();
    }

    private boolean canRead() {
        if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) return true;
        String p = Build.VERSION.SDK_INT >= 33
                ? (type == Media.IMAGE ? android.Manifest.permission.READ_MEDIA_IMAGES
                : type == Media.VIDEO ? android.Manifest.permission.READ_MEDIA_VIDEO : android.Manifest.permission.READ_MEDIA_AUDIO)
                : android.Manifest.permission.READ_EXTERNAL_STORAGE;
        boolean ok = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
        if (!ok && Build.VERSION.SDK_INT >= 34 && type != Media.AUDIO)
            ok = checkSelfPermission("android.permission.READ_MEDIA_VISUAL_USER_SELECTED") == PackageManager.PERMISSION_GRANTED;
        return ok;
    }

    private int loadGen;

    private void reload() {
        toolbar.setSubtitle(Util.typeName(type));
        if (toolbar.getMenu().findItem(1) != null) toolbar.getMenu().findItem(1).setIcon(Util.themeIcon(this));
        if (!canRead()) {
            albums.clear();
            adapter.notifyDataSetChanged();
            empty.setVisibility(View.VISIBLE);
            empty.setText("Galería Pro necesita permiso para leer tus " + Util.typeName(type).toLowerCase() + ".\n\nToca aquí para concederlo.");
            empty.setOnClickListener(v -> { asked = false; requestPerms(); if (Build.VERSION.SDK_INT >= 30) FileOps.ensureWrite(this); });
            return;
        }
        empty.setOnClickListener(null);
        final int t = type, gen = ++loadGen;
        if (albums.isEmpty()) loading.setVisibility(View.VISIBLE);
        Executors.newSingleThreadExecutor().execute(() -> {
            List<Media> all = MediaRepo.query(getApplicationContext(), t);
            List<Album> res = MediaRepo.albums(all);
            runOnUiThread(() -> {
                if (gen != loadGen || isFinishing()) return;
                loading.setVisibility(View.GONE);
                albums.clear();
                albums.addAll(res);
                adapter.notifyDataSetChanged();
                empty.setVisibility(res.isEmpty() ? View.VISIBLE : View.GONE);
                empty.setText("No hay " + Util.typeName(t).toLowerCase() + " en este dispositivo.");
                int n = all.size();
                toolbar.setSubtitle(Util.typeName(t) + " · " + n + " archivo" + (n == 1 ? "" : "s") + " · " + (res.isEmpty() ? 0 : res.size() - 1) + " álbumes");
            });
        });
    }

    class AlbumAdapter extends RecyclerView.Adapter<AlbumAdapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            ImageView img, ph;
            TextView name, sub;
            VH(View v) {
                super(v);
                img = v.findViewById(R.id.img);
                ph = v.findViewById(R.id.placeholder);
                name = v.findViewById(R.id.name);
                sub = v.findViewById(R.id.sub);
            }
        }

        @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
            return new VH(LayoutInflater.from(p.getContext()).inflate(R.layout.item_album, p, false));
        }

        @Override public void onBindViewHolder(@NonNull VH h, int pos) {
            Album a = albums.get(pos);
            h.name.setText(a.name);
            String path = a.folder.isEmpty() ? "Todas las carpetas" : MediaRepo.pretty(a.folder);
            h.sub.setText(a.items.size() + " · " + Util.size(a.totalSize) + " · " + path);
            h.ph.setImageResource(type == Media.IMAGE ? R.drawable.ic_image : type == Media.VIDEO ? R.drawable.ic_video : R.drawable.ic_audio);
            Media c = a.cover();
            if (c != null) ThumbLoader.load(MainActivity.this, c, h.img, 360);
            h.itemView.setOnClickListener(v -> {
                Intent i = new Intent(MainActivity.this, AlbumActivity.class);
                i.putExtra("type", type);
                i.putExtra("folder", a.folder);
                i.putExtra("name", a.name);
                startActivity(i);
            });
        }

        @Override public int getItemCount() { return albums.size(); }
    }
}
