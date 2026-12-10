package com.renaser.crm.renaser_crm.shared;

import java.text.Normalizer;
import java.util.Locale;

/** El nombre de una columna de un archivo sin tildes, en minúsculas y solo con letras: «Teléfono» y «telefono» son la misma. */
public final class NombreDeColumna {

    private NombreDeColumna() {
    }

    public static String clave(String columna) {
        return Normalizer.normalize(columna == null ? "" : columna, Normalizer.Form.NFD).replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
    }
}
