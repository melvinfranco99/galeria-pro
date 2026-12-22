package com.melvin.galeria;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;

public class AlbumActivity extends AppCompatActivity {
    private int type;
    private String folder, name;
    private final List<Media> items = new ArrayList<>();
    private final Set<Long> selected = new LinkedHashSet<>();
    private boolean selecting;
    private MaterialToolbar toolbar;
    private RecyclerView list;
    private Adapter adapter;
    private int span;
    private int sortMode;
    private boolean pickingMerge;

    @Override protected void onCreate(Bundle b) {
        Util.applyTheme(this);
        super.onCreate(b);
        setContentView(R.layout.activity_album);
        type = getIntent().getIntExtra("type", Media.IMAGE);
        folder = getIntent().getStringExtra("folder");
        name = getIntent().getStringExtra("name");
        toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        list = findViewById(R.id.list);
        sortMode = Util.prefs(this).getInt("sort", 0);
        span = Util.prefs(this).getInt("span", 4);
        if (type == Media.AUDIO) list.setLayoutManager(new LinearLayoutManager(this));
        else list.setLayoutManager(new GridLayoutManager(this, span));
        adapter = new Adapter();
        list.setAdapter(adapter);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (selecting) exitSelection(); else finish();
            }
        });
        toolbar.setOnMenuItemClickListener(it -> { onMenu(it.getItemId()); return true; });
        load(false);
        updateToolbar();
    }

    @Override protected void onResume() {
        super.onResume();
        if (Session.dirty) { Session.dirty = false; load(true); }
    }

    private void load(boolean requery) {
        Executors.newSingleThreadExecutor().execute(() -> {
            if (requery || MediaRepo.cached(type).isEmpty()) MediaRepo.query(getApplicationContext(), type);
            List<Media> res = MediaRepo.inFolder(type, folder);
            sort(res);
            runOnUiThread(() -> {
                items.clear();
                items.addAll(res);
                selected.retainAll(ids());
                adapter.notifyDataSetChanged();
                findViewById(R.id.empty).setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
                updateToolbar();
            });
        });
    }

    private Set<Long> ids() {
        Set<Long> s = new LinkedHashSet<>();
        for (Media m : items) s.add(m.id);
        return s;
    }

    private void sort(List<Media> l) {
        Comparator<Media> c;
        switch (sortMode) {
            case 1: c = (a, b) -> Long.compare(a.dateModified, b.dateModified); break;
            case 2: c = (a, b) -> a.name.compareToIgnoreCase(b.name); break;
            case 3: c = (a, b) -> Long.compare(b.size, a.size); break;
            case 4: c = (a, b) -> Long.compare(b.duration, a.duration); break;
            default: c = (a, b) -> Long.compare(b.dateModified, a.dateModified);
        }
        Collections.sort(l, c);
    }

    private void updateToolbar() {
        toolbar.getMenu().clear();
        if (selecting) {
            toolbar.inflateMenu(R.menu.album_sel);
            toolbar.setTitle(pickingMerge ? "Elige vídeos a unir (" + selected.size() + ")" : selected.size() + " seleccionado" + (selected.size() == 1 ? "" : "s"));
            toolbar.setSubtitle(null);
            toolbar.setNavigationIcon(R.drawable.ic_close);
            toolbar.getMenu().findItem(R.id.s_merge).setVisible(type == Media.VIDEO);
            if (pickingMerge) {
                toolbar.getMenu().findItem(R.id.s_merge).setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS);
            }
        } else {
            toolbar.inflateMenu(R.menu.album);
            toolbar.setTitle(name);
            long total = 0;
            for (Media m : items) total += m.size;
            toolbar.setSubtitle(items.size() + " elementos · " + Util.size(total));
            toolbar.setNavigationIcon(R.drawable.ic_back);
            toolbar.getMenu().findItem(R.id.m_merge_pick).setVisible(type == Media.VIDEO);
            toolbar.getMenu().findItem(R.id.m_grid).setVisible(type != Media.AUDIO);
            toolbar.getMenu().findItem(R.id.m_play_all).setVisible(type == Media.AUDIO);
            toolbar.getMenu().findItem(R.id.m_hide_album).setVisible(!folder.isEmpty());
        }
    }

    private void exitSelection() {
        selecting = false;
        pickingMerge = false;
        selected.clear();
        adapter.notifyDataSetChanged();
        updateToolbar();
    }

    private List<Media> selection() {
        List<Media> l = new ArrayList<>();
        for (Media m : items) if (selected.contains(m.id)) l.add(m);
        return l;
    }

    private void onMenu(int id) {
        if (id == R.id.m_select) {
            selecting = true; adapter.notifyDataSetChanged(); updateToolbar();
        } else if (id == R.id.m_merge_pick) {
            selecting = true; pickingMerge = true; adapter.notifyDataSetChanged(); updateToolbar();
            FileOps.toast(this, "Toca los vídeos en el orden en que quieras unirlos");
        } else if (id == R.id.m_sort) {
            String[] opts = type == Media.IMAGE
                    ? new String[]{"Más recientes", "Más antiguos", "Nombre", "Tamaño"}
                    : new String[]{"Más recientes", "Más antiguos", "Nombre", "Tamaño", "Duración"};
            new MaterialAlertDialogBuilder(this).setTitle("Ordenar por")
                    .setSingleChoiceItems(opts, Math.min(sortMode, opts.length - 1), (d, w) -> {
                        sortMode = w; Util.prefs(this).edit().putInt("sort", w).apply();
                        d.dismiss(); sort(items); adapter.notifyDataSetChanged();
                    }).show();
        } else if (id == R.id.m_grid) {
            span = span >= 6 ? 2 : span + 1;
            Util.prefs(this).edit().putInt("span", span).apply();
            ((GridLayoutManager) list.getLayoutManager()).setSpanCount(span);
        } else if (id == R.id.m_play_all) {
            openPlayer(0);
        } else if (id == R.id.s_all) {
            if (selected.size() == items.size()) selected.clear(); else selected.addAll(ids());
            adapter.notifyDataSetChanged(); updateToolbar();
        } else if (id == R.id.s_move || id == R.id.s_copy) {
            List<Media> sel = selection();
            if (sel.isEmpty()) return;
            boolean move = id == R.id.s_move;
            AlbumPicker.show(this, (move ? "Mover " : "Copiar ") + sel.size() + " a…", type, move ? folder : null, dir ->
                    FileOps.transfer(this, sel, dir, move, (ok, fail) -> {
                        FileOps.toast(this, (move ? "Movidos: " : "Copiados: ") + ok + (fail > 0 ? " · Errores: " + fail : "") + " → " + dir.getName());
                        exitSelection();
                        load(true);
                    }));
        } else if (id == R.id.s_hide) {
            List<Media> sel = selection();
            if (sel.isEmpty()) return;
            Hidden.hideFiles(this, sel);
            FileOps.toast(this, "Ocultados: " + sel.size() + ". Desocúltalos en ⋮ › Elementos ocultos (pantalla principal)");
            exitSelection();
            load(true);
        } else if (id == R.id.m_hide_album) {
            if (folder.isEmpty()) { FileOps.toast(this, "El álbum «Todos» no se puede ocultar"); return; }
            Hidden.hideFolder(this, folder);
            FileOps.toast(this, "Álbum oculto. Desocúltalo en ⋮ › Elementos ocultos");
            finish();
        } else if (id == R.id.s_share) {
            FileOps.share(this, selection());
        } else if (id == R.id.s_delete) {
            List<Media> sel = selection();
            if (sel.isEmpty()) return;
            new MaterialAlertDialogBuilder(this).setTitle("Eliminar " + sel.size() + " elemento" + (sel.size() == 1 ? "" : "s") + "?")
                    .setMessage("Esta acción no se puede deshacer.")
                    .setPositiveButton("Eliminar", (d, w) -> FileOps.delete(this, sel, (ok, fail) -> {
                        FileOps.toast(this, "Eliminados: " + ok + (fail > 0 ? " · Errores: " + fail : ""));
                        exitSelection();
                        load(true);
                    }))
                    .setNegativeButton("Cancelar", null).show();
        } else if (id == R.id.s_merge) {
            List<Media> sel = new ArrayList<>();
            for (Long sid : selected) for (Media m : items) if (m.id == sid) sel.add(m); // orden de selección
            if (sel.size() < 2) { FileOps.toast(this, "Selecciona al menos 2 vídeos"); return; }
            Session.editClips = sel;
            startActivity(new Intent(this, VideoEditorActivity.class));
            exitSelection();
        }
    }

    private void openPlayer(int pos) {
        Session.playerItems = new ArrayList<>(items);
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("index", pos);
        startActivity(i);
    }

    private void open(int pos) {
        if (type == Media.AUDIO) { openPlayer(pos); return; }
        Session.viewerItems = new ArrayList<>(items);
        Intent i = new Intent(this, ViewerActivity.class);
        i.putExtra("index", pos);
        i.putExtra("folder", folder);
        startActivity(i);
    }

    private void toggle(Media m, int pos) {
        if (!selected.remove(m.id)) selected.add(m.id);
        if (pickingMerge) adapter.notifyDataSetChanged(); else adapter.notifyItemChanged(pos);
        if (selected.isEmpty() && !pickingMerge) exitSelection(); else updateToolbar();
    }

    class Adapter extends RecyclerView.Adapter<Adapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            ImageView img, check, ph;
            TextView dur, name, sub;
            View sel;
            VH(View v) {
                super(v);
                img = v.findViewById(R.id.img);
                check = v.findViewById(R.id.check);
                dur = v.findViewById(R.id.dur);
                sel = v.findViewById(R.id.sel);
                name = v.findViewById(R.id.name);
                sub = v.findViewById(R.id.sub);
                ph = v.findViewById(R.id.placeholder);
            }
        }

        @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
            return new VH(LayoutInflater.from(p.getContext()).inflate(
                    type == Media.AUDIO ? R.layout.item_audio : R.layout.item_media, p, false));
        }

        @Override public void onBindViewHolder(@NonNull VH h, int pos) {
            Media m = items.get(pos);
            boolean s = selected.contains(m.id);
            h.check.setVisibility(s ? View.VISIBLE : View.GONE);
            if (h.sel != null) h.sel.setVisibility(s ? View.VISIBLE : View.GONE);
            if (type == Media.AUDIO) {
                h.name.setText(m.name);
                String artist = m.artist == null || m.artist.startsWith("<") ? "" : m.artist + " · ";
                h.sub.setText(artist + Util.size(m.size) + " · " + DateFormat.getDateInstance(DateFormat.SHORT).format(new Date(m.dateModified * 1000)));
                h.dur.setText(Util.time(m.duration));
                ThumbLoader.load(AlbumActivity.this, m, h.img, 160);
            } else {
                int px = list.getWidth() > 0 ? list.getWidth() / span : 300;
                ThumbLoader.load(AlbumActivity.this, m, h.img, Math.max(160, Math.min(px, 512)));
                if (type == Media.VIDEO) {
                    h.dur.setVisibility(View.VISIBLE);
                    h.dur.setText(Util.time(m.duration));
                } else if (m.mime != null && m.mime.equals("image/gif")) {
                    h.dur.setVisibility(View.VISIBLE);
                    h.dur.setText("GIF");
                } else h.dur.setVisibility(View.GONE);
                if (pickingMerge && s) {
                    h.dur.setVisibility(View.VISIBLE);
                    int order = new ArrayList<>(selected).indexOf(m.id) + 1;
                    h.dur.setText("#" + order + " · " + Util.time(m.duration));
                }
            }
            h.itemView.setOnClickListener(v -> {
                int p = h.getBindingAdapterPosition();
                if (p < 0) return;
                if (selecting) toggle(items.get(p), p); else open(p);
            });
            h.itemView.setOnLongClickListener(v -> {
                int p = h.getBindingAdapterPosition();
                if (p < 0) return true;
                if (!selecting) { selecting = true; adapter.notifyDataSetChanged(); }
                toggle(items.get(p), p);
                return true;
            });
        }

        @Override public int getItemCount() { return items.size(); }
    }

    static File dirOf(Media m) { return new File(m.folder); }
}
