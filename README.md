# Galería Pro

App de galería para Android (7.0+) con editor de fotos y de vídeo. Sin anuncios, sin conexión y sin rastreo.

**Descarga:** https://melvinfranco99.github.io/galeria-pro/

## Funciones
- Imágenes, Vídeos y Audios separados, cada uno con sus álbumes (carpetas) y un álbum «Todos».
- Selección múltiple: **mover** o **copiar** a cualquier álbum (o a uno nuevo), compartir y eliminar. Se puede hacer desde la cuadrícula o desde el visor.
- Visor con zoom, GIF/WebP animados, HEIF y AVIF. Reproductor (ExoPlayer) con lista de reproducción, velocidad e imagen en imagen.
- **Editor de imágenes:** recorte libre o con proporción, rotar y voltear, dibujo (pincel, resaltador, borrar trazos, color y grosor), textos (color, tamaño, fondo, giro, mover o pellizcar para escalar), brillo, contraste, saturación, calidez y filtros, deshacer, guardar como copia o sobrescribir.
- **Editor de vídeo (Media3 Transformer):** cortar en tiempo, recortar la imagen, rotar o aplicar espejo, texto y dibujo encima, silenciar, cambiar la velocidad, elegir resolución y **unir dos o más vídeos** (reordenar, duplicar, añadir desde la galería o desde archivos).
- Funciona sin límite de tamaño. Los vídeos se procesan en streaming con aceleración por hardware y se exportan en un servicio en primer plano con notificación de progreso. Cuando no hay efectos de imagen y los formatos coinciden, cortar o unir se hace sin recodificar.
- **Ocultar temporalmente** álbumes (mantener pulsado) o fotos y vídeos (selección › Ocultar, o desde el visor). Los archivos no se tocan. En ⋮ › Elementos ocultos se desocultan uno a uno o con **Desocultar todo**. *(v1.1)*
- Tema claro, oscuro o el del sistema.

## Compilar
```
GALERIA_KS_PASS=... ./gradlew assembleRelease   # firma con keystore/galeria.jks (no incluido)
./gradlew assembleDebug
```
Java 17 o superior, compileSdk 36, Media3 1.11.1.
