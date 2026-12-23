package com.renaser.crm.renaser_crm.archivosdechat.dominio;

import java.io.EOFException;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Qué lleva dentro un MP4, un 3GP o un M4A: su marca y el códec de cada pista. Salta de caja en caja sin cargar el archivo; con topes, para que uno
 * armado con mala intención no la deje dando vueltas.
 */
final class CajasMp4 {

    private static final int MAX_CAJAS = 20_000;

    final String marca;
    /** Los códecs de las pistas de video y de audio («avc1», «mp4a»…). */
    final List<String> video = new ArrayList<>();
    final List<String> audio = new ArrayList<>();

    private final RandomAccessFile archivo;
    private int vistas;
    private String pista;

    private CajasMp4(RandomAccessFile archivo) throws IOException {
        this.archivo = archivo;
        archivo.seek(8);
        this.marca = cuatro();
        recorrer(0, archivo.length(), 0);
    }

    /** Nulo si no es de esta familia o está cortado. */
    static CajasMp4 leer(RandomAccessFile archivo) throws IOException {
        if (archivo.length() < 16) return null;
        archivo.seek(4);
        byte[] b = new byte[4];
        archivo.readFully(b);
        if (!"ftyp".equals(new String(b, StandardCharsets.ISO_8859_1))) return null;
        try {
            return new CajasMp4(archivo);
        } catch (EOFException e) {
            return null;
        }
    }

    private String cuatro() throws IOException {
        byte[] b = new byte[4];
        archivo.readFully(b);
        return new String(b, StandardCharsets.ISO_8859_1);
    }

    private void recorrer(long desde, long hasta, int hondo) throws IOException {
        long pos = desde;
        while (pos + 8 <= hasta && ++vistas <= MAX_CAJAS) {
            archivo.seek(pos);
            long largo = archivo.readInt() & 0xffffffffL;
            String tipo = cuatro();
            long cabecera = 8;
            if (largo == 1) {
                largo = archivo.readLong();
                cabecera = 16;
            } else if (largo == 0) {
                largo = hasta - pos;
            }
            if (largo < cabecera || largo > hasta - pos) return;
            long dentro = pos + cabecera;
            switch (tipo) {
                case "moov", "trak", "mdia", "minf", "stbl" -> {
                    if (hondo < 6) recorrer(dentro, pos + largo, hondo + 1);
                }
                case "hdlr" -> {
                    // Solo la de la pista («mdia»): hay otras más adentro que nombran otra cosa.
                    if (hondo == 3) {
                        archivo.seek(dentro + 8);
                        pista = cuatro();
                    }
                }
                case "stsd" -> {
                    archivo.seek(dentro + 12);
                    String codec = cuatro();
                    if ("vide".equals(pista)) video.add(codec);
                    else if ("soun".equals(pista)) audio.add(codec);
                }
                default -> { }
            }
            pos += largo;
        }
    }
}
