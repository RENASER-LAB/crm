package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.CondicionesCampana;
import java.util.Map;

/**
 * El enlace de la sesión en línea de un día (spec 039, FR-01): {@code https://}, hasta 500 caracteres y sin espacios.
 * Vacío lo borra. Solo tiene sentido en una campaña virtual o mixta.
 */
public final class EnlaceDeSesion {

    public static final int MAXIMO = 500;
    static final String PRESENCIAL = "Esta campaña es presencial: cambia la modalidad para poner un enlace.";

    private EnlaceDeSesion() {
    }

    /** El enlace sin espacios en los bordes, o {@code null} si viene vacío. */
    public static String limpio(String enlace) {
        return enlace == null || enlace.isBlank() ? null : enlace.strip();
    }

    /** El mensaje en llano de lo que no vale, o {@code null} si el enlace (ya limpio) es válido o está vacío. */
    public static String error(String enlace) {
        String e = limpio(enlace);
        if (e == null) {
            return null;
        }
        if (e.length() > MAXIMO) {
            return "El enlace de la sesión va hasta " + MAXIMO + " caracteres.";
        }
        if (!e.regionMatches(true, 0, "https://", 0, 8) || e.length() == 8 || e.chars().anyMatch(Character::isWhitespace)) {
            return "El enlace de la sesión tiene que empezar con https:// y no llevar espacios.";
        }
        return null;
    }

    /** Suma a {@code errores} lo que no vale de este enlace bajo {@code campo}; no pisa un error anterior. */
    public static void validar(String enlace, CondicionesCampana.Modalidad modalidad, String campo,
                               Map<String, String> errores) {
        if (limpio(enlace) == null) {
            return;
        }
        if (modalidad == CondicionesCampana.Modalidad.PRESENCIAL) {
            errores.putIfAbsent(campo, PRESENCIAL);
            return;
        }
        String error = error(enlace);
        if (error != null) {
            errores.putIfAbsent(campo, error);
        }
    }
}
