package com.renaser.crm.renaser_crm.archivosdechat.dominio;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/**
 * Qué es de verdad un archivo, por sus bytes: ni la extensión ni lo que diga el navegador valen (spec 053, AC-03). También lo que WhatsApp exige por
 * dentro (medidas de una foto, H.264 en un video, Opus de un canal en una nota de voz), para decirlo antes de mandarlo y no cuando ya falló.
 */
public final class InspectorDeArchivos {

    private static final int LADO_MAXIMO = 4096;
    /** Lo que sabe hacer quien solo conoce WhatsApp: al compartirlo, el celular ya lo convierte. */
    private static final String VIDEO_NO =
            "Este video no se puede mandar. Ábrelo en tu celular, compártelo por WhatsApp y descárgalo de ahí: ese sí se puede mandar.";
    /** De un .docx real sobran con creces; más es un zip armado para agotar la memoria. */
    private static final int MAX_ENTRADAS = 20_000;
    private static final long MAX_INDICE_ZIP = 4L * 1024 * 1024;

    /** Lo comprobado: las medidas solo en una foto. */
    public record Resultado(Integer ancho, Integer alto) { }

    /** No es lo que decía ser, o WhatsApp no lo aceptaría. El mensaje es para la persona. */
    public static final class NoValido extends Exception {
        private final String codigo;

        public NoValido(String codigo, String mensaje) {
            super(mensaje);
            this.codigo = codigo;
        }

        public String codigo() {
            return codigo;
        }
    }

    private InspectorDeArchivos() { }

    public static Resultado comprobar(Path archivo, TipoDeArchivo tipo, boolean notaDeVoz) throws IOException, NoValido {
        try (var f = new RandomAccessFile(archivo.toFile(), "r")) {
            byte[] inicio = new byte[(int) Math.min(f.length(), 4096)];
            f.readFully(inicio);
            switch (tipo) {
                case JPEG -> {
                    return jpeg(f, inicio);
                }
                case PNG -> {
                    return png(inicio);
                }
                case MP4, TRES_GP -> video(f, tipo);
                case M4A -> {
                    CajasMp4 c = CajasMp4.leer(f);
                    exigir(c != null && c.video.isEmpty() && c.audio.contains("mp4a"));
                }
                case OGG -> ogg(inicio, notaDeVoz);
                case MP3 -> exigir(empieza(inicio, 0, "ID3") || inicio.length > 2 && (inicio[0] & 0xff) == 0xff
                        && (inicio[1] & 0xe0) == 0xe0 && (inicio[1] & 0x06) == 0x02);
                case AAC -> exigir(inicio.length > 2 && (inicio[0] & 0xff) == 0xff && (inicio[1] & 0xf6) == 0xf0);
                case AMR -> exigir(empieza(inicio, 0, "#!AMR"));
                case WEBP -> {
                    StickerWebp.animado(Files.readAllBytes(archivo));
                    return new Resultado(StickerWebp.LADO, StickerWebp.LADO);
                }
                case PDF -> exigir(new String(inicio, 0, Math.min(inicio.length, 1024), StandardCharsets.ISO_8859_1).contains("%PDF-"));
                case DOC -> ole(archivo, inicio, "WordDocument");
                case XLS -> ole(archivo, inicio, "Workbook", "Book");
                case PPT -> ole(archivo, inicio, "PowerPoint Document");
                case DOCX -> ooxml(archivo, f, inicio, "word/");
                case XLSX -> ooxml(archivo, f, inicio, "xl/");
                case PPTX -> ooxml(archivo, f, inicio, "ppt/");
                case TXT -> texto(archivo);
            }
        }
        return new Resultado(null, null);
    }

    private static void exigir(boolean valido) throws NoValido {
        if (!valido) throw new NoValido("contenido_distinto", "Ese archivo no es lo que dice su nombre, o está dañado. Ábrelo y vuelve a guardarlo.");
    }

    private static boolean empieza(byte[] b, int en, String firma) {
        byte[] f = firma.getBytes(StandardCharsets.ISO_8859_1);
        if (b.length < en + f.length) return false;
        for (int i = 0; i < f.length; i++) {
            if (b[en + i] != f[i]) return false;
        }
        return true;
    }

    private static int dos(byte[] b, int i) {
        return (b[i] & 0xff) << 8 | b[i + 1] & 0xff;
    }

    private static Resultado medidas(int ancho, int alto) throws NoValido {
        exigir(ancho > 0 && alto > 0);
        if (ancho > LADO_MAXIMO || alto > LADO_MAXIMO) {
            throw new NoValido("foto_muy_grande", "Esa foto pasa de 4096 puntos por lado y WhatsApp no la acepta.");
        }
        return new Resultado(ancho, alto);
    }

    private static Resultado png(byte[] b) throws NoValido {
        exigir(b.length >= 33 && dos(b, 0) == 0x8950 && dos(b, 2) == 0x4e47 && dos(b, 4) == 0x0d0a && dos(b, 6) == 0x1a0a && empieza(b, 12, "IHDR"));
        // WhatsApp solo acepta 8 bits, RGB o RGBA.
        if (b[24] != 8 || b[25] != 2 && b[25] != 6) throw new NoValido("foto_no_aceptada", "WhatsApp no acepta ese tipo de PNG. Guárdala como JPG.");
        return medidas(dos(b, 16) << 16 | dos(b, 18), dos(b, 20) << 16 | dos(b, 22));
    }

    private static Resultado jpeg(RandomAccessFile f, byte[] b) throws IOException, NoValido {
        exigir(b.length > 4 && dos(b, 0) == 0xffd8 && (b[2] & 0xff) == 0xff);
        long pos = 2;
        boolean girada = false;
        for (int saltos = 0; saltos < 1000 && pos + 9 < f.length(); saltos++) {
            f.seek(pos);
            exigir(f.read() == 0xff);
            int marca = f.read();
            while (marca == 0xff) marca = f.read();
            long cuerpo = f.getFilePointer();
            if (marca >= 0xc0 && marca <= 0xcf && marca != 0xc4 && marca != 0xc8 && marca != 0xcc) {
                f.seek(cuerpo + 3);
                int alto = f.readUnsignedShort();
                int ancho = f.readUnsignedShort();
                int colores = f.read();
                if (colores != 1 && colores != 3) {
                    throw new NoValido("foto_no_aceptada", "Esa foto usa colores de imprenta (CMYK) y WhatsApp no la acepta.");
                }
                return girada ? medidas(alto, ancho) : medidas(ancho, alto);
            }
            exigir(marca != 0xda && marca != 0xd9 && marca > 0);
            int largo = f.readUnsignedShort();
            exigir(largo >= 2);
            if (marca == 0xe1 && !girada) {
                byte[] datos = new byte[(int) Math.min(largo - 2, f.length() - f.getFilePointer())];
                f.readFully(datos);
                girada = deLado(datos);
            }
            pos = cuerpo + largo;
        }
        exigir(false);
        return null;
    }

    /** Una foto vertical del celular se guarda acostada y su EXIF dice que se gire (orientaciones 5 a 8): se ve con las medidas cambiadas. */
    private static boolean deLado(byte[] exif) {
        if (!empieza(exif, 0, "Exif\0\0") || exif.length < 14) return false;
        var b = java.nio.ByteBuffer.wrap(exif, 6, exif.length - 6).slice();
        b.order(b.getShort(0) == 0x4949 ? java.nio.ByteOrder.LITTLE_ENDIAN : java.nio.ByteOrder.BIG_ENDIAN);
        long indice = Integer.toUnsignedLong(b.getInt(4));
        if (indice + 2 > b.limit()) return false;
        int campos = Short.toUnsignedInt(b.getShort((int) indice));
        for (int i = 0; i < campos; i++) {
            long campo = indice + 2 + 12L * i;
            if (campo + 12 > b.limit()) return false;
            if (Short.toUnsignedInt(b.getShort((int) campo)) == 0x0112) {
                int orientacion = b.getShort((int) campo + 8);
                return orientacion >= 5 && orientacion <= 8;
            }
        }
        return false;
    }

    private static void video(RandomAccessFile f, TipoDeArchivo tipo) throws IOException, NoValido {
        CajasMp4 c = CajasMp4.leer(f);
        exigir(c != null);
        if (c.marca.startsWith("qt")) throw new NoValido("video_no_aceptado", VIDEO_NO);
        exigir((tipo == TipoDeArchivo.TRES_GP) == c.marca.startsWith("3g") && !c.video.isEmpty());
        if (!c.video.stream().allMatch(v -> v.startsWith("avc")) || !c.audio.stream().allMatch("mp4a"::equals)) {
            throw new NoValido("video_no_aceptado", VIDEO_NO);
        }
    }

    private static void ogg(byte[] b, boolean notaDeVoz) throws NoValido {
        exigir(empieza(b, 0, "OggS") && b.length > 27);
        int cuerpo = 27 + (b[26] & 0xff);
        if (!empieza(b, cuerpo, "OpusHead") || b.length < cuerpo + 10) {
            throw new NoValido("audio_no_aceptado", "WhatsApp solo acepta audios OGG grabados con Opus.");
        }
        if (notaDeVoz && b[cuerpo + 9] != 1) throw new NoValido("audio_no_aceptado", "Una nota de voz va en un solo canal.");
    }

    /** .doc, .xls y .ppt son la misma caja: el nombre de su parte principal dice cuál es. */
    private static void ole(Path archivo, byte[] b, String... partes) throws IOException, NoValido {
        exigir(b.length > 512 && dos(b, 0) == 0xd0cf && dos(b, 2) == 0x11e0 && dos(b, 4) == 0xa1b1 && dos(b, 6) == 0x1ae1);
        for (String parte : partes) {
            if (contiene(archivo, parte.getBytes(StandardCharsets.UTF_16LE))) return;
        }
        exigir(false);
    }

    /** Busca leyendo de a poco: un documento de 100 MB nunca se carga entero. */
    private static boolean contiene(Path archivo, byte[] aguja) throws IOException {
        byte[] b = new byte[64 * 1024];
        int guardado = 0;
        try (InputStream in = Files.newInputStream(archivo)) {
            int n;
            while ((n = in.read(b, guardado, b.length - guardado)) > 0) {
                int total = guardado + n;
                for (int i = 0; i + aguja.length <= total; i++) {
                    int j = 0;
                    while (j < aguja.length && b[i + j] == aguja[j]) j++;
                    if (j == aguja.length) return true;
                }
                guardado = Math.min(aguja.length - 1, total);
                System.arraycopy(b, total - guardado, b, 0, guardado);
            }
        }
        return false;
    }

    private static void ooxml(Path archivo, RandomAccessFile f, byte[] inicio, String carpeta) throws IOException, NoValido {
        exigir(empieza(inicio, 0, "PK\3\4") && indiceRazonable(f));
        try (var zip = new ZipFile(archivo.toFile())) {
            exigir(zip.getEntry("[Content_Types].xml") != null && zip.stream().anyMatch(e -> e.getName().startsWith(carpeta)));
        } catch (ZipException | IllegalArgumentException e) {
            exigir(false);
        }
    }

    /** El índice del zip va al final: se mira su tamaño antes de abrirlo. */
    private static boolean indiceRazonable(RandomAccessFile f) throws IOException {
        int n = (int) Math.min(f.length(), 65_557);
        byte[] fin = new byte[n];
        f.seek(f.length() - n);
        f.readFully(fin);
        for (int i = n - 22; i >= 0; i--) {
            if (empieza(fin, i, "PK\5\6")) {
                int entradas = fin[i + 10] & 0xff | (fin[i + 11] & 0xff) << 8;
                long tamano = fin[i + 12] & 0xffL | (fin[i + 13] & 0xffL) << 8 | (fin[i + 14] & 0xffL) << 16 | (fin[i + 15] & 0xffL) << 24;
                return entradas <= MAX_ENTRADAS && tamano <= MAX_INDICE_ZIP;
            }
        }
        return false;
    }

    /** Texto sin bytes de control: un programa o una imagen con nombre .txt no pasan. */
    private static void texto(Path archivo) throws IOException, NoValido {
        try (InputStream in = new BufferedInputStream(Files.newInputStream(archivo), 64 * 1024)) {
            for (int c = in.read(); c >= 0; c = in.read()) exigir(c >= 0x20 || c == '\t' || c == '\n' || c == '\r' || c == '\f');
        }
    }
}
