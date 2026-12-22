package com.melvin.galeria;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ViewerActivity extends AppCompatActivity {
    private final List<Media> items = new ArrayList<>();
    private ViewPager2 pager;
    private MaterialToolbar toolbar;
    private View bottom;
    private boolean barsVisible = true;
    private final ExecutorService exec = Executors.newFixedThreadPool(2);

    @Override protected void onCreate(Bundle b) {
        Util.applyTheme(this);
        super.onCreate(b);
        setContentView(R.layout.activity_viewer);
        items.addAll(Session.viewerItems);
        if (items.isEmpty()) { finish(); return; }
        pager = findViewById(R.id.pager);
        toolbar = findViewById(R.id.toolbar);
        bottom = findViewById(R.id.bottom);
        toolbar.setNavigationOnClickListener(v -> finish());
        toolbar.getMenu().add(0, 1, 0, "Información").setIcon(R.drawable.ic_info).setShowAsAction(1);
        toolbar.getMenu().findItem(1).getIcon().setTint(Color.WHITE);
        toolbar.getMenu().add(0, 2, 0, "Ocultar");
        toolbar.setOverflowIcon(androidx.core.content.ContextCompat.getDrawable(this, R.drawable.ic_more));
        toolbar.setOnMenuItemClickListener(it -> {
            if (it.getItemId() == 2) {
                Hidden.hideFiles(this, Collections.singletonList(cur()));
                Session.dirty = true;
                FileOps.toast(this, "Oculto. Desocúltalo en ⋮ › Elementos ocultos (pantalla principal)");
                removeCurrent();
            } else info();
            return true;
        });
        pager.setOffscreenPageLimit(1);
        pager.setAdapter(new PageAdapter());
        pager.setCurrentItem(Math.min(getIntent().getIntExtra("index", 0), items.size() - 1), false);
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override public void onPageSelected(int p) { updateTitle(); }
        });
        updateTitle();
        findViewById(R.id.bShare).setOnClickListener(v -> FileOps.share(this, Collections.singletonList(cur())));
        findViewById(R.id.bEdit).setOnClickListener(v -> edit());
        findViewById(R.id.bMove).setOnClickListener(v -> transfer(true));
        findViewById(R.id.bCopy).setOnClickListener(v -> transfer(false));
        findViewById(R.id.bDelete).setOnClickListener(v -> delete());
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private Media cur() { return items.get(pager.getCurrentItem()); }

    private void updateTitle() {
        Media m = cur();
        toolbar.setTitle(m.name);
        toolbar.setSubtitle((pager.getCurrentItem() + 1) + " / " + items.size() + " · " + MediaRepo.pretty(m.folder));
    }

    private void toggleBars() {
        barsVisible = !barsVisible;
        toolbar.animate().alpha(barsVisible ? 1 : 0).withEndAction(() -> toolbar.setVisibility(barsVisible ? View.VISIBLE : View.GONE)).start();
        bottom.animate().alpha(barsVisible ? 1 : 0).withEndAction(() -> bottom.setVisibility(barsVisible ? View.VISIBLE : View.GONE)).start();
        if (barsVisible) { toolbar.setVisibility(View.VISIBLE); bottom.setVisibility(View.VISIBLE); }
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        if (barsVisible) c.show(WindowInsetsCompat.Type.systemBars()); else c.hide(WindowInsetsCompat.Type.systemBars());
    }

    private void edit() {
        Media m = cur();
        if (m.type == Media.IMAGE) {
            Intent i = new Intent(this, ImageEditorActivity.class);
            i.setData(m.uri);
            i.putExtra("folder", m.folder);
            i.putExtra("name", m.name);
            i.putExtra("mime", m.mime);
            startActivity(i);
        } else {
            List<Media> l = new ArrayList<>();
            l.add(m);
            Session.editClips = l;
            startActivity(new Intent(this, VideoEditorActivity.class));
        }
    }

    private void transfer(boolean move) {
        Media m = cur();
        AlbumPicker.show(this, move ? "Mover a…" : "Copiar a…", m.type, move ? m.folder : null, dir ->
                FileOps.transfer(this, Collections.singletonList(m), dir, move, (ok, fail) -> {
                    Session.dirty = true;
                    FileOps.toast(this, ok > 0 ? (move ? "Movido a " : "Copiado a ") + dir.getName() : "No se pudo completar");
                    if (move && ok > 0) removeCurrent();
                }));
    }

    private void delete() {
        Media m = cur();
        new MaterialAlertDialogBuilder(this).setTitle("¿Eliminar «" + m.name + "»?")
                .setMessage("Esta acción no se puede deshacer.")
                .setPositiveButton("Eliminar", (d, w) -> FileOps.delete(this, Collections.singletonList(m), (ok, fail) -> {
                    Session.dirty = true;
                    if (ok > 0) removeCurrent(); else FileOps.toast(this, "No se pudo eliminar");
                }))
                .setNegativeButton("Cancelar", null).show();
    }

    private void removeCurrent() {
        int p = pager.getCurrentItem();
        items.remove(p);
        if (items.isEmpty()) { finish(); return; }
        pager.getAdapter().notifyItemRemoved(p);
        updateTitle();
    }

    private void info() {
        Media m = cur();
        StringBuilder s = new StringBuilder();
        s.append("Nombre: ").append(m.name).append("\n\n");
        s.append("Ruta: ").append(m.path).append("\n\n");
        s.append("Tamaño: ").append(Util.size(m.size)).append("\n");
        if (m.width > 0) s.append("Resolución: ").append(m.width).append(" × ").append(m.height).append("\n");
        if (m.duration > 0) s.append("Duración: ").append(Util.time(m.duration)).append("\n");
        s.append("Tipo: ").append(m.mime).append("\n");
        s.append("Fecha: ").append(DateFormat.getDateTimeInstance().format(new Date(m.dateModified * 1000)));
        new MaterialAlertDialogBuilder(this).setTitle("Información").setMessage(s).setPositiveButton("OK", null).show();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        exec.shutdownNow();
    }

    class PageAdapter extends RecyclerView.Adapter<PageAdapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            ZoomImageView img;
            ImageView play;
            TextView err;
            VH(FrameLayout f) {
                super(f);
                img = new ZoomImageView(f.getContext());
                f.addView(img, new FrameLayout.LayoutParams(-1, -1));
                play = new ImageView(f.getContext());
                play.setImageResource(R.drawable.ic_play);
                play.setBackgroundResource(R.drawable.circle_accent);
                int p = Util.dp(f.getContext(), 18);
                play.setPadding(p, p, p, p);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Util.dp(f.getContext(), 84), Util.dp(f.getContext(), 84), Gravity.CENTER);
                f.addView(play, lp);
                err = new TextView(f.getContext());
                err.setTextColor(Color.WHITE);
                err.setGravity(Gravity.CENTER);
                f.addView(err, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
            }
        }

        @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
            FrameLayout f = new FrameLayout(p.getContext());
            f.setLayoutParams(new ViewGroup.LayoutParams(-1, -1));
            return new VH(f);
        }

        @Override public void onBindViewHolder(@NonNull VH h, int pos) {
            Media m = items.get(pos);
            h.err.setText("");
            h.img.setOnTap(ViewerActivity.this::toggleBars);
            h.img.setTag(m.uri);
            if (m.type == Media.VIDEO) {
                h.play.setVisibility(View.VISIBLE);
                h.play.setOnClickListener(v -> {
                    List<Media> vids = new ArrayList<>();
                    for (Media x : items) if (x.type == Media.VIDEO) vids.add(x);
                    Session.playerItems = vids;
                    Intent i = new Intent(ViewerActivity.this, PlayerActivity.class);
                    i.putExtra("index", vids.indexOf(m));
                    startActivity(i);
                });
                ThumbLoader.load(ViewerActivity.this, m, h.img, 1024);
                return;
            }
            h.play.setVisibility(View.GONE);
            ThumbLoader.load(ViewerActivity.this, m, h.img, 512);
            int max = Math.min(4096, Math.max(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels) * 2);
            exec.execute(() -> {
                Drawable anim = (m.mime != null && (m.mime.equals("image/gif") || m.mime.equals("image/webp"))) ? ImageIO.animated(ViewerActivity.this, m.uri, max) : null;
                Bitmap bm = null;
                String error = null;
                if (anim == null) {
                    try { bm = ImageIO.decode(ViewerActivity.this, m.uri, max, false); }
                    catch (Throwable t) { error = "No se puede mostrar esta imagen\n(" + m.mime + ")"; }
                }
                Bitmap fb = bm;
                String fe = error;
                runOnUiThread(() -> {
                    if (h.img.getTag() != m.uri) return;
                    h.img.setTag(R.id.thumb_key, null);
                    if (anim != null) h.img.setImageDrawable(anim);
                    else if (fb != null) h.img.setImageBitmap(fb);
                    else h.err.setText(fe);
                });
            });
        }

        @Override public int getItemCount() { return items.size(); }
    }
}
