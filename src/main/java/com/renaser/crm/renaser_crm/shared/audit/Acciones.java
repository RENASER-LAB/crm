package com.renaser.crm.renaser_crm.shared.audit;

/** Nombres de acción que se escriben en {@code auditoria.accion}. */
public final class Acciones {

    public static final String ASISTENTE_REGISTRADO = "ASISTENTE_REGISTRADO";
    public static final String ASISTENTE_REINGRESO = "ASISTENTE_REINGRESO";
    /** Borrado desde la consola: registros de prueba. La fila de auditoría es lo único que queda. */
    public static final String ASISTENTE_ELIMINADO = "ASISTENTE_ELIMINADO";
    /** Interruptor de /bot: sin respuestas automáticas, o de vuelta. */
    public static final String BOT_PAUSADO = "BOT_PAUSADO";
    public static final String BOT_REANUDADO = "BOT_REANUDADO";
    public static final String INTAKE_RECHAZADO = "INTAKE_RECHAZADO";
    public static final String TRANSICION = "TRANSICION";
    public static final String TRANSICION_RECHAZADA = "TRANSICION_RECHAZADA";
    public static final String ENVIO_AUTORIZADO = "ENVIO_AUTORIZADO";
    /** Respuesta autorizada a alguien que acaba de escribir: no gasta el tope de envíos programados. */
    public static final String RESPUESTA_AUTORIZADA = "RESPUESTA_AUTORIZADA";
    public static final String ENVIO_RECHAZADO = "ENVIO_RECHAZADO";
    public static final String ENVIO_DIFERIDO = "ENVIO_DIFERIDO";
    public static final String TICKET_EMITIDO = "TICKET_EMITIDO";
    public static final String TICKET_INVALIDADO = "TICKET_INVALIDADO";
    /** Ticket creado pero no anunciado a P1: el asistente pidió la baja. */
    public static final String TICKET_NO_ANUNCIADO = "TICKET_NO_ANUNCIADO";
    public static final String CHECKIN = "CHECKIN";
    public static final String CHECKIN_MANUAL = "CHECKIN_MANUAL";
    public static final String CHECKIN_RECHAZADO = "CHECKIN_RECHAZADO";
    public static final String SUPRESION = "SUPRESION";
    public static final String ACCION_AGENTE_RECHAZADA = "ACCION_AGENTE_RECHAZADA";
    public static final String FEEDBACK_RECIBIDO = "FEEDBACK_RECIBIDO";
    public static final String DIAS_ACTUALIZADOS = "DIAS_ACTUALIZADOS";
    public static final String EVENTO_CREADO = "EVENTO_CREADO";
    public static final String EVENTO_ACTUALIZADO = "EVENTO_ACTUALIZADO";
    public static final String DIA_EVENTO_CAMBIADO = "DIA_EVENTO_CAMBIADO";
    /** Lo que contesta el bot, editado desde la consola (/bot). */
    public static final String BOT_MENU_ACTUALIZADO = "BOT_MENU_ACTUALIZADO";
    public static final String BOT_RESPUESTA_CREADA = "BOT_RESPUESTA_CREADA";
    public static final String BOT_RESPUESTA_ACTUALIZADA = "BOT_RESPUESTA_ACTUALIZADA";
    public static final String BOT_RESPUESTA_BORRADA = "BOT_RESPUESTA_BORRADA";
    public static final String BOT_RESPUESTAS_REORDENADAS = "BOT_RESPUESTAS_REORDENADAS";
    /** «Crear flujos sugeridos» en /bot: respuestas creadas como borrador, apagadas. */
    public static final String BOT_FLUJOS_SUGERIDOS = "BOT_FLUJOS_SUGERIDOS";
    /** Se encendió o apagó la respuesta con IA de un evento (V13). */
    public static final String BOT_RESPUESTA_IA = "BOT_RESPUESTA_IA";
    /**
     * Alguien del equipo escribió a una conversación desde /conversaciones. Se audita salga o no:
     * el motivo es el estado ({@code ENVIADO}, {@code RECHAZADO}…) y la entidad, la conversación.
     */
    public static final String MENSAJE_CONSOLA = "MENSAJE_CONSOLA";

    private Acciones() {
    }
}
