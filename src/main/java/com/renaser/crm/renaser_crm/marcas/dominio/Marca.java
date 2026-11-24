package com.renaser.crm.renaser_crm.marcas.dominio;

import java.text.Normalizer;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Una marca: Paraíso Renaser, Escuela Renaser, Renaser Consulting, Kelin Merma… Nunca se elimina: se archiva.
 *
 * @param slug      identificador estable para URLs y reportes; se calcula del nombre al crear y ya no cambia
 * @param iniciales dos o tres letras para el círculo de la consola
 * @param color     {@code #rrggbb}
 * @param voz       cómo habla la marca (spec 038); texto libre de hasta {@value #VOZ_MAXIMA} caracteres o nulo
 * @param logo      la referencia al archivo del almacén, o nulo si no tiene
 */
public record Marca(UUID id, String nombre, String slug, String iniciales, String color, String voz, Logo logo,
                    Instant archivadaEn, Instant creadaEn, Instant actualizadaEn) {

    /** El archivo del logo en el almacén; los bytes no viven en la base. */
    public record Logo(String clave, String nombre, String mime, long bytes) {
    }

    private static final Pattern COLOR = Pattern.compile("^#[0-9a-fA-F]{6}$");
    private static final List<String> PALETA = List.of("#0f766e", "#1d4ed8", "#7c3aed", "#be185d", "#b45309", "#15803d");
    public static final int NOMBRE_MAXIMO = 80;
    public static final int VOZ_MAXIMA = 2000;

    public boolean tieneLogo() {
        return logo != null;
    }

    public boolean archivada() {
        return archivadaEn != null;
    }

    public Marca conDatos(String nombre, String iniciales, String color, String voz, Instant ahora) {
        return new Marca(id, nombre, slug, iniciales, color, voz, logo, archivadaEn, creadaEn, ahora);
    }

    public Marca conLogo(Logo nuevo, Instant ahora) {
        return new Marca(id, nombre, slug, iniciales, color, voz, nuevo, archivadaEn, creadaEn, ahora);
    }

    public Marca archivada(Instant ahora) {
        return new Marca(id, nombre, slug, iniciales, color, voz, logo, ahora, creadaEn, ahora);
    }

    public Marca restaurada(Instant ahora) {
        return new Marca(id, nombre, slug, iniciales, color, voz, logo, null, creadaEn, ahora);
    }

    /** «Paraíso Renaser» pasa a {@code paraiso-renaser}. Vacío si el nombre no tiene letras ni números. */
    public static String slugDe(String nombre) {
        String sinTildes = Normalizer.normalize(nombre == null ? "" : nombre, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return sinTildes.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
    }

    /** Las iniciales que se proponen si no llegan: la primera letra de las dos primeras palabras. */
    public static String inicialesDe(String nombre) {
        StringBuilder s = new StringBuilder();
        for (String palabra : (nombre == null ? "" : nombre.strip()).split("\\s+")) {
            if (!palabra.isEmpty() && Character.isLetterOrDigit(palabra.codePointAt(0)) && s.length() < 2) {
                s.appendCodePoint(palabra.codePointAt(0));
            }
        }
        return s.toString().toUpperCase(Locale.ROOT);
    }

    public static boolean colorValido(String color) {
        return color != null && COLOR.matcher(color).matches();
    }

    /** Un color de la paleta según cuántas marcas hay, para que las primeras no salgan todas iguales. */
    public static String colorPorDefecto(int cuantas) {
        return PALETA.get(Math.floorMod(cuantas, PALETA.size()));
    }
}
