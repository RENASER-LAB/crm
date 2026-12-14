package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.EstadoClave;

/**
 * Lo que la pantalla dice de la clave de Meta (FR-029 y FR-030), a partir del estado que ya lee «Redes sociales»: falta, no vale,
 * es temporal o le falta un permiso de los que este análisis necesita. Nunca lleva la clave, solo los nombres de los permisos.
 */
public final class AvisosDeClave {

    /** Los permisos sin los cuales faltan cifras: las de Instagram, las de Facebook y la lista de publicaciones de la página. */
    static final List<String> PERMISOS_NECESARIOS = List.of("read_insights", "instagram_manage_insights", "pages_read_engagement");
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy 'a las' HH:mm");

    private AvisosDeClave() {
    }

    /** @return la frase para personas, o nulo si la clave está bien */
    public static String de(EstadoClave estado, ZoneId zona) {
        if (estado == null) return null;
        List<String> frases = new ArrayList<>();
        switch (estado.clave()) {
            case FALTA -> frases.add("Falta la clave de Meta en el servidor.");
            case INVALIDA -> frases.add("La clave de Meta no es válida o venció. Hay que generar una nueva.");
            case TEMPORAL -> frases.add("La clave de Meta es temporal"
                    + (estado.venceEn() == null ? "." : " y vence el " + FECHA.format(estado.venceEn().atZone(zona)) + " (hora de Lima)."));
            case VALIDA -> { }
        }
        if (estado.permisos() != null) {
            List<String> faltan = PERMISOS_NECESARIOS.stream().filter(p -> !estado.permisos().contains(p)).toList();
            if (!faltan.isEmpty()) {
                frases.add(faltan.size() == 1 ? "A la clave de Meta le falta el permiso " + faltan.getFirst() + "."
                        : "A la clave de Meta le faltan los permisos " + String.join(", ", faltan) + ".");
            }
        }
        return frases.isEmpty() ? null : String.join(" ", frases);
    }
}
