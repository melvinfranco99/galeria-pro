package com.melvin.galeria;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Lee MediaStore y agrupa por carpeta (álbum). */
public final class MediaRepo {
    private MediaRepo() {}

    /** Caché en memoria de la última consulta por tipo. */
    private static final Map<Integer, List<Media>> cache = new HashMap<>();

    public static Uri collection(int type) {
        if (Build.VERSION.SDK_INT >= 29) {
            String vol = MediaStore.VOLUME_EXTERNAL;
            return type == Media.IMAGE ? MediaStore.Images.Media.getContentUri(vol)
                    : type == Media.VIDEO ? MediaStore.Video.Media.getContentUri(vol)
                    : MediaStore.Audio.Media.getContentUri(vol);
        }
        return type == Media.IMAGE ? MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                : type == Media.VIDEO ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
    }

    public static synchronized List<Media> cached(int type) {
        List<Media> l = cache.get(type);
        return l == null ? new ArrayList<>() : l;
    }

    @SuppressWarnings("deprecation")
    public static List<Media> query(Context ctx, int type) {
        List<Media> out = new ArrayList<>();
        ContentResolver cr = ctx.getContentResolver();
        List<String> cols = new ArrayList<>();
        cols.add(MediaStore.MediaColumns._ID);
        cols.add(MediaStore.MediaColumns.DISPLAY_NAME);
        cols.add(MediaStore.MediaColumns.DATA);
        cols.add(MediaStore.MediaColumns.SIZE);
        cols.add(MediaStore.MediaColumns.DATE_MODIFIED);
        cols.add(MediaStore.MediaColumns.MIME_TYPE);
        if (Build.VERSION.SDK_INT >= 29) cols.add(MediaStore.MediaColumns.RELATIVE_PATH);
        if (type != Media.AUDIO) {
            cols.add(MediaStore.MediaColumns.WIDTH);
            cols.add(MediaStore.MediaColumns.HEIGHT);
        }
        if (type == Media.VIDEO) cols.add(MediaStore.Video.VideoColumns.DURATION);
        if (type == Media.AUDIO) {
            cols.add(MediaStore.Audio.AudioColumns.DURATION);
            cols.add(MediaStore.Audio.AudioColumns.ARTIST);
            cols.add(MediaStore.Audio.AudioColumns.ALBUM);
        }
        Uri coll = collection(type);
        String sel = null;
        if (Build.VERSION.SDK_INT >= 30) sel = MediaStore.MediaColumns.IS_PENDING + "=0 AND " + MediaStore.MediaColumns.IS_TRASHED + "=0";
        String root = Environment.getExternalStorageDirectory().getAbsolutePath();
        try (Cursor c = cr.query(coll, cols.toArray(new String[0]), sel, null,
                MediaStore.MediaColumns.DATE_MODIFIED + " DESC")) {
            if (c == null) return out;
            int iId = c.getColumnIndex(MediaStore.MediaColumns._ID);
            int iName = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME);
            int iData = c.getColumnIndex(MediaStore.MediaColumns.DATA);
            int iSize = c.getColumnIndex(MediaStore.MediaColumns.SIZE);
            int iDate = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED);
            int iMime = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE);
            int iRel = Build.VERSION.SDK_INT >= 29 ? c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH) : -1;
            int iW = c.getColumnIndex(MediaStore.MediaColumns.WIDTH);
            int iH = c.getColumnIndex(MediaStore.MediaColumns.HEIGHT);
            int iDur = c.getColumnIndex(MediaStore.Video.VideoColumns.DURATION);
            int iArt = c.getColumnIndex(MediaStore.Audio.AudioColumns.ARTIST);
            int iAlb = c.getColumnIndex(MediaStore.Audio.AudioColumns.ALBUM);
            while (c.moveToNext()) {
                Media m = new Media();
                m.type = type;
                m.id = c.getLong(iId);
                m.uri = ContentUris.withAppendedId(coll, m.id);
                m.name = c.getString(iName);
                m.path = iData >= 0 ? c.getString(iData) : null;
                m.size = c.getLong(iSize);
                m.dateModified = c.getLong(iDate);
                m.mime = c.getString(iMime);
                if (iW >= 0) { m.width = c.getInt(iW); m.height = c.getInt(iH); }
                if (iDur >= 0) m.duration = c.getLong(iDur);
                if (iArt >= 0) m.artist = c.getString(iArt);
                if (iAlb >= 0) m.album = c.getString(iAlb);
                if (m.path != null) {
                    File f = new File(m.path);
                    if (m.name == null) m.name = f.getName();
                    m.folder = f.getParent();
                } else if (iRel >= 0 && c.getString(iRel) != null) {
                    String rel = c.getString(iRel);
                    if (rel.endsWith("/")) rel = rel.substring(0, rel.length() - 1);
                    m.folder = root + "/" + rel;
                    m.path = m.folder + "/" + m.name;
                } else {
                    m.folder = root;
                }
                if (m.name == null) m.name = "?";
                out.add(m);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        java.util.Set<String> hf = Hidden.folders(ctx), hi = Hidden.files(ctx);
        if (!hf.isEmpty() || !hi.isEmpty()) {
            List<Media> vis = new ArrayList<>(out.size());
            for (Media m : out) if (!Hidden.isHidden(m, hf, hi)) vis.add(m);
            out = vis;
        }
        synchronized (MediaRepo.class) { cache.put(type, out); }
        return out;
    }

    public static List<Album> albums(List<Media> all) {
        Map<String, Album> map = new HashMap<>();
        List<Album> list = new ArrayList<>();
        String root = Environment.getExternalStorageDirectory().getAbsolutePath();
        for (Media m : all) {
            Album a = map.get(m.folder);
            if (a == null) {
                a = new Album();
                a.folder = m.folder;
                a.name = m.folder.equals(root) ? "Almacenamiento interno" : new File(m.folder).getName();
                a.latest = m.dateModified;
                map.put(m.folder, a);
                list.add(a);
            }
            a.items.add(m);
            a.totalSize += m.size;
        }
        Collections.sort(list, (x, y) -> Long.compare(y.latest, x.latest));
        if (!all.isEmpty()) {
            Album t = new Album();
            t.folder = "";
            t.name = "Todos";
            t.items.addAll(all);
            for (Media m : all) t.totalSize += m.size;
            list.add(0, t);
        }
        return list;
    }

    public static List<Media> inFolder(int type, String folder) {
        List<Media> res = new ArrayList<>();
        for (Media m : cached(type)) if (folder.isEmpty() || folder.equals(m.folder)) res.add(m);
        return res;
    }

    /** Ruta relativa legible ("DCIM/Camera"). */
    public static String pretty(String folder) {
        String root = Environment.getExternalStorageDirectory().getAbsolutePath();
        if (folder == null) return "";
        if (folder.startsWith(root)) {
            String r = folder.substring(root.length());
            return r.isEmpty() ? "/" : r.substring(1);
        }
        return folder;
    }
}
