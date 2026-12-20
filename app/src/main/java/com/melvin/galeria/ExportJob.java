package com.melvin.galeria;

import android.graphics.RectF;
import android.net.Uri;

import java.util.ArrayList;
import java.util.List;

/** Descripción completa de una exportación de vídeo. */
public class ExportJob {
    public static class Clip {
        public Uri uri;
        public String name;
        public long durationMs;
        public long startMs, endMs; // recorte en tiempo
        public int width, height, rotation; // del archivo
        public String mime;
        public String videoCodec, audioCodec; // p. ej. video/avc, audio/mp4a-latm
        public int sampleRate, channels;
        public String folder;
        /** Tamaño mostrado (con la rotación aplicada). */
        public int dispW() { return rotation % 180 == 0 ? width : height; }
        public int dispH() { return rotation % 180 == 0 ? height : width; }
        public boolean trimmed() { return startMs > 0 || (endMs > 0 && endMs < durationMs - 50); }
    }

    public final List<Clip> clips = new ArrayList<>();
    public RectF crop;          // normalizado; null = sin recorte
    public int rotation;        // 0/90/180/270 (horario)
    public boolean flipH, flipV;
    public boolean mute;
    public float speed = 1f;
    public int maxShortSide;    // 0 = original
    public Overlay overlay;     // dibujos y textos (null = ninguno)
    public String outputPath;
    public String outputFolder;

    public boolean hasVideoEffects() {
        return crop != null || rotation != 0 || flipH || flipV || maxShortSide > 0
                || (overlay != null && !overlay.isEmpty()) || speed != 1f;
    }

    /** ¿Se pueden concatenar sin recodificar? (mismo códec, resolución, rotación y audio) */
    public boolean sameFormats() {
        Clip a = clips.get(0);
        if (a.videoCodec == null) return false;
        for (Clip c : clips) {
            if (!a.videoCodec.equals(c.videoCodec) || a.width != c.width || a.height != c.height || a.rotation != c.rotation)
                return false;
            if (a.audioCodec == null ? c.audioCodec != null : !a.audioCodec.equals(c.audioCodec)) return false;
            if (a.sampleRate != c.sampleRate || a.channels != c.channels) return false;
        }
        return true;
    }

    public long totalDurationMs() {
        long t = 0;
        for (Clip c : clips) t += (c.endMs > 0 ? c.endMs : c.durationMs) - c.startMs;
        return (long) (t / speed);
    }
}
