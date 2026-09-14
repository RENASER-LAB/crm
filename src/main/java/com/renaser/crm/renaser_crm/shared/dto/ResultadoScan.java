package com.renaser.crm.renaser_crm.shared.dto;

/**
 * Resultado de un check-in. {@code POST /api/checkin/scan} responde <b>siempre 200</b> y este
 * valor va en el cuerpo.
 */
public enum ResultadoScan {
    /** Firma correcta, vigente, no invalidado y primer escaneo de ese ticket. */
    VALIDO,
    /** El ticket ya tenía una fila en {@code escaneo} (la UNIQUE decide). */
    YA_ESCANEADO,
    /** {@code exp} del token ya pasó. */
    VENCIDO,
    /** Firma inválida, token mal formado, ticket desconocido o ticket invalidado por reemisión. */
    INVALIDO
}
