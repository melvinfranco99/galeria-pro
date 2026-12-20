package com.melvin.galeria;

import java.util.ArrayList;
import java.util.List;

/** Carpeta que contiene archivos de un tipo. */
public class Album {
    public String folder;   // ruta absoluta, o "" para "Todos"
    public String name;
    public final List<Media> items = new ArrayList<>();
    public long totalSize;
    public long latest;

    public Media cover() { return items.isEmpty() ? null : items.get(0); }
}
