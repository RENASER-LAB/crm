package com.renaser.crm.renaser_crm.whatsapp.domain;

/**
 * Ciclo de vida de una recepción durable.
 *
 * <p>{@code RECIBIDO} se escribe <b>antes</b> del ACK 200. {@code PROCESANDO} es el reclamo
 * del worker (permite el reaper si el proceso muere). {@code ERROR} conserva la entrada para
 * inspección: una recepción nunca se borra en silencio.
 */
public enum EstadoInbox {
    RECIBIDO,
    PROCESANDO,
    PROCESADO,
    ERROR
}
