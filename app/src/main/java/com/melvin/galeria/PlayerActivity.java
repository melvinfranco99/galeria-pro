package com.melvin.galeria;

import android.app.PictureInPictureParams;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Rational;
import android.view.View;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

/** Reproductor de vídeo y audio (ExoPlayer): casi cualquier formato, cualquier duración. */
public class PlayerActivity extends AppCompatActivity {
    private ExoPlayer player;
    private PlayerView view;
    private MaterialToolbar toolbar;
    private final List<Media> items = new ArrayList<>();
    private float speed = 1f;

    @Override protected void onCreate(Bundle b) {
        Util.applyTheme(this);
        super.onCreate(b);
        setContentView(R.layout.activity_player);
        view = findViewById(R.id.playerView);
        toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        toolbar.getMenu().add(0, 1, 0, "Velocidad").setIcon(R.drawable.ic_speed).setShowAsAction(1);
        if (Build.VERSION.SDK_INT >= 26) toolbar.getMenu().add(0, 2, 0, "Imagen en imagen").setIcon(R.drawable.ic_pip).setShowAsAction(1);
        toolbar.getMenu().add(0, 3, 0, "Editar vídeo").setIcon(R.drawable.ic_edit).setShowAsAction(1);
        for (int i = 0; i < toolbar.getMenu().size(); i++) toolbar.getMenu().getItem(i).getIcon().setTint(Color.WHITE);
        toolbar.setOnMenuItemClickListener(it -> {
            if (it.getItemId() == 1) chooseSpeed();
            else if (it.getItemId() == 2) enterPip();
            else if (it.getItemId() == 3) editCurrent();
            return true;
        });

        DefaultRenderersFactory rf = new DefaultRenderersFactory(this)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
                .setEnableDecoderFallback(true);
        player = new ExoPlayer.Builder(this, rf)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
                .setHandleAudioBecomingNoisy(true)
                .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000)
                .build();
        view.setPlayer(player);
        view.setShowFastForwardButton(true);
        view.setShowRewindButton(true);
        view.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) vis -> toolbar.setVisibility(vis));
        player.addListener(new Player.Listener() {
            @Override public void onMediaItemTransition(MediaItem mi, int reason) { updateTitle(); }
            @Override public void onPlayerError(@NonNull PlaybackException e) {
                new MaterialAlertDialogBuilder(PlayerActivity.this).setTitle("No se puede reproducir")
                        .setMessage(e.getErrorCodeName() + "\n" + (e.getMessage() == null ? "" : e.getMessage()))
                        .setPositiveButton("Siguiente", (d, w) -> { if (player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.prepare(); player.play(); } })
                        .setNegativeButton("Cerrar", (d, w) -> finish()).show();
            }
            @Override public void onVideoSizeChanged(@NonNull VideoSize s) { updatePipParams(); }
        });
        load(getIntent());
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        load(i);
    }

    private void load(Intent i) {
        items.clear();
        List<MediaItem> mis = new ArrayList<>();
        int start = 0;
        Uri data = i.getData();
        if (data != null) {
            Media m = new Media();
            m.uri = data;
            m.name = data.getLastPathSegment();
            m.mime = i.getType();
            m.type = m.mime != null && m.mime.startsWith("audio") ? Media.AUDIO : Media.VIDEO;
            items.add(m);
        } else {
            items.addAll(Session.playerItems);
            start = Math.max(0, Math.min(i.getIntExtra("index", 0), items.size() - 1));
        }
        if (items.isEmpty()) { finish(); return; }
        for (Media m : items) {
            mis.add(new MediaItem.Builder().setUri(m.uri).setMediaId(String.valueOf(m.id))
                    .setMediaMetadata(new MediaMetadata.Builder().setTitle(m.name).setArtist(m.artist).build()).build());
        }
        player.setMediaItems(mis, start, 0);
        player.prepare();
        player.play();
        updateTitle();
    }

    private Media cur() {
        int i = player.getCurrentMediaItemIndex();
        return i >= 0 && i < items.size() ? items.get(i) : null;
    }

    private void updateTitle() {
        Media m = cur();
        if (m == null) return;
        toolbar.setTitle(m.name);
        toolbar.setSubtitle(items.size() > 1 ? (player.getCurrentMediaItemIndex() + 1) + " / " + items.size() : null);
        toolbar.getMenu().findItem(3).setVisible(m.type == Media.VIDEO && m.id != 0);
        if (toolbar.getMenu().findItem(2) != null) toolbar.getMenu().findItem(2).setVisible(m.type == Media.VIDEO);
    }

    private void chooseSpeed() {
        float[] sp = {0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f};
        String[] lab = new String[sp.length];
        int sel = 3;
        for (int i = 0; i < sp.length; i++) { lab[i] = sp[i] + "×"; if (sp[i] == speed) sel = i; }
        new MaterialAlertDialogBuilder(this).setTitle("Velocidad").setSingleChoiceItems(lab, sel, (d, w) -> {
            speed = sp[w];
            player.setPlaybackSpeed(speed);
            d.dismiss();
        }).show();
    }

    private void editCurrent() {
        Media m = cur();
        if (m == null) return;
        player.pause();
        List<Media> l = new ArrayList<>();
        l.add(m);
        Session.editClips = l;
        startActivity(new Intent(this, VideoEditorActivity.class));
    }

    private PictureInPictureParams pipParams() {
        if (Build.VERSION.SDK_INT < 26) return null;
        VideoSize vs = player.getVideoSize();
        Rational r = vs.width > 0 && vs.height > 0 ? new Rational(vs.width, vs.height) : new Rational(16, 9);
        float f = r.floatValue();
        if (f > 2.39f) r = new Rational(239, 100);
        if (f < 1 / 2.39f) r = new Rational(100, 239);
        PictureInPictureParams.Builder bld = new PictureInPictureParams.Builder().setAspectRatio(r);
        if (Build.VERSION.SDK_INT >= 31) bld.setAutoEnterEnabled(isVideo() && player.isPlaying());
        return bld.build();
    }

    private boolean isVideo() { Media m = cur(); return m != null && m.type == Media.VIDEO; }

    private void updatePipParams() {
        if (Build.VERSION.SDK_INT >= 26) try { setPictureInPictureParams(pipParams()); } catch (Exception ignored) {}
    }

    private void enterPip() {
        if (Build.VERSION.SDK_INT >= 26) try { enterPictureInPictureMode(pipParams()); } catch (Exception ignored) {}
    }

    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (Build.VERSION.SDK_INT >= 26 && Build.VERSION.SDK_INT < 31 && isVideo() && player.isPlaying()) enterPip();
    }

    @Override public void onPictureInPictureModeChanged(boolean pip, @NonNull Configuration c) {
        super.onPictureInPictureModeChanged(pip, c);
        view.setUseController(!pip);
        toolbar.setVisibility(pip ? View.GONE : View.VISIBLE);
    }

    @Override protected void onStop() {
        super.onStop();
        // El audio sigue sonando en segundo plano; el vídeo se pausa (salvo en modo PiP).
        boolean pip = Build.VERSION.SDK_INT >= 24 && isInPictureInPictureMode();
        if (isVideo() && !pip) player.pause();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        player.release();
    }
}
