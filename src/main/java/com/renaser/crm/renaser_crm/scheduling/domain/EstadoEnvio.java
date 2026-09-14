package com.renaser.crm.renaser_crm.scheduling.domain;

/**
 * Ciclo de vida de una fila de {@code envio_programado}.
 *
 * <p>Ningún estado borra la fila. Un envío suprimido tiene que poder explicarse meses después:
 * «¿por qué esta persona no recibió el recordatorio?» se responde mirando el estado y el
 * motivo, no un hueco en la tabla.
 */
public enum EstadoEnvio {
    PENDIENTE,
    /** Reclamado por un worker. Si el proceso muere, el reaper lo devuelve a PENDIENTE. */
    PROCESANDO,
    ENVIADO,
    /** El gate o una regla de canal lo suprimió. Siempre con motivo. */
    SUPRIMIDO,
    RECHAZADO,
    /** La persona canceló o se dio de baja antes de que tocara enviar. */
    CANCELADO,
    /** El tier no alcanzaba: vuelve a intentarse. */
    DIFERIDO,
    /** Error del proveedor o falta de datos para construir el mensaje. */
    FALLIDO
}
