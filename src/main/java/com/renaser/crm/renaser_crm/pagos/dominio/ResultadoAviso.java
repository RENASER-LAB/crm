package com.renaser.crm.renaser_crm.pagos.dominio;

/** Qué pasó al aplicar un aviso a una orden. El caso de uso decide qué publicar según esto. */
public enum ResultadoAviso {

    /** Pagó a tiempo. */
    PAGADA,
    /** Pagó después de vencer: el dinero entró y se respeta. */
    PAGADA_TARDE,
    /** Ya estaba en ese estado (aviso repetido con otro id, o la reconciliación llegó después del webhook). */
    YA_ESTABA,
    /** El importe o la moneda no coinciden con la orden: no se paga y se revisa. */
    MONTO_DISTINTO,
    REEMBOLSADA,
    ANULADA,
    /** El aviso no tiene sentido para el estado actual (por ejemplo, reembolsar una orden que nunca se pagó). */
    TRANSICION_INVALIDA,
    /** Llegó un pago confirmado pero ya no había cupo (specs/023): se devuelve, no se emite entrada. */
    DEVUELTA_SIN_CUPO,
    /** Una orden ya pagada recibió un segundo cobro por otro camino: se devuelve el segundo (specs/023). */
    PAGO_DUPLICADO;

    public boolean pago() {
        return this == PAGADA || this == PAGADA_TARDE;
    }

    public boolean deshizoElPago() {
        return this == REEMBOLSADA;
    }
}
