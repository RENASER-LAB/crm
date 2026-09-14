package com.renaser.crm.renaser_crm.shared.events;

/**
 * Máquina de estados del asistente. Dueño: P2 ({@code contracts/openapi-crm.yaml}).
 * P1 solo la lee para decidir supresiones de canal; nunca la escribe.
 *
 * <p>{@code BAJA} es terminal: no se sale nunca, ni con un registro nuevo.
 */
public enum EstadoAsistente {
    REGISTRADO,
    CONFIRMADO,
    ASISTIO,
    RESPONDIO,
    CANCELADO,
    NO_SHOW,
    BAJA
}
