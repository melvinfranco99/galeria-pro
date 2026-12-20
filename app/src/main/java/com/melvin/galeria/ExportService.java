package com.melvin.galeria;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.SpeedParameters;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.SpeedProvider;
import androidx.media3.effect.BitmapOverlay;
import androidx.media3.effect.Crop;
import androidx.media3.effect.OverlayEffect;
import androidx.media3.effect.Presentation;
import androidx.media3.effect.ScaleAndRotateTransformation;
import androidx.media3.effect.TextureOverlay;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.EditedMediaItemSequence;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.ProgressHolder;
import androidx.media3.transformer.Transformer;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Exporta vídeos en primer plano (sigue aunque se salga de la app) con Media3 Transformer:
 * procesamiento en streaming y acelerado por hardware, sin límite de duración ni de tamaño.
 * Estrategia: 1) sin recodificar si es posible  2) recodificar  3) recodificar forzando H.264/AAC.
 */
public class ExportService extends Service {
    public interface Listener {
        void onProgress(int percent, String stage);
        void onDone(String path);
        void onError(String msg);
    }

    private static final String CH = "export";
    private static final int NID = 42;

    public static ExportJob pending;
    public static volatile boolean running;
    private static Listener listener;
    private static int lastPercent;
    private static String lastStage = "";

    private Transformer transformer;
    private ExportJob job;
    private int attempt;
    private final Handler h = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wl;
    private final Map<String, Bitmap> overlayCache = new HashMap<>();
    private static ExportService instance;

    public static void setListener(Listener l) {
        listener = l;
        if (l != null && running) l.onProgress(lastPercent, lastStage);
    }

    public static void cancel() {
        if (instance != null) instance.doCancel();
    }

    @Nullable @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (running || pending == null) { if (!running) stopSelf(); return START_NOT_STICKY; }
        instance = this;
        job = pending;
        pending = null;
        running = true;
        attempt = 0;
        lastPercent = 0;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null)
            nm.createNotificationChannel(new NotificationChannel(CH, "Exportación de vídeo", NotificationManager.IMPORTANCE_LOW));
        Notification n = notif("Preparando…", 0, true);
        if (Build.VERSION.SDK_INT >= 29) startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(NID, n);
        PowerManager pm = getSystemService(PowerManager.class);
        wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "galeria:export");
        wl.acquire(12 * 60 * 60 * 1000L);
        startAttempt();
        return START_NOT_STICKY;
    }

    private Notification notif(String text, int pct, boolean ongoing) {
        Intent open = new Intent(this, VideoEditorActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_video).setContentTitle(ongoing ? "Exportando vídeo" : text)
                .setContentText(ongoing ? text : null).setOngoing(ongoing).setOnlyAlertOnce(true).setContentIntent(pi);
        if (ongoing) b.setProgress(100, pct, pct == 0);
        return b.build();
    }

    private void post(String stage, int pct) {
        lastStage = stage;
        lastPercent = pct;
        if (listener != null) listener.onProgress(pct, stage);
        getSystemService(NotificationManager.class).notify(NID, notif(stage + " · " + pct + "%", pct, true));
    }

    private void startAttempt() {
        File out = new File(job.outputPath);
        if (out.exists()) out.delete();
        boolean transmuxPossible = !job.hasVideoEffects() && (job.clips.size() == 1 || job.sameFormats());
        // salta el intento "sin recodificar" si hay efectos de vídeo
        if (attempt == 0 && !transmuxPossible) attempt = 1;
        try {
            Composition comp = buildComposition(attempt == 0);
            Transformer.Builder tb = new Transformer.Builder(this)
                    .setLooper(Looper.getMainLooper())
                    .addListener(new Transformer.Listener() {
                        @Override public void onCompleted(Composition c, ExportResult r) { finishOk(); }
                        @Override public void onError(Composition c, ExportResult r, ExportException e) { failed(e); }
                    });
            if (attempt == 0 && job.clips.size() == 1) tb.experimentalSetTrimOptimizationEnabled(true);
            if (attempt == 2) {
                tb.setVideoMimeType(MimeTypes.VIDEO_H264);
                tb.setAudioMimeType(MimeTypes.AUDIO_AAC);
            }
            transformer = tb.build();
            transformer.start(comp, job.outputPath);
            post(attempt == 0 ? "Procesando (rápido)" : "Codificando", 0);
            h.postDelayed(poll, 500);
        } catch (Throwable t) {
            failed(t);
        }
    }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (transformer == null || !running) return;
            ProgressHolder ph = new ProgressHolder();
            int state = transformer.getProgress(ph);
            if (state == Transformer.PROGRESS_STATE_AVAILABLE) post(attempt == 0 ? "Procesando (rápido)" : "Codificando", ph.progress);
            h.postDelayed(this, 700);
        }
    };

    private void failed(Throwable e) {
        h.removeCallbacks(poll);
        if (e != null) e.printStackTrace();
        if (!running) return;
        if (attempt < 2) {
            attempt++;
            transformer = null;
            h.post(this::startAttempt);
            return;
        }
        String msg = e instanceof ExportException ? ((ExportException) e).getErrorCodeName() + ": " + e.getMessage() : String.valueOf(e);
        new File(job.outputPath).delete();
        end();
        getSystemService(NotificationManager.class).notify(NID + 1, notif("Error al exportar el vídeo", 0, false));
        if (listener != null) listener.onError(msg);
    }

    private void finishOk() {
        h.removeCallbacks(poll);
        File f = new File(job.outputPath);
        String path = f.getAbsolutePath();
        try {
            Uri u = FileOps.publish(this, f, "video/mp4", Media.VIDEO);
            if (!"file".equals(u.getScheme())) path = u.toString();
        } catch (Exception ex) { ex.printStackTrace(); }
        Session.dirty = true;
        final String fp = path;
        end();
        Intent play = new Intent(this, PlayerActivity.class)
                .setDataAndType(fp.startsWith("content:") ? Uri.parse(fp) : Uri.fromFile(new File(fp)), "video/mp4")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_video).setContentTitle("Vídeo guardado").setContentText(new File(fp).getName()).setAutoCancel(true);
        if (!fp.startsWith("/")) b.setContentIntent(PendingIntent.getActivity(this, 1, play, PendingIntent.FLAG_IMMUTABLE));
        getSystemService(NotificationManager.class).notify(NID + 1, b.build());
        if (listener != null) listener.onDone(fp);
    }

    private void doCancel() {
        if (!running) return;
        running = false;
        h.removeCallbacks(poll);
        try { if (transformer != null) transformer.cancel(); } catch (Exception ignored) {}
        new File(job.outputPath).delete();
        end();
        if (listener != null) listener.onError("Cancelado");
    }

    private void end() {
        running = false;
        transformer = null;
        for (Bitmap b : overlayCache.values()) b.recycle();
        overlayCache.clear();
        if (wl != null && wl.isHeld()) wl.release();
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        stopSelf();
        instance = null;
    }

    // ------------------------------------------------------------------

    private Composition buildComposition(boolean transmux) {
        List<EditedMediaItem> items = new ArrayList<>();
        // tamaño de salida común (el del primer clip tras recorte y rotación)
        int outW = 0, outH = 0;
        for (ExportJob.Clip c : job.clips) {
            MediaItem.Builder mb = new MediaItem.Builder().setUri(c.uri);
            if (c.trimmed()) {
                MediaItem.ClippingConfiguration.Builder cc = new MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(c.startMs);
                if (c.endMs > 0 && c.endMs < c.durationMs - 50) cc.setEndPositionMs(c.endMs);
                mb.setClippingConfiguration(cc.build());
            }
            EditedMediaItem.Builder eb = new EditedMediaItem.Builder(mb.build());
            if (job.mute) eb.setRemoveAudio(true);
            if (job.speed != 1f) eb.setSpeed(new SpeedParameters(constantSpeed(job.speed), true));

            List<Effect> fx = new ArrayList<>();
            int w = c.dispW(), hgt = c.dispH();
            if (job.overlay != null && !job.overlay.isEmpty() && w > 0 && hgt > 0) {
                List<TextureOverlay> ov = new ArrayList<>();
                ov.add(BitmapOverlay.createStaticBitmapOverlay(overlayBitmap(w, hgt)));
                fx.add(new OverlayEffect(ov));
            }
            if (job.crop != null) {
                RectF2 r = new RectF2(job.crop.left, job.crop.top, job.crop.right, job.crop.bottom);
                fx.add(new Crop(2 * r.l - 1, 2 * r.r - 1, 1 - 2 * r.b, 1 - 2 * r.t));
                w = Math.round(w * (r.r - r.l));
                hgt = Math.round(hgt * (r.b - r.t));
            }
            if (job.rotation != 0 || job.flipH || job.flipV) {
                ScaleAndRotateTransformation.Builder sr = new ScaleAndRotateTransformation.Builder();
                // Media3 rota en sentido antihorario: se invierte para girar en sentido horario
                if (job.rotation != 0) sr.setRotationDegrees(360 - job.rotation);
                if (job.flipH || job.flipV) sr.setScale(job.flipH ? -1 : 1, job.flipV ? -1 : 1);
                fx.add(sr.build());
                if (job.rotation % 180 != 0) { int t = w; w = hgt; hgt = t; }
            }
            if (outW == 0) { outW = w; outH = hgt; }
            if (job.maxShortSide > 0 && Math.min(outW, outH) > job.maxShortSide) {
                float f = job.maxShortSide / (float) Math.min(outW, outH);
                outW = even(Math.round(outW * f));
                outH = even(Math.round(outH * f));
            }
            // con varios clips, todos se ajustan al tamaño del primero (bandas negras si difiere)
            boolean needPresentation = (job.clips.size() > 1 && (w != outW || hgt != outH)) || job.maxShortSide > 0;
            if (needPresentation && outW > 0 && outH > 0)
                fx.add(Presentation.createForWidthAndHeight(even(outW), even(outH), Presentation.LAYOUT_SCALE_TO_FIT));
            eb.setEffects(new Effects(new ArrayList<AudioProcessor>(), fx));
            items.add(eb.build());
        }
        EditedMediaItemSequence seq = new EditedMediaItemSequence.Builder(items)
                .experimentalSetForceAudioTrack(!job.mute && job.clips.size() > 1)
                .build();
        Composition.Builder cb = new Composition.Builder(seq);
        if (transmux && job.clips.size() > 1) {
            cb.setTransmuxVideo(true);
            if (!job.mute) cb.setTransmuxAudio(true);
        }
        return cb.build();
    }

    private static int even(int v) { return Math.max(2, v - (v % 2)); }

    private static final class RectF2 {
        final float l, t, r, b;
        RectF2(float l, float t, float r, float b) { this.l = l; this.t = t; this.r = r; this.b = b; }
    }

    private Bitmap overlayBitmap(int w, int h) {
        // limita la memoria: hasta 4K
        String key = w + "x" + h;
        Bitmap b = overlayCache.get(key);
        if (b != null) return b;
        b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        job.overlay.draw(new Canvas(b), 0, 0, w, h);
        overlayCache.put(key, b);
        return b;
    }

    private static SpeedProvider constantSpeed(float s) {
        return new SpeedProvider() {
            @Override public float getSpeed(long timeUs) { return s; }
            @Override public long getNextSpeedChangeTimeUs(long timeUs) { return C.TIME_UNSET; }
        };
    }
}
