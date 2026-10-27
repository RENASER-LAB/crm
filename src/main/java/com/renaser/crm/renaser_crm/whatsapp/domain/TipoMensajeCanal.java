package com.renaser.crm.renaser_crm.whatsapp.domain;

/**
 * Tipo de mensaje en el historial ({@code mensaje.tipo}) y en el outbox
 * ({@code whatsapp_outbox.tipo}). Las dos columnas son {@code text} sin CHECK: añadir un valor
 * no pide migración.
 */
public enum TipoMensajeCanal {
    TEXTO,
    BOTON,
    FLOW,
    PLANTILLA,
    IMAGEN,
    UBICACION,
    /** Saliente con botones o lista. Lo que la persona toca vuelve como {@link #BOTON}. */
    INTERACTIVO,
    /** Saliente con imagen, video o documento por enlace (specs/019). */
    MEDIO
}
