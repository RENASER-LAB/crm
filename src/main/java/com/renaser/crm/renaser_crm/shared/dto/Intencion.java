package com.renaser.crm.renaser_crm.shared.dto;

/**
 * Lista cerrada de {@code contracts/openapi-agent.yaml}. <b>No existe «otros»</b>:
 * lo que no encaja es {@link #FUERA_DE_ALCANCE}.
 */
public enum Intencion {
    CONFIRMAR_ASISTENCIA,
    CANCELAR_ASISTENCIA,
    ELEGIR_DIAS,
    CONSULTAR_UBICACION,
    CONSULTAR_HORARIO,
    REENVIAR_QR,
    DAR_FEEDBACK,
    SOLICITAR_BAJA,
    FUERA_DE_ALCANCE
}
