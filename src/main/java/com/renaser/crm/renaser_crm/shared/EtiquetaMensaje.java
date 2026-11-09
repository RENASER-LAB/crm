package com.renaser.crm.renaser_crm.shared;

import java.util.Locale;
import java.util.Map;

/**
 * Nombres legibles para la consola: de {@code confirmacion_registro} a «Confirmación de registro».
 *
 * <p>Vive aquí y no en el vault ni en la tabla {@code plantilla} porque es una decisión de
 * presentación: el identificador que viaja a Meta no cambia, y si mañana el equipo quiere llamarlo
 * de otra forma en pantalla, se cambia aquí sin tocar el canal.
 *
 * <p>Una plantilla que no esté en el mapa se enseña con su nombre técnico, no con un texto
 * inventado: es preferible leer {@code encuesta_post_evento} que una etiqueta bonita que oculte
 * que llegó algo que no esperábamos.
 */
public final class EtiquetaMensaje {

    private static final Map<String, String> PLANTILLAS = Map.ofEntries(
            Map.entry("confirmacion_registro", "Confirmación de registro"),
            Map.entry("confirmacion_inscripcion", "Confirmación de registro"),
            Map.entry("entrada_evento", "Entrada del evento"),
            Map.entry("entrada_dia", "Entrada del día con «¿vienes?»"),
            Map.entry("recordatorio_evento", "Recordatorio del evento"),
            Map.entry("ubicacion_evento", "Ubicación del evento"),
            Map.entry("encuesta_post_evento", "Encuesta posterior al evento"),
            Map.entry("recordatorio_confirmacion", "Recordatorio para confirmar"),
            Map.entry("evento_hoy", "Hoy es el evento"),
            Map.entry("cambio_evento", "Cambio en el evento"),
            // El nombre viejo: Meta ya no lo conoce, pero sigue en filas historicas.
            Map.entry("qr_acceso", "Entrada del evento (nombre antiguo)"));

    /**
     * Cómo se lee cada estado. Se respeta lo que dijo Meta y no se mejora: un {@code ACEPTADO} es
     * «Meta lo aceptó», no «le llegó», y un {@code DELIVERED} no es «leído».
     */
    private static final Map<String, String> ESTADOS = Map.ofEntries(
            Map.entry("PENDIENTE", "Pendiente de envío"),
            Map.entry("ACEPTADO", "Enviado"),
            Map.entry("SENT", "Enviado"),
            Map.entry("DELIVERED", "Entregado"),
            Map.entry("READ", "Leído"),
            Map.entry("FAILED", "Fallido"),
            Map.entry("RECHAZADO", "Rechazado"),
            Map.entry("SUPRIMIDO", "Suprimido"),
            Map.entry("DIFERIDO", "Diferido"));

    private EtiquetaMensaje() {
    }

    public static String dePlantilla(String plantilla) {
        if (plantilla == null || plantilla.isBlank()) {
            return null;
        }
        return PLANTILLAS.getOrDefault(plantilla.toLowerCase(Locale.ROOT), plantilla);
    }

    public static String deEstado(String estado) {
        if (estado == null || estado.isBlank()) {
            return null;
        }
        return ESTADOS.getOrDefault(estado.toUpperCase(Locale.ROOT), estado);
    }
}
