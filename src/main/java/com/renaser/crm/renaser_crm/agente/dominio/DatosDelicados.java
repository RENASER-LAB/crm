package com.renaser.crm.renaser_crm.agente.dominio;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Filtro léxico de datos delicados para lo que {@code calificar} guardaría (spec 041, FR-14 y FR-30): salud, religión, política, vida sexual, origen
 * étnico, menores, documentos, tarjetas y claves. Es una red de seguridad en el CRM además de la del bot y la del modelo; la lista vive en el código
 * por ahora y no lleva ningún dato de ninguna marca. Ante la duda rechaza: es mejor no guardar un dato que guardar uno que no se debía.
 */
public final class DatosDelicados {

    private static final List<Pattern> PATRONES = List.of(
            // salud
            Pattern.compile("\\b(cancer|diabet\\w*|vih|sida|depresi\\w*|ansiedad|embaraz\\w*|enfermedad\\w*|enferm[oa]|diagnostic\\w*|medicament\\w*"
                    + "|cirugia|discapacidad|psiquiatr\\w*|psicolog\\w*|suicid\\w*|terapia|tratamiento medico)\\b"),
            // religión
            Pattern.compile("\\b(religi\\w*|catolic\\w*|evangelic\\w*|musulman\\w*|cristian[oa]s?|ateo|atea|judi[oa]s?|testigo de jehova)\\b"),
            // política
            Pattern.compile("\\b(partido politico|politic[oa]s?|votar|voto|ideologia|simpatizante)\\b"),
            // vida sexual y origen
            Pattern.compile("\\b(orientacion sexual|homosexual\\w*|lesbian\\w*|gay|bisexual\\w*|transgener\\w*|vida sexual|origen etnico|raza)\\b"),
            // menores
            Pattern.compile("\\b(menor de edad|menores de edad|\\d{1,2} anos de edad)\\b"),
            // documentos, tarjetas y claves
            Pattern.compile("\\b(dni|cvv|contrasena|password|tarjeta de (credito|debito)|pasaporte|carnet de extranjeria)\\b"),
            Pattern.compile("(?<![\\d])\\d{8}(?![\\d])"),
            Pattern.compile("(?<![\\d])(?:\\d[ -]?){13,19}(?![\\d])"));

    private DatosDelicados() {
    }

    /** ¿El texto parece traer un dato delicado? */
    public static boolean contiene(String texto) {
        if (texto == null || texto.isBlank()) return false;
        String plano = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
        return PATRONES.stream().anyMatch(p -> p.matcher(plano).find());
    }
}
