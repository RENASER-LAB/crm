package com.renaser.crm.renaser_crm.difusiones.dominio;

import java.util.Locale;
import java.util.Set;

/**
 * La celda «acepto» de la lista (FR-003): sí, si, s, yes, x, 1 y verdadero cuentan como sí; cualquier otro valor, o una
 * celda vacía, cuenta como no. Sin tildes ni mayúsculas.
 */
public final class AceptoSi {

    private static final Set<String> SI = Set.of("si", "s", "yes", "x", "1", "verdadero");

    private AceptoSi() {
    }

    public static boolean es(String celda) {
        if (celda == null) {
            return false;
        }
        String limpio = java.text.Normalizer.normalize(celda.strip(), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT);
        return SI.contains(limpio);
    }
}
