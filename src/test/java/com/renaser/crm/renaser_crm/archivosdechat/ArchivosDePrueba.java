package com.renaser.crm.renaser_crm.archivosdechat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Archivos mínimos con la estructura de verdad: lo justo para que se reconozcan por dentro. */
public final class ArchivosDePrueba {

    private ArchivosDePrueba() { }

    public static byte[] jpeg(int ancho, int alto, int colores) {
        var b = ByteBuffer.allocate(64);
        b.put(bytes(0xff, 0xd8, 0xff, 0xe0, 0, 16)).put("JFIF".getBytes(StandardCharsets.US_ASCII)).put(new byte[10]);
        b.put(bytes(0xff, 0xc0, 0, 17, 8)).putShort((short) alto).putShort((short) ancho).put((byte) colores);
        return b.array();
    }

    /** Como la guarda un celular: el EXIF dice cómo girarla. {@code orden} es "II" o "MM". */
    public static byte[] jpegGirado(int ancho, int alto, int orientacion, String orden) {
        var tiff = ByteBuffer.allocate(8 + 2 + 24 + 4).order("II".equals(orden) ? java.nio.ByteOrder.LITTLE_ENDIAN : java.nio.ByteOrder.BIG_ENDIAN);
        tiff.put(orden.getBytes(StandardCharsets.US_ASCII)).putShort((short) 42).putInt(8).putShort((short) 2);
        tiff.putShort((short) 0x0100).putShort((short) 4).putInt(1).putInt(ancho);
        tiff.putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) orientacion).putShort((short) 0).putInt(0);
        byte[] foto = jpeg(ancho, alto, 3);
        return ByteBuffer.allocate(foto.length + 10 + tiff.capacity()).put(foto, 0, 2).put(bytes(0xff, 0xe1)).putShort((short) (8 + tiff.capacity()))
                .put("Exif\0\0".getBytes(StandardCharsets.US_ASCII)).put(tiff.array()).put(foto, 2, foto.length - 2).array();
    }

    public static byte[] png(int ancho, int alto, int bits, int color) {
        var ihdr = ByteBuffer.allocate(17).put("IHDR".getBytes(StandardCharsets.US_ASCII)).putInt(ancho).putInt(alto).put((byte) bits).put((byte) color)
                .put(new byte[3]).array();
        var crc = new CRC32();
        crc.update(ihdr);
        return ByteBuffer.allocate(64).put(bytes(0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a)).putInt(13).put(ihdr).putInt((int) crc.getValue()).array();
    }

    private static byte[] caja(String tipo, byte[]... dentro) {
        var salida = new ByteArrayOutputStream();
        for (byte[] d : dentro) salida.writeBytes(d);
        return ByteBuffer.allocate(8 + salida.size()).putInt(8 + salida.size()).put(tipo.getBytes(StandardCharsets.US_ASCII)).put(salida.toByteArray()).array();
    }

    private static byte[] pista(String clase, String codec) {
        byte[] hdlr = caja("hdlr", new byte[8], clase.getBytes(StandardCharsets.US_ASCII), new byte[12]);
        byte[] stsd = caja("stsd", new byte[8], caja(codec, new byte[70]));
        return caja("trak", caja("mdia", hdlr, caja("minf", caja("stbl", stsd))));
    }

    /** Con el índice al final, como lo deja una cámara. */
    public static byte[] mp4(String marca, String video, String audio) {
        var salida = new ByteArrayOutputStream();
        salida.writeBytes(caja("ftyp", marca.getBytes(StandardCharsets.US_ASCII), new byte[4]));
        salida.writeBytes(caja("mdat", new byte[2000]));
        salida.writeBytes(caja("moov", video == null ? new byte[0] : pista("vide", video), audio == null ? new byte[0] : pista("soun", audio)));
        return salida.toByteArray();
    }

    public static byte[] ogg(String cabecera, int canales) {
        return ByteBuffer.allocate(80).put("OggS".getBytes(StandardCharsets.US_ASCII)).put(new byte[22]).put((byte) 1).put((byte) 19)
                .put(cabecera.getBytes(StandardCharsets.US_ASCII)).put((byte) 1).put((byte) canales).array();
    }

    public static byte[] ooxml(String carpeta) {
        var salida = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(salida)) {
            for (String n : new String[] {"[Content_Types].xml", carpeta + "documento.xml"}) {
                zip.putNextEntry(new ZipEntry(n));
                zip.write("<x/>".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return salida.toByteArray();
    }

    public static byte[] ole(String parte) {
        return ByteBuffer.allocate(70_000).put(bytes(0xd0, 0xcf, 0x11, 0xe0, 0xa1, 0xb1, 0x1a, 0xe1)).position(65_530)
                .put(parte.getBytes(StandardCharsets.UTF_16LE)).array();
    }

    private static byte[] trozo(String nombre, byte[] dentro) {
        return ByteBuffer.allocate(8 + dentro.length + (dentro.length & 1)).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                .put(nombre.getBytes(StandardCharsets.US_ASCII)).putInt(dentro.length).put(dentro).array();
    }

    private static byte[] riff(byte[]... trozos) {
        var salida = new ByteArrayOutputStream();
        salida.writeBytes("WEBP".getBytes(StandardCharsets.US_ASCII));
        for (byte[] t : trozos) salida.writeBytes(t);
        return trozo("RIFF", salida.toByteArray());
    }

    private static byte[] sinPerdida(int ancho, int alto, int largo) {
        return trozo("VP8L", ByteBuffer.allocate(largo).order(java.nio.ByteOrder.LITTLE_ENDIAN).put((byte) 0x2f).putInt(ancho - 1 | alto - 1 << 14).array());
    }

    private static void tres(ByteBuffer b, int n) {
        b.put((byte) n).put((byte) (n >> 8)).put((byte) (n >> 16));
    }

    /** Un sticker fijo; {@code relleno} son los bytes de su imagen. */
    public static byte[] webp(int ancho, int alto, int relleno) {
        return riff(sinPerdida(ancho, alto, relleno));
    }

    /** Uno que se mueve, con esos cuadros y cada uno con ese relleno. */
    public static byte[] webpAnimado(int cuadros, int relleno) {
        byte[][] trozos = new byte[cuadros + 2][];
        var lienzo = ByteBuffer.allocate(10).put((byte) 0x12).put(new byte[3]);
        tres(lienzo, 511);
        tres(lienzo, 511);
        trozos[0] = trozo("VP8X", lienzo.array());
        trozos[1] = trozo("ANIM", new byte[6]);
        for (int i = 0; i < cuadros; i++) {
            byte[] imagen = sinPerdida(512, 512, relleno + (relleno & 1));
            var cuadro = ByteBuffer.allocate(16 + imagen.length).put(new byte[6]);
            tres(cuadro, 511);
            tres(cuadro, 511);
            trozos[i + 2] = trozo("ANMF", cuadro.putInt(0).put(imagen).array());
        }
        return riff(trozos);
    }

    public static byte[] pdf(int largo) {
        return ByteBuffer.allocate(largo).put("%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII)).array();
    }

    public static byte[] bytes(int... b) {
        byte[] r = new byte[b.length];
        for (int i = 0; i < b.length; i++) r[i] = (byte) b[i];
        return r;
    }
}
