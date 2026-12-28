package com.renaser.crm.renaser_crm.archivosdechat.dominio;

import com.renaser.crm.renaser_crm.archivosdechat.dominio.InspectorDeArchivos.NoValido;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Lo que WhatsApp exige de un sticker, por sus bytes (spec 055): un WebP entero de 512 × 512, de hasta 100 KB si es fijo y 500 KB si se mueve. Salta de
 * trozo en trozo por el contenedor RIFF y compara los tamaños que declara con los que hay: uno cortado o que miente no pasa.
 */
public final class StickerWebp {

    public static final int LADO = 512;
    public static final int TOPE_FIJO = 100 * 1024;
    public static final int TOPE_ANIMADO = 500 * 1024;

    private final byte[] b;
    private boolean animado;
    private boolean conAnim;
    private int cuadros;
    private boolean conImagen;

    private StickerWebp(byte[] b) {
        this.b = b;
    }

    /** Sin los bytes que le sobren después de lo que declara; el resto se comprueba igual. Uno cortado queda como está. */
    public static byte[] sinSobras(byte[] bytes) {
        var s = new StickerWebp(bytes);
        return s.es(0, "RIFF") && s.es(8, "WEBP") && s.cuatro(4) + 8 < bytes.length ? Arrays.copyOf(bytes, (int) s.cuatro(4) + 8) : bytes;
    }

    /** @return si se mueve */
    public static boolean animado(byte[] bytes) throws NoValido {
        if (bytes.length > TOPE_ANIMADO) throw pesado();
        var s = new StickerWebp(bytes);
        s.recorrer();
        if (!s.animado && bytes.length > TOPE_FIJO) throw pesado();
        return s.animado;
    }

    public static NoValido pesado() {
        return new NoValido("sticker_pesado", "Ese sticker pesa demasiado: WhatsApp acepta hasta 100 KB, o 500 KB si se mueve.");
    }

    private static void exigir(boolean valido) throws NoValido {
        if (!valido) throw new NoValido("contenido_distinto", "Ese archivo no es un sticker, o está dañado.");
    }

    private void recorrer() throws NoValido {
        exigir(b.length >= 20 && es(0, "RIFF") && es(8, "WEBP") && cuatro(4) + 8 == b.length);
        boolean extendido = es(12, "VP8X");
        int pos = 12;
        while (pos < b.length) {
            int dentro = pos + 8;
            int fin = finDelTrozo(pos, b.length);
            if (es(pos, "VP8X")) {
                exigir(pos == 12 && fin - dentro == 10);
                animado = (b[dentro] & 0x02) != 0;
                medidas(tres(dentro + 4) + 1, tres(dentro + 7) + 1);
            } else if (es(pos, "ANIM")) {
                conAnim = true;
            } else if (es(pos, "ANMF")) {
                cuadro(dentro, fin);
            } else if (esImagen(pos)) {
                exigir(!conImagen && (extendido || pos == 12));
                int[] lados = lados(pos, fin);
                medidas(lados[0], lados[1]);
                conImagen = true;
            }
            // Lo demás (transparencia, colores, datos del autor) no cambia si WhatsApp lo acepta.
            pos = fin + (fin - dentro & 1);
        }
        exigir(animado ? conAnim && cuadros > 0 && !conImagen : conImagen && cuadros == 0);
    }

    /** Un cuadro de la animación: dentro del lienzo y con su imagen. */
    private void cuadro(int desde, int hasta) throws NoValido {
        exigir(hasta - desde >= 24);
        int ancho = tres(desde + 6) + 1;
        int alto = tres(desde + 9) + 1;
        exigir(tres(desde) * 2 + ancho <= LADO && tres(desde + 3) * 2 + alto <= LADO);
        int pos = desde + 16;
        boolean dibujado = false;
        while (pos < hasta) {
            int fin = finDelTrozo(pos, hasta);
            if (esImagen(pos)) {
                int[] lados = lados(pos, fin);
                exigir(lados[0] == ancho && lados[1] == alto);
                dibujado = true;
            }
            pos = fin + (fin - pos & 1);
        }
        exigir(dibujado);
        cuadros++;
    }

    private int finDelTrozo(int pos, int hasta) throws NoValido {
        exigir(pos + 8 <= hasta);
        long fin = pos + 8 + cuatro(pos + 4);
        exigir(fin <= hasta);
        return (int) fin;
    }

    private boolean esImagen(int pos) {
        return es(pos, "VP8 ") || es(pos, "VP8L");
    }

    /** El ancho y el alto que lleva la imagen por dentro, que deben ser los que dice el contenedor. */
    private int[] lados(int pos, int fin) throws NoValido {
        int d = pos + 8;
        if (es(pos, "VP8L")) {
            exigir(fin - d > 5 && (b[d] & 0xff) == 0x2f);
            int bits = (int) cuatro(d + 1);
            return new int[] {(bits & 0x3fff) + 1, (bits >>> 14 & 0x3fff) + 1};
        }
        exigir(fin - d > 10 && (b[d] & 1) == 0 && (b[d + 3] & 0xff) == 0x9d && b[d + 4] == 0x01 && b[d + 5] == 0x2a);
        // La primera parte de la imagen también dice cuánto mide.
        exigir((tres(d) >>> 5) <= fin - d - 10);
        return new int[] {dos(d + 6) & 0x3fff, dos(d + 8) & 0x3fff};
    }

    private static void medidas(int ancho, int alto) throws NoValido {
        if (ancho != LADO || alto != LADO) {
            throw new NoValido("sticker_medidas", "WhatsApp solo acepta stickers de 512 × 512 puntos, y este mide " + ancho + " × " + alto + ".");
        }
    }

    private boolean es(int en, String nombre) {
        return en + 4 <= b.length && nombre.equals(new String(b, en, 4, StandardCharsets.ISO_8859_1));
    }

    private int dos(int i) {
        return b[i] & 0xff | (b[i + 1] & 0xff) << 8;
    }

    private int tres(int i) {
        return dos(i) | (b[i + 2] & 0xff) << 16;
    }

    private long cuatro(int i) {
        return tres(i) | (b[i + 3] & 0xffL) << 24;
    }
}
