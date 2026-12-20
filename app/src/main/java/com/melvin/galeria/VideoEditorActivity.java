package com.melvin.galeria;

import android.content.Intent;
import android.database.Cursor;
import android.graphics.RectF;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.slider.RangeSlider;
import com.google.android.material.slider.Slider;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;

/** Editor de vídeo: cortar en tiempo, recortar imagen, rotar, texto, dibujo, audio, velocidad y unir clips. */
public class VideoEditorActivity extends AppCompatActivity implements EditCanvasView.Listener {
    private final List<ExportJob.Clip> clips = new ArrayList<>();
    private int cur;
    private ExoPlayer player;
    private EditCanvasView cv;
    private AspectRatioFrameLayout frame;
    private FrameLayout area, panel;
    private Slider seek;
    private TextView time, hint;
    private ImageButton playBtn;
    private MaterialToolbar toolbar;
    private MaterialButtonToggleGroup tools;
    private RecyclerView clipList;
    private ClipAdapter clipAdapter;
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean userSeeking;

    // ajustes globales
    private int rotation;
    private boolean flipH, flipV, mute;
    private float speed = 1f;
    private int quality; // 0 orig, 1 1080, 2 720, 3 480
    private float cropRatio;
    private boolean cropEnabled;

    private RangeSlider trimSlider;
    private TextView trimLabel;
    private AlertDialog progressDlg;
    private LinearProgressIndicator progressBar;
    private TextView progressText;

    private ActivityResultLauncher<String[]> pickVideos;

    @Override protected void onCreate(Bundle b) {
        Util.applyTheme(this);
        super.onCreate(b);
        setContentView(R.layout.activity_video_editor);
        toolbar = findViewById(R.id.toolbar);
        cv = findViewById(R.id.canvas);
        frame = findViewById(R.id.frame);
        area = findViewById(R.id.area);
        panel = findViewById(R.id.panel);
        seek = findViewById(R.id.seek);
        time = findViewById(R.id.time);
        hint = findViewById(R.id.hint);
        playBtn = findViewById(R.id.play);
        tools = findViewById(R.id.tools);
        clipList = findViewById(R.id.clips);
        cv.setListener(this);
        cv.setFillView(16 / 9f);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        toolbar.getNavigationIcon().setTint(getColor(R.color.text));
        toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        MenuItem ex = toolbar.getMenu().add(0, 1, 0, "Exportar");
        ex.setIcon(R.drawable.ic_save);
        ex.getIcon().setTint(getColor(R.color.accent));
        ex.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS | MenuItem.SHOW_AS_ACTION_WITH_TEXT);
        toolbar.setOnMenuItemClickListener(it -> { export(); return true; });
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                new MaterialAlertDialogBuilder(VideoEditorActivity.this).setTitle("¿Salir del editor?")
                        .setMessage(ExportService.running ? "La exportación seguirá en segundo plano." : "Se perderán los cambios no exportados.")
                        .setPositiveButton("Salir", (d, w) -> finish())
                        .setNegativeButton("Cancelar", null).show();
            }
        });

        pickVideos = registerForActivityResult(new ActivityResultContracts.OpenMultipleDocuments(), uris -> {
            if (uris == null || uris.isEmpty()) return;
            List<Media> ms = new ArrayList<>();
            for (Uri u : uris) {
                try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) {}
                Media m = new Media();
                m.uri = u;
                m.name = displayName(u);
                m.type = Media.VIDEO;
                ms.add(m);
            }
            addClips(ms);
        });

        player = new ExoPlayer.Builder(this).build();
        player.setVideoTextureView((TextureView) findViewById(R.id.texture));
        player.addListener(new Player.Listener() {
            @Override public void onVideoSizeChanged(@NonNull VideoSize vs) {
                if (vs.width > 0 && vs.height > 0) {
                    float ar = vs.width * vs.pixelWidthHeightRatio / vs.height;
                    frame.setAspectRatio(ar);
                    cv.setFillView(ar);
                    frame.post(VideoEditorActivity.this::applyPreviewTransform);
                }
            }
            @Override public void onIsPlayingChanged(boolean playing) {
                playBtn.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
            }
        });
        playBtn.setOnClickListener(v -> {
            if (player.isPlaying()) player.pause();
            else {
                ExportJob.Clip c = clip();
                if (c != null && c.endMs > 0 && player.getCurrentPosition() >= c.endMs - 100) player.seekTo(c.startMs);
                player.play();
            }
        });
        seek.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override public void onStartTrackingTouch(@NonNull Slider s) { userSeeking = true; }
            @Override public void onStopTrackingTouch(@NonNull Slider s) { userSeeking = false; player.seekTo((long) s.getValue()); }
        });
        seek.addOnChangeListener((s, v, user) -> { if (user) { player.seekTo((long) v); updateTime((long) v); } });

        clipList.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        clipAdapter = new ClipAdapter();
        clipList.setAdapter(clipAdapter);

        tools.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) { if (g.getCheckedButtonId() == View.NO_ID) showTool(View.NO_ID); return; }
            showTool(id);
        });
        area.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or, ob) -> applyPreviewTransform());

        List<Media> start = new ArrayList<>(Session.editClips);
        if (start.isEmpty() && !ExportService.running) { finish(); return; }
        addClips(start);
        tools.check(R.id.tTrim);
        h.post(tick);
        if (ExportService.running) showProgress();
    }

    private String displayName(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {}
        return "vídeo";
    }

    /** Lee metadatos (resolución, rotación, duración) en segundo plano y añade los clips. */
    private void addClips(List<Media> ms) {
        Executors.newSingleThreadExecutor().execute(() -> {
            List<ExportJob.Clip> add = new ArrayList<>();
            for (Media m : ms) {
                ExportJob.Clip c = new ExportJob.Clip();
                c.uri = m.uri;
                c.name = m.name;
                c.folder = m.folder;
                c.mime = m.mime;
                c.durationMs = m.duration;
                MediaMetadataRetriever r = new MediaMetadataRetriever();
                try {
                    r.setDataSource(this, m.uri);
                    c.width = parse(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                    c.height = parse(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                    c.rotation = parse(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
                    long d = parse(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                    if (d > 0) c.durationMs = d;
                    if (c.mime == null) c.mime = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
                } catch (Exception e) {
                    e.printStackTrace();
                } finally {
                    try { r.release(); } catch (Exception ignored) {}
                }
                readCodecs(c);
                c.endMs = c.durationMs;
                add.add(c);
            }
            runOnUiThread(() -> {
                boolean first = clips.isEmpty();
                clips.addAll(add);
                clipAdapter.notifyDataSetChanged();
                if (first && !clips.isEmpty()) selectClip(0);
                updateSubtitle();
            });
        });
    }

    private void readCodecs(ExportJob.Clip c) {
        android.media.MediaExtractor ex = new android.media.MediaExtractor();
        try {
            ex.setDataSource(this, c.uri, null);
            for (int i = 0; i < ex.getTrackCount(); i++) {
                android.media.MediaFormat f = ex.getTrackFormat(i);
                String m = f.getString(android.media.MediaFormat.KEY_MIME);
                if (m == null) continue;
                if (m.startsWith("video/") && c.videoCodec == null) {
                    c.videoCodec = m;
                    if (c.width == 0 && f.containsKey(android.media.MediaFormat.KEY_WIDTH)) {
                        c.width = f.getInteger(android.media.MediaFormat.KEY_WIDTH);
                        c.height = f.getInteger(android.media.MediaFormat.KEY_HEIGHT);
                    }
                } else if (m.startsWith("audio/") && c.audioCodec == null) {
                    c.audioCodec = m;
                    if (f.containsKey(android.media.MediaFormat.KEY_SAMPLE_RATE)) c.sampleRate = f.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE);
                    if (f.containsKey(android.media.MediaFormat.KEY_CHANNEL_COUNT)) c.channels = f.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            ex.release();
        }
    }

    private static int parse(String s) {
        try { return s == null ? 0 : Integer.parseInt(s.trim()); } catch (Exception e) { return 0; }
    }

    private ExportJob.Clip clip() { return cur >= 0 && cur < clips.size() ? clips.get(cur) : null; }

    private void selectClip(int i) {
        if (clips.isEmpty()) return;
        cur = Math.max(0, Math.min(i, clips.size() - 1));
        ExportJob.Clip c = clips.get(cur);
        player.setMediaItem(MediaItem.fromUri(c.uri));
        player.prepare();
        player.seekTo(c.startMs);
        player.setPlaybackSpeed(speed);
        player.setVolume(mute ? 0 : 1);
        seek.setValueFrom(0);
        seek.setValueTo(Math.max(1, c.durationMs));
        seek.setValue(Math.min(c.startMs, Math.max(1, c.durationMs)));
        clipAdapter.notifyDataSetChanged();
        if (tools.getCheckedButtonId() == R.id.tTrim) showTool(R.id.tTrim);
        updateSubtitle();
    }

    private void updateSubtitle() {
        long total = 0;
        for (ExportJob.Clip c : clips) total += c.endMs - c.startMs;
        total = (long) (total / speed);
        toolbar.setSubtitle(clips.size() + (clips.size() == 1 ? " clip" : " clips") + " · resultado " + Util.time(total));
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            ExportJob.Clip c = clip();
            if (c != null && player != null) {
                long pos = player.getCurrentPosition();
                if (player.isPlaying() && c.endMs > 0 && pos >= c.endMs) {
                    player.pause();
                    player.seekTo(c.startMs);
                }
                if (!userSeeking) {
                    seek.setValue(Math.max(seek.getValueFrom(), Math.min(seek.getValueTo(), pos)));
                    updateTime(pos);
                }
            }
            h.postDelayed(this, 100);
        }
    };

    private void updateTime(long pos) {
        ExportJob.Clip c = clip();
        time.setText(Util.timePrecise(pos) + " / " + Util.time(c == null ? 0 : c.durationMs));
    }

    private void showHint(String s) {
        hint.setVisibility(s == null ? View.GONE : View.VISIBLE);
        hint.setText(s);
    }

    // ------------------------------------------------------------------ herramientas

    private void showTool(int id) {
        panel.removeAllViews();
        showHint(null);
        cv.setMode(EditCanvasView.NONE);
        trimSlider = null;
        if (id == R.id.tTrim) panel.addView(trimPanel());
        else if (id == R.id.tCrop) {
            cv.setMode(EditCanvasView.CROP);
            cropEnabled = true;
            ExportJob.Clip c = clip();
            float orig = c != null && c.dispH() > 0 ? c.dispW() / (float) c.dispH() : 16 / 9f;
            float[] ratios = {0, orig, 1, 4 / 3f, 3 / 4f, 16 / 9f, 9 / 16f, 4 / 5f};
            int sel = 0;
            for (int i = 0; i < ratios.length; i++) if (cropRatio == ratios[i]) sel = i;
            LinearLayout col = Tools.column(this);
            col.addView(Tools.scrollChips(this, Tools.chips(this,
                    new String[]{"Libre", "Original", "1:1", "4:3", "3:4", "16:9", "9:16", "4:5"}, sel,
                    i -> { cropRatio = ratios[i]; cv.setCropRatio(ratios[i]); })));
            col.addView(Tools.row(this, Tools.button(this, "Quitar recorte", R.drawable.ic_close, v -> { cv.resetCrop(); cropRatio = 0; })));
            panel.addView(col);
            showHint("Arrastra el marco: se recortará la imagen del vídeo");
        } else if (id == R.id.tRotate) {
            panel.addView(Tools.row(this,
                    Tools.button(this, "−90°", R.drawable.ic_undo, v -> { rotation = (rotation + 270) % 360; applyPreviewTransform(); }),
                    Tools.button(this, "+90°", R.drawable.ic_redo, v -> { rotation = (rotation + 90) % 360; applyPreviewTransform(); }),
                    Tools.button(this, "Espejo", R.drawable.ic_flip, v -> { flipH = !flipH; applyPreviewTransform(); }),
                    Tools.button(this, "Voltear", R.drawable.ic_flip, v -> { flipV = !flipV; applyPreviewTransform(); })));
        } else if (id == R.id.tText) {
            cv.setMode(EditCanvasView.TEXT);
            panel.addView(Tools.textPanel(this, cv,
                    () -> onAddTextAt(0.5f, 0.5f),
                    () -> { if (cv.getSelectedText() != null) onTextEdit(cv.getSelectedText()); },
                    () -> { Overlay.Text t = cv.getSelectedText(); if (t != null) { cv.overlay.texts.remove(t); cv.selectText(null); } },
                    () -> {}));
            showHint("Toca el vídeo para añadir texto · arrastra para moverlo");
        } else if (id == R.id.tDraw) {
            cv.setMode(EditCanvasView.DRAW);
            LinearLayout col = Tools.column(this);
            col.addView(Tools.brushPanel(this, cv, null));
            col.addView(Tools.row(this,
                    Tools.button(this, "Deshacer trazo", R.drawable.ic_undo, v -> {
                        if (!cv.overlay.strokes.isEmpty()) { cv.overlay.strokes.remove(cv.overlay.strokes.size() - 1); cv.invalidate(); }
                    }),
                    Tools.button(this, "Borrar todo", R.drawable.ic_delete, v -> { cv.overlay.strokes.clear(); cv.invalidate(); })));
            panel.addView(col);
            showHint("El dibujo aparecerá durante todo el vídeo");
        } else if (id == R.id.tAudio) {
            LinearLayout col = Tools.column(this);
            MaterialSwitch sw = new MaterialSwitch(this);
            sw.setText("Silenciar audio");
            sw.setChecked(mute);
            sw.setPadding(Util.dp(this, 16), 0, Util.dp(this, 16), 0);
            sw.setOnCheckedChangeListener((x, on) -> { mute = on; player.setVolume(on ? 0 : 1); });
            col.addView(sw);
            float[] sp = {0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f};
            String[] lab = new String[sp.length];
            int sel = 3;
            for (int i = 0; i < sp.length; i++) { lab[i] = (sp[i] == (int) sp[i] ? String.valueOf((int) sp[i]) : String.valueOf(sp[i])) + "×"; if (sp[i] == speed) sel = i; }
            TextView t = new TextView(this);
            t.setText("Velocidad");
            t.setTextColor(getColor(R.color.text2));
            t.setPadding(Util.dp(this, 16), Util.dp(this, 6), 0, 0);
            col.addView(t);
            col.addView(Tools.scrollChips(this, Tools.chips(this, lab, sel, i -> {
                speed = sp[i];
                player.setPlaybackSpeed(speed);
                updateSubtitle();
            })));
            panel.addView(col);
        } else if (id == R.id.tQuality) {
            LinearLayout col = Tools.column(this);
            TextView t = new TextView(this);
            t.setText("Resolución de salida (MP4). «Original» conserva la calidad; si no hay más cambios que cortar o unir, se guarda sin recodificar (muy rápido).");
            t.setTextColor(getColor(R.color.text2));
            t.setTextSize(12);
            t.setPadding(Util.dp(this, 16), 0, Util.dp(this, 16), Util.dp(this, 4));
            col.addView(t);
            col.addView(Tools.scrollChips(this, Tools.chips(this, new String[]{"Original", "1080p", "720p", "480p"}, quality, i -> quality = i)));
            panel.addView(col);
        }
    }

    private View trimPanel() {
        ExportJob.Clip c = clip();
        LinearLayout col = Tools.column(this);
        if (c == null || c.durationMs <= 0) {
            TextView t = new TextView(this);
            t.setText("Cargando…");
            col.addView(t);
            return col;
        }
        trimLabel = new TextView(this);
        trimLabel.setTextColor(getColor(R.color.text));
        trimLabel.setTextSize(13);
        trimLabel.setPadding(Util.dp(this, 16), 0, Util.dp(this, 16), 0);
        col.addView(trimLabel);
        trimSlider = new RangeSlider(this);
        trimSlider.setValueFrom(0);
        trimSlider.setValueTo(c.durationMs);
        trimSlider.setValues((float) c.startMs, (float) Math.max(c.startMs + 1, c.endMs));
        trimSlider.setMinSeparationValue(Math.min(500, c.durationMs / 2f));
        trimSlider.setLabelFormatter(v -> Util.timePrecise((long) v));
        trimSlider.addOnChangeListener((s, v, user) -> {
            if (!user) return;
            List<Float> vals = s.getValues();
            long ns = vals.get(0).longValue(), ne = vals.get(1).longValue();
            boolean startMoved = ns != c.startMs;
            c.startMs = ns;
            c.endMs = ne;
            player.seekTo(startMoved ? ns : ne);
            updateTrimLabel();
        });
        trimSlider.addOnSliderTouchListener(new RangeSlider.OnSliderTouchListener() {
            @Override public void onStartTrackingTouch(@NonNull RangeSlider s) { player.pause(); }
            @Override public void onStopTrackingTouch(@NonNull RangeSlider s) { clipAdapter.notifyItemChanged(cur); updateSubtitle(); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(Util.dp(this, 8), 0, Util.dp(this, 8), 0);
        col.addView(trimSlider, lp);
        col.addView(Tools.row(this,
                Tools.button(this, "−1s", R.drawable.ic_left, v -> player.seekTo(Math.max(0, player.getCurrentPosition() - 1000))),
                Tools.button(this, "Inicio", R.drawable.ic_marker_start, v -> setTrim(true)),
                Tools.button(this, "Fin", R.drawable.ic_marker_end, v -> setTrim(false)),
                Tools.button(this, "+1s", R.drawable.ic_right, v -> player.seekTo(Math.min(c.durationMs, player.getCurrentPosition() + 1000)))));
        updateTrimLabel();
        return col;
    }

    private void setTrim(boolean start) {
        ExportJob.Clip c = clip();
        if (c == null) return;
        long p = player.getCurrentPosition();
        if (start) c.startMs = Math.min(p, c.endMs - 500);
        else c.endMs = Math.max(p, c.startMs + 500);
        c.startMs = Math.max(0, c.startMs);
        c.endMs = Math.min(c.durationMs, c.endMs);
        if (trimSlider != null) trimSlider.setValues((float) c.startMs, (float) c.endMs);
        updateTrimLabel();
        clipAdapter.notifyItemChanged(cur);
        updateSubtitle();
    }

    private void updateTrimLabel() {
        ExportJob.Clip c = clip();
        if (c == null || trimLabel == null) return;
        trimLabel.setText("Inicio " + Util.timePrecise(c.startMs) + "   ·   Fin " + Util.timePrecise(c.endMs)
                + "   ·   Duración " + Util.timePrecise(c.endMs - c.startMs));
    }

    /** Aplica rotación/espejo a la vista previa y la escala para que quepa. */
    private void applyPreviewTransform() {
        int aw = area.getWidth(), ah = area.getHeight();
        int fw = frame.getWidth(), fh = frame.getHeight();
        if (aw == 0 || fw == 0) return;
        float s = 1f;
        if (rotation % 180 != 0) s = Math.min(aw / (float) fh, ah / (float) fw);
        s = Math.min(s, Math.min(aw / (float) (rotation % 180 != 0 ? fh : fw), ah / (float) (rotation % 180 != 0 ? fw : fh)));
        frame.setRotation(rotation);
        frame.setScaleX(s * (flipH ? -1 : 1));
        frame.setScaleY(s * (flipV ? -1 : 1));
    }

    // ------------------------------------------------------------------ texto (listener del lienzo)

    @Override public void onAddTextAt(float nx, float ny) {
        Tools.askText(this, "Añadir texto", "", s -> {
            if (s.trim().isEmpty()) return;
            Overlay.Text t = Tools.newText(s, nx, ny);
            cv.overlay.texts.add(t);
            cv.selectText(t);
        });
    }

    @Override public void onTextEdit(Overlay.Text t) {
        Tools.askText(this, "Editar texto", t.text, s -> { t.text = s; cv.invalidate(); });
    }

    @Override public void onTextSelected(Overlay.Text t) {}

    @Override public void onChanged(Object e) {}

    // ------------------------------------------------------------------ clips

    class ClipAdapter extends RecyclerView.Adapter<ClipAdapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            com.google.android.material.imageview.ShapeableImageView img;
            ImageView add;
            TextView label, num;
            VH(View v) {
                super(v);
                img = v.findViewById(R.id.img);
                add = v.findViewById(R.id.add);
                label = v.findViewById(R.id.label);
                num = v.findViewById(R.id.num);
            }
        }

        @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup p, int t) {
            return new VH(LayoutInflater.from(p.getContext()).inflate(R.layout.item_clip, p, false));
        }

        @Override public void onBindViewHolder(@NonNull VH h, int pos) {
            if (pos == clips.size()) {
                h.img.setImageDrawable(null);
                h.img.setStrokeWidth(0);
                h.add.setVisibility(View.VISIBLE);
                h.label.setVisibility(View.GONE);
                h.num.setVisibility(View.GONE);
                h.itemView.setOnClickListener(v -> addMore());
                h.itemView.setOnLongClickListener(null);
                return;
            }
            ExportJob.Clip c = clips.get(pos);
            h.add.setVisibility(View.GONE);
            h.label.setVisibility(View.VISIBLE);
            h.num.setVisibility(clips.size() > 1 ? View.VISIBLE : View.GONE);
            h.num.setText(String.valueOf(pos + 1));
            h.label.setText(Util.time(c.endMs - c.startMs));
            h.img.setStrokeWidth(pos == cur ? Util.dp(VideoEditorActivity.this, 3) : 0);
            Media m = new Media();
            m.uri = c.uri;
            m.type = Media.VIDEO;
            m.id = c.uri.hashCode();
            ThumbLoader.load(VideoEditorActivity.this, m, h.img, 200);
            h.itemView.setOnClickListener(v -> selectClip(h.getBindingAdapterPosition()));
            h.itemView.setOnLongClickListener(v -> { clipMenu(h.getBindingAdapterPosition()); return true; });
        }

        @Override public int getItemCount() { return clips.size() + 1; }
    }

    private void addMore() {
        String[] opts = {"Desde la galería", "Desde archivos"};
        new MaterialAlertDialogBuilder(this).setTitle("Añadir vídeos para unir").setItems(opts, (d, w) -> {
            if (w == 1) pickVideos.launch(new String[]{"video/*"});
            else pickFromGallery();
        }).show();
    }

    private void pickFromGallery() {
        List<Media> all = MediaRepo.cached(Media.VIDEO);
        if (all.isEmpty()) all = MediaRepo.query(this, Media.VIDEO);
        List<Media> vids = all;
        String[] names = new String[vids.size()];
        boolean[] checked = new boolean[vids.size()];
        for (int i = 0; i < vids.size(); i++)
            names[i] = vids.get(i).name + "  (" + Util.time(vids.get(i).duration) + ")";
        new MaterialAlertDialogBuilder(this).setTitle("Elige vídeos")
                .setMultiChoiceItems(names, checked, (d, w, on) -> checked[w] = on)
                .setPositiveButton("Añadir", (d, w) -> {
                    List<Media> sel = new ArrayList<>();
                    for (int i = 0; i < checked.length; i++) if (checked[i]) sel.add(vids.get(i));
                    addClips(sel);
                })
                .setNegativeButton("Cancelar", null).show();
    }

    private void clipMenu(int pos) {
        if (pos < 0 || pos >= clips.size()) return;
        String[] opts = {"Mover a la izquierda", "Mover a la derecha", "Duplicar", "Quitar de la lista"};
        new MaterialAlertDialogBuilder(this).setTitle("Clip " + (pos + 1)).setItems(opts, (d, w) -> {
            switch (w) {
                case 0: if (pos > 0) { Collections.swap(clips, pos, pos - 1); if (cur == pos) cur--; else if (cur == pos - 1) cur++; } break;
                case 1: if (pos < clips.size() - 1) { Collections.swap(clips, pos, pos + 1); if (cur == pos) cur++; else if (cur == pos + 1) cur--; } break;
                case 2: {
                    ExportJob.Clip o = clips.get(pos), c = new ExportJob.Clip();
                    c.uri = o.uri; c.name = o.name; c.durationMs = o.durationMs; c.startMs = o.startMs; c.endMs = o.endMs;
                    c.width = o.width; c.height = o.height; c.rotation = o.rotation; c.mime = o.mime; c.folder = o.folder;
                    c.videoCodec = o.videoCodec; c.audioCodec = o.audioCodec; c.sampleRate = o.sampleRate; c.channels = o.channels;
                    clips.add(pos + 1, c);
                    break;
                }
                case 3:
                    if (clips.size() == 1) { FileOps.toast(this, "Debe quedar al menos un clip"); return; }
                    clips.remove(pos);
                    if (cur >= clips.size()) cur = clips.size() - 1;
                    selectClip(cur);
                    break;
            }
            clipAdapter.notifyDataSetChanged();
            updateSubtitle();
        }).show();
    }

    // ------------------------------------------------------------------ exportar

    private void export() {
        if (ExportService.running) { showProgress(); return; }
        if (clips.isEmpty()) return;
        ExportJob job = new ExportJob();
        for (ExportJob.Clip c : clips) {
            if (c.durationMs <= 0) { FileOps.toast(this, "No se pudo leer la duración de «" + c.name + "»"); return; }
            job.clips.add(c);
        }
        if (cropEnabled && cv.hasCrop()) job.crop = new RectF(cv.crop);
        job.rotation = rotation;
        job.flipH = flipH;
        job.flipV = flipV;
        job.mute = mute;
        job.speed = speed;
        job.maxShortSide = quality == 1 ? 1080 : quality == 2 ? 720 : quality == 3 ? 480 : 0;
        job.overlay = cv.overlay.isEmpty() ? null : cv.overlay.copy();

        ExportJob.Clip first = clips.get(0);
        String base = first.name == null ? "video" : first.name.replaceAll("\\.[^.]*$", "");
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String name = base + (clips.size() > 1 ? "_unido_" : "_editado_") + stamp + ".mp4";
        File out = FileOps.outputFile(this, first.folder, Media.VIDEO, name);
        job.outputPath = out.getAbsolutePath();
        player.pause();

        String summary = "Se creará «" + out.getName() + "» en " + MediaRepo.pretty(out.getParent())
                + "\nDuración aproximada: " + Util.time(job.totalDurationMs())
                + (job.hasVideoEffects() || (clips.size() > 1 && !job.sameFormats()) ? "\nSe recodificará el vídeo (puede tardar en vídeos largos)." : "\nSin efectos de imagen: exportación rápida.");
        new MaterialAlertDialogBuilder(this).setTitle("Exportar vídeo").setMessage(summary)
                .setPositiveButton("Exportar", (d, w) -> {
                    ExportService.pending = job;
                    Intent i = new Intent(this, ExportService.class);
                    if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
                    showProgress();
                })
                .setNegativeButton("Cancelar", null).show();
    }

    private void showProgress() {
        if (progressDlg != null && progressDlg.isShowing()) return;
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = Util.dp(this, 22);
        l.setPadding(p, p / 2, p, 0);
        progressText = new TextView(this);
        progressText.setText("Preparando…");
        progressBar = new LinearProgressIndicator(this);
        progressBar.setMax(100);
        progressBar.setIndeterminate(true);
        l.addView(progressText);
        l.addView(progressBar);
        progressDlg = new MaterialAlertDialogBuilder(this).setTitle("Exportando vídeo").setView(l).setCancelable(false)
                .setPositiveButton("Segundo plano", (d, w) -> {})
                .setNegativeButton("Cancelar exportación", (d, w) -> ExportService.cancel())
                .show();
        ExportService.setListener(new ExportService.Listener() {
            @Override public void onProgress(int pct, String stage) {
                runOnUiThread(() -> {
                    if (progressBar == null) return;
                    if (pct > 0) { progressBar.setIndeterminate(false); progressBar.setProgressCompat(pct, true); }
                    progressText.setText(stage + " · " + pct + "%");
                });
            }
            @Override public void onDone(String path) {
                runOnUiThread(() -> {
                    if (progressDlg != null) progressDlg.dismiss();
                    new MaterialAlertDialogBuilder(VideoEditorActivity.this).setTitle("Vídeo guardado")
                            .setMessage(path.startsWith("/") ? MediaRepo.pretty(path) : "Guardado en Movies/Galería Pro")
                            .setPositiveButton("Ver", (d, w) -> {
                                Intent i = new Intent(VideoEditorActivity.this, PlayerActivity.class);
                                i.setDataAndType(path.startsWith("/") ? Uri.fromFile(new File(path)) : Uri.parse(path), "video/mp4");
                                startActivity(i);
                            })
                            .setNegativeButton("Seguir editando", null)
                            .setNeutralButton("Cerrar editor", (d, w) -> finish()).show();
                });
            }
            @Override public void onError(String msg) {
                runOnUiThread(() -> {
                    if (progressDlg != null) progressDlg.dismiss();
                    if (!"Cancelado".equals(msg))
                        new MaterialAlertDialogBuilder(VideoEditorActivity.this).setTitle("No se pudo exportar")
                                .setMessage(msg).setPositiveButton("OK", null).show();
                    else FileOps.toast(VideoEditorActivity.this, "Exportación cancelada");
                });
            }
        });
    }

    @Override protected void onPause() {
        super.onPause();
        if (player != null) player.pause();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacks(tick);
        ExportService.setListener(null);
        if (player != null) player.release();
    }

    @SuppressWarnings("unused")
    private static List<Float> vals(float a, float b) { return Arrays.asList(a, b); }
}
