package com.renaser.crm.renaser_crm.whatsapp;

import java.util.UUID;

/**
 * Qué pasó con un intento de salida. Siempre hay una fila de outbox detrás, incluso cuando el
 * gate dijo que no: un envío que no salió tiene que poder explicarse.
 */
public record ResultadoEnvio(Estado estado, String providerMessageId, String motivo, UUID outboxId) {

    public enum Estado {
        /** El proveedor lo aceptó. Aceptado, no entregado. */
        ENVIADO,
        RECHAZADO,
        SUPRIMIDO,
        /** El tier no alcanza hoy: se reintenta más tarde. */
        DIFERIDO,
        /** Error del proveedor o falta de datos para construir el mensaje. */
        FALLIDO
    }

    public boolean salio() {
        return estado == Estado.ENVIADO;
    }
}
