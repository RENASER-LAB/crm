package com.renaser.crm.renaser_crm.contactos;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Cómo se escribe una etiqueta. Pura: la usan el servicio al guardar y los filtros al buscar, así
 * que «VIP», « vip » y «Vip» son la misma etiqueta en los dos lados.
 *
 * <p>Se guardan en minúsculas y con los espacios colapsados, pero <b>con tildes</b>: «arequipa» y
 * «pregunta por beca» se leen igual que las escribió el equipo. Solo letras, números, espacios,
 * guion y guion bajo; hasta 40 caracteres (la tabla también lo exige).
 */
public final class Etiquetas {

    public static final int LARGO_MAXIMO = 40;

    private Etiquetas() {
    }

    /**
     * @return la etiqueta normalizada
     * @throws IllegalArgumentException si queda vacía, es muy larga o trae símbolos
     */
    public static String normalizar(String cruda) {
        String limpia = cruda == null ? "" : Normalizer.normalize(cruda, Normalizer.Form.NFC)
                .strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        if (limpia.isEmpty()) {
            throw new IllegalArgumentException("Escribe la etiqueta");
        }
        if (limpia.length() > LARGO_MAXIMO) {
            throw new IllegalArgumentException("La etiqueta puede tener hasta " + LARGO_MAXIMO + " caracteres");
        }
        if (!limpia.matches("[\\p{L}\\p{N} _-]+")) {
            throw new IllegalArgumentException("La etiqueta solo puede llevar letras, números, espacios y guiones");
        }
        return limpia;
    }

    /**
     * Para filtrar: la misma forma, sin validar. Una etiqueta con símbolos no existe en la base,
     * así que el filtro simplemente no encuentra a nadie, que es lo honesto. {@code null} si viene
     * vacía (sin filtro).
     */
    public static String paraFiltro(String cruda) {
        if (cruda == null || cruda.isBlank()) {
            return null;
        }
        return Normalizer.normalize(cruda, Normalizer.Form.NFC).strip().replaceAll("\\s+", " ")
                .toLowerCase(Locale.ROOT);
    }
}
