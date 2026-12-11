package com.renaser.crm.renaser_crm.api;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Qué cabeceras lleva el archivo de un cliente que el CRM reenvía a la consola (spec 048): el contenido viene de afuera, así
 * que el {@code Content-Type} del bot no se confía. Solo pasan imágenes, video, audio y PDF conocidos; todo lo demás
 * (HTML, SVG, scripts…) sale como descarga ({@code application/octet-stream} con {@code attachment}), para que ningún
 * navegador lo ejecute dentro del origen de la consola.
 */
final class CabecerasDeMedio {

    static final Set<String> PERMITIDOS = Set.of("image/png", "image/jpeg", "image/webp", "image/gif", "video/mp4",
            "video/3gpp", "audio/ogg", "audio/mpeg", "audio/mp4", "audio/aac", "audio/amr", "application/pdf");
    static final String OCTET_STREAM = "application/octet-stream";
    static final String CSP = "sandbox; default-src 'none'";

    private static final Pattern FILENAME = Pattern.compile("filename\\*?=(?:\"((?:[^\"\\\\]|\\\\.)*)\"|([^;]+))", Pattern.CASE_INSENSITIVE);

    /** Lo que se le dice al navegador: el tipo y la disposición (nula = la que dé el bot, sin tocar). */
    record Resultado(String tipo, String disposicion) {
    }

    private CabecerasDeMedio() {
    }

    /**
     * @param exito       un 2xx: puede ser un archivo de la lista. Un error del bot solo puede ser JSON.
     * @param disposicion el {@code Content-Disposition} del bot, o nulo
     */
    static Resultado de(boolean exito, String tipoDelBot, String disposicion) {
        String base = tipoDelBot == null ? "" : tipoDelBot.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        boolean seguro = exito ? PERMITIDOS.contains(base) : base.equals("application/json");
        if (seguro) {
            return new Resultado(tipoDelBot.strip(), disposicion);
        }
        String nombre = sanear(nombreDe(disposicion));
        return new Resultado(OCTET_STREAM, nombre.isEmpty() ? "attachment" : "attachment; filename=\"" + nombre + "\"");
    }

    private static String nombreDe(String disposicion) {
        if (disposicion == null) return "";
        Matcher m = FILENAME.matcher(disposicion);
        if (!m.find()) return "";
        return m.group(1) != null ? m.group(1) : m.group(2);
    }

    /** Solo el último tramo del nombre, y solo letras, números, espacio, punto, guion y guion bajo; sin puntos al inicio. */
    private static String sanear(String nombre) {
        String ultimo = nombre.replace('\\', '/');
        ultimo = ultimo.substring(ultimo.lastIndexOf('/') + 1);
        String limpio = ultimo.replaceAll("[^\\p{L}\\p{N} ._-]", "_").replaceAll("\\.{2,}", ".").strip();
        limpio = limpio.replaceFirst("^\\.+", "");
        return limpio.length() > 120 ? limpio.substring(0, 120) : limpio;
    }
}
