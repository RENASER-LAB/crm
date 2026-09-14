package com.renaser.crm.renaser_crm.shared.ports;

/**
 * Motivo por el que el {@link PolicyGate} no autorizó un envío. Se escribe siempre en
 * {@code auditoria.motivo}: no hay rechazo silencioso.
 */
public enum MotivoDecision {
    /** Paso 1: no hay consentimiento aceptado y vigente para ese teléfono. */
    SIN_CONSENTIMIENTO,
    /** Paso 2: el teléfono está en {@code supresion_global}. */
    SUPRIMIDO,
    /** Paso 3: se alcanzó {@code tope_mensajes_dia} del evento. */
    TOPE_DIARIO,
    /** Paso 4: ventana de 24 h cerrada y el envío no lleva plantilla. */
    VENTANA_CERRADA,
    /** Paso 5: la plantilla no está aprobada en Meta. */
    PLANTILLA_NO_APROBADA,
    /** Paso 6: el tier del número no admite más destinatarios hoy. */
    TIER_EXCEDIDO,
    /** P1 todavía no publicó su {@link ChannelPolicy}: pasos 4-6 sin verificar. */
    SIN_CHANNEL_POLICY,
    /** El teléfono no corresponde a ningún asistente conocido. */
    ASISTENTE_DESCONOCIDO
}
