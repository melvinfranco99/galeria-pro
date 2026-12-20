package com.melvin.galeria;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Carga asíncrona de miniaturas con caché LRU. */
public final class ThumbLoader {
    private static final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(
            (int) Math.min(Runtime.getRuntime().maxMemory() / 6, 96L * 1024 * 1024)) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private static final ExecutorService pool = Executors.newFixedThreadPool(4);
    private static final Handler main = new Handler(Looper.getMainLooper());

    private ThumbLoader() {}

    public static void clear() { cache.evictAll(); }

    public static void load(Context ctx, Media m, ImageView iv, int px) {
        String key = m.type + ":" + m.id + ":" + m.dateModified + ":" + (px > 400 ? 1 : 0);
        iv.setTag(R.id.thumb_key, key);
        Bitmap b = cache.get(key);
        if (b != null) { iv.setImageBitmap(b); return; }
        iv.setImageDrawable(null);
        Context app = ctx.getApplicationContext();
        pool.execute(() -> {
            if (!key.equals(iv.getTag(R.id.thumb_key))) return;
            Bitmap bm = make(app, m, px);
            if (bm == null) return;
            cache.put(key, bm);
            main.post(() -> { if (key.equals(iv.getTag(R.id.thumb_key))) iv.setImageBitmap(bm); });
        });
    }

    @SuppressWarnings("deprecation")
    static Bitmap make(Context c, Media m, int px) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                return c.getContentResolver().loadThumbnail(m.uri, new Size(px, px), null);
            }
            if (m.type == Media.IMAGE) {
                Bitmap b = MediaStore.Images.Thumbnails.getThumbnail(c.getContentResolver(), m.id,
                        MediaStore.Images.Thumbnails.MINI_KIND, null);
                if (b != null) return b;
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inSampleSize = Math.max(1, Math.max(m.width, m.height) / px);
                return BitmapFactory.decodeFile(m.path, o);
            }
            if (m.type == Media.VIDEO) {
                return MediaStore.Video.Thumbnails.getThumbnail(c.getContentResolver(), m.id,
                        MediaStore.Video.Thumbnails.MINI_KIND, null);
            }
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(c, m.uri);
                byte[] art = r.getEmbeddedPicture();
                if (art == null) return null;
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(art, 0, art.length, o);
                o.inSampleSize = Math.max(1, Math.max(o.outWidth, o.outHeight) / px);
                o.inJustDecodeBounds = false;
                return BitmapFactory.decodeByteArray(art, 0, art.length, o);
            } finally { r.release(); }
        } catch (Throwable t) {
            return null;
        }
    }
}
