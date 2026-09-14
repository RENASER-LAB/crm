package com.renaser.crm.renaser_crm.whatsapp.domain;

/**
 * Estado de un intento de salida.
 *
 * <p>{@code PENDIENTE} se escribe <b>antes</b> de llamar al proveedor: si el proceso muere a
 * mitad de la llamada, el intento sigue siendo visible en lugar de desaparecer.
 *
 * <p><b>{@code ACEPTADO} no es {@code DELIVERED}.</b> Un HTTP 200 de Graph API significa que
 * el proveedor aceptó el mensaje, nada más. {@code SENT}/{@code DELIVERED}/{@code READ}/
 * {@code FAILED} llegan después por webhook.
 */
public enum EstadoOutbox {
    PENDIENTE,
    ACEPTADO,
    SENT,
    DELIVERED,
    READ,
    FAILED,
    RECHAZADO,
    SUPRIMIDO,
    DIFERIDO
}
