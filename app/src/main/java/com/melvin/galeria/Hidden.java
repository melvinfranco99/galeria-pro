package com.melvin.galeria;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/**
 * Ocultación temporal dentro de la app: los archivos no se mueven ni se modifican,
 * solo dejan de mostrarse en Galería Pro hasta que se desocultan.
 */
public final class Hidden {
    private Hidden() {}

    private static SharedPreferences p(Context c) { return Util.prefs(c); }

    public static Set<String> folders(Context c) { return new HashSet<>(p(c).getStringSet("hidden_folders", new HashSet<>())); }

    public static Set<String> files(Context c) { return new HashSet<>(p(c).getStringSet("hidden_files", new HashSet<>())); }

    public static void hideFolder(Context c, String folder) {
        Set<String> s = folders(c);
        s.add(folder);
        p(c).edit().putStringSet("hidden_folders", s).apply();
    }

    public static void hideFiles(Context c, Iterable<Media> items) {
        Set<String> s = files(c);
        for (Media m : items) if (m.path != null) s.add(m.path);
        p(c).edit().putStringSet("hidden_files", s).apply();
    }

    public static int count(Context c) { return folders(c).size() + files(c).size(); }

    public static void unhideAll(Context c) {
        p(c).edit().remove("hidden_folders").remove("hidden_files").apply();
    }

    public static void unhideFolder(Context c, String folder) {
        Set<String> s = folders(c);
        s.remove(folder);
        p(c).edit().putStringSet("hidden_folders", s).apply();
    }

    public static void unhideFile(Context c, String path) {
        Set<String> s = files(c);
        s.remove(path);
        p(c).edit().putStringSet("hidden_files", s).apply();
    }

    public static boolean isHidden(Media m, Set<String> folders, Set<String> files) {
        return (m.folder != null && folders.contains(m.folder)) || (m.path != null && files.contains(m.path));
    }
}
