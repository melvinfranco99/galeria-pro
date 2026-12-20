package com.melvin.galeria;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;

import java.io.InputStream;

/** Decodificación robusta de imágenes (JPEG, PNG, WebP, GIF, HEIF, AVIF, BMP…) con submuestreo. */
public final class ImageIO {
    private ImageIO() {}

    /** Decodifica a un tamaño máximo (lado mayor), respetando la orientación EXIF. */
    public static Bitmap decode(Context c, Uri uri, int maxSide, boolean mutable) throws Exception {
        if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.Source src = ImageDecoder.createSource(c.getContentResolver(), uri);
            return ImageDecoder.decodeBitmap(src, (dec, info, s) -> {
                int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                int big = Math.max(w, h);
                if (big > maxSide) {
                    float f = maxSide / (float) big;
                    dec.setTargetSize(Math.max(1, Math.round(w * f)), Math.max(1, Math.round(h * f)));
                }
                dec.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                dec.setMutableRequired(mutable);
            });
        }
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= maxSide) s *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = s;
        o.inMutable = mutable;
        Bitmap b;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) { b = BitmapFactory.decodeStream(in, null, o); }
        if (b == null) throw new Exception("Formato no soportado");
        int rot = 0;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            int ori = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            rot = ori == ExifInterface.ORIENTATION_ROTATE_90 ? 90 : ori == ExifInterface.ORIENTATION_ROTATE_180 ? 180
                    : ori == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
        } catch (Exception ignored) {}
        if (b.getWidth() > maxSide * 1.2f || b.getHeight() > maxSide * 1.2f || rot != 0) {
            float f = Math.min(1f, maxSide / (float) Math.max(b.getWidth(), b.getHeight()));
            Matrix mx = new Matrix();
            mx.postScale(f, f);
            mx.postRotate(rot);
            Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), mx, true);
            if (r != b) b.recycle();
            b = mutable && !r.isMutable() ? r.copy(Bitmap.Config.ARGB_8888, true) : r;
        }
        return b;
    }

    /** Para GIF/WebP animados (API 28+): devuelve un Drawable animado, o null. */
    public static Drawable animated(Context c, Uri uri, int maxSide) {
        if (Build.VERSION.SDK_INT < 28) return null;
        try {
            Drawable d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(c.getContentResolver(), uri), (dec, info, s) -> {
                int big = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                if (big > maxSide) {
                    float f = maxSide / (float) big;
                    dec.setTargetSize(Math.round(info.getSize().getWidth() * f), Math.round(info.getSize().getHeight() * f));
                }
            });
            if (d instanceof android.graphics.drawable.AnimatedImageDrawable) {
                ((android.graphics.drawable.AnimatedImageDrawable) d).start();
                return d;
            }
        } catch (Exception ignored) {}
        return null;
    }
}
