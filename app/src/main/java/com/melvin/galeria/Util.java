package com.melvin.galeria;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.os.Build;
import android.os.Environment;
import android.util.TypedValue;

import androidx.appcompat.app.AppCompatDelegate;

import java.util.Locale;

public final class Util {
    private Util() {}

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("galeria", Context.MODE_PRIVATE);
    }

    /** 0 = sistema, 1 = claro, 2 = oscuro */
    public static void applyTheme(Context c) {
        int m = prefs(c).getInt("theme", 0);
        AppCompatDelegate.setDefaultNightMode(m == 1 ? AppCompatDelegate.MODE_NIGHT_NO
                : m == 2 ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
    }

    public static int cycleTheme(Context c) {
        int m = (prefs(c).getInt("theme", 0) + 1) % 3;
        prefs(c).edit().putInt("theme", m).apply();
        applyTheme(c);
        return m;
    }

    public static int themeIcon(Context c) {
        int m = prefs(c).getInt("theme", 0);
        return m == 1 ? R.drawable.ic_light : m == 2 ? R.drawable.ic_dark : R.drawable.ic_auto;
    }

    public static String themeName(int m) {
        return m == 1 ? "Tema claro" : m == 2 ? "Tema oscuro" : "Tema del sistema";
    }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static int attrColor(Context c, int attr) {
        TypedValue tv = new TypedValue();
        c.getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }

    public static String time(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000, h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, sec) : String.format(Locale.US, "%d:%02d", m, sec);
    }

    public static String timePrecise(long ms) {
        if (ms < 0) ms = 0;
        return time(ms) + String.format(Locale.US, ".%01d", (ms % 1000) / 100);
    }

    public static String size(long b) {
        if (b < 1024) return b + " B";
        double k = b / 1024.0;
        if (k < 1024) return String.format(Locale.getDefault(), "%.0f KB", k);
        double m = k / 1024.0;
        if (m < 1024) return String.format(Locale.getDefault(), "%.1f MB", m);
        return String.format(Locale.getDefault(), "%.2f GB", m / 1024.0);
    }

    /** ¿Podemos escribir directamente en el almacenamiento compartido? */
    public static boolean canWriteFiles(Context c) {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return c.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    public static String typeName(int t) {
        return t == Media.IMAGE ? "Imágenes" : t == Media.VIDEO ? "Vídeos" : "Audios";
    }

    public static int screenW(Activity a) { return Resources.getSystem().getDisplayMetrics().widthPixels; }
}
