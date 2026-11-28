package com.renaser.crm.renaser_crm.shared;

import java.util.Locale;
import java.util.Set;

/**
 * Las reglas de los archivos que sube la consola (logo de la marca, foto y notas de voz del asistente): tipo permitido y
 * tamaño máximo. Falla con {@code 400 archivo_invalido}, para que la consola decida qué decir sin leer el texto.
 */
public final class ArchivosPermitidos {

    public static final long MB = 1024L * 1024;
    public static final Set<String> IMAGENES = Set.of("image/png", "image/jpeg");
    /** Spec 040 (biblioteca de material): los tipos que WhatsApp admite por enlace. Solo se agregan; logo y bienvenida no cambian. */
    public static final Set<String> AUDIOS = Set.of("audio/ogg", "audio/mpeg", "audio/mp4", "audio/aac", "audio/amr");
    public static final Set<String> VIDEOS = Set.of("video/mp4", "video/3gpp");
    public static final Set<String> PDFS = Set.of("application/pdf");

    private ArchivosPermitidos() {
    }

    /** El tipo normalizado (minúsculas, sin parámetros como {@code ; charset}), o vacío si no llegó. */
    public static String tipoDe(String contentType) {
        if (contentType == null) return "";
        int coma = contentType.indexOf(';');
        return (coma < 0 ? contentType : contentType.substring(0, coma)).strip().toLowerCase(Locale.ROOT);
    }

    /** @return el tipo normalizado, ya validado */
    public static String exigir(String contentType, byte[] contenido, Set<String> permitidos, long maximo, String queEs) {
        String tipo = tipoDe(contentType);
        if (contenido == null || contenido.length == 0) throw invalido("Falta el archivo de " + queEs + ".");
        if (!permitidos.contains(tipo)) {
            throw invalido("Ese formato no sirve para " + queEs + ": usa " + String.join(", ", permitidos.stream().sorted().toList()) + ".");
        }
        if (contenido.length > maximo) throw invalido("El archivo de " + queEs + " pasa de " + (maximo / MB) + " MB.");
        if (tipo.startsWith("image/") && !firmaDeImagen(tipo, contenido)) {
            throw invalido("El archivo no es una imagen " + (tipo.equals("image/png") ? "PNG" : "JPEG") + " válida.");
        }
        if (tipo.equals("application/pdf") && !firmaDePdf(contenido)) {
            throw invalido("El archivo no es un PDF válido.");
        }
        return tipo;
    }

    private static boolean firmaDePdf(byte[] b) {
        return b.length > 5 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F' && b[4] == '-';
    }

    private static boolean firmaDeImagen(String tipo, byte[] b) {
        if (tipo.equals("image/png")) {
            return b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
        }
        return b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF;
    }

    private static RechazoConCodigoException invalido(String mensaje) {
        return new RechazoConCodigoException(400, "archivo_invalido", mensaje);
    }
}
