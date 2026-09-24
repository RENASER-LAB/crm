package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.contactos.Etiquetas;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink.Temperatura;
import java.util.Locale;
import java.util.UUID;

/**
 * Los filtros de {@code GET /api/conversaciones}. Todos opcionales y todos se combinan (Y).
 *
 * @param q           nombre o teléfono, como siempre
 * @param eventoId    la persona está inscrita o mostró interés en ese evento
 * @param atencion    {@code RESPONDER}, {@code PASADO_AL_EQUIPO} o {@code CUALQUIERA} (las dos: es
 *                    lo que hacía {@code pendientes=true}, que sigue funcionando)
 * @param sinLeer     solo las que escribieron desde la última respuesta
 * @param ultimo      quién escribió lo último: {@code PERSONA}, {@code BOT} o {@code EQUIPO}
 * @param ventana     {@code ABIERTA} o {@code CERRADA}
 * @param temperatura la más alta de su interés (en el evento, si se filtra por evento)
 * @param etiqueta    lleva esa etiqueta
 */
public record FiltroConversaciones(String q, UUID eventoId, Atencion atencion, boolean sinLeer, Ultimo ultimo,
                                   Ventana ventana, Temperatura temperatura, String etiqueta) {

    public enum Atencion { RESPONDER, PASADO_AL_EQUIPO, CUALQUIERA }

    public enum Ultimo { PERSONA, BOT, EQUIPO }

    public enum Ventana { ABIERTA, CERRADA }

    public static FiltroConversaciones soloTexto(String q, boolean pendientes) {
        return new FiltroConversaciones(q, null, pendientes ? Atencion.CUALQUIERA : null, false, null, null, null,
                null);
    }

    /** Desde los parámetros de la URL, con mensajes claros si alguno no vale. */
    public static FiltroConversaciones desde(String q, boolean pendientes, UUID eventoId, String atencion,
                                             Boolean sinLeer, String ultimo, String ventana,
                                             String temperatura, String etiqueta) {
        Atencion a = valor(Atencion.class, atencion, "atencion");
        if (a == null && pendientes) {
            a = Atencion.CUALQUIERA;
        }
        return new FiltroConversaciones(q, eventoId, a, Boolean.TRUE.equals(sinLeer),
                valor(Ultimo.class, ultimo, "ultimo"), valor(Ventana.class, ventana, "ventana"),
                valor(Temperatura.class, temperatura, "temperatura"), Etiquetas.paraFiltro(etiqueta));
    }

    private static <E extends Enum<E>> E valor(Class<E> tipo, String crudo, String nombre) {
        if (crudo == null || crudo.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(tipo, crudo.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            StringBuilder validos = new StringBuilder();
            for (E v : tipo.getEnumConstants()) {
                validos.append(validos.isEmpty() ? "" : ", ").append(v.name());
            }
            throw new IllegalArgumentException("Valor desconocido para '" + nombre + "': " + crudo
                    + " (valen " + validos + ")");
        }
    }

    /** El mismo filtro sin una dimensión: para contar cuántas quedarían al tocar su chip. */
    FiltroConversaciones sinAtencion() {
        return new FiltroConversaciones(q, eventoId, null, sinLeer, ultimo, ventana, temperatura, etiqueta);
    }

    FiltroConversaciones sinSinLeer() {
        return new FiltroConversaciones(q, eventoId, atencion, false, ultimo, ventana, temperatura, etiqueta);
    }

    FiltroConversaciones sinUltimo() {
        return new FiltroConversaciones(q, eventoId, atencion, sinLeer, null, ventana, temperatura, etiqueta);
    }

    FiltroConversaciones sinVentana() {
        return new FiltroConversaciones(q, eventoId, atencion, sinLeer, ultimo, null, temperatura, etiqueta);
    }

    FiltroConversaciones sinTemperatura() {
        return new FiltroConversaciones(q, eventoId, atencion, sinLeer, ultimo, ventana, null, etiqueta);
    }
}
