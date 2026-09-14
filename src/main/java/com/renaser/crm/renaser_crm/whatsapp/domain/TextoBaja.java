package com.renaser.crm.renaser_crm.whatsapp.domain;

import java.text.Normalizer;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Reconocimiento del texto libre que pide la baja ({@code contracts/templates.md}).
 *
 * <p>Tolerante a mayúsculas, tildes, puntuación y espacios de sobra: {@code BAJA!!!},
 * {@code  Baja. }, {@code STOP} y {@code "no me escribas"} son la misma intención.
 *
 * <p>Se exige coincidencia de <b>frase completa</b>, no subcadena: de lo contrario «trabajaba»
 * daría de baja a alguien.
 */
public final class TextoBaja {

    /** Las cuatro del contrato más las variantes naturales de la misma frase. */
    private static final List<String> FRASES = List.of(
            "baja",
            "stop",
            "dar de baja",
            "darme de baja",
            "no me escribas");

    private static final List<Pattern> PATRONES = FRASES.stream()
            .map(frase -> Pattern.compile("(?:^|\\s)" + Pattern.quote(frase) + "(?:\\s|$)"))
            .toList();

    private static final Pattern MARCAS_DIACRITICAS = Pattern.compile("\\p{M}");
    private static final Pattern NO_ALFANUMERICO = Pattern.compile("[^a-z0-9ñ\\s]");
    private static final Pattern ESPACIOS = Pattern.compile("\\s+");

    private TextoBaja() {
    }

    public static boolean pideBaja(String texto) {
        if (texto == null || texto.isBlank()) {
            return false;
        }
        String normalizado = normalizar(texto);
        return PATRONES.stream().anyMatch(patron -> patron.matcher(normalizado).find());
    }

    /** minúsculas · sin tildes · sin puntuación · espacios colapsados. */
    static String normalizar(String texto) {
        String sinTildes = MARCAS_DIACRITICAS
                .matcher(Normalizer.normalize(texto, Normalizer.Form.NFD))
                .replaceAll("");
        String soloLetras = NO_ALFANUMERICO.matcher(sinTildes.toLowerCase()).replaceAll(" ");
        return ESPACIOS.matcher(soloLetras).replaceAll(" ").trim();
    }
}
