package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Optional;
import java.util.UUID;

/**
 * ¿Esta persona tiene un pago confirmado? ({@code pagos} lo implementa). Es el único dato de pagos que
 * necesita {@code attendee} para decidir si alguien puede tener entrada, sin conocer Hotmart ni ninguna
 * pasarela (specs/018, R0).
 */
public interface PagosConfirmados {

    boolean tienePagoConfirmado(UUID asistenteId);

    /**
     * El hecho de pago que lee el bot ({@code pago_confirmado}, spec 012): {@code true} con algún pago confirmado;
     * {@code false} si no hay ninguno pero alguno se deshizo (reembolso, contracargo, anulación); vacío si nunca hubo
     * pago (gratuito o pendiente).
     */
    Optional<Boolean> hechoDePago(UUID asistenteId);

    /**
     * ¿Tiene un pago PENDIENTE y en plazo (una orden sin pagar cuya reserva no venció)? El bot lo usa para saber si una
     * imagen que manda la persona (captura, voucher) es de un pago que espera. Una imagen nunca confirma nada.
     */
    default boolean tienePagoPendiente(UUID asistenteId) {
        return false;
    }
}
