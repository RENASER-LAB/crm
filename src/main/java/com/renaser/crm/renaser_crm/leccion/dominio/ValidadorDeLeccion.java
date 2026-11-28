package com.renaser.crm.renaser_crm.leccion.dominio;

import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Las reglas de una lección (spec 044, G5, FR-18). Puras: reciben datos y devuelven un mensaje en llano por campo. La pregunta es
 * obligatoria y termina en «?»: es lo que la persona contesta y lo que abre la conversación con el cerebro de la marca.
 */
public final class ValidadorDeLeccion {

    public static final int PREGUNTA_MIN = 3;
    public static final int PREGUNTA_MAX = 200;
    public static final int TITULO_MAX = 80;
    public static final int REDACCION_MAX = 1000;
    private static final Set<String> PIEZAS = Set.of("AUDIO", "VIDEO", "PDF", "IMAGEN");

    private ValidadorDeLeccion() {
    }

    /** Vacío si todo está bien. {@code dia} son los días después de la inscripción (0 a 120). */
    public static Map<String, String> errores(int orden, int diasDespues, LocalTime hora, String titulo, List<String> redacciones,
                                              String pregunta) {
        Map<String, String> errores = new LinkedHashMap<>();
        if (orden < 1 || orden > 30) {
            errores.put("orden", "El orden va de 1 a 30.");
        }
        if (diasDespues < 0 || diasDespues > 120) {
            errores.put("dia", "Los días después de inscribirse van de 0 a 120.");
        }
        if (hora == null) {
            errores.put("hora", "Elige la hora a la que sale la lección.");
        }
        if (titulo == null || titulo.isBlank() || titulo.strip().codePointCount(0, titulo.strip().length()) > TITULO_MAX) {
            errores.put("titulo", "Escribe el título, hasta 80 letras.");
        }
        if (redacciones == null || redacciones.isEmpty() || redacciones.size() > 3) {
            errores.put("redacciones", "Escribe de 1 a 3 redacciones del mensaje.");
        } else if (redacciones.stream().anyMatch(r -> r == null || r.isBlank() || r.codePointCount(0, r.length()) > REDACCION_MAX)) {
            errores.put("redacciones", "Ninguna redacción puede quedar en blanco ni pasar de 1 000 letras.");
        }
        String limpia = pregunta == null ? "" : pregunta.strip();
        if (limpia.isEmpty()) {
            errores.put("pregunta", "Toda lección lleva una pregunta: sin ella no se guarda.");
        } else if (!limpia.endsWith("?")) {
            errores.put("pregunta", "La pregunta tiene que terminar en «?».");
        } else if (limpia.codePointCount(0, limpia.length()) < PREGUNTA_MIN || limpia.codePointCount(0, limpia.length()) > PREGUNTA_MAX) {
            errores.put("pregunta", "La pregunta va de 3 a 200 letras.");
        }
        return errores;
    }

    /** Si el tipo de una pieza de la biblioteca sirve de pieza de lección (un enlace no se manda como archivo). */
    public static boolean piezaValida(String tipoDeMaterial) {
        return PIEZAS.contains(tipoDeMaterial);
    }
}
