package com.melvin.galeria;

import android.net.Uri;

/** Un archivo multimedia del dispositivo. */
public class Media {
    public static final int IMAGE = 0, VIDEO = 1, AUDIO = 2;

    public long id;
    public int type;
    public Uri uri;
    public String path;      // ruta absoluta (puede ser null)
    public String folder;    // carpeta contenedora (clave del álbum)
    public String name;
    public String mime;
    public long size;
    public long dateModified; // segundos
    public long duration;     // ms
    public int width, height;
    public String artist, album;

    public boolean isGif() { return mime != null && (mime.equals("image/gif") || mime.equals("image/webp")); }
}
