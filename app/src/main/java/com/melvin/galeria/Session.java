package com.melvin.galeria;

import java.util.ArrayList;
import java.util.List;

/** Listas compartidas entre pantallas (evita el límite de tamaño de los Intents). */
public final class Session {
    private Session() {}
    public static List<Media> viewerItems = new ArrayList<>();
    public static List<Media> playerItems = new ArrayList<>();
    public static List<Media> editClips = new ArrayList<>();
    /** Se pone a true cuando algo cambió en disco y las listas deben recargarse. */
    public static boolean dirty;
}
